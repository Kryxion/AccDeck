package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.data.root.ShellExecutor
import io.github.kryxion.accdeck.domain.model.AccInstallation
import io.github.kryxion.accdeck.domain.model.AccLocateResult
import io.github.kryxion.accdeck.domain.model.AccVersion

/**
 * 统一 ACC 探测与版本门禁（ADR-0004、ADR-0008）：
 * 按 `/dev/.vr25/acc/acc` → `/data/adb/vr25/acc/acc.sh` → `command -v acc` 顺序定位，
 * 解析版本号，低于 `v2021.08`（202108000）明确返回 UnsupportedVersion 错误。
 */
class AccLocator(
    private val shell: ShellExecutor,
    private val candidatePaths: List<String> = DEFAULT_CANDIDATE_PATHS,
    private val modulePropPath: String = DEFAULT_MODULE_PROP_PATH,
) {

    suspend fun locate(): AccLocateResult {
        if (!shell.isRootGranted()) {
            return AccLocateResult.RootUnavailable
        }

        val checked = mutableListOf<String>()
        val binaryPath = findExecutablePath(checked)
            ?: return AccLocateResult.NotInstalled(checked)

        val builder = AccCommandBuilder(binaryPath)
        val versionResult = shell.exec(builder.version())
        val rawVersionOutput = versionResult.stdoutText.trim()

        var parsedVersion = parseVersionOutput(rawVersionOutput)
        if (parsedVersion == null) {
            val propResult = shell.exec(builder.readFileIfExists(modulePropPath))
            if (propResult.isSuccess) {
                parsedVersion = parseModuleProp(propResult.stdoutText)
            }
        }

        if (parsedVersion == null) {
            return AccLocateResult.VersionParseError(
                binaryPath = binaryPath,
                rawOutput = rawVersionOutput,
            )
        }

        if (!parsedVersion.isSupported) {
            return AccLocateResult.UnsupportedVersion(
                binaryPath = binaryPath,
                version = parsedVersion,
            )
        }

        val accaBinaryPath = findAccaBinaryPath(binaryPath)

        return AccLocateResult.Found(
            AccInstallation(
                binaryPath = binaryPath,
                version = parsedVersion,
                accaBinaryPath = accaBinaryPath,
            ),
        )
    }

    private suspend fun findAccaBinaryPath(accBinaryPath: String): String? {
        val parentDir = accBinaryPath.substringBeforeLast('/', "")
        val baseName = accBinaryPath.substringAfterLast('/')
        val candidates = linkedSetOf<String>()
        if (parentDir.isNotEmpty()) {
            when {
                baseName == "acc" -> candidates += "$parentDir/acca"
                baseName == "acc.sh" -> candidates += "$parentDir/acca.sh"
                else -> {
                    candidates += "$parentDir/acca"
                    candidates += "$parentDir/acca.sh"
                }
            }
        }
        candidates += "/dev/.vr25/acc/acca"
        candidates += "/data/adb/vr25/acc/acca.sh"

        for (candidate in candidates) {
            val safePath = runCatching { AccInputValidator.validateAbsolutePath(candidate) }.getOrNull() ?: continue
            val quoted = ShellEscaper.singleQuote(safePath)
            val probe = shell.exec("[ -f $quoted ] && printf '%s' $quoted")
            if (probe.isSuccess && probe.stdoutText.trim() == safePath) {
                return safePath
            }
        }
        return null
    }

    private suspend fun findExecutablePath(checked: MutableList<String>): String? {
        for (candidate in candidatePaths) {
            checked += candidate
            val safePath = AccInputValidator.validateAbsolutePath(candidate)
            val quoted = ShellEscaper.singleQuote(safePath)
            val probe = shell.exec("[ -f $quoted ] && printf '%s' $quoted")
            val found = probe.stdoutText.trim()
            if (probe.isSuccess && found == safePath) {
                return found
            }
        }

        checked += "command -v acc"
        val whichResult = shell.exec("command -v acc")
        val resolved = whichResult.stdout.firstOrNull()?.trim().orEmpty()
        if (whichResult.isSuccess && resolved.startsWith("/")) {
            return runCatching { AccInputValidator.validateAbsolutePath(resolved) }.getOrNull()
        }
        return null
    }

    companion object {
        val DEFAULT_CANDIDATE_PATHS = listOf(
            "/dev/.vr25/acc/acc",
            "/data/adb/vr25/acc/acc.sh",
        )
        const val DEFAULT_MODULE_PROP_PATH = "/data/adb/vr25/acc/module.prop"

        private val VERSION_WITH_CODE_REGEX = Regex("""(v?[0-9][0-9A-Za-z._-]*)\s*\((\d{8,10})\)""")
        private val BARE_VERSION_CODE_REGEX = Regex("""\b(20\d{6,8})\b""")
        private val DOTTED_DATE_VERSION_REGEX = Regex("""v?(20\d{2})\.(\d{1,2})\.(\d{1,2})(?:[._-]([A-Za-z0-9.-]+))?""")

        /**
         * 解析 `acc -v` 输出，如：
         * - `v2025.5.18-dev (202505180)`
         * - `v2023.10.16 (202310160)`
         * - `v2021.8.31-rc (202108310)`
         * - 仅有 `202107280` 或 `v2021.08.31`
         */
        fun parseVersionOutput(raw: String): AccVersion? {
            val cleaned = raw.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: return null

            VERSION_WITH_CODE_REGEX.find(cleaned)?.let { match ->
                val name = match.groupValues[1]
                val code = match.groupValues[2].toIntOrNull() ?: return null
                return AccVersion(versionName = name, versionCode = normalizeVersionCode(code))
            }

            BARE_VERSION_CODE_REGEX.find(cleaned)?.let { match ->
                val code = match.groupValues[1].toIntOrNull() ?: return null
                return AccVersion(versionName = match.groupValues[1], versionCode = normalizeVersionCode(code))
            }

            DOTTED_DATE_VERSION_REGEX.find(cleaned)?.let { match ->
                val year = match.groupValues[1].toIntOrNull() ?: return null
                val month = match.groupValues[2].toIntOrNull() ?: return null
                val day = match.groupValues[3].toIntOrNull() ?: return null
                if (month !in 1..12 || day !in 1..31) return null
                val code = year * 100000 + month * 1000 + day * 10
                return AccVersion(versionName = match.value, versionCode = code)
            }

            return null
        }

        /**
         * 从 `/data/adb/vr25/acc/module.prop` 解析 `version=` 与 `versionCode=`。
         */
        fun parseModuleProp(raw: String): AccVersion? {
            var name: String? = null
            var code: Int? = null
            for (line in raw.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.startsWith("version=")) {
                    name = trimmed.substringAfter("version=").trim().ifEmpty { null }
                } else if (trimmed.startsWith("versionCode=")) {
                    code = trimmed.substringAfter("versionCode=").trim().toIntOrNull()
                }
            }
            val resolvedCode = code ?: name?.let { parseVersionOutput(it)?.versionCode } ?: return null
            val resolvedName = name ?: resolvedCode.toString()
            return AccVersion(
                versionName = resolvedName,
                versionCode = normalizeVersionCode(resolvedCode),
            )
        }

        private fun normalizeVersionCode(code: Int): Int {
            // 兼容 8 位 YYYYMMDD（如 20210831 -> 202108310）与标准 9 位 YYYYMMDDX
            return if (code in 20000101..20991231) code * 10 else code
        }
    }
}
