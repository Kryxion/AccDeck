package io.github.kryxion.accdeck.data

import io.github.kryxion.accdeck.data.acc.AccCommandBuilder
import io.github.kryxion.accdeck.data.acc.AccConfigParser
import io.github.kryxion.accdeck.data.acc.AccLocator
import io.github.kryxion.accdeck.data.acc.BatteryInfoParser
import io.github.kryxion.accdeck.data.acc.ConfigBackupEntry
import io.github.kryxion.accdeck.data.acc.ConfigBackupManager
import io.github.kryxion.accdeck.data.acc.ConfigRestoreResult
import io.github.kryxion.accdeck.data.acc.ConfigWriteResult
import io.github.kryxion.accdeck.data.acc.DualBackupResult
import io.github.kryxion.accdeck.data.acc.SingleSwitchTestResult
import io.github.kryxion.accdeck.data.acc.SingleSwitchTester
import io.github.kryxion.accdeck.data.acc.SwitchParser
import io.github.kryxion.accdeck.data.acc.TransactionalConfigWriter
import io.github.kryxion.accdeck.data.root.ShellExecutor
import io.github.kryxion.accdeck.domain.model.AccConfigPatch
import io.github.kryxion.accdeck.domain.model.AccConfigSnapshot
import io.github.kryxion.accdeck.domain.model.AccInstallation
import io.github.kryxion.accdeck.domain.model.AccLocateResult
import io.github.kryxion.accdeck.domain.model.BatteryTelemetry
import io.github.kryxion.accdeck.domain.model.ChargingSwitchSpec
import io.github.kryxion.accdeck.domain.model.SwitchCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

data class LiveTelemetrySample(
    val telemetry: BatteryTelemetry,
    val daemonRunning: Boolean,
)

sealed interface DaemonControlResult {
    data object Success : DaemonControlResult
    data object TimedOut : DaemonControlResult
    data class Failed(val exitCode: Int, val detail: String) : DaemonControlResult
}

/**
 * 统一封装阶段 2 全部核心能力的前端仓库接口，隔离 UI 与底层 Root Shell。
 */
class AccRepository(
    private val shell: ShellExecutor,
    private val primaryBackupDir: File,
) {
    private val locator = AccLocator(shell)

    suspend fun requestRootAccess(): Boolean = shell.isRootGranted()

    suspend fun locateAcc(): AccLocateResult = locator.locate()

    private fun builder(installation: AccInstallation): AccCommandBuilder =
        AccCommandBuilder(
            binaryPath = installation.binaryPath,
            accaBinaryPath = installation.accaBinaryPath,
        )

    private fun backupManager(installation: AccInstallation): ConfigBackupManager =
        ConfigBackupManager(
            primaryDir = primaryBackupDir,
            shell = shell,
            commandBuilder = builder(installation),
        )

    private fun configWriter(installation: AccInstallation): TransactionalConfigWriter =
        TransactionalConfigWriter(
            shell = shell,
            commandBuilder = builder(installation),
            backupManager = backupManager(installation),
            configPath = installation.configPath,
        )

    private fun switchTester(installation: AccInstallation): SingleSwitchTester =
        SingleSwitchTester(
            shell = shell,
            commandBuilder = builder(installation),
            backupManager = backupManager(installation),
            configPath = installation.configPath,
        )

    suspend fun pollTelemetryAndDaemon(
        installation: AccInstallation,
        timeoutMs: Long = DEFAULT_POLL_TIMEOUT_MS,
    ): LiveTelemetrySample? = withTimeoutOrNull(timeoutMs) {
        val cmd = builder(installation)
        val infoRes = shell.exec(cmd.batteryInfo())
        if (!infoRes.isSuccess && infoRes.stdoutText.isBlank()) {
            return@withTimeoutOrNull null
        }
        val telemetry = BatteryInfoParser.parse(infoRes.stdoutText)
        val daemonRes = shell.exec(cmd.daemonStatus())
        // ACC 官方退出码：0 或 8 表示 accd 正在运行（见 ADR-0004 / SingleSwitchTester）
        val running = daemonRes.exitCode == 0 || daemonRes.exitCode == 8
        LiveTelemetrySample(telemetry = telemetry, daemonRunning = running)
    }

    suspend fun readConfig(installation: AccInstallation): AccConfigSnapshot? =
        withTimeoutOrNull(DEFAULT_READ_TIMEOUT_MS) {
            val cmd = builder(installation)
            val res = shell.exec(cmd.printConfig())
            if (!res.isSuccess || res.stdoutText.isBlank()) return@withTimeoutOrNull null
            AccConfigParser.parse(res.stdoutText, detectedVersionCode = installation.version.versionCode)
        }

    suspend fun loadSwitchCatalog(installation: AccInstallation): SwitchCatalog =
        withTimeoutOrNull(DEFAULT_READ_TIMEOUT_MS) {
            val cmd = builder(installation)
            val workingRes = shell.exec(cmd.readFileIfExists(installation.workingSwitchesLogPath))
            val workingLog = if (workingRes.isSuccess) workingRes.stdoutText else null
            val candRes = shell.exec(cmd.listCandidateSwitches())
            val candText = if (candRes.isSuccess) candRes.stdoutText else ""
            SwitchParser.buildCatalog(workingLog, candText)
        } ?: SwitchCatalog(emptyList(), emptyList(), false)

    /**
     * 启停 `accd` 走带超时的独立 Shell（绝不占用或拖死全局共享 Shell）：
     * - start 场景：exit 0 / 8（已运行）均视为成功；
     * - stop 场景：exit 0 / 9（ACC 官方 print_not_running）均视为已停止成功态；
     * - 超时（如 acc.lock PID 失配导致 release-lock.sh 永久卡在 flock 0）：返回 TimedOut 并回收独立 Shell。
     */
    suspend fun setDaemonRunning(
        installation: AccInstallation,
        start: Boolean,
        timeoutMs: Long = DEFAULT_DAEMON_CONTROL_TIMEOUT_MS,
    ): DaemonControlResult {
        val cmd = builder(installation)
        val targetCmd = if (start) cmd.daemonStart() else cmd.daemonStop()
        val res = shell.execIsolated(targetCmd, timeoutMs)
        if (res.timedOut) {
            return DaemonControlResult.TimedOut
        }
        val ok = if (start) {
            res.exitCode == 0 || res.exitCode == EXIT_CODE_DAEMON_RUNNING
        } else {
            res.exitCode == 0 || res.exitCode == EXIT_CODE_DAEMON_NOT_RUNNING
        }
        return if (ok) {
            DaemonControlResult.Success
        } else {
            DaemonControlResult.Failed(
                exitCode = res.exitCode,
                detail = res.stderrText.ifBlank { res.stdoutText },
            )
        }
    }

    suspend fun chargeOnceTo(
        installation: AccInstallation,
        targetPercent: Int,
        timeoutMs: Long = DEFAULT_CHARGE_ONCE_TIMEOUT_MS,
    ): DaemonControlResult {
        val res = shell.execIsolated(
            command = builder(installation).chargeOnceTo(targetPercent),
            timeoutMs = timeoutMs,
        )
        if (res.timedOut) {
            return DaemonControlResult.TimedOut
        }
        return if (res.isSuccess) {
            DaemonControlResult.Success
        } else {
            DaemonControlResult.Failed(
                exitCode = res.exitCode,
                detail = res.stderrText.ifBlank { res.stdoutText },
            )
        }
    }

    suspend fun cancelChargeOnce(
        installation: AccInstallation,
        timeoutMs: Long = DEFAULT_CHARGE_ONCE_TIMEOUT_MS,
    ): DaemonControlResult {
        // 通过独立超时 Shell 执行 acca/acc -D restart，避免锁异常阻塞全局 Shell
        val res = shell.execIsolated(builder(installation).daemonRestart(), timeoutMs)
        if (res.timedOut) {
            return DaemonControlResult.TimedOut
        }
        val ok = res.exitCode == 0 || res.exitCode == EXIT_CODE_DAEMON_RUNNING
        return if (ok) {
            DaemonControlResult.Success
        } else {
            DaemonControlResult.Failed(
                exitCode = res.exitCode,
                detail = res.stderrText.ifBlank { res.stdoutText },
            )
        }
    }

    suspend fun applyConfigPatch(
        installation: AccInstallation,
        patch: AccConfigPatch,
        currentSnapshot: AccConfigSnapshot?,
    ): ConfigWriteResult = configWriter(installation).applyPatch(
        patch = patch,
        currentSnapshot = currentSnapshot,
        backupTag = "apply",
    )

    suspend fun createManualBackup(installation: AccInstallation): Result<DualBackupResult> = runCatching {
        val cmd = builder(installation)
        val raw = shell.exec(cmd.readFileIfExists(installation.configPath))
        if (!raw.isSuccess || raw.stdoutText.isBlank()) {
            error("读取 config.txt 失败（exit=${raw.exitCode}）")
        }
        backupManager(installation).createBackup(raw.stdoutText, tag = "manual")
    }

    suspend fun listBackups(installation: AccInstallation): List<ConfigBackupEntry> =
        backupManager(installation).listBackups()

    suspend fun deleteBackup(
        installation: AccInstallation,
        entry: ConfigBackupEntry,
    ): Boolean = backupManager(installation).deleteBackup(entry)

    suspend fun restoreFromBackup(
        installation: AccInstallation,
        entry: ConfigBackupEntry,
    ): ConfigRestoreResult = configWriter(installation).restoreFromBackup(entry)

    fun checkSingleSwitchGuards(
        installation: AccInstallation,
        spec: ChargingSwitchSpec,
        telemetry: BatteryTelemetry,
        userPresenceConfirmed: Boolean,
    ): List<io.github.kryxion.accdeck.data.acc.SwitchTestGuardViolation> =
        switchTester(installation).checkGuards(spec, telemetry, userPresenceConfirmed)

    suspend fun runSingleSwitchTest(
        installation: AccInstallation,
        spec: ChargingSwitchSpec,
        userPresenceConfirmed: Boolean,
    ): SingleSwitchTestResult = switchTester(installation).testSingleSwitch(
        spec = spec,
        userPresenceConfirmed = userPresenceConfirmed,
    )

    fun streamAccdLogs(installation: AccInstallation): Flow<String> =
        shell.streamIsolated(builder(installation).tailAccdLog())

    companion object {
        const val DEFAULT_DAEMON_CONTROL_TIMEOUT_MS = 15_000L
        const val DEFAULT_CHARGE_ONCE_TIMEOUT_MS = 20_000L
        const val DEFAULT_POLL_TIMEOUT_MS = 8_000L
        const val DEFAULT_READ_TIMEOUT_MS = 10_000L
        const val EXIT_CODE_DAEMON_RUNNING = 8
        const val EXIT_CODE_DAEMON_NOT_RUNNING = 9
    }
}
