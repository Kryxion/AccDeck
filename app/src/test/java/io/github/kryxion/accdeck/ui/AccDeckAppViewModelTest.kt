package io.github.kryxion.accdeck.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.github.kryxion.accdeck.data.AccRepository
import io.github.kryxion.accdeck.data.local.PreferencesRepository
import io.github.kryxion.accdeck.data.root.ShellResult
import io.github.kryxion.accdeck.testing.CasRealDeviceFixtures
import io.github.kryxion.accdeck.testing.FakeShellExecutor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AccDeckAppViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun onboardingGates_detectNoRootNoAccAndLowAcc() = runTest(testDispatcher) {
        // 1. No Root
        val noRootShell = FakeShellExecutor(rootGranted = false)
        val vmNoRoot = createViewModel(noRootShell)
        advanceUntilIdle()
        assertEquals(AppGateState.NoRoot, vmNoRoot.uiState.value.gate)

        // 2. Root ok, ACC not installed
        val noAccShell = FakeShellExecutor(rootGranted = true, onExec = { ShellResult(1, emptyList()) })
        val vmNoAcc = createViewModel(noAccShell)
        advanceUntilIdle()
        assertEquals(AppGateState.NoAcc, vmNoAcc.uiState.value.gate)

        // 3. ACC version too old
        val lowAccShell = FakeShellExecutor(
            rootGranted = true,
            onExec = { cmd ->
                when {
                    cmd.contains("[ -f '/dev/.vr25/acc/acc' ]") -> ShellResult(0, listOf("/dev/.vr25/acc/acc"))
                    cmd == "'/dev/.vr25/acc/acc' -v" -> ShellResult(0, listOf("v2020.11.02 (202011020)"))
                    else -> ShellResult(1, emptyList())
                }
            },
        )
        val vmLowAcc = createViewModel(lowAccShell)
        advanceUntilIdle()
        assertTrue(vmLowAcc.uiState.value.gate is AppGateState.LowAcc)
        assertEquals("v2020.11.02", (vmLowAcc.uiState.value.gate as AppGateState.LowAcc).currentVersion)
    }

    @Test
    fun readyFlow_loadsCasConfigPollsSettlingToIdleAndSavesDraft() = runTest(testDispatcher) {
        var nowMs = 1_700_000_000_000L
        var printedConfig = CasRealDeviceFixtures.ACC_SP_CAS_V2023_10_16
        var rawConfigFile = "pause_capacity=60\nresume_capacity=50\n"
        var daemonOn = true

        val shell = FakeShellExecutor(
            rootGranted = true,
            onExec = { cmd ->
                when {
                    cmd.contains("[ -f '/dev/.vr25/acc/acc' ]") -> ShellResult(0, listOf("/dev/.vr25/acc/acc"))
                    cmd == "'/dev/.vr25/acc/acc' -v" -> ShellResult(0, listOf("v2023.10.16 (202310160)"))
                    cmd == "'/dev/.vr25/acc/acc' -sp" -> ShellResult(0, printedConfig.lines())
                    cmd == "'/dev/.vr25/acc/acc' -i" -> ShellResult(0, CasRealDeviceFixtures.ACC_I_CAS_V2023_10_16.lines())
                    cmd == "'/dev/.vr25/acc/acc' -D" -> ShellResult(if (daemonOn) 0 else 9, emptyList())
                    cmd == "'/dev/.vr25/acc/acc' -D stop" -> {
                        daemonOn = false
                        ShellResult(0, emptyList())
                    }
                    cmd == "'/dev/.vr25/acc/acc' -D start" -> {
                        daemonOn = true
                        ShellResult(0, emptyList())
                    }
                    cmd.startsWith("'/dev/.vr25/acc/acc' -f ") -> ShellResult(0, emptyList())
                    cmd == "'/dev/.vr25/acc/acc' -D restart" -> ShellResult(0, emptyList())
                    cmd == "'/dev/.vr25/acc/acc' -s s:" -> ShellResult(
                        0,
                        listOf("bbc/charging_enabled 1 0", "battery/input_suspend 0 1"),
                    )
                    cmd.contains("config.txt") && cmd.startsWith("[ -f ") -> ShellResult(0, rawConfigFile.lines())
                    cmd.contains("base64 -d") -> ShellResult(0, emptyList())
                    cmd.startsWith("'/dev/.vr25/acc/acc' -s ") -> {
                        printedConfig = printedConfig
                            .replace("pause_capacity=60", "pause_capacity=75")
                            .replace("resume_capacity=50", "resume_capacity=65")
                        rawConfigFile = "pause_capacity=75\nresume_capacity=65\n"
                        ShellResult(0, listOf("ok"))
                    }
                    else -> ShellResult(1, emptyList())
                }
            },
        )

        val vm = createViewModel(shell, clockMs = { nowMs }, pollIntervalMs = 60_000L)
        vm.onForegroundChanged(false) // 避免后台无限轮询，手动驱动 pollOnce
        advanceUntilIdle()

        val ready = vm.uiState.value.gate as AppGateState.Ready
        assertEquals("v2023.10.16", ready.installation.version.versionName)
        assertEquals(60, vm.uiState.value.savedDraft.pc)
        assertEquals(50, vm.uiState.value.savedDraft.rc)
        // cas 实机 cooldown_temp=40 -> 温控为开启态
        assertTrue(vm.uiState.value.savedDraft.tempOn)
        assertEquals(40, vm.uiState.value.savedDraft.ct)
        assertEquals(60, vm.uiState.value.savedDraft.mt)
        // 首次采样处于 30s 稳态窗口内 -> SETTLING
        assertEquals(HomeVisualState.SETTLING, vm.uiState.value.homeVisualState)

        // 推进 30s 稳态窗口收敛 -> IDLE
        repeat(15) {
            nowMs += 2_000L
            vm.pollOnce(ready.installation)
        }
        assertEquals(HomeVisualState.IDLE, vm.uiState.value.homeVisualState)

        // 单次充至 80% 与取消
        vm.activateChargeOnce(80)
        advanceUntilIdle()
        assertEquals(80, vm.uiState.value.onceTargetPercent)
        vm.cancelChargeOnce()
        advanceUntilIdle()
        assertNull(vm.uiState.value.onceTargetPercent)

        // 停止 accd -> 异常态
        vm.toggleDaemon(false)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.daemonRunning)
        assertEquals(HomeVisualState.ACCD_STOPPED, vm.uiState.value.homeVisualState)

        // 配置草稿编辑 -> 脏态 -> 差量保存事务成功（验证只下发变更的 pc/rc 两字段）
        vm.updateDraft { it.copy(pc = 75, rc = 65) }
        assertTrue(vm.uiState.value.isConfigDirty)
        vm.saveConfigChanges()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isConfigDirty)
        assertEquals(75, vm.uiState.value.savedDraft.pc)
        assertEquals(65, vm.uiState.value.savedDraft.rc)
        val setCmd = shell.executedCommands.last { it.startsWith("'/dev/.vr25/acc/acc' -s ") }
        assertTrue(setCmd.contains("'pause_capacity=75'"))
        assertTrue(setCmd.contains("'resume_capacity=65'"))
        assertFalse(setCmd.contains("shutdown_capacity"))
        assertFalse(setCmd.contains("cooldown_temp"))
    }

    @Test
    fun toggleDaemon_usesAccaIsolatedShellHandlesExit9AndResetsBusyOnTimeout() = runTest(testDispatcher) {
        var simulateTimeout = false
        var stopExitCode = 9 // ACC 官方 print_not_running

        val shell = FakeShellExecutor(
            rootGranted = true,
            onExec = { cmd ->
                when {
                    cmd == "[ -f '/dev/.vr25/acc/acc' ] && printf '%s' '/dev/.vr25/acc/acc'" ->
                        ShellResult(0, listOf("/dev/.vr25/acc/acc"))
                    cmd == "[ -f '/dev/.vr25/acc/acca' ] && printf '%s' '/dev/.vr25/acc/acca'" ->
                        ShellResult(0, listOf("/dev/.vr25/acc/acca"))
                    cmd == "'/dev/.vr25/acc/acc' -v" -> ShellResult(0, listOf("v2023.10.16 (202310160)"))
                    cmd == "'/dev/.vr25/acc/acc' -sp" -> ShellResult(0, CasRealDeviceFixtures.ACC_SP_CAS_V2023_10_16.lines())
                    cmd == "'/dev/.vr25/acc/acc' -i" -> ShellResult(0, CasRealDeviceFixtures.ACC_I_CAS_V2023_10_16.lines())
                    cmd == "'/dev/.vr25/acc/acca' -D" -> ShellResult(0, emptyList())
                    else -> ShellResult(1, emptyList())
                }
            },
            onExecIsolated = { cmd, _ ->
                if (simulateTimeout) {
                    ShellResult(124, emptyList(), timedOut = true)
                } else if (cmd == "'/dev/.vr25/acc/acca' -D stop") {
                    ShellResult(stopExitCode, listOf("accd is not running"))
                } else {
                    ShellResult(0, emptyList())
                }
            },
        )

        val vm = createViewModel(shell, pollIntervalMs = 60_000L)
        vm.onForegroundChanged(false)
        advanceUntilIdle()

        // 1. stop 返回 exit=9 视为已停止成功态，走独立超时 Shell 且优先 acca，不触发冗余 acc -i
        val infoCountBefore = shell.executedCommands.count { it.endsWith(" -i") }
        vm.toggleDaemon(false)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.daemonBusy)
        assertNull(vm.uiState.value.daemonPendingTarget)
        assertFalse(vm.uiState.value.daemonRunning)
        assertEquals(HomeVisualState.ACCD_STOPPED, vm.uiState.value.homeVisualState)
        assertTrue(
            shell.isolatedCommands.any {
                it.first == "'/dev/.vr25/acc/acca' -D stop" && it.second == AccRepository.DEFAULT_DAEMON_CONTROL_TIMEOUT_MS
            },
        )
        assertEquals(infoCountBefore, shell.executedCommands.count { it.endsWith(" -i") })
        assertFalse(vm.uiState.value.logs.any { it.level == LogLevel.ERR })

        // 2. 模拟 acc.lock PID 失配导致 flock 0 超时 -> 必然复位 daemonBusy=false，绝不卡死 UI
        simulateTimeout = true
        vm.toggleDaemon(true)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.daemonBusy)
        assertNull(vm.uiState.value.daemonPendingTarget)
        assertTrue(vm.uiState.value.logs.any { it.level == LogLevel.ERR && it.message.contains("超时") })
    }

    @Test
    fun chargeOnce_setsImmediateBusyFeedbackAndRecoversOnTimeout() = runTest(testDispatcher) {
        var simulateTimeout = false
        val shell = FakeShellExecutor(
            rootGranted = true,
            onExec = { cmd ->
                when {
                    cmd == "[ -f '/dev/.vr25/acc/acc' ] && printf '%s' '/dev/.vr25/acc/acc'" ->
                        ShellResult(0, listOf("/dev/.vr25/acc/acc"))
                    cmd == "[ -f '/dev/.vr25/acc/acca' ] && printf '%s' '/dev/.vr25/acc/acca'" ->
                        ShellResult(0, listOf("/dev/.vr25/acc/acca"))
                    cmd == "'/dev/.vr25/acc/acc' -v" -> ShellResult(0, listOf("v2023.10.16 (202310160)"))
                    cmd == "'/dev/.vr25/acc/acc' -sp" -> ShellResult(0, CasRealDeviceFixtures.ACC_SP_CAS_V2023_10_16.lines())
                    cmd == "'/dev/.vr25/acc/acc' -i" -> ShellResult(0, CasRealDeviceFixtures.ACC_I_CAS_V2023_10_16.lines())
                    cmd == "'/dev/.vr25/acc/acca' -D" -> ShellResult(0, emptyList())
                    else -> ShellResult(1, emptyList())
                }
            },
            onExecIsolated = { _, _ ->
                if (simulateTimeout) {
                    ShellResult(124, emptyList(), timedOut = true)
                } else {
                    ShellResult(0, emptyList())
                }
            },
        )

        val vm = createViewModel(shell, pollIntervalMs = 60_000L)
        vm.onForegroundChanged(false)
        advanceUntilIdle()

        // 点击单次充至 80%：0ms 立即进入 chargeOnceBusy + pendingTarget=80
        vm.activateChargeOnce(80)
        assertTrue(vm.uiState.value.chargeOnceBusy)
        assertEquals(80, vm.uiState.value.chargeOncePendingTarget)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.chargeOnceBusy)
        assertNull(vm.uiState.value.chargeOncePendingTarget)
        assertEquals(80, vm.uiState.value.onceTargetPercent)
        assertEquals(HomeVisualState.CHARGING, vm.uiState.value.homeVisualState)

        // 单次充至生效且当前电量(60%) < 80% 时，即使 acc -i 仍报 Idle，也不得触发 30s SETTLING 稳态检测
        val ready = vm.uiState.value.gate as AppGateState.Ready
        vm.pollOnce(ready.installation)
        assertEquals(HomeVisualState.CHARGING, vm.uiState.value.homeVisualState)
        assertNull(vm.uiState.value.idleEvaluation)

        // 取消超时：0ms 立即进入 chargeOnceBusy + pendingTarget=null，超时后复位 busy 且保留原目标态
        simulateTimeout = true
        vm.cancelChargeOnce()
        assertTrue(vm.uiState.value.chargeOnceBusy)
        assertNull(vm.uiState.value.chargeOncePendingTarget)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.chargeOnceBusy)
        assertEquals(80, vm.uiState.value.onceTargetPercent)
        assertTrue(vm.uiState.value.logs.any { it.level == LogLevel.ERR && it.message.contains("取消单次充至超时") })

        // 正常取消成功
        simulateTimeout = false
        vm.cancelChargeOnce()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.chargeOnceBusy)
        assertNull(vm.uiState.value.onceTargetPercent)
    }

    @Test
    fun abortSingleSwitchTest_updatesUiImmediatelyAndStopsTimerDuringRecovery() = runTest(testDispatcher) {
        val recoveryGate = CompletableDeferred<Unit>()
        val shell = FakeShellExecutor(
            rootGranted = true,
            onExec = { cmd ->
                when {
                    cmd.contains("[ -f '/dev/.vr25/acc/acc' ]") -> ShellResult(0, listOf("/dev/.vr25/acc/acc"))
                    cmd == "'/dev/.vr25/acc/acc' -v" -> ShellResult(0, listOf("v2023.10.16 (202310160)"))
                    cmd == "'/dev/.vr25/acc/acc' -sp" -> ShellResult(0, CasRealDeviceFixtures.ACC_SP_CAS_V2023_10_16.lines())
                    cmd == "'/dev/.vr25/acc/acc' -i" -> ShellResult(0, CasRealDeviceFixtures.ACC_I_CAS_V2023_10_16.lines())
                    cmd == "'/dev/.vr25/acc/acc' -D" -> ShellResult(0, emptyList())
                    cmd == "'/dev/.vr25/acc/acc' -s s:" -> ShellResult(0, listOf("bbc/charging_enabled 1 0"))
                    cmd.contains("config.txt") && cmd.startsWith("[ -f ") -> ShellResult(0, listOf("pause_capacity=60"))
                    cmd.contains("base64 -d") -> ShellResult(0, emptyList())
                    else -> ShellResult(0, emptyList())
                }
            },
            onExecIsolated = { cmd, _ ->
                when {
                    cmd.contains(" -t ") -> awaitCancellation()
                    cmd.contains("-D restart") -> {
                        // 模拟真机 acc -D restart 耗时期间，界面必须已立即切换为「复原中」且停止计秒
                        recoveryGate.await()
                        ShellResult(0, emptyList())
                    }
                    else -> ShellResult(0, emptyList())
                }
            },
        )

        val vm = createViewModel(shell, pollIntervalMs = 60_000L)
        vm.onForegroundChanged(false)
        advanceUntilIdle()

        vm.openSingleSwitchTestDialog()
        vm.setSwitchTestPresenceConfirmed(true)
        vm.startSingleSwitchTest()
        advanceTimeBy(4_000L)
        runCurrent()

        assertTrue(vm.uiState.value.switchTestDialog.isRunning)
        assertFalse(vm.uiState.value.switchTestDialog.isCancelling)
        val elapsedAtAbort = vm.uiState.value.switchTestDialog.elapsedSeconds
        assertTrue(elapsedAtAbort >= 3)

        // 点击「取消并复原」：0ms 立即进入 isCancelling=true、切文案、停计时器
        vm.abortSingleSwitchTest()
        assertTrue(vm.uiState.value.switchTestDialog.isRunning)
        assertTrue(vm.uiState.value.switchTestDialog.isCancelling)
        assertTrue(vm.uiState.value.switchTestDialog.statusText.contains("正在取消"))

        // 复原仍在执行期间推进 5s：秒数不得继续增长，且重复点击幂等忽略
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(elapsedAtAbort, vm.uiState.value.switchTestDialog.elapsedSeconds)
        vm.abortSingleSwitchTest()
        assertTrue(vm.uiState.value.switchTestDialog.isCancelling)

        // 放行 acc -D restart 复原完成 -> 收敛终态
        recoveryGate.complete(Unit)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.switchTestDialog.isRunning)
        assertFalse(vm.uiState.value.switchTestDialog.isCancelling)
        assertEquals("已取消并完成安全复原", vm.uiState.value.switchTestDialog.statusText)
        assertTrue(vm.uiState.value.logs.any { it.level == LogLevel.WARN && it.message.contains("用户取消") })
    }

    @Test
    fun streamProcessTreeHelpers_buildSafePosixTrackingAndKillCommands() {
        val tracked = io.github.kryxion.accdeck.data.root.RootShellExecutor.buildTrackedStreamCommand("'/dev/.vr25/acc/acc' -T")
        assertTrue(tracked.contains("__ACCDECK_STREAM_SHELL_PID__="))
        assertTrue(tracked.contains("__ACCDECK_STREAM_CHILD_PID__="))
        assertTrue(tracked.contains("'/dev/.vr25/acc/acc' -T"))

        val killCmd = io.github.kryxion.accdeck.data.root.RootShellExecutor.buildKillProcessTreeCommand(12345)
        assertTrue(killCmd.contains("_accdeck_walk 12345"))
        assertTrue(killCmd.contains("/proc/[0-9]*"))
        assertFalse(killCmd.contains("pkill"))
    }

    private fun createViewModel(
        shell: FakeShellExecutor,
        clockMs: () -> Long = { 1_700_000_000_000L },
        pollIntervalMs: Long = 60_000L,
    ): AccDeckAppViewModel {
        val repo = AccRepository(
            shell = shell,
            primaryBackupDir = File(tempFolder.root, "backups_${System.nanoTime()}"),
        )
        val prefs = PreferencesRepository(InMemoryPrefsDataStore())
        return AccDeckAppViewModel(
            repository = repo,
            preferencesRepository = prefs,
            clockMs = clockMs,
            pollIntervalMs = pollIntervalMs,
            ioDispatcher = testDispatcher,
        )
    }

    private class InMemoryPrefsDataStore : DataStore<Preferences> {
        private val mutex = Mutex()
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock {
                val updated = transform(state.value)
                state.value = updated
                updated
            }
    }
}
