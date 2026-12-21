package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.data.root.ShellExecutor
import io.github.kryxion.accdeck.domain.model.AccInstallation
import io.github.kryxion.accdeck.domain.model.BatteryTelemetry
import io.github.kryxion.accdeck.domain.model.ChargingSwitchSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * 单开关测试前置安全门禁违例原因（ADR-0009 五重强制护栏）。
 */
enum class SwitchTestGuardViolation {
    NOT_PLUGGED_IN,
    BATTERY_BELOW_50_PERCENT,
    USER_PRESENCE_NOT_CONFIRMED,
    EMPTY_OR_AUTO_SWITCH,
    INVALID_SWITCH_SYNTAX,
    BACKUP_FAILED,
}

/**
 * 单开关测试结果与自动复原报告。
 */
data class SwitchRecoveryReport(
    val enableChargingExecuted: Boolean,
    val daemonRestarted: Boolean,
    val switchRestored: Boolean,
    val warnings: List<String> = emptyList(),
)

sealed interface SingleSwitchTestResult {
    data class GuardBlocked(val violations: List<SwitchTestGuardViolation>) : SingleSwitchTestResult

    data class WorksWithIdle(
        val exitCode: Int,
        val output: String,
        val recovery: SwitchRecoveryReport,
    ) : SingleSwitchTestResult

    data class WorksDischargeOnly(
        val exitCode: Int,
        val output: String,
        val recovery: SwitchRecoveryReport,
    ) : SingleSwitchTestResult

    data class FailedOrBlacklisted(
        val exitCode: Int,
        val output: String,
        val recovery: SwitchRecoveryReport,
    ) : SingleSwitchTestResult

    data class TimedOutAndRecovered(
        val timeoutMs: Long,
        val partialOutput: String,
        val recovery: SwitchRecoveryReport,
    ) : SingleSwitchTestResult

    data class CancelledAndRecovered(
        val recovery: SwitchRecoveryReport,
    ) : SingleSwitchTestResult
}

/**
 * 单开关 / 单条组合开关安全测试与超时恢复器（ADR-0009）：
 * - 强制五重门禁：
 *   1. 当前外接供电在线（任意 `<supply>/online == 1` 或非空 charge_type）；
 *   2. 当前电量 ≥ 50%；
 *   3. 用户在场显式二次确认；
 *   4. 仅限单开关或单条组合开关（绝不开放全量盲扫）且通过白名单校验；
 *   5. 测试前留存双落点 config.txt 备份并记录原 charging_switch 与 accd 运行态。
 * - 超时或取消时立即终止独立测试 Shell，并严格经由 ACC 官方 CLI 自动复原：
 *   `acc -e`（恢复 `$TMPDIR/.sw`）→ 若原 `accd` 运行则 `acc -D restart` → 核对回写原 `charging_switch`。
 * - 全程绝不直接写入任何 `/sys/class/power_supply/<node>` 节点。
 */
class SingleSwitchTester(
    private val shell: ShellExecutor,
    private val commandBuilder: AccCommandBuilder,
    private val backupManager: ConfigBackupManager,
    private val configPath: String = AccInstallation.DEFAULT_CONFIG_PATH,
    private val defaultTimeoutMs: Long = DEFAULT_TEST_TIMEOUT_MS,
) {

    init {
        require(defaultTimeoutMs > 0L) { "defaultTimeoutMs must be positive" }
        AccInputValidator.validateAbsolutePath(configPath)
    }

    /**
     * 预检前置安全护栏（纯函数，可用于 UI 实时提示与测试前强制门禁）。
     */
    fun checkGuards(
        spec: ChargingSwitchSpec,
        telemetry: BatteryTelemetry,
        userPresenceConfirmed: Boolean,
    ): List<SwitchTestGuardViolation> {
        val violations = mutableListOf<SwitchTestGuardViolation>()
        if (!telemetry.isExternalPowerOnline) {
            violations += SwitchTestGuardViolation.NOT_PLUGGED_IN
        }
        val cap = telemetry.capacityPercent
        if (cap == null || cap < MIN_BATTERY_CAPACITY_PERCENT) {
            violations += SwitchTestGuardViolation.BATTERY_BELOW_50_PERCENT
        }
        if (!userPresenceConfirmed) {
            violations += SwitchTestGuardViolation.USER_PRESENCE_NOT_CONFIRMED
        }
        if (spec.triplets.isEmpty()) {
            violations += SwitchTestGuardViolation.EMPTY_OR_AUTO_SWITCH
        } else {
            val validSyntax = runCatching {
                AccInputValidator.validateChargingSwitch(spec.copy(isLocked = false))
            }.isSuccess
            if (!validSyntax) {
                violations += SwitchTestGuardViolation.INVALID_SWITCH_SYNTAX
            }
        }
        return violations
    }

    suspend fun testSingleSwitch(
        spec: ChargingSwitchSpec,
        userPresenceConfirmed: Boolean,
        timeoutMs: Long = defaultTimeoutMs,
    ): SingleSwitchTestResult {
        require(timeoutMs > 0L) { "timeoutMs must be positive" }

        // 1. 实时读取一次最新遥测核验插电与电量 >= 50%
        val infoRes = shell.exec(commandBuilder.batteryInfo())
        val telemetry = BatteryInfoParser.parse(infoRes.stdoutText)
        val guardViolations = checkGuards(spec, telemetry, userPresenceConfirmed)
        if (guardViolations.isNotEmpty()) {
            return SingleSwitchTestResult.GuardBlocked(guardViolations)
        }

        // 2. 记录原 charging_switch 与 accd 运行状态，并先完成双落点 config.txt 备份
        val preConfigRes = shell.exec(commandBuilder.printConfig())
        val originalSwitch = if (preConfigRes.isSuccess) {
            AccConfigParser.parse(preConfigRes.stdoutText).chargingSwitch
        } else {
            null
        }
        val daemonStatusRes = shell.exec(commandBuilder.daemonStatus())
        val daemonWasRunning = daemonStatusRes.exitCode == 0 || daemonStatusRes.exitCode == 8

        val rawConfigRes = shell.exec(commandBuilder.readFileIfExists(configPath))
        if (!rawConfigRes.isSuccess || rawConfigRes.stdoutText.isBlank()) {
            return SingleSwitchTestResult.GuardBlocked(listOf(SwitchTestGuardViolation.BACKUP_FAILED))
        }
        val backupOk = runCatching {
            backupManager.createBackup(rawConfigRes.stdoutText, tag = "pre_switch_test")
        }.isSuccess
        if (!backupOk) {
            return SingleSwitchTestResult.GuardBlocked(listOf(SwitchTestGuardViolation.BACKUP_FAILED))
        }

        val testCommand = commandBuilder.testSingleSwitch(spec)

        // 3. 在独立可取消/可超时 Shell 中执行单开关 acc -t
        val testRes = try {
            shell.execIsolated(testCommand, timeoutMs)
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                recoverViaAccOfficialCommands(
                    originalSwitch = originalSwitch,
                    daemonWasRunning = daemonWasRunning,
                    forceEnableAndRestart = true,
                )
            }
            throw ce
        }

        if (testRes.timedOut) {
            val recovery = recoverViaAccOfficialCommands(
                originalSwitch = originalSwitch,
                daemonWasRunning = daemonWasRunning,
                forceEnableAndRestart = true,
            )
            return SingleSwitchTestResult.TimedOutAndRecovered(
                timeoutMs = timeoutMs,
                partialOutput = testRes.stdoutText,
                recovery = recovery,
            )
        }

        // 4. 即使正常退出也核对 charging_switch 是否保持原样（必要时仅经 acc -s 还原）
        val recovery = recoverViaAccOfficialCommands(
            originalSwitch = originalSwitch,
            daemonWasRunning = daemonWasRunning,
            forceEnableAndRestart = false,
        )

        return when (testRes.exitCode) {
            EXIT_CODE_WORKS_IDLE -> SingleSwitchTestResult.WorksWithIdle(
                exitCode = testRes.exitCode,
                output = testRes.stdoutText,
                recovery = recovery,
            )
            EXIT_CODE_WORKS_DISCHARGE -> SingleSwitchTestResult.WorksDischargeOnly(
                exitCode = testRes.exitCode,
                output = testRes.stdoutText,
                recovery = recovery,
            )
            else -> SingleSwitchTestResult.FailedOrBlacklisted(
                exitCode = testRes.exitCode,
                output = testRes.stdoutText,
                recovery = recovery,
            )
        }
    }

    /**
     * 安全复原流程（ADR-0009）：
     * - 仅经由 ACC 官方命令 `acc -e` / `acc -D restart` / `acc -s charging_switch=...`；
     * - 绝不直写任何 sysfs 文件。
     */
    suspend fun recoverViaAccOfficialCommands(
        originalSwitch: ChargingSwitchSpec?,
        daemonWasRunning: Boolean,
        forceEnableAndRestart: Boolean,
    ): SwitchRecoveryReport {
        val warnings = mutableListOf<String>()
        var enabled = false
        var restarted = false
        var restoredSwitch = false

        if (forceEnableAndRestart) {
            // 1. 触发 ACC misc-functions.sh 读 $TMPDIR/.sw 恢复充电开关开启态
            val enableRes = shell.exec(commandBuilder.enableCharging())
            enabled = enableRes.isSuccess
            if (!enabled) {
                warnings += "acc -e 复原返回非零退出码（exit=${enableRes.exitCode}）"
            }

            // 2. 若测试前 accd 正在运行，经官方命令重启 accd（走独立超时 Shell，防止 acc.lock 异常阻塞共享 Shell）
            if (daemonWasRunning) {
                val restartRes = shell.execIsolated(
                    command = commandBuilder.daemonRestart(),
                    timeoutMs = DEFAULT_RECOVERY_RESTART_TIMEOUT_MS,
                )
                restarted = !restartRes.timedOut && (restartRes.isSuccess || restartRes.exitCode == 8)
                if (restartRes.timedOut) {
                    warnings += "acc -D restart 超时（${DEFAULT_RECOVERY_RESTART_TIMEOUT_MS / 1_000L}s），已中止阻塞"
                } else if (!restarted) {
                    warnings += "acc -D restart 返回非零退出码（exit=${restartRes.exitCode}）"
                }
            }
        }

        // 3. 核对当前 charging_switch 与测试前一致，若被改动则回写原开关
        if (originalSwitch != null) {
            val postConfigRes = shell.exec(commandBuilder.printConfig())
            if (postConfigRes.isSuccess) {
                val postSwitch = AccConfigParser.parse(postConfigRes.stdoutText).chargingSwitch
                if (postSwitch.toAccConfigValue() != originalSwitch.toAccConfigValue()) {
                    val restoreRes = shell.exec(commandBuilder.setChargingSwitch(originalSwitch))
                    restoredSwitch = restoreRes.isSuccess
                    if (!restoredSwitch) {
                        warnings += "回写原 charging_switch 失败（exit=${restoreRes.exitCode}）"
                    }
                }
            } else {
                warnings += "复原后读取 acc -sp 核对原开关失败（exit=${postConfigRes.exitCode}）"
            }
        }

        return SwitchRecoveryReport(
            enableChargingExecuted = enabled,
            daemonRestarted = restarted,
            switchRestored = restoredSwitch,
            warnings = warnings,
        )
    }

    companion object {
        const val MIN_BATTERY_CAPACITY_PERCENT = 50
        const val DEFAULT_TEST_TIMEOUT_MS = 90_000L
        const val DEFAULT_RECOVERY_RESTART_TIMEOUT_MS = 15_000L
        const val EXIT_CODE_WORKS_DISCHARGE = 0
        const val EXIT_CODE_FAILED_OR_BLACKLISTED = 10
        const val EXIT_CODE_WORKS_IDLE = 15
    }
}
