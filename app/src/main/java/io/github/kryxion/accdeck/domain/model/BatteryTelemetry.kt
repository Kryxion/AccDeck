package io.github.kryxion.accdeck.domain.model

/**
 * ACC `acc -i` 解析后的电池遥测快照。
 * 所有可能在新旧 ACC 或不同内核中缺失的字段均为可空类型（零 !!）。
 */
data class BatteryTelemetry(
    val capacityPercent: Int? = null,
    val status: String? = null,
    val androidBatteryStatus: Int? = null,
    val health: String? = null,
    val technology: String? = null,
    val chargeType: String? = null,
    val currentMa: Double? = null,
    val voltageMv: Double? = null,
    val powerMw: Double? = null,
    val temperatureCelsius: Double? = null,
    val chargerTempCelsius: Double? = null,
    val cycleCount: Int? = null,
    val onlineSupplies: Map<String, Boolean> = emptyMap(),
    val poweredSupplies: Map<String, Boolean> = emptyMap(),
    val powerSupplyAmps: Double? = null,
    val powerSupplyVolts: Double? = null,
    val powerSupplyWatts: Double? = null,
    val consumedWatts: Double? = null,
    val formatGeneration: AccInfoGeneration = AccInfoGeneration.UNKNOWN,
    val rawFields: Map<String, String> = emptyMap(),
) {
    /**
     * 通用外接供电在线判定（ADR-0010）：
     * 优先级：`<supply>/online` 行（或由其补充的 `onlineSupplies`） > Battery Service `* powered` 标志 > `CHARGE_TYPE` 兜底。
     * - 任意 `<supply>/online == 1`（排除 bms）；
     * - 当无 `<supply>/online` 行时，采信 Battery Service 段的 AC/USB/Wireless/Dock powered 标志；
     * - 两者均缺失时，若 `chargeType` 非空且非 `N/A`/`None`/`Unknown` 视为外接在线。
     */
    val isExternalPowerOnline: Boolean
        get() {
            if (onlineSupplies.isNotEmpty()) {
                return onlineSupplies.any { (name, online) ->
                    online && !name.contains("bms", ignoreCase = true)
                }
            }
            if (poweredSupplies.isNotEmpty()) {
                return poweredSupplies.any { (_, powered) -> powered }
            }
            val normalizedType = chargeType?.trim().orEmpty()
            return normalizedType.isNotEmpty() &&
                !normalizedType.equals("N/A", ignoreCase = true) &&
                !normalizedType.equals("None", ignoreCase = true) &&
                !normalizedType.equals("Unknown", ignoreCase = true)
        }

    /**
     * 当前在线的供电口名称列表（用于透明展示判定依据）。
     */
    val activeOnlineSupplies: List<String>
        get() {
            val effective = if (onlineSupplies.isNotEmpty()) onlineSupplies else poweredSupplies
            return effective
                .filter { (name, online) -> online && !name.contains("bms", ignoreCase = true) }
                .keys
                .sorted()
        }
}

/**
 * 识别出的 `acc -i` 输出代际特征。
 */
enum class AccInfoGeneration {
    LEGACY_UPPER_EQ,   // v2021.08 ~ v2023.10: KEY=VALUE
    MODERN_LOWER_EQ,   // v2024.4+: key=value + */online:0|1
    MODERN_SPACE_SEP,  // v2025.5+: key value + level 80% + temp 32℃ + */online 0|1
    MIXED_OR_GENERIC,
    UNKNOWN,
}

/**
 * 开关支持标签（来自 working-switches.log）。
 */
enum class SwitchCapabilityTag {
    IDLE_SUPPORTED, // [i]
    DISCHARGE_ONLY, // [d]
}

/**
 * ACC 在 working-switches.log 中附加的控制类型提示。
 */
enum class SwitchControlHint {
    NONE,
    MAX_CHARGING_CURRENT, // {mcc}
    TEMP_LEVEL,           // {tl}
    MAX_CHARGING_VOLTAGE, // {mcv}
}

/**
 * ACC 已验证有效的充电开关（来自 working-switches.log）。
 */
data class VerifiedSwitch(
    val spec: ChargingSwitchSpec,
    val capability: SwitchCapabilityTag,
    val controlHint: SwitchControlHint = SwitchControlHint.NONE,
    val rawLine: String,
)

/**
 * 设备候选充电开关（来自 `acc -s s:`）。
 */
data class CandidateSwitch(
    val spec: ChargingSwitchSpec,
    val rawLine: String,
)

/**
 * 分组后的充电开关目录。
 */
data class SwitchCatalog(
    val verifiedSwitches: List<VerifiedSwitch>,
    val candidateSwitches: List<CandidateSwitch>,
    val hasWorkingSwitchesLog: Boolean,
)
