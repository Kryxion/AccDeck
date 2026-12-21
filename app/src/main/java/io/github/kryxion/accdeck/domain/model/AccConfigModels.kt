package io.github.kryxion.accdeck.domain.model

import kotlinx.serialization.Serializable

/**
 * 已探测到的 ACC 版本信息。
 * 最低支持版本为 v2021.08（versionCode >= 202108000）。
 */
data class AccVersion(
    val versionName: String,
    val versionCode: Int,
) : Comparable<AccVersion> {

    val isSupported: Boolean
        get() = versionCode >= MIN_SUPPORTED_VERSION_CODE

    override fun compareTo(other: AccVersion): Int = versionCode.compareTo(other.versionCode)

    companion object {
        const val MIN_SUPPORTED_VERSION_CODE = 202108000
        const val MIN_SUPPORTED_VERSION_LABEL = "v2021.08"
    }
}

/**
 * 探测到的 ACC 安装入口信息。
 */
data class AccInstallation(
    val binaryPath: String,
    val version: AccVersion,
    val accaBinaryPath: String? = null,
    val configPath: String = DEFAULT_CONFIG_PATH,
    val dataDir: String = DEFAULT_DATA_DIR,
    val workingSwitchesLogPath: String = DEFAULT_WORKING_SWITCHES_LOG_PATH,
) {
    companion object {
        const val DEFAULT_DATA_DIR = "/data/adb/vr25/acc-data"
        const val DEFAULT_CONFIG_PATH = "$DEFAULT_DATA_DIR/config.txt"
        const val DEFAULT_WORKING_SWITCHES_LOG_PATH = "$DEFAULT_DATA_DIR/logs/working-switches.log"
        const val DEFAULT_MIRROR_BACKUP_DIR = "$DEFAULT_DATA_DIR/accdeck-backups"
    }
}

/**
 * AccLocator 探测结果。
 */
sealed interface AccLocateResult {
    data class Found(val installation: AccInstallation) : AccLocateResult
    data object RootUnavailable : AccLocateResult
    data class NotInstalled(val checkedCandidates: List<String>) : AccLocateResult
    data class UnsupportedVersion(
        val binaryPath: String,
        val version: AccVersion,
        val minSupportedCode: Int = AccVersion.MIN_SUPPORTED_VERSION_CODE,
    ) : AccLocateResult

    data class VersionParseError(
        val binaryPath: String,
        val rawOutput: String,
    ) : AccLocateResult
}

/**
 * 充电开关单组三元组：<节点路径> <ON值> <OFF值>。
 */
@Serializable
data class SwitchTriplet(
    val controlFile: String,
    val onValue: String,
    val offValue: String,
) {
    fun toAccTokenString(): String = "$controlFile $onValue $offValue"
}

/**
 * 结构化充电开关配置（支持单开关、多组组合开关及独立 `--` 锁定标志）。
 */
@Serializable
data class ChargingSwitchSpec(
    val triplets: List<SwitchTriplet> = emptyList(),
    val isLocked: Boolean = false,
) {
    val isAuto: Boolean
        get() = triplets.isEmpty()

    val isCombination: Boolean
        get() = triplets.size > 1

    fun toRawSwitchExpression(): String =
        triplets.joinToString(" ") { it.toAccTokenString() }

    fun toAccConfigValue(): String {
        if (triplets.isEmpty()) return ""
        val base = toRawSwitchExpression()
        return if (isLocked) "$base --" else base
    }
}

/**
 * apply_on_boot / apply_on_plug 的结构化规则条目：<path>::<value>[::<defaultValue>]。
 */
@Serializable
data class ApplyRule(
    val controlFile: String,
    val value: String,
    val defaultValue: String? = null,
) {
    fun toAccToken(): String = buildString {
        append(controlFile)
        append("::")
        append(value)
        if (!defaultValue.isNullOrEmpty()) {
            append("::")
            append(defaultValue)
        }
    }
}

/**
 * batt_status_override 白名单枚举（ADR-0008：禁止自由 Shell 表达式输入）。
 */
@Serializable
enum class BattStatusOverride(val accValue: String) {
    NONE(""),
    IDLE("Idle"),
    DISCHARGING("Discharging");

    companion object {
        fun fromAccValueOrNull(raw: String): BattStatusOverride? = when (raw.trim()) {
            "" -> NONE
            "Idle" -> IDLE
            "Discharging" -> DISCHARGING
            else -> null
        }
    }
}

/**
 * prioritize_batt_idle_mode 在 ACC 2024/2025+ 支持 true / false / no 三态。
 */
@Serializable
enum class IdleModePriority(val accValue: String) {
    TRUE("true"),
    FALSE("false"),
    NO("no");

    companion object {
        fun fromAccValue(raw: String?): IdleModePriority = when (raw?.trim()?.lowercase()) {
            "true" -> TRUE
            "no" -> NO
            else -> FALSE
        }
    }
}

/**
 * ACC 能力矩阵：由解析器结合版本与字段特征输出，供 UI 动态显隐与写入层裁剪。
 */
data class AccCapabilities(
    val supportsResumeTemp: Boolean = false,
    val usesLegacyMaxTempPause: Boolean = false,
    val supportsAllowIdleAbovePcap: Boolean = false,
    val supportsOffMid: Boolean = false,
    val supportsBattStatusWorkaround: Boolean = false,
    val supportsBattStatusOverride: Boolean = false,
    val supportsIdleApps: Boolean = false,
    val supportsTempLevel: Boolean = false,
    val supportsForceOff: Boolean = false,
    val supportsRebootResume: Boolean = false,
    val supportsCapacityMask: Boolean = false,
    val supportsResetBattStatsOnPlug: Boolean = false,
    val supportsPrioritizeIdleNoOption: Boolean = false,
)

/**
 * 解析后的 ACC 配置快照。
 * 未知字段与 `:` 自定义规则行原样保留，绝不丢弃。
 */
data class AccConfigSnapshot(
    val accVersionCode: Int? = null,
    val shutdownCapacity: Int? = null,
    val cooldownCapacity: Int? = null,
    val resumeCapacity: Int? = null,
    val pauseCapacity: Int? = null,
    val capacityMask: Boolean? = null,
    val cooldownTemp: Int? = null,
    val maxTemp: Int? = null,
    val resumeTemp: Int? = null,
    val maxTempPauseSeconds: Int? = null,
    val shutdownTemp: Int? = null,
    val cooldownChargeSeconds: Int? = null,
    val cooldownPauseSeconds: Int? = null,
    val cooldownCurrentMa: Int? = null,
    val maxChargingCurrentMa: Int? = null,
    val maxChargingVoltageMv: Int? = null,
    val chargingSwitch: ChargingSwitchSpec = ChargingSwitchSpec(),
    val prioritizeBattIdleMode: IdleModePriority = IdleModePriority.FALSE,
    val allowIdleAbovePcap: Boolean? = null,
    val battStatusWorkaround: Boolean? = null,
    val battStatusOverride: BattStatusOverride = BattStatusOverride.NONE,
    val rawBattStatusOverride: String? = null,
    val offMid: Boolean? = null,
    val forceOff: Boolean? = null,
    val rebootResume: Boolean? = null,
    val currentWorkaround: Boolean? = null,
    val tempLevel: Int? = null,
    val ampFactor: Int? = null,
    val voltFactor: Int? = null,
    val resetBattStatsOnPause: Boolean = false,
    val resetBattStatsOnUnplug: Boolean = false,
    val resetBattStatsOnPlug: Boolean? = null,
    val applyOnBoot: List<ApplyRule> = emptyList(),
    val applyOnBootExit: Boolean = false,
    val applyOnPlug: List<ApplyRule> = emptyList(),
    val rawApplyOnBoot: String = "",
    val rawApplyOnPlug: String = "",
    val idleApps: List<String> = emptyList(),
    val language: String? = null,
    val capabilities: AccCapabilities = AccCapabilities(),
    val unknownFields: Map<String, String> = emptyMap(),
    val rawCustomLines: List<String> = emptyList(),
)

/**
 * 可序列化、可写入 ACC 的配置补丁/情景内容（不涉及未知脚本字段）。
 */
@Serializable
data class AccConfigPatch(
    val shutdownCapacity: Int? = null,
    val cooldownCapacity: Int? = null,
    val resumeCapacity: Int? = null,
    val pauseCapacity: Int? = null,
    val capacityMask: Boolean? = null,
    val cooldownTemp: Int? = null,
    val maxTemp: Int? = null,
    val resumeTemp: Int? = null,
    val maxTempPauseSeconds: Int? = null,
    val shutdownTemp: Int? = null,
    val cooldownChargeSeconds: Int? = null,
    val cooldownPauseSeconds: Int? = null,
    val clearCooldownRatio: Boolean = false,
    val cooldownCurrentMa: Int? = null,
    val maxChargingCurrentMa: Int? = null,
    val clearMaxChargingCurrent: Boolean = false,
    val maxChargingVoltageMv: Int? = null,
    val clearMaxChargingVoltage: Boolean = false,
    val chargingSwitch: ChargingSwitchSpec? = null,
    val prioritizeBattIdleMode: IdleModePriority? = null,
    val allowIdleAbovePcap: Boolean? = null,
    val battStatusWorkaround: Boolean? = null,
    val battStatusOverride: BattStatusOverride? = null,
    val offMid: Boolean? = null,
    val forceOff: Boolean? = null,
    val rebootResume: Boolean? = null,
    val currentWorkaround: Boolean? = null,
    val tempLevel: Int? = null,
    val resetBattStatsOnPause: Boolean? = null,
    val resetBattStatsOnUnplug: Boolean? = null,
    val resetBattStatsOnPlug: Boolean? = null,
    val applyOnBoot: List<ApplyRule>? = null,
    val applyOnBootExit: Boolean = false,
    val applyOnPlug: List<ApplyRule>? = null,
)
