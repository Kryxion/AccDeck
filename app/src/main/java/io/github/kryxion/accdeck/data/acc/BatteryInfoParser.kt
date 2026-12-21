package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.domain.model.AccInfoGeneration
import io.github.kryxion.accdeck.domain.model.BatteryTelemetry
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 三代自适应 `acc -i` 解析器（ADR-0004、ADR-0010）：
 * - 自动兼容 `KEY=VALUE`（v2021.08 ~ v2023.10）、`key=value`（v2024.4+）、`key value`（v2025.5+）；
 * - 统一单位为 mA / mV / mW / °C，独立于系统 Locale（兼容逗号小数且绝不依赖默认 Locale）；
 * - 解析全部 `<supply>/online` 行（支持冒号与空格分隔）；
 * - 所有缺失或异常字段安全降级为 null，零 `!!`。
 */
object BatteryInfoParser {

    private val ONLINE_LINE_REGEX = Regex("""^([A-Za-z0-9_.-]+/online)\s*[:=\s]\s*([01])\s*$""")
    private val POWERED_LINE_REGEX =
        Regex("""^(AC|USB|Wireless|Dock)\s+powered\s*:\s*(true|false)\s*$""", RegexOption.IGNORE_CASE)
    private val BATTERY_SERVICE_STATUS_REGEX = Regex("""^status\s*:\s*(\d+)\s*$""", RegexOption.IGNORE_CASE)
    private val NUMERIC_UNIT_REGEX = Regex("""^([+-]?\d+(?:[.,]\d+)?)\s*([A-Za-z%℃°℉]*)$""")

    fun parse(rawOutput: String): BatteryTelemetry {
        val normalizedFields = linkedMapOf<String, String>()
        val explicitOnlineSupplies = linkedMapOf<String, Boolean>()
        val poweredSupplies = linkedMapOf<String, Boolean>()
        var androidBatteryStatus: Int? = null

        var upperEqCount = 0
        var lowerEqCount = 0
        var spaceSepCount = 0

        for (rawLine in rawOutput.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue

            val onlineMatch = ONLINE_LINE_REGEX.matchEntire(line)
            if (onlineMatch != null) {
                val supplyName = onlineMatch.groupValues[1].substringBefore("/online")
                val isOnline = onlineMatch.groupValues[2] == "1"
                explicitOnlineSupplies[supplyName] = isOnline
                if (line.contains(' ') && !line.contains(':')) {
                    spaceSepCount++
                } else if (line.contains(':')) {
                    lowerEqCount++
                }
                continue
            }

            val poweredMatch = POWERED_LINE_REGEX.matchEntire(line)
            if (poweredMatch != null) {
                val supplyName = poweredMatch.groupValues[1].lowercase()
                val isPowered = poweredMatch.groupValues[2].equals("true", ignoreCase = true)
                poweredSupplies[supplyName] = isPowered
                continue
            }

            val svcStatusMatch = BATTERY_SERVICE_STATUS_REGEX.matchEntire(line)
            if (svcStatusMatch != null) {
                androidBatteryStatus = svcStatusMatch.groupValues[1].toIntOrNull()
                continue
            }

            val eqIdx = line.indexOf('=')
            if (eqIdx > 0) {
                val rawKey = line.substring(0, eqIdx).trim()
                val rawValue = line.substring(eqIdx + 1).trim()
                if (rawKey.isNotEmpty()) {
                    if (rawKey.any { it.isUpperCase() } && rawKey.none { it.isLowerCase() }) {
                        upperEqCount++
                    } else {
                        lowerEqCount++
                    }
                    // 后出现的同名键覆盖先出现的（例如 ACC verbose 先输出原始 uA/uV，随后输出格式化 A/V/W）
                    normalizedFields[rawKey.lowercase()] = rawValue
                }
                continue
            }

            // 空格分隔格式（v2025.5+: `level 80%`, `status Not charging`, `temp 32℃`）
            val spaceIdx = line.indexOfFirst { it.isWhitespace() }
            if (spaceIdx > 0) {
                val rawKey = line.substring(0, spaceIdx).trim()
                val rawValue = line.substring(spaceIdx + 1).trim()
                if (rawKey.isNotEmpty() && rawKey.all { it.isLetterOrDigit() || it == '_' }) {
                    spaceSepCount++
                    normalizedFields[rawKey.lowercase()] = rawValue
                }
            }
        }

        val generation = detectGeneration(upperEqCount, lowerEqCount, spaceSepCount)

        val capacityPercent = parseCapacity(
            normalizedFields["level"] ?: normalizedFields["capacity"],
        )
        val status = normalizedFields["status"]?.takeIf { it.isNotEmpty() }
        val health = normalizedFields["health"]?.takeIf { it.isNotEmpty() }
        val technology = normalizedFields["technology"]?.takeIf { it.isNotEmpty() }
        val chargeType = normalizedFields["charge_type"]?.takeIf { it.isNotEmpty() }

        val currentMa = parseCurrentToMa(
            normalizedFields["current_now"] ?: normalizedFields["batteryaveragecurrent"],
        )
        val voltageMv = parseVoltageToMv(
            normalizedFields["voltage_now"] ?: normalizedFields["batt_vol"],
        )
        val powerMw = parsePowerToMw(normalizedFields["power_now"])
        val temperatureCelsius = parseTemperatureToCelsius(
            normalizedFields["temp"] ?: normalizedFields["batt_temp"],
        )
        val chargerTempCelsius = parseTemperatureToCelsius(normalizedFields["charger_temp"])
        val cycleCount = parseIntSafe(normalizedFields["cycle_count"])

        val powerSupplyAmps = parsePlainDouble(normalizedFields["power_supply_amps"])
        val powerSupplyVolts = parsePlainDouble(normalizedFields["power_supply_volts"])
        val powerSupplyWatts = parsePlainDouble(normalizedFields["power_supply_watts"])
        val consumedWatts = parsePlainDouble(normalizedFields["consumed_watts"])

        // online 行优先；当 ACC 未输出 `*/online` 行（如 v2023.10.16）时，以 Battery Service `* powered` 标志补充。
        val effectiveOnlineSupplies = if (explicitOnlineSupplies.isNotEmpty()) {
            explicitOnlineSupplies
        } else {
            poweredSupplies
        }

        return BatteryTelemetry(
            capacityPercent = capacityPercent,
            status = status,
            androidBatteryStatus = androidBatteryStatus,
            health = health,
            technology = technology,
            chargeType = chargeType,
            currentMa = currentMa,
            voltageMv = voltageMv,
            powerMw = powerMw,
            temperatureCelsius = temperatureCelsius,
            chargerTempCelsius = chargerTempCelsius,
            cycleCount = cycleCount,
            onlineSupplies = effectiveOnlineSupplies.toMap(),
            poweredSupplies = poweredSupplies.toMap(),
            powerSupplyAmps = powerSupplyAmps,
            powerSupplyVolts = powerSupplyVolts,
            powerSupplyWatts = powerSupplyWatts,
            consumedWatts = consumedWatts,
            formatGeneration = generation,
            rawFields = normalizedFields.toMap(),
        )
    }

    private fun detectGeneration(upperEq: Int, lowerEq: Int, spaceSep: Int): AccInfoGeneration {
        val nonZeroKinds = listOf(upperEq > 0, lowerEq > 0, spaceSep > 0).count { it }
        if (nonZeroKinds == 0) return AccInfoGeneration.UNKNOWN
        if (spaceSep > 0 && upperEq == 0 && lowerEq == 0) return AccInfoGeneration.MODERN_SPACE_SEP
        if (upperEq > 0 && lowerEq == 0 && spaceSep == 0) return AccInfoGeneration.LEGACY_UPPER_EQ
        if (lowerEq > 0 && upperEq == 0 && spaceSep == 0) return AccInfoGeneration.MODERN_LOWER_EQ
        return AccInfoGeneration.MIXED_OR_GENERIC
    }

    internal fun parseCapacity(raw: String?): Int? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val match = NUMERIC_UNIT_REGEX.matchEntire(trimmed) ?: return null
        val numeric = parseDoubleToken(match.groupValues[1]) ?: return null
        val rounded = numeric.roundToInt()
        return rounded.takeIf { it in 0..100 }
    }

    /**
     * 电流统一归一为 mA。
     */
    internal fun parseCurrentToMa(raw: String?): Double? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val match = NUMERIC_UNIT_REGEX.matchEntire(trimmed) ?: return null
        val numberStr = match.groupValues[1]
        val value = parseDoubleToken(numberStr) ?: return null
        val unit = match.groupValues[2]

        return when {
            unit.equals("mA", ignoreCase = true) ||
                unit.equals("milliamps", ignoreCase = true) ||
                unit.equals("milliamp", ignoreCase = true) -> value
            unit.equals("uA", ignoreCase = true) ||
                unit.equals("µA", ignoreCase = true) ||
                unit.equals("microamps", ignoreCase = true) ||
                unit.equals("microamp", ignoreCase = true) -> value / 1000.0
            unit.equals("A", ignoreCase = true) ||
                unit.equals("Amps", ignoreCase = true) ||
                unit.equals("Amp", ignoreCase = true) -> value * 1000.0
            unit.isEmpty() -> {
                val hasFraction = numberStr.contains('.') || numberStr.contains(',')
                val absVal = abs(value)
                when {
                    absVal >= 16000.0 -> value / 1000.0 // raw kernel uA
                    hasFraction || absVal <= 30.0 -> value * 1000.0 // ACC formatted A (e.g. 1.23, -0.45, 0.00)
                    else -> value // mA
                }
            }
            else -> null
        }
    }

    /**
     * 电压统一归一为 mV。
     */
    internal fun parseVoltageToMv(raw: String?): Double? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val match = NUMERIC_UNIT_REGEX.matchEntire(trimmed) ?: return null
        val numberStr = match.groupValues[1]
        val value = parseDoubleToken(numberStr) ?: return null
        val unit = match.groupValues[2]

        return when {
            unit.equals("mV", ignoreCase = true) ||
                unit.equals("millivolts", ignoreCase = true) ||
                unit.equals("millivolt", ignoreCase = true) -> value
            unit.equals("uV", ignoreCase = true) ||
                unit.equals("µV", ignoreCase = true) ||
                unit.equals("microvolts", ignoreCase = true) ||
                unit.equals("microvolt", ignoreCase = true) -> value / 1000.0
            unit.equals("V", ignoreCase = true) ||
                unit.equals("Volts", ignoreCase = true) ||
                unit.equals("Volt", ignoreCase = true) -> value * 1000.0
            unit.isEmpty() -> {
                val absVal = abs(value)
                when {
                    absVal == 0.0 -> 0.0
                    absVal >= 100000.0 -> value / 1000.0 // raw kernel uV (e.g. 4150000)
                    absVal >= 1000.0 -> value // raw mV (e.g. 4150)
                    else -> value * 1000.0 // ACC formatted V (e.g. 4.15)
                }
            }
            else -> null
        }
    }

    /**
     * 功率统一归一为 mW。
     */
    internal fun parsePowerToMw(raw: String?): Double? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val match = NUMERIC_UNIT_REGEX.matchEntire(trimmed) ?: return null
        val value = parseDoubleToken(match.groupValues[1]) ?: return null
        val unit = match.groupValues[2]

        return when {
            unit.equals("mW", ignoreCase = true) ||
                unit.equals("milliwatts", ignoreCase = true) ||
                unit.equals("milliwatt", ignoreCase = true) -> value
            unit.equals("uW", ignoreCase = true) ||
                unit.equals("µW", ignoreCase = true) ||
                unit.equals("microwatts", ignoreCase = true) ||
                unit.equals("microwatt", ignoreCase = true) -> value / 1000.0
            unit.equals("W", ignoreCase = true) ||
                unit.equals("Watts", ignoreCase = true) ||
                unit.equals("Watt", ignoreCase = true) -> value * 1000.0
            unit.isEmpty() -> {
                val absVal = abs(value)
                when {
                    absVal >= 100000.0 -> value / 1000.0 // uW
                    else -> value * 1000.0 // ACC formatted W
                }
            }
            else -> null
        }
    }

    /**
     * 温度统一归一为 °C：
     * - `32℃` / `32.5°C` / `32C` → 直接取值；
     * - `89.6℉` / `89.6°F` → 换算摄氏；
     * - 无单位整数 `320`（十分之一度，绝对值 >= 100）→ `/ 10.0`；
     * - 无单位 `32` / `32.5` → 直接取值。
     */
    internal fun parseTemperatureToCelsius(raw: String?): Double? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val match = NUMERIC_UNIT_REGEX.matchEntire(trimmed) ?: return null
        val numberStr = match.groupValues[1]
        val value = parseDoubleToken(numberStr) ?: return null
        val unit = match.groupValues[2]

        return when {
            unit == "℃" || unit.equals("°C", ignoreCase = true) || unit.equals("C", ignoreCase = true) -> value
            unit == "℉" || unit.equals("°F", ignoreCase = true) || unit.equals("F", ignoreCase = true) -> {
                (value - 32.0) * 5.0 / 9.0
            }
            unit.isEmpty() -> {
                val hasFraction = numberStr.contains('.') || numberStr.contains(',')
                if (!hasFraction && abs(value) >= 100.0) value / 10.0 else value
            }
            else -> null
        }
    }

    private fun parseIntSafe(raw: String?): Int? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return trimmed.toIntOrNull()
    }

    private fun parsePlainDouble(raw: String?): Double? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val match = NUMERIC_UNIT_REGEX.matchEntire(trimmed) ?: return null
        return parseDoubleToken(match.groupValues[1])
    }

    private fun parseDoubleToken(token: String): Double? {
        val normalized = token.replace(',', '.')
        return normalized.toDoubleOrNull()?.takeIf { it.isFinite() }
    }
}
