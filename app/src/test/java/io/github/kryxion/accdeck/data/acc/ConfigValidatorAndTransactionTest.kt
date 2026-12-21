package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.data.root.ShellResult
import io.github.kryxion.accdeck.domain.ConfigValidationCode
import io.github.kryxion.accdeck.domain.ConfigValidator
import io.github.kryxion.accdeck.domain.model.AccConfigPatch
import io.github.kryxion.accdeck.testing.AccFixtures
import io.github.kryxion.accdeck.testing.FakeShellExecutor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64

class ConfigValidatorAndTransactionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun validator_enforcesWriteConfigClampRules() {
        val base = AccConfigParser.parse(AccFixtures.CONFIG_V2025_5_18_DEV)

        // rc >= pc 必须拦截
        val rcGeqPc = ConfigValidator.validate(AccConfigPatch(resumeCapacity = 80, pauseCapacity = 80), base)
        assertFalse(rcGeqPc.isValid)
        assertTrue(rcGeqPc.errors.any { it.code == ConfigValidationCode.RESUME_CAPACITY_NOT_LESS_THAN_PAUSE })

        // rt >= mt 必须拦截
        val rtGeqMt = ConfigValidator.validate(AccConfigPatch(maxTemp = 45, resumeTemp = 45), base)
        assertFalse(rtGeqMt.isValid)
        assertTrue(rtGeqMt.errors.any { it.code == ConfigValidationCode.RESUME_TEMP_NOT_LESS_THAN_MAX })

        // mt - rt > 10 必须拦截（write-config.sh 会静默钳位 rt = mt - 1）
        val delta11 = ConfigValidator.validate(AccConfigPatch(maxTemp = 50, resumeTemp = 39), base)
        assertFalse(delta11.isValid)
        assertTrue(delta11.errors.any { it.code == ConfigValidationCode.TEMP_HYSTERESIS_EXCEEDS_10C })

        // mt - rt == 10 且 rc < pc 合法通过
        val valid = ConfigValidator.validate(
            AccConfigPatch(resumeCapacity = 70, pauseCapacity = 80, maxTemp = 50, resumeTemp = 40),
            base,
        )
        assertTrue(valid.isValid)

        // clampToAccRules 按官方规则自动修正
        val clamped = ConfigValidator.clampToAccRules(
            AccConfigPatch(resumeCapacity = 85, pauseCapacity = 80, maxTemp = 50, resumeTemp = 35),
        )
        assertEquals(75, clamped.resumeCapacity)
        assertEquals(49, clamped.resumeTemp)
    }

    @Test
    fun backupManager_rotatesTenBackupsInBothPrimaryAndMirrorLocations() = runTest {
        val primaryDir = File(tempFolder.root, "config_backups")
        val mirrorFiles = linkedMapOf<String, String>()
        var nowMillis = 1_700_000_000_000L

        val shell = FakeShellExecutor(
            onExec = { cmd ->
                handleMockFilesystemCommand(cmd, mirrorFiles, configHolder = null)
            },
        )
        val builder = AccCommandBuilder("/dev/.vr25/acc/acc")
        val clock = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId?) = this
            override fun instant(): Instant = Instant.ofEpochMilli(nowMillis)
        }

        val manager = ConfigBackupManager(
            primaryDir = primaryDir,
            shell = shell,
            commandBuilder = builder,
            clock = clock,
        )

        // 连续创建 8 份备份，两处落点各应按默认上限仅保留最新 5 份
        assertEquals(5, ConfigBackupManager.DEFAULT_MAX_BACKUPS)
        repeat(8) { idx ->
            nowMillis += 1_000L
            val res = manager.createBackup("pause_capacity=${70 + idx}", tag = "t$idx")
            assertTrue(res.mirrorSucceeded)
            assertEquals(BackupLocation.BOTH, res.entry.location)
        }

        val primaryCount = primaryDir.listFiles()?.count { it.name.endsWith(".txt") } ?: 0
        assertEquals(5, primaryCount)
        assertEquals(5, mirrorFiles.size)

        val listed = manager.listBackups()
        assertEquals(5, listed.size)
        assertTrue(listed.all { it.location == BackupLocation.BOTH })
        assertTrue(listed.first().fileName.contains("_t7.txt"))
        assertTrue(listed.last().fileName.contains("_t3.txt"))

        // 验证精准删除指定还原点（同时删除主备份与镜像中的目标文件）
        val targetToDelete = listed[2]
        assertTrue(manager.deleteBackup(targetToDelete))
        val afterDelete = manager.listBackups()
        assertEquals(4, afterDelete.size)
        assertFalse(afterDelete.any { it.fileName == targetToDelete.fileName })
        assertFalse(mirrorFiles.containsKey(targetToDelete.fileName))
    }

    @Test
    fun backupManager_keepsPrimaryBackupWhenMirrorFails() = runTest {
        val primaryDir = File(tempFolder.root, "config_backups_warn")
        val shell = FakeShellExecutor(
            onExec = { ShellResult(1, emptyList(), listOf("Permission denied")) },
        )
        val manager = ConfigBackupManager(
            primaryDir = primaryDir,
            shell = shell,
            commandBuilder = AccCommandBuilder("/dev/.vr25/acc/acc"),
        )

        val result = manager.createBackup("pause_capacity=80", tag = "auto")
        assertFalse(result.mirrorSucceeded)
        assertNotNull(result.mirrorWarning)
        assertEquals(BackupLocation.PRIMARY_FILES_DIR, result.entry.location)
        assertTrue(result.entry.primaryFile!!.isFile)
    }

    @Test
    fun transactionalWriter_writesAtomicallyAndVerifiesReadback() = runTest {
        val primaryDir = File(tempFolder.root, "tx_success")
        val mirrorFiles = linkedMapOf<String, String>()
        val configHolder = ConfigHolder(
            rawFile = "pause_capacity=80\nresume_capacity=75\n",
            printedConfig = AccFixtures.CONFIG_V2025_5_18_DEV,
        )

        val shell = FakeShellExecutor(
            onExec = { cmd ->
                when {
                    cmd == "'/dev/.vr25/acc/acc' -sp" -> ShellResult(0, configHolder.printedConfig.lines())
                    cmd.startsWith("'/dev/.vr25/acc/acc' -s ") -> {
                        configHolder.printedConfig = configHolder.printedConfig
                            .replace("pause_capacity=80", "pause_capacity=85")
                            .replace("resume_capacity=75", "resume_capacity=78")
                        configHolder.rawFile = "pause_capacity=85\nresume_capacity=78\n"
                        ShellResult(0, listOf("ok"))
                    }
                    else -> handleMockFilesystemCommand(cmd, mirrorFiles, configHolder)
                }
            },
        )
        val builder = AccCommandBuilder("/dev/.vr25/acc/acc")
        val backupManager = ConfigBackupManager(primaryDir, shell, builder)
        val writer = TransactionalConfigWriter(shell, builder, backupManager)

        val result = writer.applyPatch(AccConfigPatch(resumeCapacity = 78, pauseCapacity = 85))

        assertTrue(result is ConfigWriteResult.Success)
        val success = result as ConfigWriteResult.Success
        assertEquals(85, success.updatedConfig.pauseCapacity)
        assertEquals(78, success.updatedConfig.resumeCapacity)
        assertTrue(success.backup.mirrorSucceeded)
        // 验证只发出了 1 条同步 acc -s 合并命令
        val setCommands = shell.executedCommands.filter { it.startsWith("'/dev/.vr25/acc/acc' -s ") }
        assertEquals(1, setCommands.size)
        assertTrue(setCommands[0].contains("'resume_capacity=78'"))
        assertTrue(setCommands[0].contains("'pause_capacity=85'"))
    }

    @Test
    fun transactionalWriter_automaticallyRollsBackWhenReadbackMismatchOccurs() = runTest {
        val primaryDir = File(tempFolder.root, "tx_rollback")
        val mirrorFiles = linkedMapOf<String, String>()
        val originalRaw = "configVerCode=202505180\ncapacity=(5 101 75 80 true)\n# custom keep"
        val configHolder = ConfigHolder(
            rawFile = originalRaw,
            printedConfig = AccFixtures.CONFIG_V2025_5_18_DEV,
        )

        val shell = FakeShellExecutor(
            onExec = { cmd ->
                when {
                    cmd == "'/dev/.vr25/acc/acc' -sp" -> ShellResult(0, configHolder.printedConfig.lines())
                    cmd.startsWith("'/dev/.vr25/acc/acc' -s ") -> {
                        // 模拟 acc -s 虽返回 0 但写入了错误值/损坏配置
                        configHolder.rawFile = "corrupted_partial_config"
                        configHolder.printedConfig = configHolder.printedConfig.replace("pause_capacity=80", "pause_capacity=99")
                        ShellResult(0, listOf("ok"))
                    }
                    else -> handleMockFilesystemCommand(cmd, mirrorFiles, configHolder)
                }
            },
        )
        val builder = AccCommandBuilder("/dev/.vr25/acc/acc")
        val backupManager = ConfigBackupManager(primaryDir, shell, builder)
        val writer = TransactionalConfigWriter(shell, builder, backupManager)

        val result = writer.applyPatch(AccConfigPatch(resumeCapacity = 78, pauseCapacity = 85))

        assertTrue(result is ConfigWriteResult.RolledBack)
        // 验证 config.txt 已从主备份字节级还原为原始原文
        assertEquals(originalRaw, configHolder.rawFile)
    }

    @Test
    fun transactionalWriter_verifiesApplyOnBootExitFlagAndRollsBackOnMismatch() = runTest {
        val primaryDir = File(tempFolder.root, "tx_boot_exit")
        val mirrorFiles = linkedMapOf<String, String>()
        val originalRaw = "apply_on_boot=()\n"
        val configHolder = ConfigHolder(
            rawFile = originalRaw,
            printedConfig = AccFixtures.CONFIG_V2025_5_18_DEV,
        )
        var simulateMissingExit = false

        val shell = FakeShellExecutor(
            onExec = { cmd ->
                when {
                    cmd == "'/dev/.vr25/acc/acc' -sp" -> ShellResult(0, configHolder.printedConfig.lines())
                    cmd.startsWith("'/dev/.vr25/acc/acc' -s ") -> {
                        val writtenValue = if (simulateMissingExit) {
                            "apply_on_boot=\"charging_enabled::1\""
                        } else {
                            "apply_on_boot=\"charging_enabled::1 --exit\""
                        }
                        configHolder.printedConfig = configHolder.printedConfig
                            .replace(Regex("""apply_on_boot=.*"""), writtenValue)
                        configHolder.rawFile = "$writtenValue\n"
                        ShellResult(0, listOf("ok"))
                    }
                    else -> handleMockFilesystemCommand(cmd, mirrorFiles, configHolder)
                }
            },
        )
        val builder = AccCommandBuilder("/dev/.vr25/acc/acc")
        val backupManager = ConfigBackupManager(primaryDir, shell, builder)
        val writer = TransactionalConfigWriter(shell, builder, backupManager)

        val bootPatch = AccConfigPatch(
            applyOnBoot = listOf(io.github.kryxion.accdeck.domain.model.ApplyRule("charging_enabled", "1")),
            applyOnBootExit = true,
        )

        // 1. 读回带 --exit 时校验通过
        val okRes = writer.applyPatch(bootPatch)
        assertTrue(okRes is ConfigWriteResult.Success)
        assertTrue((okRes as ConfigWriteResult.Success).updatedConfig.applyOnBootExit)

        // 2. 读回缺少 --exit 时必须判为不一致并自动回滚
        configHolder.printedConfig = AccFixtures.CONFIG_V2025_5_18_DEV
        configHolder.rawFile = originalRaw
        simulateMissingExit = true
        val rbRes = writer.applyPatch(bootPatch)
        assertTrue(rbRes is ConfigWriteResult.RolledBack)
        assertTrue((rbRes as ConfigWriteResult.RolledBack).failureReason.contains("--exit"))
        assertEquals(originalRaw, configHolder.rawFile)
    }

    private data class ConfigHolder(
        var rawFile: String,
        var printedConfig: String,
    )

    private fun handleMockFilesystemCommand(
        cmd: String,
        mirrorFiles: MutableMap<String, String>,
        configHolder: ConfigHolder?,
    ): ShellResult {
        // 模拟 writeBase64File
        val writeRegex = Regex("""printf '%s' '([A-Za-z0-9+/=]+)' \| base64 -d > '([^']+)\.accdeck\.tmp' && mv -f '[^']+' '([^']+)'""")
        writeRegex.find(cmd)?.let { m ->
            val decoded = String(Base64.getDecoder().decode(m.groupValues[1]), StandardCharsets.UTF_8)
            val target = m.groupValues[3]
            if (target == "/data/adb/vr25/acc-data/config.txt" && configHolder != null) {
                configHolder.rawFile = decoded
            } else {
                val name = target.substringAfterLast('/')
                mirrorFiles[name] = decoded
            }
            return ShellResult(0, emptyList())
        }

        // 模拟 readFileIfExists
        val readRegex = Regex("""\[ -f '([^']+)' \] && cat '([^']+)'""")
        readRegex.find(cmd)?.let { m ->
            val target = m.groupValues[1]
            if (target == "/data/adb/vr25/acc-data/config.txt" && configHolder != null) {
                return ShellResult(0, configHolder.rawFile.lines())
            }
            val name = target.substringAfterLast('/')
            val content = mirrorFiles[name] ?: return ShellResult(1, emptyList())
            return ShellResult(0, content.lines())
        }

        // 模拟 listBackupFiles
        if (cmd.contains("ls -1")) {
            return ShellResult(0, mirrorFiles.keys.sorted())
        }

        // 模拟 removeBackupFiles
        if (cmd.startsWith("rm -f ")) {
            val fileRegex = Regex("""'([^']+)'""")
            fileRegex.findAll(cmd).forEach { m ->
                mirrorFiles.remove(m.groupValues[1].substringAfterLast('/'))
            }
            return ShellResult(0, emptyList())
        }

        return ShellResult(1, emptyList(), listOf("Unmatched command: $cmd"))
    }
}
