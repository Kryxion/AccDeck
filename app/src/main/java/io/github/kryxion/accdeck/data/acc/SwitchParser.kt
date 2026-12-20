package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.domain.model.CandidateSwitch
import io.github.kryxion.accdeck.domain.model.SwitchCapabilityTag
import io.github.kryxion.accdeck.domain.model.SwitchCatalog
import io.github.kryxion.accdeck.domain.model.SwitchControlHint
import io.github.kryxion.accdeck.domain.model.VerifiedSwitch

/**
 * 充电开关目录解析器（ADR-0009）：
 * - 解析 `working-switches.log`（来自 VR-25/acc `batt-interface.sh`，格式：`[i] <switch> [{mcc|tl|mcv}]` 或 `[d] <switch>`）；
 * - 解析候选开关列表 `acc -s s:`；
 * - 支持单开关与组合开关三元组，自动去重；若 `working-switches.log` 缺失则优雅降级隐藏已验证分组。
 */
object SwitchParser {

    private val WORKING_SWITCH_LINE_REGEX =
        Regex("""^\s*\[([iIdD])\]\s+(.+?)(?:\s+\{(mcc|tl|mcv)\})?\s*$""")

    fun parseWorkingSwitches(rawLog: String?): List<VerifiedSwitch> {
        if (rawLog.isNullOrBlank()) return emptyList()

        val seen = linkedSetOf<String>()
        val result = mutableListOf<VerifiedSwitch>()

        for (rawLine in rawLog.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue

            val match = WORKING_SWITCH_LINE_REGEX.matchEntire(line) ?: continue
            val tag = when (match.groupValues[1].lowercase()) {
                "i" -> SwitchCapabilityTag.IDLE_SUPPORTED
                "d" -> SwitchCapabilityTag.DISCHARGE_ONLY
                else -> continue
            }
            val switchBody = match.groupValues[2].trim()
            val hint = when (match.groupValues[3].lowercase()) {
                "mcc" -> SwitchControlHint.MAX_CHARGING_CURRENT
                "tl" -> SwitchControlHint.TEMP_LEVEL
                "mcv" -> SwitchControlHint.MAX_CHARGING_VOLTAGE
                else -> SwitchControlHint.NONE
            }

            val spec = AccConfigParser.parseChargingSwitchSpec(switchBody).copy(isLocked = false)
            if (spec.isAuto) continue

            val dedupKey = spec.toRawSwitchExpression()
            if (seen.add(dedupKey)) {
                result += VerifiedSwitch(
                    spec = spec,
                    capability = tag,
                    controlHint = hint,
                    rawLine = line,
                )
            }
        }
        return result
    }

    fun parseCandidateSwitches(rawOutput: String): List<CandidateSwitch> {
        if (rawOutput.isBlank()) return emptyList()

        val seen = linkedSetOf<String>()
        val result = mutableListOf<CandidateSwitch>()

        for (rawLine in rawOutput.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue

            // 兼容可能带行号前缀（如 `1) battery/input_suspend 0 1`）或纯开关行
            val normalizedLine = line.replace(Regex("""^\d+\)\s*"""), "").trim()
            val spec = AccConfigParser.parseChargingSwitchSpec(normalizedLine).copy(isLocked = false)
            if (spec.isAuto) continue

            val dedupKey = spec.toRawSwitchExpression()
            if (seen.add(dedupKey)) {
                result += CandidateSwitch(
                    spec = spec,
                    rawLine = line,
                )
            }
        }
        return result
    }

    fun buildCatalog(
        workingSwitchesLog: String?,
        candidateSwitchesOutput: String,
    ): SwitchCatalog {
        val hasLog = workingSwitchesLog != null
        val verified = parseWorkingSwitches(workingSwitchesLog)
        val candidates = parseCandidateSwitches(candidateSwitchesOutput)
        return SwitchCatalog(
            verifiedSwitches = verified,
            candidateSwitches = candidates,
            hasWorkingSwitchesLog = hasLog,
        )
    }
}
