package io.github.kryxion.accdeck.domain

import io.github.kryxion.accdeck.domain.model.BatteryTelemetry
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * 仪表盘五态清晰电源语义（ADR-0010）。
 */
enum class PowerSemanticState {
    CHARGING,           // 充电中
    SETTLING,           // 稳定检测中（插电停充未满时间制稳态窗口）
    TRUE_BYPASS_IDLE,   // 旁路供电（真旁路 Idle）
    PAUSED_DISCHARGING, // 暂停充电（电池放电中）
    DISCHARGING,        // 放电中（未插电）
    FULL,               // 已充满
}

/**
 * 时间制 Idle / 真旁路判定参数配置。
 */
data class IdleEvaluatorConfig(
    val windowDurationSeconds: Int = DEFAULT_WINDOW_SECONDS,
    val idleCurrentThresholdMa: Double = DEFAULT_IDLE_THRESHOLD_MA,
    val verifyCurrentWindow: Boolean = true,
    val pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
    val maxSampleGapMs: Long = DEFAULT_MAX_SAMPLE_GAP_MS,
) {
    init {
        require(windowDurationSeconds in MIN_WINDOW_SECONDS..MAX_WINDOW_SECONDS) {
            "windowDurationSeconds must be in $MIN_WINDOW_SECONDS..$MAX_WINDOW_SECONDS"
        }
        require(idleCurrentThresholdMa >= 0.0 && idleCurrentThresholdMa.isFinite()) {
            "idleCurrentThresholdMa must be non-negative finite number"
        }
        require(pollIntervalMs > 0L) { "pollIntervalMs must be positive" }
        require(maxSampleGapMs >= pollIntervalMs) { "maxSampleGapMs must be >= pollIntervalMs" }
    }

    val windowDurationMs: Long
        get() = windowDurationSeconds * 1000L

    companion object {
        const val MIN_WINDOW_SECONDS = 15
        const val MAX_WINDOW_SECONDS = 60
        const val DEFAULT_WINDOW_SECONDS = 30
        const val DEFAULT_IDLE_THRESHOLD_MA = 50.0
        const val DEFAULT_POLL_INTERVAL_MS = 2_000L
        const val DEFAULT_MAX_SAMPLE_GAP_MS = 10_000L
    }
}

/**
 * 单次判定输出，包含清晰语义状态、过渡态剩余倒计时与透明判定依据。
 */
data class IdleEvaluation(
    val state: PowerSemanticState,
    val accStatus: String?,
    val isExternalPowerOnline: Boolean,
    val activeOnlineSupplies: List<String>,
    val elapsedSettlingSeconds: Int,
    val remainingSettlingSeconds: Int,
    val steadyAbsCurrentMa: Double?,
    val thresholdMa: Double,
    val windowDurationSeconds: Int,
    val currentVerificationEnabled: Boolean,
    val evidenceSummary: String,
)

/**
 * 通用时间制真旁路 / Idle 状态机判定器（ADR-0010）：
 * - 输入为前台默认 2 秒轮询的 `BatteryTelemetry` + 单调时间戳 `timestampMs`；
 * - 外接供电在线采用任意 `<supply>/online == 1` 或非空 `charge_type`，不写死 `usb/online`；
 * - 进入插电停充态后启动时间制稳态窗口（默认 30 秒，可配 15–60 秒），越过 PMIC 8–12s 电流衰减期：
 *   - 窗口未满输出 `SETTLING`（「稳定检测中」+ 剩余秒数），绝不抢跑误报；
 *   - 满窗口后取后半段稳态绝对电流均值 `|I_steady|` 与可配阈值（默认 50 mA）复核；
 * - 支持用户切换为关闭前端电流复核（仅以 ACC 原始状态为准）。
 */
class IdleBypassEvaluator(
    initialConfig: IdleEvaluatorConfig = IdleEvaluatorConfig(),
) {

    private data class CurrentSample(
        val timestampMs: Long,
        val absCurrentMa: Double,
    )

    private var config: IdleEvaluatorConfig = initialConfig
    private var settlingStartMs: Long? = null
    private var lastSampleTimestampMs: Long? = null
    private var consecutiveLowCurrentChargingPolls: Int = 0
    private val samples = ArrayDeque<CurrentSample>()

    fun updateConfig(newConfig: IdleEvaluatorConfig) {
        if (config != newConfig) {
            config = newConfig
            reset()
        }
    }

    fun reset() {
        settlingStartMs = null
        lastSampleTimestampMs = null
        consecutiveLowCurrentChargingPolls = 0
        samples.clear()
    }

    fun evaluate(telemetry: BatteryTelemetry, timestampMs: Long): IdleEvaluation {
        val online = telemetry.isExternalPowerOnline
        val supplies = telemetry.activeOnlineSupplies
        val accStatus = telemetry.status
        val normalizedStatus = accStatus?.trim()?.lowercase(Locale.US).orEmpty()

        // 1. 未插电：立即重置稳态窗口并判为放电中
        if (!online) {
            reset()
            return IdleEvaluation(
                state = PowerSemanticState.DISCHARGING,
                accStatus = accStatus,
                isExternalPowerOnline = false,
                activeOnlineSupplies = emptyList(),
                elapsedSettlingSeconds = 0,
                remainingSettlingSeconds = 0,
                steadyAbsCurrentMa = telemetry.currentMa?.let { abs(it) },
                thresholdMa = config.idleCurrentThresholdMa,
                windowDurationSeconds = config.windowDurationSeconds,
                currentVerificationEnabled = config.verifyCurrentWindow,
                evidenceSummary = buildEvidence(
                    accStatus = accStatus,
                    online = false,
                    supplies = emptyList(),
                    detail = "未检测到外接供电在线",
                ),
            )
        }

        // 2. 主动充电判定：
        // - 兼容 ACC batt_status_workaround=true + idle_threshold(默认40mA) 的瞬态/多帧误报：
        //   部分机型（如 bq28z610）电量计 5~6s 才刷新一帧，真旁路(sw=0) 期间一次 -58mA/-100mA 会连续占 3~6 轮 2s 轮询，
        //   导致 ACC 连续输出 STATUS=Charging，但 Android BatteryService(raw kernel status) 全程报 status=3(Discharging)/4(Not charging)。
        //   当启用电流复核且 BatteryService 明确为非充电态(3/4)时，绝不因 ACC 的 STATUS=Charging 重置 30s 窗口，
        //   而是交由 30s 稳态电流均值诚实判定真旁路(Idle)或持续掉电(PAUSED_DISCHARGING)。
        // - 反之，当 BatteryService 明确报 status=2(Charging) 时（如弱 USB 亮屏充电被 ACC 标为 Discharging），直接判为 CHARGING。
        val androidSaysNotCharging = telemetry.androidBatteryStatus == ANDROID_STATUS_DISCHARGING ||
            telemetry.androidBatteryStatus == ANDROID_STATUS_NOT_CHARGING
        val androidSaysCharging = telemetry.androidBatteryStatus == ANDROID_STATUS_CHARGING

        if (config.verifyCurrentWindow && androidSaysCharging && normalizedStatus != "full") {
            reset()
            val curText = telemetry.currentMa?.let { formatMa(abs(it)) }
            return IdleEvaluation(
                state = PowerSemanticState.CHARGING,
                accStatus = accStatus,
                isExternalPowerOnline = true,
                activeOnlineSupplies = supplies,
                elapsedSettlingSeconds = 0,
                remainingSettlingSeconds = 0,
                steadyAbsCurrentMa = telemetry.currentMa?.let { abs(it) },
                thresholdMa = config.idleCurrentThresholdMa,
                windowDurationSeconds = config.windowDurationSeconds,
                currentVerificationEnabled = true,
                evidenceSummary = buildEvidence(
                    accStatus = accStatus,
                    online = true,
                    supplies = supplies,
                    detail = curText?.let { "充电电流 $it" } ?: "主动充电中",
                ),
            )
        }

        if (normalizedStatus == "charging") {
            val latestAbsMa = telemetry.currentMa?.takeIf { it.isFinite() }?.let { abs(it) }
            val activeChargingThresholdMa = max(config.idleCurrentThresholdMa * 2.0, MIN_ACTIVE_CHARGING_MA)
            val suppressByAndroidNotCharging = config.verifyCurrentWindow && androidSaysNotCharging
            val isLowCurrentGlitch = config.verifyCurrentWindow &&
                !suppressByAndroidNotCharging &&
                latestAbsMa != null &&
                latestAbsMa <= activeChargingThresholdMa &&
                settlingStartMs != null

            if (suppressByAndroidNotCharging) {
                // BatteryService 明确非充电态(3/4)：不重置 30s 窗口，落入下方稳态窗口由真实电流均值裁决
                consecutiveLowCurrentChargingPolls = 0
            } else if (isLowCurrentGlitch) {
                consecutiveLowCurrentChargingPolls += 1
                if (consecutiveLowCurrentChargingPolls >= LOW_CURRENT_CHARGING_CONFIRM_POLLS) {
                    reset()
                    val curText = formatMa(latestAbsMa)
                    return IdleEvaluation(
                        state = PowerSemanticState.CHARGING,
                        accStatus = accStatus,
                        isExternalPowerOnline = true,
                        activeOnlineSupplies = supplies,
                        elapsedSettlingSeconds = 0,
                        remainingSettlingSeconds = 0,
                        steadyAbsCurrentMa = latestAbsMa,
                        thresholdMa = config.idleCurrentThresholdMa,
                        windowDurationSeconds = config.windowDurationSeconds,
                        currentVerificationEnabled = true,
                        evidenceSummary = buildEvidence(
                            accStatus = accStatus,
                            online = true,
                            supplies = supplies,
                            detail = "持续微流充电 $curText",
                        ),
                    )
                }
                // 未达连续确认次数：视为 ACC idle_discharging 瞬态毛刺，落入下方插电停充稳态窗口继续评估
            } else {
                reset()
                val curText = telemetry.currentMa?.let { formatMa(abs(it)) }
                return IdleEvaluation(
                    state = PowerSemanticState.CHARGING,
                    accStatus = accStatus,
                    isExternalPowerOnline = true,
                    activeOnlineSupplies = supplies,
                    elapsedSettlingSeconds = 0,
                    remainingSettlingSeconds = 0,
                    steadyAbsCurrentMa = telemetry.currentMa?.let { abs(it) },
                    thresholdMa = config.idleCurrentThresholdMa,
                    windowDurationSeconds = config.windowDurationSeconds,
                    currentVerificationEnabled = config.verifyCurrentWindow,
                    evidenceSummary = buildEvidence(
                        accStatus = accStatus,
                        online = true,
                        supplies = supplies,
                        detail = curText?.let { "充电电流 $it" } ?: "主动充电中",
                    ),
                )
            }
        } else {
            consecutiveLowCurrentChargingPolls = 0
        }

        // 3. 已充满（status == Full）
        if (normalizedStatus == "full") {
            reset()
            val curText = telemetry.currentMa?.let { formatMa(abs(it)) }
            return IdleEvaluation(
                state = PowerSemanticState.FULL,
                accStatus = accStatus,
                isExternalPowerOnline = true,
                activeOnlineSupplies = supplies,
                elapsedSettlingSeconds = 0,
                remainingSettlingSeconds = 0,
                steadyAbsCurrentMa = telemetry.currentMa?.let { abs(it) },
                thresholdMa = config.idleCurrentThresholdMa,
                windowDurationSeconds = config.windowDurationSeconds,
                currentVerificationEnabled = config.verifyCurrentWindow,
                evidenceSummary = buildEvidence(
                    accStatus = accStatus,
                    online = true,
                    supplies = supplies,
                    detail = curText?.let { "电池已充满 · 当前电流 $it" } ?: "电池已充满",
                ),
            )
        }

        // 4. 插电停充态（Idle / Not charging / Discharging / 其他非 Charging 态）
        if (!config.verifyCurrentWindow) {
            reset()
            val rawState = if (isAccIdleLikeStatus(normalizedStatus)) {
                PowerSemanticState.TRUE_BYPASS_IDLE
            } else {
                PowerSemanticState.PAUSED_DISCHARGING
            }
            return IdleEvaluation(
                state = rawState,
                accStatus = accStatus,
                isExternalPowerOnline = true,
                activeOnlineSupplies = supplies,
                elapsedSettlingSeconds = 0,
                remainingSettlingSeconds = 0,
                steadyAbsCurrentMa = telemetry.currentMa?.let { abs(it) },
                thresholdMa = config.idleCurrentThresholdMa,
                windowDurationSeconds = config.windowDurationSeconds,
                currentVerificationEnabled = false,
                evidenceSummary = buildEvidence(
                    accStatus = accStatus,
                    online = true,
                    supplies = supplies,
                    detail = "已关闭前端电流复核，仅以 ACC 原始状态为准",
                ),
            )
        }

        // 检查样本间隔连续性：若时间回退或断档超过 maxSampleGapMs，重新开启时间窗口
        val prevTs = lastSampleTimestampMs
        if (prevTs != null && (timestampMs < prevTs || (timestampMs - prevTs) > config.maxSampleGapMs)) {
            reset()
        }

        val startMs = settlingStartMs ?: timestampMs.also { settlingStartMs = it }
        lastSampleTimestampMs = timestampMs

        telemetry.currentMa?.takeIf { it.isFinite() }?.let { current ->
            samples.addLast(CurrentSample(timestampMs = timestampMs, absCurrentMa = abs(current)))
        }

        // 仅保留最近窗口时长内的样本
        val windowCutoff = timestampMs - config.windowDurationMs
        while (samples.isNotEmpty() && samples.first().timestampMs < windowCutoff) {
            samples.removeFirst()
        }

        val elapsedMs = (timestampMs - startMs).coerceAtLeast(0L)
        val elapsedSec = (elapsedMs / 1000L).toInt()
        val windowMs = config.windowDurationMs

        if (elapsedMs < windowMs) {
            val remainingSec = ceil((windowMs - elapsedMs) / 1000.0).toInt().coerceAtLeast(1)
            val latestAbs = telemetry.currentMa?.let { abs(it) }
            val currentInfo = latestAbs?.let { "当前 |I|=${formatMa(it)}" } ?: "等待电流读数"
            return IdleEvaluation(
                state = PowerSemanticState.SETTLING,
                accStatus = accStatus,
                isExternalPowerOnline = true,
                activeOnlineSupplies = supplies,
                elapsedSettlingSeconds = elapsedSec,
                remainingSettlingSeconds = remainingSec,
                steadyAbsCurrentMa = latestAbs,
                thresholdMa = config.idleCurrentThresholdMa,
                windowDurationSeconds = config.windowDurationSeconds,
                currentVerificationEnabled = true,
                evidenceSummary = buildEvidence(
                    accStatus = accStatus,
                    online = true,
                    supplies = supplies,
                    detail = "稳定检测中（剩余 ${remainingSec}s · $currentInfo）",
                ),
            )
        }

        // 满稳态窗口：取窗口后半段稳态样本计算平均绝对电流，避免被前 8–12s PMIC 衰减尖峰拉偏
        val tailSpanMs = max(windowMs / 2L, MIN_STEADY_TAIL_MS)
        val tailCutoff = timestampMs - tailSpanMs
        val steadySamples = samples.filter { it.timestampMs >= tailCutoff }
        val effectiveSamples = steadySamples.ifEmpty { samples.toList() }

        if (effectiveSamples.isEmpty()) {
            val fallbackState = if (isAccIdleLikeStatus(normalizedStatus)) {
                PowerSemanticState.TRUE_BYPASS_IDLE
            } else {
                PowerSemanticState.PAUSED_DISCHARGING
            }
            return IdleEvaluation(
                state = fallbackState,
                accStatus = accStatus,
                isExternalPowerOnline = true,
                activeOnlineSupplies = supplies,
                elapsedSettlingSeconds = config.windowDurationSeconds,
                remainingSettlingSeconds = 0,
                steadyAbsCurrentMa = null,
                thresholdMa = config.idleCurrentThresholdMa,
                windowDurationSeconds = config.windowDurationSeconds,
                currentVerificationEnabled = true,
                evidenceSummary = buildEvidence(
                    accStatus = accStatus,
                    online = true,
                    supplies = supplies,
                    detail = "${config.windowDurationSeconds}s 窗口无电流读数，回退 ACC 状态",
                ),
            )
        }

        val steadyAbsMa = effectiveSamples.map { it.absCurrentMa }.average()
        val isTrueBypass = steadyAbsMa <= config.idleCurrentThresholdMa

        val finalState = if (isTrueBypass) {
            PowerSemanticState.TRUE_BYPASS_IDLE
        } else {
            PowerSemanticState.PAUSED_DISCHARGING
        }

        val comparator = if (isTrueBypass) "≤" else ">"
        val detail = "${config.windowDurationSeconds}s 稳态净电流 ${formatMa(steadyAbsMa)} $comparator ${formatMa(config.idleCurrentThresholdMa)}"

        return IdleEvaluation(
            state = finalState,
            accStatus = accStatus,
            isExternalPowerOnline = true,
            activeOnlineSupplies = supplies,
            elapsedSettlingSeconds = config.windowDurationSeconds,
            remainingSettlingSeconds = 0,
            steadyAbsCurrentMa = steadyAbsMa,
            thresholdMa = config.idleCurrentThresholdMa,
            windowDurationSeconds = config.windowDurationSeconds,
            currentVerificationEnabled = true,
            evidenceSummary = buildEvidence(
                accStatus = accStatus,
                online = true,
                supplies = supplies,
                detail = detail,
            ),
        )
    }

    private fun isAccIdleLikeStatus(normalizedStatus: String): Boolean =
        normalizedStatus == "idle" || normalizedStatus == "not charging"

    private fun buildEvidence(
        accStatus: String?,
        online: Boolean,
        supplies: List<String>,
        detail: String,
    ): String {
        val statusPart = "ACC: ${accStatus ?: "Unknown"}"
        val supplyPart = when {
            !online -> "未插电"
            supplies.isNotEmpty() -> "外接在线(${supplies.joinToString("/")})"
            else -> "外接在线"
        }
        return "$statusPart · $supplyPart · $detail"
    }

    private fun formatMa(ma: Double): String =
        String.format(Locale.US, "%.1f mA", ma)

    companion object {
        private const val MIN_STEADY_TAIL_MS = 6_000L
        private const val MIN_ACTIVE_CHARGING_MA = 150.0
        private const val LOW_CURRENT_CHARGING_CONFIRM_POLLS = 6
        private const val ANDROID_STATUS_CHARGING = 2
        private const val ANDROID_STATUS_DISCHARGING = 3
        private const val ANDROID_STATUS_NOT_CHARGING = 4
    }
}
