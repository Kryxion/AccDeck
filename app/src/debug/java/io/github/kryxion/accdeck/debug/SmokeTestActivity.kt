package io.github.kryxion.accdeck.debug

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import io.github.kryxion.accdeck.data.acc.AccCommandBuilder
import io.github.kryxion.accdeck.data.acc.AccConfigParser
import io.github.kryxion.accdeck.data.acc.AccLocator
import io.github.kryxion.accdeck.data.acc.BatteryInfoParser
import io.github.kryxion.accdeck.data.acc.ConfigBackupManager
import io.github.kryxion.accdeck.data.acc.ConfigWriteResult
import io.github.kryxion.accdeck.data.acc.ShellEscaper
import io.github.kryxion.accdeck.data.acc.SwitchParser
import io.github.kryxion.accdeck.data.acc.TransactionalConfigWriter
import io.github.kryxion.accdeck.data.local.AccDeckPreferences
import io.github.kryxion.accdeck.data.local.PreferencesRepository
import io.github.kryxion.accdeck.data.root.RootShellExecutor
import io.github.kryxion.accdeck.domain.model.AccConfigPatch
import io.github.kryxion.accdeck.domain.model.AccInstallation
import io.github.kryxion.accdeck.domain.model.AccLocateResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 阶段 2B 临时只读冒烟入口（仅存在于 src/debug 源集，release 构建不包含）。
 * 严禁包含任何 ACC 写配置、充电开关测试、acc -t 或 sysfs 写入逻辑。
 */
class SmokeTestActivity : AppCompatActivity() {

    private var statusTitle by mutableStateOf("准备运行只读冒烟...")
    private var reportText by mutableStateOf("")
    private var running by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colorScheme) {
                SmokeScreen(
                    statusTitle = statusTitle,
                    reportText = reportText,
                    running = running,
                    onRunReadOnlySmoke = { runAction(ACTION_READ_ONLY_SMOKE) },
                    onWriteTestPref = { runAction(ACTION_DS_WRITE) },
                    onReadTestPref = { runAction(ACTION_DS_READ) },
                    onResetTestPref = { runAction(ACTION_DS_RESET) },
                    onRunSameValueWrite = { runAction(ACTION_SAME_VALUE_WRITE) },
                )
            }
        }

        handleIntentAction(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentAction(intent)
    }

    private fun handleIntentAction(intent: Intent?) {
        val action = intent?.getStringExtra(EXTRA_ACTION) ?: ACTION_READ_ONLY_SMOKE
        runAction(action)
    }

    private fun runAction(action: String) {
        if (running) return
        running = true
        statusTitle = "执行中：$action"
        lifecycleScope.launch {
            val output = try {
                when (action) {
                    ACTION_DS_WRITE -> runDataStoreWrite()
                    ACTION_DS_READ -> runDataStoreRead()
                    ACTION_DS_RESET -> runDataStoreReset()
                    ACTION_SAME_VALUE_WRITE -> runSameValueWrite()
                    else -> runReadOnlySmoke()
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Smoke action failed: $action", t)
                "EXCEPTION: ${t::class.java.simpleName}: ${t.message}"
            }
            reportText = output
            statusTitle = "完成：$action"
            logMultiline(output)
            running = false
        }
    }

    private suspend fun runReadOnlySmoke(): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        sb.appendLine("=== AccDeck 阶段 2B 只读冒烟报告 ===")

        val shell = DebugSmokeDeps.shell
        val rootGranted = shell.isRootGranted()
        sb.appendLine("\n[1] Root 与 FLAG_MOUNT_MASTER 检查")
        sb.appendLine("isRootGranted = $rootGranted")
        if (!rootGranted) {
            sb.appendLine("未获得 Root 授权：请在手机弹窗或 Root 管理器中为 io.github.kryxion.accdeck 授权后点「重跑只读冒烟」。")
            return@withContext sb.toString()
        }

        val idRes = shell.exec("id")
        val selfNsRes = shell.exec("readlink /proc/self/ns/mnt")
        val initNsRes = shell.exec("readlink /proc/1/ns/mnt")
        val selfNs = selfNsRes.stdoutText.trim()
        val initNs = initNsRes.stdoutText.trim()
        val mountMasterEffective = selfNs.isNotEmpty() && selfNs == initNs
        sb.appendLine("id = ${idRes.stdoutText.trim()}")
        sb.appendLine("self_mnt_ns = $selfNs")
        sb.appendLine("init_mnt_ns = $initNs")
        sb.appendLine("FLAG_MOUNT_MASTER_effective = $mountMasterEffective")

        sb.appendLine("\n[2] 候选路径存在性核查（只读）")
        val probeCmds = listOf(
            "/dev/.vr25/acc/acc (-f)" to "[ -f '/dev/.vr25/acc/acc' ] && echo EXISTS || echo MISSING",
            "/dev/.vr25/acc (-d)" to "[ -d '/dev/.vr25/acc' ] && echo DIR_EXISTS || echo MISSING",
            "/dev/.vr25/acc (ls)" to "[ -d '/dev/.vr25/acc' ] && ls -1 '/dev/.vr25/acc' || echo N/A",
            "/data/adb/vr25/acc/acc.sh (-f)" to "[ -f '/data/adb/vr25/acc/acc.sh' ] && echo EXISTS || echo MISSING",
            "/data/adb/vr25/acc/module.prop (-f)" to "[ -f '/data/adb/vr25/acc/module.prop' ] && echo EXISTS || echo MISSING",
            "command -v acc" to "command -v acc || echo MISSING",
            "ls -l $(command -v acc)" to "p=\$(command -v acc 2>/dev/null); [ -n \"\$p\" ] && ls -l \"\$p\" || echo N/A",
        )
        for ((label, cmd) in probeCmds) {
            val res = shell.exec(cmd)
            sb.appendLine("$label => exit=${res.exitCode}, out=${res.stdout.joinToString(", ")}")
        }

        sb.appendLine("\n[3] AccLocator 探测结果")
        val locateResult = AccLocator(shell).locate()
        sb.appendLine("locateResult = $locateResult")
        if (locateResult !is AccLocateResult.Found) {
            return@withContext sb.toString()
        }

        val installation = locateResult.installation
        sb.appendLine("binaryPath = ${installation.binaryPath}")
        sb.appendLine("versionName = ${installation.version.versionName}")
        sb.appendLine("versionCode = ${installation.version.versionCode}")
        sb.appendLine("isSupported = ${installation.version.isSupported}")

        val builder = AccCommandBuilder(installation.binaryPath)

        sb.appendLine("\n[4] acc -i 原始输出与 BatteryInfoParser 解析")
        val battRes = shell.exec(builder.batteryInfo())
        sb.appendLine("acc -i exit=${battRes.exitCode}, lines=${battRes.stdout.size}, stderr=${battRes.stderrText}")
        val telemetry = BatteryInfoParser.parse(battRes.stdoutText)
        sb.appendLine("--- BatteryInfoParser 解析结果 ---")
        sb.appendLine("formatGeneration = ${telemetry.formatGeneration}")
        sb.appendLine("capacityPercent = ${telemetry.capacityPercent}")
        sb.appendLine("status = ${telemetry.status}")
        sb.appendLine("health = ${telemetry.health}")
        sb.appendLine("technology = ${telemetry.technology}")
        sb.appendLine("chargeType = ${telemetry.chargeType}")
        sb.appendLine("currentMa = ${telemetry.currentMa}")
        sb.appendLine("voltageMv = ${telemetry.voltageMv}")
        sb.appendLine("powerMw = ${telemetry.powerMw}")
        sb.appendLine("temperatureCelsius = ${telemetry.temperatureCelsius}")
        sb.appendLine("chargerTempCelsius = ${telemetry.chargerTempCelsius}")
        sb.appendLine("cycleCount = ${telemetry.cycleCount}")
        sb.appendLine("onlineSupplies = ${telemetry.onlineSupplies}")
        sb.appendLine("poweredSupplies = ${telemetry.poweredSupplies}")
        sb.appendLine("activeOnlineSupplies = ${telemetry.activeOnlineSupplies}")
        sb.appendLine("isExternalPowerOnline = ${telemetry.isExternalPowerOnline}")
        sb.appendLine("powerSupplyAmps/Volts/Watts = ${telemetry.powerSupplyAmps} / ${telemetry.powerSupplyVolts} / ${telemetry.powerSupplyWatts}")
        sb.appendLine("consumedWatts = ${telemetry.consumedWatts}")
        sb.appendLine("--- acc -i RAW BEGIN ---")
        sb.appendLine(battRes.stdoutText)
        sb.appendLine("--- acc -i RAW END ---")

        sb.appendLine("\n[5] acc -sp 原始输出与 AccConfigParser 解析")
        val cfgRes = shell.exec(builder.printConfig())
        sb.appendLine("acc -sp exit=${cfgRes.exitCode}, lines=${cfgRes.stdout.size}, stderr=${cfgRes.stderrText}")
        val cfg = AccConfigParser.parse(cfgRes.stdoutText, detectedVersionCode = installation.version.versionCode)
        sb.appendLine("--- AccConfigParser 解析结果 ---")
        sb.appendLine("accVersionCode = ${cfg.accVersionCode}")
        sb.appendLine("shutdownCapacity = ${cfg.shutdownCapacity}")
        sb.appendLine("cooldownCapacity = ${cfg.cooldownCapacity}")
        sb.appendLine("resumeCapacity (rc) = ${cfg.resumeCapacity}")
        sb.appendLine("pauseCapacity (pc) = ${cfg.pauseCapacity}")
        sb.appendLine("capacityMask = ${cfg.capacityMask}")
        sb.appendLine("cooldownTemp = ${cfg.cooldownTemp}")
        sb.appendLine("maxTemp = ${cfg.maxTemp}")
        sb.appendLine("resumeTemp = ${cfg.resumeTemp}")
        sb.appendLine("maxTempPauseSeconds = ${cfg.maxTempPauseSeconds}")
        sb.appendLine("shutdownTemp = ${cfg.shutdownTemp}")
        sb.appendLine("cooldownCharge/Pause/Current = ${cfg.cooldownChargeSeconds} / ${cfg.cooldownPauseSeconds} / ${cfg.cooldownCurrentMa}")
        sb.appendLine("maxChargingCurrentMa / VoltageMv = ${cfg.maxChargingCurrentMa} / ${cfg.maxChargingVoltageMv}")
        sb.appendLine("chargingSwitch.isAuto = ${cfg.chargingSwitch.isAuto}")
        sb.appendLine("chargingSwitch.isLocked = ${cfg.chargingSwitch.isLocked}")
        sb.appendLine("chargingSwitch.triplets = ${cfg.chargingSwitch.triplets}")
        sb.appendLine("chargingSwitch.toRawSwitchExpression = '${cfg.chargingSwitch.toRawSwitchExpression()}'")
        sb.appendLine("chargingSwitch.toAccConfigValue = '${cfg.chargingSwitch.toAccConfigValue()}'")
        sb.appendLine("prioritizeBattIdleMode = ${cfg.prioritizeBattIdleMode}")
        sb.appendLine("allowIdleAbovePcap = ${cfg.allowIdleAbovePcap}")
        sb.appendLine("battStatusWorkaround = ${cfg.battStatusWorkaround}")
        sb.appendLine("battStatusOverride = ${cfg.battStatusOverride} (raw=${cfg.rawBattStatusOverride})")
        sb.appendLine("offMid/forceOff/rebootResume/currentWorkaround = ${cfg.offMid} / ${cfg.forceOff} / ${cfg.rebootResume} / ${cfg.currentWorkaround}")
        sb.appendLine("resetBattStats pause/unplug/plug = ${cfg.resetBattStatsOnPause} / ${cfg.resetBattStatsOnUnplug} / ${cfg.resetBattStatsOnPlug}")
        sb.appendLine("applyOnBoot = ${cfg.applyOnBoot} (exit=${cfg.applyOnBootExit}, raw='${cfg.rawApplyOnBoot}')")
        sb.appendLine("applyOnPlug = ${cfg.applyOnPlug} (raw='${cfg.rawApplyOnPlug}')")
        sb.appendLine("capabilities = ${cfg.capabilities}")
        sb.appendLine("unknownFields = ${cfg.unknownFields}")
        sb.appendLine("rawCustomLines = ${cfg.rawCustomLines}")
        sb.appendLine("--- acc -sp RAW BEGIN ---")
        sb.appendLine(cfgRes.stdoutText)
        sb.appendLine("--- acc -sp RAW END ---")

        sb.appendLine("\n[6] working-switches.log 与 SwitchParser 解析")
        val wsPath = installation.workingSwitchesLogPath
        val wsExistsRes = shell.exec("[ -f '$wsPath' ] && echo EXISTS || echo MISSING")
        val wsExists = wsExistsRes.stdoutText.trim() == "EXISTS"
        sb.appendLine("path = $wsPath, exists = $wsExists")
        if (wsExists) {
            val wsRes = shell.exec(builder.readFileIfExists(wsPath))
            val parsedSwitches = SwitchParser.parseWorkingSwitches(wsRes.stdoutText)
            sb.appendLine("read exit=${wsRes.exitCode}, rawLines=${wsRes.stdout.size}, parsedCount=${parsedSwitches.size}")
            parsedSwitches.forEachIndexed { idx, sw ->
                sb.appendLine("  [$idx] cap=${sw.capability}, hint=${sw.controlHint}, expr='${sw.spec.toRawSwitchExpression()}'")
            }
            sb.appendLine("--- working-switches.log RAW BEGIN ---")
            sb.appendLine(wsRes.stdoutText)
            sb.appendLine("--- working-switches.log RAW END ---")
        } else {
            val altLogsRes = shell.exec("ls -1 '${AccInstallation.DEFAULT_DATA_DIR}/logs' 2>/dev/null || echo NO_LOGS_DIR")
            sb.appendLine("acc-data/logs contents = ${altLogsRes.stdout.joinToString(", ")}")
            val parsedEmpty = SwitchParser.parseWorkingSwitches(null)
            sb.appendLine("SwitchParser(null) => count=${parsedEmpty.size} (graceful fallback)")
        }

        sb.appendLine("\n[7] DataStore 当前偏好快照")
        val prefs = DebugSmokeDeps.preferences(applicationContext).preferences.first()
        sb.appendLine(formatPrefs(prefs))

        sb.toString()
    }

    private suspend fun runDataStoreWrite(): String = withContext(Dispatchers.IO) {
        val repo = DebugSmokeDeps.preferences(applicationContext)
        repo.setIdleDetection(
            windowSeconds = TEST_IDLE_WINDOW_SEC,
            thresholdMa = TEST_IDLE_THRESHOLD_MA,
            verifyCurrentWindow = true,
        )
        repo.setActiveProfileId(TEST_PROFILE_ID)
        val after = repo.preferences.first()
        buildString {
            appendLine("=== DataStore 写入测试偏好完成 ===")
            appendLine(formatPrefs(after))
            appendLine("请杀进程（adb shell am force-stop io.github.kryxion.accdeck）后以 ds_read 重读验证落盘。")
        }
    }

    private suspend fun runDataStoreRead(): String = withContext(Dispatchers.IO) {
        val repo = DebugSmokeDeps.preferences(applicationContext)
        val current = repo.preferences.first()
        val matched = current.idleWindowSeconds == TEST_IDLE_WINDOW_SEC &&
            current.idleCurrentThresholdMa == TEST_IDLE_THRESHOLD_MA &&
            current.activeProfileId == TEST_PROFILE_ID
        buildString {
            appendLine("=== DataStore 杀进程重读校验 ===")
            appendLine("persistedMatch = $matched")
            appendLine(formatPrefs(current))
        }
    }

    private suspend fun runDataStoreReset(): String = withContext(Dispatchers.IO) {
        val repo = DebugSmokeDeps.preferences(applicationContext)
        val defaults = AccDeckPreferences()
        repo.setIdleDetection(
            windowSeconds = defaults.idleWindowSeconds,
            thresholdMa = defaults.idleCurrentThresholdMa,
            verifyCurrentWindow = defaults.verifyIdleCurrentWindow,
        )
        repo.setActiveProfileId(null)
        val after = repo.preferences.first()
        buildString {
            appendLine("=== DataStore 已还原默认偏好 ===")
            appendLine(formatPrefs(after))
        }
    }

    /**
     * 阶段 2B 第二步：单次同值写回 pause_capacity（不改任何数值、不碰 charging_switch、失败绝不重试）。
     */
    private suspend fun runSameValueWrite(): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        sb.appendLine("=== AccDeck 阶段 2B 第二步：TransactionalConfigWriter 同值写入报告 ===")

        val shell = DebugSmokeDeps.shell
        val locateResult = AccLocator(shell).locate()
        if (locateResult !is AccLocateResult.Found) {
            sb.appendLine("ABORT: AccLocator 未命中有效 ACC：$locateResult")
            return@withContext sb.toString()
        }

        val installation = locateResult.installation
        val builder = AccCommandBuilder(installation.binaryPath)
        sb.appendLine("binaryPath = ${installation.binaryPath}, version = ${installation.version.versionName} (${installation.version.versionCode})")

        // 1. 写入前只读读取 acc -sp
        val beforeRes = shell.exec(builder.printConfig())
        if (!beforeRes.isSuccess || beforeRes.stdoutText.isBlank()) {
            sb.appendLine("ABORT: 写入前读取 acc -sp 失败 (exit=${beforeRes.exitCode})")
            return@withContext sb.toString()
        }
        val beforeRaw = beforeRes.stdoutText
        val beforeSnapshot = AccConfigParser.parse(beforeRaw, detectedVersionCode = installation.version.versionCode)
        val currentPc = beforeSnapshot.pauseCapacity
        if (currentPc != 60) {
            sb.appendLine("ABORT: 现行 pause_capacity=$currentPc，与预期 60 不符，已中止写入以保安全。")
            return@withContext sb.toString()
        }

        val beforePcLine = extractKeyLine(beforeRaw, "pause_capacity")
        val beforeRcLine = extractKeyLine(beforeRaw, "resume_capacity")
        val beforeSwitchLine = extractKeyLine(beforeRaw, "charging_switch")
        sb.appendLine("\n[写入前 acc -sp 关键原始行]")
        sb.appendLine("BEFORE pause_capacity  : $beforePcLine")
        sb.appendLine("BEFORE resume_capacity : $beforeRcLine")
        sb.appendLine("BEFORE charging_switch : $beforeSwitchLine")

        // 2. 构造纯单字段同值补丁（仅 pauseCapacity = currentPc，不改任何数值、不碰 charging_switch）
        val primaryBackupDir = File(filesDir, "config_backups")
        val backupManager = ConfigBackupManager(
            primaryDir = primaryBackupDir,
            shell = shell,
            commandBuilder = builder,
        )
        val writer = TransactionalConfigWriter(
            shell = shell,
            commandBuilder = builder,
            backupManager = backupManager,
            configPath = installation.configPath,
        )
        val patch = AccConfigPatch(pauseCapacity = currentPc)

        // 3. 严格仅执行一次 applyPatch，失败绝不自动重试
        val writeResult = writer.applyPatch(
            patch = patch,
            currentSnapshot = beforeSnapshot,
            backupTag = "smoke2b_same_pc",
        )

        sb.appendLine("\n[TransactionalConfigWriter 执行结果]")
        when (writeResult) {
            is ConfigWriteResult.Success -> {
                sb.appendLine("resultType = Success")
                appendBackupDetails(sb, writeResult.backup, shell)
            }
            is ConfigWriteResult.RolledBack -> {
                sb.appendLine("resultType = RolledBack")
                sb.appendLine("failureReason = ${writeResult.failureReason}")
                sb.appendLine("restoredConfigPresent = ${writeResult.restoredConfig != null}")
                appendBackupDetails(sb, writeResult.backup, shell)
            }
            is ConfigWriteResult.RollbackFailed -> {
                sb.appendLine("resultType = RollbackFailed")
                sb.appendLine("failureReason = ${writeResult.failureReason}")
                sb.appendLine("rollbackError = ${writeResult.rollbackError}")
                appendBackupDetails(sb, writeResult.backup, shell)
            }
            is ConfigWriteResult.ValidationFailed -> {
                sb.appendLine("resultType = ValidationFailed")
                sb.appendLine("errors = ${writeResult.errors}")
            }
            is ConfigWriteResult.PreFlightFailed -> {
                sb.appendLine("resultType = PreFlightFailed")
                sb.appendLine("reason = ${writeResult.reason}")
            }
        }

        // 4. 写入后只读读回 acc -sp 对照原始行与语义
        val afterRes = shell.exec(builder.printConfig())
        val afterRaw = afterRes.stdoutText
        val afterSnapshot = AccConfigParser.parse(afterRaw, detectedVersionCode = installation.version.versionCode)
        val afterPcLine = extractKeyLine(afterRaw, "pause_capacity")
        val afterRcLine = extractKeyLine(afterRaw, "resume_capacity")
        val afterSwitchLine = extractKeyLine(afterRaw, "charging_switch")

        sb.appendLine("\n[写入后 acc -sp 关键原始行与语义对照]")
        sb.appendLine("AFTER  pause_capacity  : $afterPcLine")
        sb.appendLine("AFTER  resume_capacity : $afterRcLine")
        sb.appendLine("AFTER  charging_switch : $afterSwitchLine")
        sb.appendLine("pcLineEqual = ${beforePcLine == afterPcLine}")
        sb.appendLine("rcLineEqual = ${beforeRcLine == afterRcLine}")
        sb.appendLine("switchLineEqual = ${beforeSwitchLine == afterSwitchLine}")
        sb.appendLine("fullRawSpEqual = ${beforeRaw.trim() == afterRaw.trim()}")
        sb.appendLine("snapshotSemanticEqual = ${beforeSnapshot == afterSnapshot}")

        sb.toString()
    }

    private suspend fun appendBackupDetails(
        sb: StringBuilder,
        backup: io.github.kryxion.accdeck.data.acc.DualBackupResult,
        shell: RootShellExecutor,
    ) {
        val formatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneId.systemDefault())
        val entry = backup.entry
        sb.appendLine("\n[双落点备份实机核验]")
        sb.appendLine("backupFileName = ${entry.fileName}")
        sb.appendLine("backupLocation = ${entry.location}")
        sb.appendLine("mirrorSucceeded = ${backup.mirrorSucceeded}")
        sb.appendLine("mirrorWarning = ${backup.mirrorWarning}")

        val pFile = entry.primaryFile
        if (pFile != null) {
            val pMtime = if (pFile.exists()) formatter.format(Instant.ofEpochMilli(pFile.lastModified())) else "N/A"
            sb.appendLine("PRIMARY path = ${pFile.absolutePath}")
            sb.appendLine("PRIMARY exists = ${pFile.exists()}, sizeBytes = ${pFile.length()}, mtime = $pMtime")
        } else {
            sb.appendLine("PRIMARY = null")
        }

        val mPath = entry.mirrorPath
        if (mPath != null) {
            val quoted = ShellEscaper.singleQuote(mPath)
            val statRes = shell.exec("stat -c 'size=%s mtime_epoch=%Y mtime=%y' $quoted 2>/dev/null || ls -la $quoted")
            val existsRes = shell.exec("[ -f $quoted ] && echo EXISTS || echo MISSING")
            sb.appendLine("MIRROR path = $mPath")
            sb.appendLine("MIRROR exists = ${existsRes.stdoutText.trim()}, stat = ${statRes.stdoutText.trim()}")
        } else {
            sb.appendLine("MIRROR = null")
        }
    }

    private fun extractKeyLine(raw: String, key: String): String =
        raw.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("$key=") }
            ?: "<NOT_FOUND>"

    private fun formatPrefs(prefs: AccDeckPreferences): String =
        "idleWindowSeconds=${prefs.idleWindowSeconds}, " +
            "idleCurrentThresholdMa=${prefs.idleCurrentThresholdMa}, " +
            "verifyIdleCurrentWindow=${prefs.verifyIdleCurrentWindow}, " +
            "bootFallbackEnabled=${prefs.bootFallbackEnabled}, " +
            "activeProfileId=${prefs.activeProfileId}"

    private fun logMultiline(text: String) {
        for (line in text.lineSequence()) {
            Log.i(TAG, line)
        }
    }

    companion object {
        const val TAG = "AccDeckSmoke"
        const val EXTRA_ACTION = "smoke_action"
        const val ACTION_READ_ONLY_SMOKE = "read_only"
        const val ACTION_DS_WRITE = "ds_write"
        const val ACTION_DS_READ = "ds_read"
        const val ACTION_DS_RESET = "ds_reset"
        const val ACTION_SAME_VALUE_WRITE = "same_value_write"

        private const val TEST_IDLE_WINDOW_SEC = 45
        private const val TEST_IDLE_THRESHOLD_MA = 35.0
        private const val TEST_PROFILE_ID = "smoke-2b-persisted"
    }
}

private object DebugSmokeDeps {
    val shell: RootShellExecutor by lazy { RootShellExecutor() }

    @Volatile
    private var prefsRepo: PreferencesRepository? = null

    fun preferences(context: Context): PreferencesRepository {
        return prefsRepo ?: synchronized(this) {
            prefsRepo ?: PreferencesRepository.create(context.applicationContext).also {
                prefsRepo = it
            }
        }
    }
}

@Composable
private fun SmokeScreen(
    statusTitle: String,
    reportText: String,
    running: Boolean,
    onRunReadOnlySmoke: () -> Unit,
    onWriteTestPref: () -> Unit,
    onReadTestPref: () -> Unit,
    onResetTestPref: () -> Unit,
    onRunSameValueWrite: () -> Unit,
) {
    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "AccDeck 阶段 2B 冒烟（Debug 专属）",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = statusTitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onRunReadOnlySmoke,
                    enabled = !running,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("只读冒烟")
                }
                OutlinedButton(
                    onClick = onRunSameValueWrite,
                    enabled = !running,
                ) {
                    Text("同值写pc")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onWriteTestPref,
                    enabled = !running,
                ) {
                    Text("写DS")
                }
                OutlinedButton(
                    onClick = onReadTestPref,
                    enabled = !running,
                ) {
                    Text("读DS")
                }
                OutlinedButton(
                    onClick = onResetTestPref,
                    enabled = !running,
                ) {
                    Text("重置DS")
                }
            }
            SelectionContainer(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = reportText.ifEmpty { "等待输出..." },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            }
        }
    }
}
