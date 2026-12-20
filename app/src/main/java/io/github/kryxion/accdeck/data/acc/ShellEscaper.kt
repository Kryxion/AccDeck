package io.github.kryxion.accdeck.data.acc

/**
 * 任何 Root Shell 参数白名单校验或转义违规均抛出此异常，阻断命令构造与执行。
 */
class AccInputValidationException(message: String) : IllegalArgumentException(message)

/**
 * 统一 POSIX 单引号安全转义工具（ADR-0008）：
 * - 显式拒绝 `\n`、`\r`、`\u0000`；
 * - 用 POSIX 单引号包裹并将内部 `'` 替换为 `'\''`。
 */
object ShellEscaper {

    fun singleQuote(value: String): String {
        rejectControlDelimiters(value)
        return "'" + value.replace("'", "'\\''") + "'"
    }

    fun rejectControlDelimiters(value: String) {
        for (ch in value) {
            when (ch) {
                '\u0000' -> throw AccInputValidationException("Input contains NUL character")
                '\n' -> throw AccInputValidationException("Input contains newline (LF)")
                '\r' -> throw AccInputValidationException("Input contains carriage return (CR)")
            }
        }
    }
}
