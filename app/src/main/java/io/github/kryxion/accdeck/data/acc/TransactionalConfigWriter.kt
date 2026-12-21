package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.data.root.ShellExecutor
import io.github.kryxion.accdeck.domain.ConfigValidationError
import io.github.kryxion.accdeck.domain.ConfigValidator
import io.github.kryxion.accdeck.domain.model.AccConfigPatch
import io.github.kryxion.accdeck.domain.model.AccConfigSnapshot
import io.github.kryxion.accdeck.domain.model.AccInstallation
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * 事务式配置写入结果。
 */
sealed interface ConfigWriteResult {
    data class Success(
        val updatedConfig: AccConfigSnapshot,
        val backup: DualBackupResult,
    ) : ConfigWriteResult

    data class ValidationFailed(
        val errors: List<ConfigValidationError>,
    ) : ConfigWriteResult

    data class PreFlightFailed(
        val reason: String,
    ) : ConfigWriteResult

    data class RolledBack(
        val failureReason: String,
        val backup: DualBackupResult,
        val restoredConfig: AccConfigSnapshot?,
    ) : ConfigWriteResult

    data class RollbackFailed(
        val failureReason: String,
        val rollbackError: String,
        val backup: DualBackupResult,
    ) : ConfigWriteResult
}

/**
 * 备份手动恢复结果。
 */
sealed interface ConfigRestoreResult {
    data class Success(
        val restoredConfig: AccConfigSnapshot,
        val safetyBackup: DualBackupResult?,
    ) : ConfigRestoreResult

    data class Failure(val reason: String) : ConfigRestoreResult
}

/**
 * 事务式配置安全写入器（ADR-0008、ADR-0015、PLAN §三）：
 * 1. ConfigValidator 显式校验（对齐 write-config 钳位约束与安全白名单）；
 * 2. 读取原 config.txt 并执行双落点备份（filesDir 主 + acc-data 镜像，默认各滚动 5 份；主备份失败中止写入）；
 * 3. 单次同步调用 `acc -s k1=v1 k2=v2 ...` 合并写入；
 * 4. 读回 `acc -sp` 解析并校验本次修改字段是否生效；
 * 5. 若写入或读回校验失败，立即从主备份字节级无损回滚 config.txt 并复核。
 */
class TransactionalConfigWriter(
    private val shell: ShellExecutor,
    private val commandBuilder: AccCommandBuilder,
    private val backupManager: ConfigBackupManager,
    private val configPath: String = AccInstallation.DEFAULT_CONFIG_PATH,
) {

    init {
        AccInputValidator.validateAbsolutePath(configPath)
    }

    suspend fun applyPatch(
        patch: AccConfigPatch,
        currentSnapshot: AccConfigSnapshot? = null,
        backupTag: String = "apply",
    ): ConfigWriteResult {
        // 1. 若调用方未传入当前快照，先只读读取一次，确保校验与能力矩阵准确
        val effectiveCurrent = currentSnapshot ?: readCurrentSnapshot()
            ?: return ConfigWriteResult.PreFlightFailed("无法读取当前 ACC 配置（acc -sp 失败）")

        // 2. 配置约束与白名单校验
        val validation = ConfigValidator.validate(patch, effectiveCurrent)
        if (!validation.isValid) {
            return ConfigWriteResult.ValidationFailed(validation.errors)
        }

        // 3. 构造单次同步 acc -s 合并命令（再次通过 AccInputValidator + ShellEscaper）
        val command = try {
            commandBuilder.setConfigPatch(patch, effectiveCurrent.capabilities)
        } catch (e: AccInputValidationException) {
            return ConfigWriteResult.PreFlightFailed(e.message ?: "配置命令构造校验失败")
        }

        // 4. 读取原 config.txt 原文并先完成双落点备份
        val readOrigRes = shell.exec(commandBuilder.readFileIfExists(configPath))
        if (!readOrigRes.isSuccess || readOrigRes.stdoutText.isBlank()) {
            return ConfigWriteResult.PreFlightFailed(
                "读取原始 config.txt 失败（exit=${readOrigRes.exitCode}），已中止写入",
            )
        }
        val originalRawConfig = readOrigRes.stdoutText

        val backup = try {
            backupManager.createBackup(originalRawConfig, tag = backupTag)
        } catch (e: Exception) {
            return ConfigWriteResult.PreFlightFailed("主备份创建失败，已中止写入：${e.message}")
        }

        // 5. 单次同步执行 acc -s 合并写入
        val writeRes = shell.exec(command)
        if (!writeRes.isSuccess) {
            val reason = "acc -s 写入失败（exit=${writeRes.exitCode}）：${writeRes.stderrText.ifBlank { writeRes.stdoutText }}"
            return performRollback(originalRawConfig, backup, reason)
        }

        // 6. 读回 acc -sp 并校验关键字段
        val verifySnapshot = readCurrentSnapshot()
            ?: return performRollback(originalRawConfig, backup, "写入后读回 acc -sp 失败")

        val mismatches = verifyAppliedPatch(patch, verifySnapshot, effectiveCurrent.capabilities)
        if (mismatches.isNotEmpty()) {
            val reason = "读回校验不一致：${mismatches.joinToString("; ")}"
            return performRollback(originalRawConfig, backup, reason)
        }

        return ConfigWriteResult.Success(
            updatedConfig = verifySnapshot,
            backup = backup,
        )
    }

    /**
     * 手动从任意主/镜像备份条目恢复 config.txt（恢复前同样为当前配置留一份安全备份）。
     */
    suspend fun restoreFromBackup(entry: ConfigBackupEntry): ConfigRestoreResult {
        val targetContent = backupManager.readBackupContent(entry)
            ?: return ConfigRestoreResult.Failure("无法读取备份内容：${entry.fileName}")
        if (targetContent.isBlank()) {
            return ConfigRestoreResult.Failure("备份文件为空：${entry.fileName}")
        }

        val currentRaw = shell.exec(commandBuilder.readFileIfExists(configPath))
        val safetyBackup = if (currentRaw.isSuccess && currentRaw.stdoutText.isNotBlank()) {
            runCatching { backupManager.createBackup(currentRaw.stdoutText, tag = "pre_restore") }.getOrNull()
        } else {
            null
        }

        val writeError = writeRawConfigContent(targetContent)
        if (writeError != null) {
            return ConfigRestoreResult.Failure("写回 config.txt 失败：$writeError")
        }

        val restored = readCurrentSnapshot()
            ?: return ConfigRestoreResult.Failure("恢复写入完成，但读回 acc -sp 失败")
        return ConfigRestoreResult.Success(
            restoredConfig = restored,
            safetyBackup = safetyBackup,
        )
    }

    private suspend fun performRollback(
        originalRawConfig: String,
        backup: DualBackupResult,
        failureReason: String,
    ): ConfigWriteResult {
        val rollbackContent = backupManager.readBackupContent(backup.entry) ?: originalRawConfig
        val writeError = writeRawConfigContent(rollbackContent)
        if (writeError != null) {
            return ConfigWriteResult.RollbackFailed(
                failureReason = failureReason,
                rollbackError = writeError,
                backup = backup,
            )
        }

        // 核对回滚后 config.txt 字节内容是否已还原
        val verifyRaw = shell.exec(commandBuilder.readFileIfExists(configPath))
        if (!verifyRaw.isSuccess || verifyRaw.stdoutText.trim() != rollbackContent.trim()) {
            return ConfigWriteResult.RollbackFailed(
                failureReason = failureReason,
                rollbackError = "回滚后读回 config.txt 内容与主备份不一致",
                backup = backup,
            )
        }

        val restoredSnapshot = readCurrentSnapshot()
        return ConfigWriteResult.RolledBack(
            failureReason = failureReason,
            backup = backup,
            restoredConfig = restoredSnapshot,
        )
    }

    private suspend fun writeRawConfigContent(content: String): String? {
        val b64 = Base64.getEncoder().encodeToString(content.toByteArray(StandardCharsets.UTF_8))
        val cmd = commandBuilder.writeBase64File(configPath, b64, createParentDir = true)
        val res = shell.exec(cmd)
        return if (res.isSuccess) null else "exit=${res.exitCode} ${res.stderrText}"
    }

    private suspend fun readCurrentSnapshot(): AccConfigSnapshot? {
        val res = shell.exec(commandBuilder.printConfig())
        if (!res.isSuccess || res.stdoutText.isBlank()) return null
        return AccConfigParser.parse(res.stdoutText)
    }

    private fun verifyAppliedPatch(
        patch: AccConfigPatch,
        actual: AccConfigSnapshot,
        capabilities: io.github.kryxion.accdeck.domain.model.AccCapabilities,
    ): List<String> {
        val mismatches = mutableListOf<String>()

        fun checkEq(name: String, expected: Any?, got: Any?) {
            if (expected != null && expected != got) {
                mismatches += "$name 期望=$expected 实际=$got"
            }
        }

        checkEq("shutdown_capacity", patch.shutdownCapacity, actual.shutdownCapacity)
        checkEq("cooldown_capacity", patch.cooldownCapacity, actual.cooldownCapacity)
        checkEq("resume_capacity", patch.resumeCapacity, actual.resumeCapacity)
        checkEq("pause_capacity", patch.pauseCapacity, actual.pauseCapacity)
        if (capabilities.supportsCapacityMask) {
            checkEq("capacity_mask", patch.capacityMask, actual.capacityMask)
        }
        checkEq("cooldown_temp", patch.cooldownTemp, actual.cooldownTemp)
        checkEq("max_temp", patch.maxTemp, actual.maxTemp)
        if (capabilities.supportsResumeTemp) {
            checkEq("resume_temp", patch.resumeTemp, actual.resumeTemp)
        } else if (capabilities.usesLegacyMaxTempPause) {
            checkEq("max_temp_pause", patch.maxTempPauseSeconds, actual.maxTempPauseSeconds)
        }
        checkEq("shutdown_temp", patch.shutdownTemp, actual.shutdownTemp)

        if (patch.clearCooldownRatio) {
            if (actual.cooldownChargeSeconds != null || actual.cooldownPauseSeconds != null) {
                mismatches += "cooldown_ratio 期望清空 实际=${actual.cooldownChargeSeconds}/${actual.cooldownPauseSeconds}"
            }
        } else {
            checkEq("cooldown_charge", patch.cooldownChargeSeconds, actual.cooldownChargeSeconds)
            checkEq("cooldown_pause", patch.cooldownPauseSeconds, actual.cooldownPauseSeconds)
        }

        if (patch.clearMaxChargingCurrent) {
            if (actual.maxChargingCurrentMa != null) {
                mismatches += "max_charging_current 期望清空 实际=${actual.maxChargingCurrentMa}"
            }
        } else {
            checkEq("max_charging_current", patch.maxChargingCurrentMa, actual.maxChargingCurrentMa)
        }

        if (patch.clearMaxChargingVoltage) {
            if (actual.maxChargingVoltageMv != null) {
                mismatches += "max_charging_voltage 期望清空 实际=${actual.maxChargingVoltageMv}"
            }
        } else {
            checkEq("max_charging_voltage", patch.maxChargingVoltageMv, actual.maxChargingVoltageMv)
        }

        patch.chargingSwitch?.let { expectedSpec ->
            if (expectedSpec.toAccConfigValue() != actual.chargingSwitch.toAccConfigValue()) {
                mismatches += "charging_switch 期望='${expectedSpec.toAccConfigValue()}' 实际='${actual.chargingSwitch.toAccConfigValue()}'"
            }
        }

        patch.prioritizeBattIdleMode?.let { expectedMode ->
            val expectedValue = if (expectedMode.accValue == "no" && !capabilities.supportsPrioritizeIdleNoOption) {
                "false"
            } else {
                expectedMode.accValue
            }
            if (actual.prioritizeBattIdleMode.accValue != expectedValue) {
                mismatches += "prioritize_batt_idle_mode 期望=$expectedValue 实际=${actual.prioritizeBattIdleMode.accValue}"
            }
        }

        if (capabilities.supportsAllowIdleAbovePcap) {
            checkEq("allow_idle_above_pcap", patch.allowIdleAbovePcap, actual.allowIdleAbovePcap)
        }
        if (capabilities.supportsBattStatusWorkaround) {
            checkEq("batt_status_workaround", patch.battStatusWorkaround, actual.battStatusWorkaround)
        }
        if (capabilities.supportsBattStatusOverride) {
            checkEq("batt_status_override", patch.battStatusOverride, actual.battStatusOverride)
        }
        if (capabilities.supportsOffMid) {
            checkEq("off_mid", patch.offMid, actual.offMid)
        }
        if (capabilities.supportsForceOff) {
            checkEq("force_off", patch.forceOff, actual.forceOff)
        }
        if (capabilities.supportsRebootResume) {
            checkEq("reboot_resume", patch.rebootResume, actual.rebootResume)
        }
        checkEq("current_workaround", patch.currentWorkaround, actual.currentWorkaround)
        if (capabilities.supportsTempLevel) {
            checkEq("temp_level", patch.tempLevel, actual.tempLevel)
        }
        checkEq("reset_batt_stats_on_pause", patch.resetBattStatsOnPause, actual.resetBattStatsOnPause)
        checkEq("reset_batt_stats_on_unplug", patch.resetBattStatsOnUnplug, actual.resetBattStatsOnUnplug)
        if (capabilities.supportsResetBattStatsOnPlug) {
            checkEq("reset_batt_stats_on_plug", patch.resetBattStatsOnPlug, actual.resetBattStatsOnPlug)
        }
        patch.applyOnBoot?.let { expectedRules ->
            if (expectedRules != actual.applyOnBoot) {
                mismatches += "apply_on_boot 不一致"
            }
            val expectedExit = patch.applyOnBootExit && expectedRules.isNotEmpty()
            if (expectedExit != actual.applyOnBootExit) {
                mismatches += "apply_on_boot --exit 期望=$expectedExit 实际=${actual.applyOnBootExit}"
            }
        }
        patch.applyOnPlug?.let { expectedRules ->
            if (expectedRules != actual.applyOnPlug) {
                mismatches += "apply_on_plug 不一致"
            }
        }

        return mismatches
    }
}
