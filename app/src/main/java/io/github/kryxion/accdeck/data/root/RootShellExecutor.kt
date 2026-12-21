package io.github.kryxion.accdeck.data.root

import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * 单次 Root Shell 命令执行结果。
 */
data class ShellResult(
    val exitCode: Int,
    val stdout: List<String>,
    val stderr: List<String> = emptyList(),
    val timedOut: Boolean = false,
) {
    val isSuccess: Boolean
        get() = !timedOut && exitCode == 0

    val stdoutText: String
        get() = stdout.joinToString("\n")

    val stderrText: String
        get() = stderr.joinToString("\n")
}

/**
 * 抽象 Root Shell 执行器接口，便于离线单测注入 Fake/Mock，避免耦合真机 Root。
 */
interface ShellExecutor {
    /**
     * 检查当前进程是否已获得 Root 授权（不弹窗阻塞，兼容 Magisk / KSU / APatch / FolkPatch）。
     */
    suspend fun isRootGranted(): Boolean

    /**
     * 在共享 Root Shell 中同步执行常规命令（禁止关闭全局共享 Shell）。
     */
    suspend fun exec(command: String): ShellResult

    /**
     * 在独立受控 Shell 中执行可超时、可取消的长耗时命令（如单开关 `acc -t` 测试）。
     * 超时或协程取消时会立即关闭该独立 Shell 实例，绝不影响全局共享 Shell。
     */
    suspend fun execIsolated(command: String, timeoutMs: Long): ShellResult

    /**
     * 打开独立受控 Shell 持续流式读取输出（如 `accd` 日志），Flow 取消时仅关闭该独立实例。
     */
    fun streamIsolated(command: String): Flow<String>
}

/**
 * 基于 libsu 6.0.0 的真实 RootShellExecutor 实现（ADR-0008）：
 * - 全局启用 FLAG_MOUNT_MASTER，确保跨 Magisk / KernelSU / APatch / FolkPatch 访问 `/dev/.vr25/acc` 与 `/data/adb`；
 * - 常规命令复用 libsu 全局共享 Shell，永不调用全局 Shell 的 close()；
 * - 长耗时/可取消任务（`acc -t`、流式日志）使用独立 Shell 实例，超时或取消时只销毁该独立实例。
 */
class RootShellExecutor : ShellExecutor {

    init {
        ensureGlobalShellBuilderConfigured()
    }

    override suspend fun isRootGranted(): Boolean = withContext(Dispatchers.IO) {
        val cached = Shell.getCachedShell()
        if (cached != null && !cached.isRoot) {
            closeQuietly(cached)
        }
        val shell = Shell.getShell()
        if (shell.isRoot) {
            return@withContext true
        }
        // 未授权时关闭 libsu 缓存的非 Root Shell 再重试一次，避免用户在 Root 管理器授权后必须重启进程
        closeQuietly(shell)
        val retried = Shell.getShell()
        retried.isRoot
    }

    override suspend fun exec(command: String): ShellResult = withContext(Dispatchers.IO) {
        val stdout = mutableListOf<String>()
        val stderr = mutableListOf<String>()
        val result = Shell.cmd(command).to(stdout, stderr).exec()
        ShellResult(
            exitCode = result.code,
            stdout = stdout.toList(),
            stderr = stderr.toList(),
            timedOut = false,
        )
    }

    override suspend fun execIsolated(command: String, timeoutMs: Long): ShellResult {
        require(timeoutMs > 0L) { "timeoutMs must be positive" }
        return withContext(Dispatchers.IO) {
            val isolatedShell = buildIsolatedRootShell()
            val streamChildPid = AtomicInteger(-1)
            val streamShellPid = AtomicInteger(-1)
            val cleanedUp = java.util.concurrent.atomic.AtomicBoolean(false)
            val stdout = java.util.Collections.synchronizedList(mutableListOf<String>())
            val stderr = java.util.Collections.synchronizedList(mutableListOf<String>())

            fun cleanupTrackedAndClose() {
                if (!cleanedUp.compareAndSet(false, true)) return
                val childPid = streamChildPid.get()
                val shellPid = streamShellPid.get()
                if (childPid > 1) {
                    terminateTrackedProcessTreeAsync(rootPid = childPid, includeRoot = true)
                } else if (shellPid > 1) {
                    terminateTrackedProcessTreeAsync(rootPid = shellPid, includeRoot = false)
                }
                closeQuietly(isolatedShell)
            }

            try {
                val wrapped = buildTrackedStreamCommand(command)
                val callbackList = object : com.topjohnwu.superuser.CallbackList<String>() {
                    override fun onAddElement(e: String) {
                        when {
                            e.startsWith(STREAM_SHELL_PID_MARKER) -> {
                                e.removePrefix(STREAM_SHELL_PID_MARKER).trim().toIntOrNull()?.let { pid ->
                                    if (pid > 1) streamShellPid.set(pid)
                                }
                            }
                            e.startsWith(STREAM_CHILD_PID_MARKER) -> {
                                e.removePrefix(STREAM_CHILD_PID_MARKER).trim().toIntOrNull()?.let { pid ->
                                    if (pid > 1) streamChildPid.set(pid)
                                }
                            }
                            else -> stdout.add(e)
                        }
                    }
                }

                // 使用非阻塞 job.submit + suspendCancellableCoroutine，避免阻塞 job.exec() 卡死 withTimeoutOrNull
                val finished = withTimeoutOrNull(timeoutMs) {
                    suspendCancellableCoroutine<Shell.Result> { cont ->
                        cont.invokeOnCancellation {
                            cleanupTrackedAndClose()
                        }
                        isolatedShell.newJob()
                            .add(wrapped)
                            .to(callbackList, stderr)
                            .submit { result ->
                                if (cont.isActive) {
                                    cont.resume(result)
                                }
                            }
                    }
                }

                if (finished == null) {
                    cleanupTrackedAndClose()
                    ShellResult(
                        exitCode = EXIT_CODE_TIMEOUT,
                        stdout = synchronized(stdout) { stdout.toList() },
                        stderr = synchronized(stderr) { stderr.toList() },
                        timedOut = true,
                    )
                } else {
                    ShellResult(
                        exitCode = finished.code,
                        stdout = synchronized(stdout) { stdout.toList() },
                        stderr = synchronized(stderr) { stderr.toList() },
                        timedOut = false,
                    )
                }
            } catch (ce: CancellationException) {
                cleanupTrackedAndClose()
                throw ce
            } finally {
                closeQuietly(isolatedShell)
            }
        }
    }

    override fun streamIsolated(command: String): Flow<String> = callbackFlow {
        val isolatedShell = withContext(Dispatchers.IO) { buildIsolatedRootShell() }
        val streamChildPid = java.util.concurrent.atomic.AtomicInteger(-1)
        val streamShellPid = java.util.concurrent.atomic.AtomicInteger(-1)

        val wrappedCommand = buildTrackedStreamCommand(command)
        val callbackList = object : com.topjohnwu.superuser.CallbackList<String>() {
            override fun onAddElement(e: String) {
                when {
                    e.startsWith(STREAM_SHELL_PID_MARKER) -> {
                        e.removePrefix(STREAM_SHELL_PID_MARKER).trim().toIntOrNull()?.let { pid ->
                            if (pid > 1) streamShellPid.set(pid)
                        }
                    }
                    e.startsWith(STREAM_CHILD_PID_MARKER) -> {
                        e.removePrefix(STREAM_CHILD_PID_MARKER).trim().toIntOrNull()?.let { pid ->
                            if (pid > 1) streamChildPid.set(pid)
                        }
                    }
                    else -> trySend(e)
                }
            }
        }
        val stderr = mutableListOf<String>()
        isolatedShell.newJob()
            .add(wrappedCommand)
            .to(callbackList, stderr)
            .submit {
                close()
            }

        awaitClose {
            val childPid = streamChildPid.get()
            val shellPid = streamShellPid.get()
            if (childPid > 1) {
                terminateTrackedProcessTreeAsync(rootPid = childPid, includeRoot = true)
            } else if (shellPid > 1) {
                terminateTrackedProcessTreeAsync(rootPid = shellPid, includeRoot = false)
            }
            closeQuietly(isolatedShell)
        }
    }

    private fun terminateTrackedProcessTreeAsync(rootPid: Int, includeRoot: Boolean) {
        if (rootPid <= 1) return
        val cleanupCmd = buildKillProcessTreeCommand(rootPid = rootPid, includeRoot = includeRoot)
        runCatching {
            // 使用独立短生命周期 Shell 提交清理，避免阻塞或受全局共享 Shell 队列影响
            val reaper = buildIsolatedRootShell()
            reaper.newJob().add(cleanupCmd).submit {
                closeQuietly(reaper)
            }
        }
    }

    private fun buildIsolatedRootShell(): Shell {
        return Shell.Builder.create()
            .setFlags(Shell.FLAG_MOUNT_MASTER)
            .setTimeout(DEFAULT_SHELL_INIT_TIMEOUT_SECONDS)
            .build()
    }

    private fun closeQuietly(shell: Shell) {
        try {
            shell.close()
        } catch (_: IOException) {
            // 独立 Shell 已提前终止时忽略关闭异常
        }
    }

    companion object {
        const val EXIT_CODE_TIMEOUT = 124
        private const val DEFAULT_SHELL_INIT_TIMEOUT_SECONDS = 10L
        private const val STREAM_SHELL_PID_MARKER = "__ACCDECK_STREAM_SHELL_PID__="
        private const val STREAM_CHILD_PID_MARKER = "__ACCDECK_STREAM_CHILD_PID__="

        /**
         * 包装流式命令，记录本次流自己的 Shell PID 与子进程 PID，确保关闭时仅精准回收本次流拉起的进程树（如 acc -T -> tail -F）。
         */
        internal fun buildTrackedStreamCommand(command: String): String =
            "printf '%s%s\\n' '$STREAM_SHELL_PID_MARKER' \"$$\"; " +
                "( $command ) & _accdeck_cpid=$!; " +
                "printf '%s%s\\n' '$STREAM_CHILD_PID_MARKER' \"\$_accdeck_cpid\"; " +
                "wait \"\$_accdeck_cpid\""

        /**
         * 纯 POSIX sh 递归按 `/proc/<pid>/stat` PPID 链收集并终止指定根 PID 的进程子树，零 awk/pkill 依赖，绝不误杀其他进程。
         */
        internal fun buildKillProcessTreeCommand(rootPid: Int, includeRoot: Boolean = true): String {
            require(rootPid > 1) { "rootPid must be > 1" }
            val appendRoot = if (includeRoot) "_accdeck_targets=\"\$_accdeck_targets $rootPid\"; " else ""
            return "_accdeck_targets=''; " +
                "_accdeck_walk() { " +
                "local _p=\"\$1\" _d _line _rest _ppid _cpid; " +
                "for _d in /proc/[0-9]*; do " +
                "[ -r \"\$_d/stat\" ] || continue; " +
                "read -r _line < \"\$_d/stat\" 2>/dev/null || continue; " +
                "_rest=\"\${_line##*) }\"; " +
                "_rest=\"\${_rest#* }\"; " +
                "_ppid=\"\${_rest%% *}\"; " +
                "if [ \"\$_ppid\" = \"\$_p\" ]; then " +
                "_cpid=\"\${_d#/proc/}\"; " +
                "_accdeck_walk \"\$_cpid\"; " +
                "_accdeck_targets=\"\$_accdeck_targets \$_cpid\"; " +
                "fi; " +
                "done; " +
                "}; " +
                "_accdeck_walk $rootPid; " +
                appendRoot +
                "if [ -n \"\$_accdeck_targets\" ]; then " +
                "kill -TERM \$_accdeck_targets 2>/dev/null; " +
                "sleep 0.1 2>/dev/null || true; " +
                "kill -KILL \$_accdeck_targets 2>/dev/null; " +
                "fi"
        }

        @Volatile
        private var builderConfigured = false

        fun ensureGlobalShellBuilderConfigured() {
            if (builderConfigured) return
            synchronized(this) {
                if (builderConfigured) return
                try {
                    Shell.setDefaultBuilder(
                        Shell.Builder.create()
                            .setFlags(Shell.FLAG_MOUNT_MASTER)
                            .setTimeout(DEFAULT_SHELL_INIT_TIMEOUT_SECONDS),
                    )
                } catch (_: IllegalStateException) {
                    // 全局默认 Builder 已被提前初始化时保持现状
                }
                builderConfigured = true
            }
        }
    }
}
