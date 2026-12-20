package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.data.root.ShellResult
import io.github.kryxion.accdeck.domain.model.AccLocateResult
import io.github.kryxion.accdeck.domain.model.AccVersion
import io.github.kryxion.accdeck.testing.FakeShellExecutor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccLocatorTest {

    @Test
    fun locate_returnsRootUnavailable_whenNoRoot() = runTest {
        val shell = FakeShellExecutor(rootGranted = false)
        val locator = AccLocator(shell)

        val result = locator.locate()
        assertEquals(AccLocateResult.RootUnavailable, result)
        assertTrue(shell.executedCommands.isEmpty())
    }

    @Test
    fun locate_findsPrimaryBinaryAndParsesV2025Version() = runTest {
        val shell = FakeShellExecutor(
            rootGranted = true,
            onExec = { cmd ->
                when {
                    cmd.contains("/dev/.vr25/acc/acc") && cmd.contains("-f") ->
                        ShellResult(0, listOf("/dev/.vr25/acc/acc"))
                    cmd == "'/dev/.vr25/acc/acc' -v" ->
                        ShellResult(0, listOf("v2025.5.18-dev (202505180)"))
                    else -> ShellResult(1, emptyList())
                }
            },
        )
        val result = AccLocator(shell).locate()

        assertTrue(result is AccLocateResult.Found)
        val found = result as AccLocateResult.Found
        assertEquals("/dev/.vr25/acc/acc", found.installation.binaryPath)
        assertEquals("v2025.5.18-dev", found.installation.version.versionName)
        assertEquals(202505180, found.installation.version.versionCode)
        assertTrue(found.installation.version.isSupported)
    }

    @Test
    fun locate_fallsBackToAccShAndModuleProp() = runTest {
        val shell = FakeShellExecutor(
            rootGranted = true,
            onExec = { cmd ->
                when {
                    cmd.contains("/dev/.vr25/acc/acc'") && cmd.contains("-f") ->
                        ShellResult(1, emptyList())
                    cmd.contains("/data/adb/vr25/acc/acc.sh") && cmd.contains("-f") ->
                        ShellResult(0, listOf("/data/adb/vr25/acc/acc.sh"))
                    cmd == "/system/bin/sh '/data/adb/vr25/acc/acc.sh' -v" ->
                        ShellResult(1, emptyList())
                    cmd.contains("module.prop") ->
                        ShellResult(0, listOf("id=acc", "version=v2023.10.16", "versionCode=202310160"))
                    else -> ShellResult(1, emptyList())
                }
            },
        )
        val result = AccLocator(shell).locate()

        assertTrue(result is AccLocateResult.Found)
        val found = result as AccLocateResult.Found
        assertEquals("/data/adb/vr25/acc/acc.sh", found.installation.binaryPath)
        assertEquals(202310160, found.installation.version.versionCode)
    }

    @Test
    fun locate_fallsBackToCommandVAcc() = runTest {
        val shell = FakeShellExecutor(
            rootGranted = true,
            onExec = { cmd ->
                when {
                    cmd == "command -v acc" -> ShellResult(0, listOf("/system/bin/acc"))
                    cmd == "'/system/bin/acc' -v" -> ShellResult(0, listOf("v2024.4.26-rc (202404260)"))
                    else -> ShellResult(1, emptyList())
                }
            },
        )
        val result = AccLocator(shell).locate()

        assertTrue(result is AccLocateResult.Found)
        assertEquals("/system/bin/acc", (result as AccLocateResult.Found).installation.binaryPath)
    }

    @Test
    fun locate_rejectsVersionBelowV202108WithExplicitError() = runTest {
        val shell = FakeShellExecutor(
            rootGranted = true,
            onExec = { cmd ->
                when {
                    cmd.contains("/dev/.vr25/acc/acc") && cmd.contains("-f") ->
                        ShellResult(0, listOf("/dev/.vr25/acc/acc"))
                    cmd == "'/dev/.vr25/acc/acc' -v" ->
                        ShellResult(0, listOf("v2021.7.28 (202107280)"))
                    else -> ShellResult(1, emptyList())
                }
            },
        )
        val result = AccLocator(shell).locate()

        assertTrue(result is AccLocateResult.UnsupportedVersion)
        val unsupported = result as AccLocateResult.UnsupportedVersion
        assertEquals(202107280, unsupported.version.versionCode)
        assertEquals(AccVersion.MIN_SUPPORTED_VERSION_CODE, unsupported.minSupportedCode)
        assertFalse(unsupported.version.isSupported)
    }

    @Test
    fun locate_returnsNotInstalledWhenAllCandidatesMissing() = runTest {
        val shell = FakeShellExecutor(
            rootGranted = true,
            onExec = { ShellResult(1, emptyList()) },
        )
        val result = AccLocator(shell).locate()

        assertTrue(result is AccLocateResult.NotInstalled)
        val notInstalled = result as AccLocateResult.NotInstalled
        assertEquals(3, notInstalled.checkedCandidates.size)
    }

    @Test
    fun parseVersionOutput_handlesEightDigitAndDottedFormats() {
        val v1 = AccLocator.parseVersionOutput("v2021.8.31-rc (202108310)")
        assertEquals(202108310, v1?.versionCode)
        assertTrue(v1?.isSupported == true)

        val v2 = AccLocator.parseVersionOutput("20210801")
        assertEquals(202108010, v2?.versionCode)
        assertTrue(v2?.isSupported == true)

        val vOld = AccLocator.parseVersionOutput("v2021.07.31")
        assertEquals(202107310, vOld?.versionCode)
        assertFalse(vOld?.isSupported == true)
    }
}
