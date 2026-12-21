package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.data.root.ShellResult
import io.github.kryxion.accdeck.domain.model.ChargingSwitchSpec
import io.github.kryxion.accdeck.domain.model.SwitchTriplet
import io.github.kryxion.accdeck.testing.AccFixtures
import io.github.kryxion.accdeck.testing.FakeShellExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SingleSwitchTesterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val validSingleSwitch = ChargingSwitchSpec(
        triplets = listOf(SwitchTriplet("battery/input_suspend", "0", "1")),
    )

    private val validComboSwitch = ChargingSwitchSpec(
        triplets = listOf(
            SwitchTriplet("battery/input_suspend", "0", "1"),
            SwitchTriplet("main/cool_mode", "0", "1"),
        ),
    )

    @Test
    fun guard_blocksUnpluggedBelow50OrUnconfirmedOrEmptySwitch() = runTest {
        val shell = FakeShellExecutor(
            onExec = { cmd ->
                if (cmd.endsWith(" -i")) {
                    // 未插电且电量 49%
                    ShellResult(0, listOf("level 49%", "status Discharging", "usb/online 0"))
                } else {
                    ShellResult(0, emptyList())
                }
            },
        )
        val builder = AccCommandBuilder("/dev/.vr25/acc/acc")
        val backupManager = ConfigBackupManager(File(tempFolder.root, "guard"), shell, builder)
        val tester = SingleSwitchTester(shell, builder, backupManager)

        val res = tester.testSingleSwitch(
            spec = ChargingSwitchSpec(),
            userPresenceConfirmed = false,
        )

        assertTrue(res is SingleSwitchTestResult.GuardBlocked)
        val violations = (res as SingleSwitchTestResult.GuardBlocked).violations
        assertTrue(SwitchTestGuardViolation.NOT_PLUGGED_IN in violations)
        assertTrue(SwitchTestGuardViolation.BATTERY_BELOW_50_PERCENT in violations)
        assertTrue(SwitchTestGuardViolation.USER_PRESENCE_NOT_CONFIRMED in violations)
        assertTrue(SwitchTestGuardViolation.EMPTY_OR_AUTO_SWITCH in violations)
        assertTrue(shell.isolatedCommands.isEmpty())
    }

    @Test
    fun testSingleSwitch_exit15_reportsWorksWithIdleAndNeverTouchesSysfs() = runTest {
        val shell = FakeShellExecutor(
            onExec = { cmd ->
                when {
                    cmd.endsWith(" -i") -> ShellResult(0, listOf("level 50%", "status Charging", "usb/online 1"))
                    cmd.endsWith(" -sp") -> ShellResult(0, AccFixtures.CONFIG_V2025_5_18_DEV.lines())
                    cmd.endsWith(" -D") -> ShellResult(0, listOf("accd is running"))
                    cmd.contains("config.txt") -> ShellResult(0, listOf("configVerCode=202505180"))
                    else -> ShellResult(0, emptyList())
                }
            },
            onExecIsolated = { cmd, _ ->
                assertTrue(cmd.contains("-t 'battery/input_suspend' '0' '1' 'main/cool_mode' '0' '1'"))
                ShellResult(SingleSwitchTester.EXIT_CODE_WORKS_IDLE, listOf("battIdleMode=true"))
            },
        )
        val builder = AccCommandBuilder("/dev/.vr25/acc/acc")
        val backupManager = ConfigBackupManager(File(tempFolder.root, "idle15"), shell, builder)
        val tester = SingleSwitchTester(shell, builder, backupManager)

        val result = tester.testSingleSwitch(validComboSwitch, userPresenceConfirmed = true)

        assertTrue(result is SingleSwitchTestResult.WorksWithIdle)
        assertEquals(15, (result as SingleSwitchTestResult.WorksWithIdle).exitCode)
        assertNoDirectSysfsWrites(shell.executedCommands + shell.isolatedCommands.map { it.first })
    }

    @Test
    fun testSingleSwitch_timeout_recoversViaOfficialAccCommandsAndRestoresChangedSwitch() = runTest {
        var spReadCount = 0
        val shell = FakeShellExecutor(
            onExec = { cmd ->
                when {
                    cmd.endsWith(" -i") -> ShellResult(0, listOf("level 72%", "status Charging", "usb/online 1"))
                    cmd.endsWith(" -sp") -> {
                        spReadCount++
                        if (spReadCount == 1) {
                            ShellResult(0, AccFixtures.CONFIG_V2025_5_18_DEV.lines())
                        } else {
                            // 模拟测试异常中断后 charging_switch 被改写
                            ShellResult(0, listOf("charging_switch=\"\""))
                        }
                    }
                    cmd.endsWith(" -D") -> ShellResult(0, listOf("accd is running"))
                    cmd.contains("config.txt") -> ShellResult(0, listOf("configVerCode=202505180"))
                    else -> ShellResult(0, emptyList())
                }
            },
            onExecIsolated = { cmd, _ ->
                if (cmd.contains(" -t ")) {
                    ShellResult(exitCode = 124, stdout = listOf("testing..."), timedOut = true)
                } else {
                    ShellResult(0, emptyList())
                }
            },
        )
        val builder = AccCommandBuilder("/dev/.vr25/acc/acc")
        val backupManager = ConfigBackupManager(File(tempFolder.root, "timeout"), shell, builder)
        val tester = SingleSwitchTester(shell, builder, backupManager)

        val result = tester.testSingleSwitch(validSingleSwitch, userPresenceConfirmed = true, timeoutMs = 5_000L)

        assertTrue(result is SingleSwitchTestResult.TimedOutAndRecovered)
        val recovered = (result as SingleSwitchTestResult.TimedOutAndRecovered).recovery
        assertTrue(recovered.enableChargingExecuted)
        assertTrue(recovered.daemonRestarted)
        assertTrue(recovered.switchRestored)

        // 核验严格通过官方 CLI：acc -e -> acc -D restart (独立超时 Shell) -> acc -s charging_switch=...
        assertTrue(shell.executedCommands.any { it == "'/dev/.vr25/acc/acc' -e" })
        assertTrue(
            shell.isolatedCommands.any {
                it.first == "'/dev/.vr25/acc/acc' -D restart" &&
                    it.second == SingleSwitchTester.DEFAULT_RECOVERY_RESTART_TIMEOUT_MS
            },
        )
        assertTrue(shell.executedCommands.any { it.contains("'charging_switch=battery/input_suspend 0 1 main/cool_mode 0 1 --'") })
        assertNoDirectSysfsWrites(shell.executedCommands + shell.isolatedCommands.map { it.first })
    }

    @Test
    fun testSingleSwitch_cancellation_runsOfficialRecoveryBeforePropagating() = runTest {
        val shell = FakeShellExecutor(
            onExec = { cmd ->
                when {
                    cmd.endsWith(" -i") -> ShellResult(0, listOf("level 80%", "status Charging", "usb/online 1"))
                    cmd.endsWith(" -sp") -> ShellResult(0, AccFixtures.CONFIG_V2025_5_18_DEV.lines())
                    cmd.endsWith(" -D") -> ShellResult(0, listOf("accd is running"))
                    cmd.contains("config.txt") -> ShellResult(0, listOf("configVerCode=202505180"))
                    else -> ShellResult(0, emptyList())
                }
            },
            onExecIsolated = { cmd, _ ->
                if (cmd.contains(" -t ")) {
                    throw CancellationException("user cancelled switch test")
                } else {
                    ShellResult(0, emptyList())
                }
            },
        )
        val builder = AccCommandBuilder("/dev/.vr25/acc/acc")
        val backupManager = ConfigBackupManager(File(tempFolder.root, "cancel"), shell, builder)
        val tester = SingleSwitchTester(shell, builder, backupManager)

        var caughtCancellation = false
        try {
            tester.testSingleSwitch(validSingleSwitch, userPresenceConfirmed = true)
        } catch (_: CancellationException) {
            caughtCancellation = true
        }

        assertTrue(caughtCancellation)
        assertTrue(shell.executedCommands.any { it == "'/dev/.vr25/acc/acc' -e" })
        assertTrue(
            shell.isolatedCommands.any {
                it.first == "'/dev/.vr25/acc/acc' -D restart" &&
                    it.second == SingleSwitchTester.DEFAULT_RECOVERY_RESTART_TIMEOUT_MS
            },
        )
        assertNoDirectSysfsWrites(shell.executedCommands + shell.isolatedCommands.map { it.first })
    }

    @Test
    fun recovery_restartTimeoutRecordsWarningAndStillRestoresOriginalSwitch() = runTest {
        var spReadCount = 0
        val shell = FakeShellExecutor(
            onExec = { cmd ->
                when {
                    cmd.endsWith(" -i") -> ShellResult(0, listOf("level 75%", "status Charging", "usb/online 1"))
                    cmd.endsWith(" -sp") -> {
                        spReadCount++
                        if (spReadCount == 1) {
                            ShellResult(0, AccFixtures.CONFIG_V2025_5_18_DEV.lines())
                        } else {
                            ShellResult(0, listOf("charging_switch=\"\""))
                        }
                    }
                    cmd.endsWith(" -D") -> ShellResult(0, listOf("accd is running"))
                    cmd.contains("config.txt") -> ShellResult(0, listOf("configVerCode=202505180"))
                    else -> ShellResult(0, emptyList())
                }
            },
            onExecIsolated = { _, _ ->
                // 测试与复原重启均超时：不得阻塞，且继续核对并回写原开关
                ShellResult(exitCode = 124, stdout = emptyList(), timedOut = true)
            },
        )
        val builder = AccCommandBuilder("/dev/.vr25/acc/acc")
        val backupManager = ConfigBackupManager(File(tempFolder.root, "restart_timeout"), shell, builder)
        val tester = SingleSwitchTester(shell, builder, backupManager)

        val result = tester.testSingleSwitch(validSingleSwitch, userPresenceConfirmed = true, timeoutMs = 5_000L)

        assertTrue(result is SingleSwitchTestResult.TimedOutAndRecovered)
        val recovery = (result as SingleSwitchTestResult.TimedOutAndRecovered).recovery
        assertTrue(recovery.enableChargingExecuted)
        assertFalse(recovery.daemonRestarted)
        assertTrue(recovery.switchRestored)
        assertTrue(recovery.warnings.any { it.contains("acc -D restart 超时") })
    }

    private fun assertNoDirectSysfsWrites(commands: List<String>) {
        for (cmd in commands) {
            assertFalse("Must never write /sys directly: $cmd", cmd.contains("/sys/class/power_supply"))
        }
    }
}
