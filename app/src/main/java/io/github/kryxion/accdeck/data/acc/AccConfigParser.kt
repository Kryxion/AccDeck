package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.domain.model.AccCapabilities
import io.github.kryxion.accdeck.domain.model.AccConfigSnapshot
import io.github.kryxion.accdeck.domain.model.ApplyRule
import io.github.kryxion.accdeck.domain.model.BattStatusOverride
import io.github.kryxion.accdeck.domain.model.ChargingSwitchSpec
import io.github.kryxion.accdeck.domain.model.IdleModePriority
import io.github.kryxion.accdeck.domain.model.SwitchTriplet

/**
 * 三代宽容配置解析器（ADR-0004、ADR-0009）：
 * - 兼容 v2021.08 ~ v2023.10（无引号 + `max_temp_pause`）、v2024.4（双引号 + `resume_temp` + 占位 `max_temp_pause`）、
 *   v2025.5+（`acc_version` + `resume_temp` + `idle_apps` + `batt_status_override` + `allow_idle_above_pcap` + `off_mid`）；
 * - 精准剥离仅位于 `charging_switch` 字段值末尾的 `--`（修复上游全局正则误判 Bug），并完整拆解组合开关三元组；
 * - 输出 `AccCapabilities` 能力矩阵并无损保留未知字段与 `:` 自定义规则行；零 `!!`。
 */
object AccConfigParser {

    private val KNOWN_KEYS = setOf(
        "acc_version",
        "shutdown_capacity",
        "cooldown_capacity",
        "resume_capacity",
        "pause_capacity",
        "capacity_mask",
        "cooldown_temp",
        "max_temp",
        "resume_temp",
        "max_temp_pause",
        "shutdown_temp",
        "cooldown_charge",
        "cooldown_pause",
        "cooldown_current",
        "max_charging_current",
        "max_charging_voltage",
        "charging_switch",
        "prioritize_batt_idle_mode",
        "allow_idle_above_pcap",
        "batt_status_workaround",
        "batt_status_override",
        "off_mid",
        "force_off",
        "reboot_resume",
        "current_workaround",
        "temp_level",
        "amp_factor",
        "volt_factor",
        "reset_batt_stats_on_pause",
        "reset_batt_stats_on_unplug",
        "reset_batt_stats_on_plug",
        "apply_on_boot",
        "apply_on_plug",
        "idle_apps",
        "lang",
    )

    fun parse(rawOutput: String, detectedVersionCode: Int? = null): AccConfigSnapshot {
        val fields = linkedMapOf<String, String>()
        val customLines = mutableListOf<String>()

        for (rawLine in rawOutput.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue

            if (line.startsWith(":")) {
                customLines += line
                continue
            }

            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) continue

            val key = line.substring(0, eqIdx).trim()
            if (key.isEmpty()) continue
            val rawValue = stripWrappingQuotes(line.substring(eqIdx + 1).trim())
            fields[key] = rawValue
        }

        val accVersionCode = fields["acc_version"]?.toIntOrNull() ?: detectedVersionCode
        val parsedMaxTemp = fields["max_temp"]?.toIntOrNull()
        val rawResumeTemp = fields["resume_temp"]?.toIntOrNull()
        val parsedMaxTempPause = fields["max_temp_pause"]?.toIntOrNull()

        // v2023.10.16 兼容：旧版打印 `resume_temp` 时会同步旧暂停秒数字段 `max_temp_pause`。
        // 当两者同值且 `resume_temp >= max_temp` 时判定为旧版别名同步，避免误触发 rt < mt 校验。
        val isLegacyResumeTempAlias = rawResumeTemp != null &&
            parsedMaxTempPause != null &&
            parsedMaxTemp != null &&
            rawResumeTemp == parsedMaxTempPause &&
            rawResumeTemp >= parsedMaxTemp

        val supportsResumeTemp = ("resume_temp" in fields) && !isLegacyResumeTempAlias
        val usesLegacyMaxTempPause = !supportsResumeTemp && ("max_temp_pause" in fields)
        val effectiveResumeTemp = if (isLegacyResumeTempAlias) null else rawResumeTemp

        val capabilities = AccCapabilities(
            supportsResumeTemp = supportsResumeTemp,
            usesLegacyMaxTempPause = usesLegacyMaxTempPause,
            supportsAllowIdleAbovePcap = "allow_idle_above_pcap" in fields,
            supportsOffMid = "off_mid" in fields,
            supportsBattStatusWorkaround = "batt_status_workaround" in fields,
            supportsBattStatusOverride = "batt_status_override" in fields,
            supportsIdleApps = "idle_apps" in fields,
            supportsTempLevel = "temp_level" in fields,
            supportsForceOff = "force_off" in fields,
            supportsRebootResume = "reboot_resume" in fields,
            supportsCapacityMask = "capacity_mask" in fields,
            supportsResetBattStatsOnPlug = "reset_batt_stats_on_plug" in fields,
            supportsPrioritizeIdleNoOption = (accVersionCode ?: 0) >= 202404000 || "idle_apps" in fields,
        )

        val rawSwitch = fields["charging_switch"].orEmpty()
        val chargingSwitch = parseChargingSwitchSpec(rawSwitch)

        val rawOverride = fields["batt_status_override"]
        val parsedOverride = rawOverride?.let { BattStatusOverride.fromAccValueOrNull(it) }
            ?: BattStatusOverride.NONE

        val rawApplyOnBoot = fields["apply_on_boot"].orEmpty()
        val (bootRules, bootExit) = parseApplyRulesLenient(rawApplyOnBoot, allowExitFlag = true)

        val rawApplyOnPlug = fields["apply_on_plug"].orEmpty()
        val (plugRules, _) = parseApplyRulesLenient(rawApplyOnPlug, allowExitFlag = false)

        val idleApps = fields["idle_apps"]
            ?.split(Regex("""[\s,]+"""))
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

        val unknownFields = buildMap {
            fields.forEach { (key, value) ->
                if (key !in KNOWN_KEYS) {
                    put(key, value)
                }
            }
            if (isLegacyResumeTempAlias) {
                fields["resume_temp"]?.let { put("resume_temp_legacy_alias", it) }
            }
        }

        return AccConfigSnapshot(
            accVersionCode = accVersionCode,
            shutdownCapacity = fields["shutdown_capacity"]?.toIntOrNull(),
            cooldownCapacity = fields["cooldown_capacity"]?.toIntOrNull(),
            resumeCapacity = fields["resume_capacity"]?.toIntOrNull(),
            pauseCapacity = fields["pause_capacity"]?.toIntOrNull(),
            capacityMask = parseBooleanOrNull(fields["capacity_mask"]),
            cooldownTemp = fields["cooldown_temp"]?.toIntOrNull(),
            maxTemp = parsedMaxTemp,
            resumeTemp = effectiveResumeTemp,
            maxTempPauseSeconds = parsedMaxTempPause,
            shutdownTemp = fields["shutdown_temp"]?.toIntOrNull(),
            cooldownChargeSeconds = fields["cooldown_charge"]?.toIntOrNull(),
            cooldownPauseSeconds = fields["cooldown_pause"]?.toIntOrNull(),
            cooldownCurrentMa = fields["cooldown_current"]?.removeSuffix("%")?.toIntOrNull(),
            maxChargingCurrentMa = parseFirstIntToken(fields["max_charging_current"]),
            maxChargingVoltageMv = parseFirstIntToken(fields["max_charging_voltage"]),
            chargingSwitch = chargingSwitch,
            prioritizeBattIdleMode = IdleModePriority.fromAccValue(fields["prioritize_batt_idle_mode"]),
            allowIdleAbovePcap = parseBooleanOrNull(fields["allow_idle_above_pcap"]),
            battStatusWorkaround = parseBooleanOrNull(fields["batt_status_workaround"]),
            battStatusOverride = parsedOverride,
            rawBattStatusOverride = rawOverride?.takeIf { it.isNotEmpty() },
            offMid = parseBooleanOrNull(fields["off_mid"]),
            forceOff = parseBooleanOrNull(fields["force_off"]),
            rebootResume = parseBooleanOrNull(fields["reboot_resume"]),
            currentWorkaround = parseBooleanOrNull(fields["current_workaround"]),
            tempLevel = fields["temp_level"]?.toIntOrNull(),
            ampFactor = fields["amp_factor"]?.toIntOrNull(),
            voltFactor = fields["volt_factor"]?.toIntOrNull(),
            resetBattStatsOnPause = parseBooleanOrNull(fields["reset_batt_stats_on_pause"]) ?: false,
            resetBattStatsOnUnplug = parseBooleanOrNull(fields["reset_batt_stats_on_unplug"]) ?: false,
            resetBattStatsOnPlug = parseBooleanOrNull(fields["reset_batt_stats_on_plug"]),
            applyOnBoot = bootRules,
            applyOnBootExit = bootExit,
            applyOnPlug = plugRules,
            rawApplyOnBoot = rawApplyOnBoot,
            rawApplyOnPlug = rawApplyOnPlug,
            idleApps = idleApps,
            language = fields["lang"]?.takeIf { it.isNotEmpty() },
            capabilities = capabilities,
            unknownFields = unknownFields,
            rawCustomLines = customLines.toList(),
        )
    }

    /**
     * 精准解析 `charging_switch` 字段值：
     * 1. 仅识别位于该字段值末尾的独立 `--` 标志（避免全局正则误判）；
     * 2. 将剩余部分按 3 个一组拆解为单开关或组合开关三元组列表。
     */
    fun parseChargingSwitchSpec(rawValue: String): ChargingSwitchSpec {
        val cleaned = stripWrappingQuotes(rawValue).trim()
        if (cleaned.isEmpty()) {
            return ChargingSwitchSpec()
        }

        val tokens = cleaned.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) {
            return ChargingSwitchSpec()
        }

        val isLocked = tokens.last() == "--"
        val bodyTokens = if (isLocked) tokens.dropLast(1) else tokens
        if (bodyTokens.size < 3 || bodyTokens.size % 3 != 0) {
            return ChargingSwitchSpec(triplets = emptyList(), isLocked = false)
        }

        val triplets = bodyTokens.chunked(3).map { chunk ->
            SwitchTriplet(
                controlFile = chunk[0],
                onValue = chunk[1],
                offValue = chunk[2],
            )
        }
        return ChargingSwitchSpec(triplets = triplets, isLocked = isLocked)
    }

    private fun parseApplyRulesLenient(raw: String, allowExitFlag: Boolean): Pair<List<ApplyRule>, Boolean> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList<ApplyRule>() to false

        val tokens = trimmed.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val rules = mutableListOf<ApplyRule>()
        var hasExit = false
        for (token in tokens) {
            if (token == "--exit" && allowExitFlag) {
                hasExit = true
                continue
            }
            val parts = token.split("::")
            if (parts.size in 2..3 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) {
                rules += ApplyRule(
                    controlFile = parts[0],
                    value = parts[1],
                    defaultValue = parts.getOrNull(2)?.takeIf { it.isNotEmpty() },
                )
            }
        }
        return rules to hasExit
    }

    private fun stripWrappingQuotes(value: String): String {
        if (value.length >= 2) {
            val first = value.first()
            val last = value.last()
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length - 1)
            }
        }
        return value
    }

    private fun parseBooleanOrNull(raw: String?): Boolean? = when (raw?.trim()?.lowercase()) {
        "true" -> true
        "false" -> false
        else -> null
    }

    private fun parseFirstIntToken(raw: String?): Int? {
        val first = raw?.trim()?.split(Regex("""\s+"""))?.firstOrNull().orEmpty()
        return first.toIntOrNull()
    }
}
