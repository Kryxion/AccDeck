package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.domain.model.ApplyRule
import io.github.kryxion.accdeck.domain.model.BattStatusOverride
import io.github.kryxion.accdeck.domain.model.ChargingSwitchSpec
import io.github.kryxion.accdeck.domain.model.SwitchTriplet

/**
 * 全链路 Root Shell 输入白名单校验器（ADR-0008）：
 * 所有进入 Root Shell 的路径、开关值、规则条目、枚举与数值均必须先过此校验。
 */
object AccInputValidator {

    private val CONTROL_PATH_REGEX = Regex("^[A-Za-z0-9_./-]+$")
    private val SWITCH_VALUE_REGEX = Regex("^[A-Za-z0-9_.:+-]+$")
    private val CONFIG_KEY_REGEX = Regex("^[a-z][a-z0-9_]*$")
    private val BACKUP_FILE_NAME_REGEX = Regex("^[A-Za-z0-9._-]+$")
    private val BASE64_REGEX = Regex("^[A-Za-z0-9+/=]+$")

    /**
     * 校验内核控制节点或 ACC 路径：
     * - 仅允许 `^[A-Za-z0-9_./-]+$`
     * - 显式拒绝 `..` 路径穿越、空串、首尾空白、控制字符与任何 shell 元字符
     */
    fun validateControlPath(path: String): String {
        ShellEscaper.rejectControlDelimiters(path)
        if (path.isEmpty()) {
            throw AccInputValidationException("Control path must not be empty")
        }
        if (path != path.trim()) {
            throw AccInputValidationException("Control path must not have leading/trailing whitespace: $path")
        }
        if (path.contains("..")) {
            throw AccInputValidationException("Control path must not contain '..': $path")
        }
        if (!CONTROL_PATH_REGEX.matches(path)) {
            throw AccInputValidationException("Control path contains disallowed characters: $path")
        }
        return path
    }

    /**
     * 校验开关 ON/OFF 值或节点写入值：
     * - 仅允许 `^[A-Za-z0-9_.:+-]+$`（兼容 0/1/enable/disable/3600mV 及 :: 语法）
     */
    fun validateSwitchValue(value: String): String {
        ShellEscaper.rejectControlDelimiters(value)
        if (value.isEmpty()) {
            throw AccInputValidationException("Switch value must not be empty")
        }
        if (value != value.trim()) {
            throw AccInputValidationException("Switch value must not have leading/trailing whitespace: $value")
        }
        if (value.contains("..")) {
            throw AccInputValidationException("Switch value must not contain '..': $value")
        }
        if (!SWITCH_VALUE_REGEX.matches(value)) {
            throw AccInputValidationException("Switch value contains disallowed characters: $value")
        }
        return value
    }

    /**
     * 校验单组开关三元组 `<path> <on> <off>`。
     */
    fun validateSwitchTriplet(triplet: SwitchTriplet): SwitchTriplet {
        validateControlPath(triplet.controlFile)
        validateSwitchValue(triplet.onValue)
        validateSwitchValue(triplet.offValue)
        return triplet
    }

    /**
     * 校验完整充电开关规格（允许为空表示自动模式；若非空则每个三元组均须合法）。
     */
    fun validateChargingSwitch(spec: ChargingSwitchSpec): ChargingSwitchSpec {
        if (spec.triplets.isEmpty() && spec.isLocked) {
            throw AccInputValidationException("Cannot lock an empty charging switch")
        }
        spec.triplets.forEach { validateSwitchTriplet(it) }
        return spec
    }

    /**
     * 校验单条 `apply_on_boot` / `apply_on_plug` 规则。
     */
    fun validateApplyRule(rule: ApplyRule): ApplyRule {
        validateControlPath(rule.controlFile)
        validateSwitchValue(rule.value)
        rule.defaultValue?.takeIf { it.isNotEmpty() }?.let { validateSwitchValue(it) }
        return rule
    }

    /**
     * 解析并校验 `apply_on_boot` / `apply_on_plug` 字符串（如 `path::val[::default] ...`）。
     * 禁止任何 shell 元字符或非法片段。
     */
    fun parseAndValidateApplyRules(raw: String, allowExitFlag: Boolean): Pair<List<ApplyRule>, Boolean> {
        ShellEscaper.rejectControlDelimiters(raw)
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList<ApplyRule>() to false

        val tokens = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val rules = mutableListOf<ApplyRule>()
        var hasExitFlag = false

        for (token in tokens) {
            if (token == "--exit") {
                if (!allowExitFlag) {
                    throw AccInputValidationException("--exit is only allowed in apply_on_boot")
                }
                hasExitFlag = true
                continue
            }
            val parts = token.split("::")
            if (parts.size !in 2..3) {
                throw AccInputValidationException("Invalid apply rule syntax: $token")
            }
            val rule = ApplyRule(
                controlFile = parts[0],
                value = parts[1],
                defaultValue = parts.getOrNull(2),
            )
            rules += validateApplyRule(rule)
        }
        return rules to hasExitFlag
    }

    /**
     * 校验 `batt_status_override`：仅限白名单枚举（"" / "Idle" / "Discharging"）。
     */
    fun validateBattStatusOverride(raw: String): BattStatusOverride {
        ShellEscaper.rejectControlDelimiters(raw)
        return BattStatusOverride.fromAccValueOrNull(raw)
            ?: throw AccInputValidationException(
                "batt_status_override must be one of '', 'Idle', 'Discharging', got: $raw",
            )
    }

    /**
     * 校验配置键名。
     */
    fun validateConfigKey(key: String): String {
        ShellEscaper.rejectControlDelimiters(key)
        if (!CONFIG_KEY_REGEX.matches(key)) {
            throw AccInputValidationException("Invalid ACC config key: $key")
        }
        return key
    }

    /**
     * 校验强类型整数区间。
     */
    fun validateIntRange(name: String, value: Int, min: Int, max: Int): Int {
        if (value !in min..max) {
            throw AccInputValidationException("$name=$value out of allowed range [$min, $max]")
        }
        return value
    }

    /**
     * 校验绝对文件路径（用于 ACC 二进制、config.txt、备份目录等）。
     */
    fun validateAbsolutePath(path: String): String {
        validateControlPath(path)
        if (!path.startsWith("/")) {
            throw AccInputValidationException("Expected absolute path starting with '/': $path")
        }
        return path
    }

    /**
     * 校验备份文件名（单层文件名，无斜杠与 `..`）。
     */
    fun validateBackupFileName(fileName: String): String {
        ShellEscaper.rejectControlDelimiters(fileName)
        if (fileName.isEmpty() || fileName.contains("..") || fileName.contains("/")) {
            throw AccInputValidationException("Invalid backup file name: $fileName")
        }
        if (!BACKUP_FILE_NAME_REGEX.matches(fileName)) {
            throw AccInputValidationException("Backup file name contains disallowed characters: $fileName")
        }
        return fileName
    }

    /**
     * 校验纯 Base64 载荷（用于安全镜像/回滚写入 config.txt，免疫一切 shell 元字符）。
     */
    fun validateBase64Payload(payload: String): String {
        ShellEscaper.rejectControlDelimiters(payload)
        if (payload.isEmpty() || !BASE64_REGEX.matches(payload)) {
            throw AccInputValidationException("Invalid Base64 payload")
        }
        return payload
    }
}
