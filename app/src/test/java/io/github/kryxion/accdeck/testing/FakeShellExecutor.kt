package io.github.kryxion.accdeck.testing

import io.github.kryxion.accdeck.data.root.ShellExecutor
import io.github.kryxion.accdeck.data.root.ShellResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * 可编程离线 FakeShellExecutor：记录所有收到的命令并按回调返回可控结果，不依赖真机 Root。
 */
class FakeShellExecutor(
    var rootGranted: Boolean = true,
    var onExec: suspend (command: String) -> ShellResult = { ShellResult(0, emptyList()) },
    var onExecIsolated: suspend (command: String, timeoutMs: Long) -> ShellResult = { cmd, _ -> onExec(cmd) },
) : ShellExecutor {

    val executedCommands = mutableListOf<String>()
    val isolatedCommands = mutableListOf<Pair<String, Long>>()

    override suspend fun isRootGranted(): Boolean = rootGranted

    override suspend fun exec(command: String): ShellResult {
        executedCommands += command
        return onExec(command)
    }

    override suspend fun execIsolated(command: String, timeoutMs: Long): ShellResult {
        isolatedCommands += command to timeoutMs
        return onExecIsolated(command, timeoutMs)
    }

    override fun streamIsolated(command: String): Flow<String> = emptyFlow()
}
