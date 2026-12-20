package io.github.kryxion.accdeck.domain

import io.github.kryxion.accdeck.data.acc.AccInputValidationException
import io.github.kryxion.accdeck.data.acc.AccInputValidator
import io.github.kryxion.accdeck.domain.model.AccConfigPatch
import io.github.kryxion.accdeck.domain.model.AccConfigSnapshot

/**
 * 配置约束违例项，对齐 VR-25/acc `write-config.sh` 钳位逻辑与安全范围。
 */
data class ConfigValidationError(
    val code: ConfigValidationCode,
    val field: String,
    val message: String,
)

enum class ConfigValidationCode {
    RESUME_CAPACITY_NOT_LESS_THAN_PAUSE,
    SHUTDOWN_CAPACITY_INVALID,
    COOLDOWN_CAPACITY_INVALID,
    RESUME_TEMP_NOT_LESS_THAN_MAX,
    TEMP_HYSTERESIS_EXCEEDS_10C,
    COOLDOWN_TEMP_EXCEEDS_MAX,
    SHUTDOWN_TEMP_BELOW_MAX,
    COOLDOWN_RATIO_INCOMPLETE,
    OUT_OF_RANGE,
    INPUT_SECURITY_VIOLATION,
}

data class ConfigValidationResult(
    val errors: List<ConfigValidationError> = emptyList(),
) {
    val isValid: Boolean
        get() = errors.isEmpty()
}

/**
 * 显式对齐 `VR-25/acc/install/write-config.sh` 钳位约束的配置校验器（ADR-0004、R3）：
 * - `resume_capacity < pause_capacity`（否则 ACC 会静默钳位 `rc = pc - 5`）
 * - `resume_temp < max_temp` 且 `max_temp - resume_temp <= 10`（否则 ACC 会静默钳位 `rt = mt - 1`）
 * - 常规边界与安全白名单校验
 */
object ConfigValidator {

    const val MAX_TEMP_RESUME_DELTA_C = 10

    fun validate(
        patch: AccConfigPatch,
        current: AccConfigSnapshot? = null,
    ): ConfigValidationResult {
        val errors = mutableListOf<ConfigValidationError>()

        val sc = patch.shutdownCapacity ?: current?.shutdownCapacity
        val cc = patch.cooldownCapacity ?: current?.cooldownCapacity
        val rc = patch.resumeCapacity ?: current?.resumeCapacity
        val pc = patch.pauseCapacity ?: current?.pauseCapacity

        if (sc != null && sc !in 0..95) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.OUT_OF_RANGE,
                field = "shutdown_capacity",
                message = "关机电量必须在 0..95 范围内（当前 $sc）",
            )
        }
        if (cc != null && cc !in 0..101) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.COOLDOWN_CAPACITY_INVALID,
                field = "cooldown_capacity",
                message = "冷却起始电量必须在 0..101 范围内（101 表示禁用，当前 $cc）",
            )
        }
        if (rc != null && rc !in 1..99) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.OUT_OF_RANGE,
                field = "resume_capacity",
                message = "恢复充电电量必须在 1..99 范围内（当前 $rc）",
            )
        }
        if (pc != null && pc !in 2..100) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.OUT_OF_RANGE,
                field = "pause_capacity",
                message = "停充电量必须在 2..100 范围内（当前 $pc）",
            )
        }
        if (rc != null && pc != null && rc >= pc) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.RESUME_CAPACITY_NOT_LESS_THAN_PAUSE,
                field = "resume_capacity",
                message = "恢复电量 ($rc%) 必须严格小于停充电量 ($pc%)，否则 ACC 将自动钳位至 ${(pc - 5).coerceAtLeast(1)}%",
            )
        }
        if (sc != null && rc != null && sc >= rc) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.SHUTDOWN_CAPACITY_INVALID,
                field = "shutdown_capacity",
                message = "关机电量 ($sc%) 必须小于恢复电量 ($rc%)",
            )
        }

        val ct = patch.cooldownTemp ?: current?.cooldownTemp
        val mt = patch.maxTemp ?: current?.maxTemp
        val rt = patch.resumeTemp ?: current?.resumeTemp
        val st = patch.shutdownTemp ?: current?.shutdownTemp
        val mtp = patch.maxTempPauseSeconds ?: current?.maxTempPauseSeconds

        if (ct != null && ct !in 15..90) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.OUT_OF_RANGE,
                field = "cooldown_temp",
                message = "冷却温度必须在 15..90℃ 范围内（当前 $ct）",
            )
        }
        if (mt != null && mt !in 20..95) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.OUT_OF_RANGE,
                field = "max_temp",
                message = "最高停充温度必须在 20..95℃ 范围内（当前 $mt）",
            )
        }
        if (rt != null && rt !in 15..94) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.OUT_OF_RANGE,
                field = "resume_temp",
                message = "恢复充电温度必须在 15..94℃ 范围内（当前 $rt）",
            )
        }
        if (st != null && st !in 35..95) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.OUT_OF_RANGE,
                field = "shutdown_temp",
                message = "关机温度必须在 35..95℃ 范围内（当前 $st）",
            )
        }
        if (mtp != null && mtp !in 10..600) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.OUT_OF_RANGE,
                field = "max_temp_pause",
                message = "旧版高温暂停秒数必须在 10..600 秒范围内（当前 $mtp）",
            )
        }

        // write-config.sh 核心温度钳位规则：rt < mt 且 mt - rt <= 10
        val shouldCheckResumeTemp = patch.resumeTemp != null ||
            patch.maxTemp != null && (current?.capabilities?.supportsResumeTemp != false)
        if (shouldCheckResumeTemp && mt != null && rt != null) {
            if (rt >= mt) {
                errors += ConfigValidationError(
                    code = ConfigValidationCode.RESUME_TEMP_NOT_LESS_THAN_MAX,
                    field = "resume_temp",
                    message = "恢复温度 ($rt℃) 必须严格小于最高温度 ($mt℃)，否则 ACC 将静默钳位至 ${mt - 1}℃",
                )
            } else if ((mt - rt) > MAX_TEMP_RESUME_DELTA_C) {
                errors += ConfigValidationError(
                    code = ConfigValidationCode.TEMP_HYSTERESIS_EXCEEDS_10C,
                    field = "resume_temp",
                    message = "最高温度与恢复温度差值 ($mt - $rt = ${mt - rt}℃) 不可超过 10℃，否则 ACC 将静默钳位至 ${mt - 1}℃",
                )
            }
        }

        if (ct != null && mt != null && ct > mt) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.COOLDOWN_TEMP_EXCEEDS_MAX,
                field = "cooldown_temp",
                message = "冷却温度 ($ct℃) 不可高于最高温度 ($mt℃)",
            )
        }
        if (mt != null && st != null && st < mt) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.SHUTDOWN_TEMP_BELOW_MAX,
                field = "shutdown_temp",
                message = "关机温度 ($st℃) 不可低于最高温度 ($mt℃)",
            )
        }

        // 冷却循环：充/停秒数须同时有效或同时清空
        if (!patch.clearCooldownRatio) {
            val effectiveCharge = patch.cooldownChargeSeconds ?: current?.cooldownChargeSeconds
            val effectivePause = patch.cooldownPauseSeconds ?: current?.cooldownPauseSeconds
            val touchingRatio = patch.cooldownChargeSeconds != null || patch.cooldownPauseSeconds != null
            if (touchingRatio) {
                if (effectiveCharge == null || effectivePause == null || effectiveCharge <= 0 || effectivePause <= 0) {
                    errors += ConfigValidationError(
                        code = ConfigValidationCode.COOLDOWN_RATIO_INCOMPLETE,
                        field = "cooldown_ratio",
                        message = "冷却充电秒数与暂停秒数必须成对设置为正整数",
                    )
                }
            }
        }

        if (!patch.clearMaxChargingCurrent && patch.maxChargingCurrentMa != null &&
            patch.maxChargingCurrentMa !in 50..30000
        ) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.OUT_OF_RANGE,
                field = "max_charging_current",
                message = "最大充电电流必须在 50..30000 mA 范围内",
            )
        }
        if (!patch.clearMaxChargingVoltage && patch.maxChargingVoltageMv != null &&
            patch.maxChargingVoltageMv !in 3500..5000
        ) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.OUT_OF_RANGE,
                field = "max_charging_voltage",
                message = "最大充电电压必须在 3500..5000 mV 范围内",
            )
        }
        if (patch.tempLevel != null && patch.tempLevel !in 0..100) {
            errors += ConfigValidationError(
                code = ConfigValidationCode.OUT_OF_RANGE,
                field = "temp_level",
                message = "温控档位必须在 0..100 范围内",
            )
        }

        // 白名单安全校验（充电开关、apply_on_boot、apply_on_plug、batt_status_override）
        patch.chargingSwitch?.let { spec ->
            try {
                AccInputValidator.validateChargingSwitch(spec)
            } catch (e: AccInputValidationException) {
                errors += ConfigValidationError(
                    code = ConfigValidationCode.INPUT_SECURITY_VIOLATION,
                    field = "charging_switch",
                    message = e.message ?: "充电开关参数未通过安全白名单校验",
                )
            }
        }
        patch.applyOnBoot?.forEach { rule ->
            try {
                AccInputValidator.validateApplyRule(rule)
            } catch (e: AccInputValidationException) {
                errors += ConfigValidationError(
                    code = ConfigValidationCode.INPUT_SECURITY_VIOLATION,
                    field = "apply_on_boot",
                    message = e.message ?: "apply_on_boot 规则未通过安全白名单校验",
                )
            }
        }
        patch.applyOnPlug?.forEach { rule ->
            try {
                AccInputValidator.validateApplyRule(rule)
            } catch (e: AccInputValidationException) {
                errors += ConfigValidationError(
                    code = ConfigValidationCode.INPUT_SECURITY_VIOLATION,
                    field = "apply_on_plug",
                    message = e.message ?: "apply_on_plug 规则未通过安全白名单校验",
                )
            }
        }
        patch.battStatusOverride?.let { override ->
            try {
                AccInputValidator.validateBattStatusOverride(override.accValue)
            } catch (e: AccInputValidationException) {
                errors += ConfigValidationError(
                    code = ConfigValidationCode.INPUT_SECURITY_VIOLATION,
                    field = "batt_status_override",
                    message = e.message ?: "batt_status_override 仅允许白名单枚举",
                )
            }
        }

        return ConfigValidationResult(errors)
    }

    /**
     * 按 `write-config.sh` 官方钳位规则自动修正容量与温度边界（供编辑器一键修正使用）。
     */
    fun clampToAccRules(patch: AccConfigPatch): AccConfigPatch {
        val pc = patch.pauseCapacity?.coerceIn(2, 100)
        val rc = when {
            patch.resumeCapacity == null -> null
            pc != null && patch.resumeCapacity >= pc -> (pc - 5).coerceAtLeast(1)
            else -> patch.resumeCapacity.coerceIn(1, 99)
        }
        val sc = when {
            patch.shutdownCapacity == null -> null
            rc != null && patch.shutdownCapacity >= rc -> (rc - 1).coerceAtLeast(0)
            else -> patch.shutdownCapacity.coerceIn(0, 95)
        }

        val mt = patch.maxTemp?.coerceIn(20, 95)
        val rt = when {
            patch.resumeTemp == null -> null
            mt != null && (patch.resumeTemp >= mt || (mt - patch.resumeTemp) > MAX_TEMP_RESUME_DELTA_C) -> {
                (mt - 1).coerceAtLeast(15)
            }
            else -> patch.resumeTemp.coerceIn(15, 94)
        }

        return patch.copy(
            shutdownCapacity = sc,
            resumeCapacity = rc,
            pauseCapacity = pc,
            maxTemp = mt,
            resumeTemp = rt,
        )
    }
}
