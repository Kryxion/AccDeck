package io.github.kryxion.accdeck.ui

import io.github.kryxion.accdeck.data.acc.AccConfigParser
import io.github.kryxion.accdeck.data.acc.AccInputValidationException
import io.github.kryxion.accdeck.data.acc.AccInputValidator
import io.github.kryxion.accdeck.data.local.SavedTempControlDefaults
import io.github.kryxion.accdeck.domain.ConfigValidator
import io.github.kryxion.accdeck.domain.model.AccCapabilities
import io.github.kryxion.accdeck.domain.model.AccConfigPatch
import io.github.kryxion.accdeck.domain.model.AccConfigSnapshot
import io.github.kryxion.accdeck.domain.model.ApplyRule
import io.github.kryxion.accdeck.domain.model.ChargingSwitchSpec
import io.github.kryxion.accdeck.domain.model.IdleModePriority
import io.github.kryxion.accdeck.domain.model.SwitchCapabilityTag
import io.github.kryxion.accdeck.domain.model.SwitchCatalog
import io.github.kryxion.accdeck.domain.model.SwitchTriplet

enum class SwitchSelectionMode { AUTO, SINGLE, MULTI }

/**
 * 配置页 7 大板块完整草稿模型（严格对齐原型 v2.2 范围、步进与默认值）。
 */
data class ConfigDraft(
    val pc: Int = 60,
    val rc: Int = 50,
    val sc: Int = 5,
    val idlePriority: Boolean = false,
    val originalIdlePriority: IdleModePriority = IdleModePriority.FALSE,
    val idlePriorityTouched: Boolean = false,
    val swMode: SwitchSelectionMode = SwitchSelectionMode.AUTO,
    val singleSwId: String = "",
    val multiSwIds: List<String> = emptyList(),
    val swLock: Boolean = false,
    val mccOn: Boolean = false,
    val mcc: Int = 2000,
    val mcvOn: Boolean = false,
    val mcv: Int = 4200,
    val tempOn: Boolean = false,
    val ct: Int = 40,
    val mt: Int = 45,
    val mtp: Int = 90,
    val rt: Int = 40,
    val cooldownOn: Boolean = false,
    val cc: Int = 50,
    val cch: Int = 50,
    val cp: Int = 10,
    val resetPause: Boolean = false,
    val resetUnplug: Boolean = false,
    val resetPlug: Boolean = false,
    val applyBootText: String = "",
    val bootExit: Boolean = false,
    val applyPlugText: String = "",
)

data class SwitchDisplayItem(
    val id: String,
    val triplet: SwitchTriplet,
    val remark: String = "",
    val capabilityTag: SwitchCapabilityTag? = null,
)

enum class ConfigDraftIssueField {
    PC, RC, SC, MCC, MCV, CT, MT, MTP, RT, CC, CCH, CP, APPLY_BOOT, APPLY_PLUG
}

data class ConfigDraftValidation(
    val invalidFields: Set<ConfigDraftIssueField> = emptySet(),
    val primaryErrorMessage: String? = null,
    val primaryErrorField: ConfigDraftIssueField? = null,
    val highMaxTempWarning: Boolean = false,
    val cooldownAbovePauseWarning: Boolean = false,
) {
    val isValid: Boolean get() = invalidFields.isEmpty()
}

/**
 * 首页自定义单次充至目标电量逻辑校验（1% 步进，目标需严格高于 max(当前电量, 停充上限)）。
 */
object ChargeOncePolicy {
    const val CUSTOM_MIN_PERCENT = 50
    const val CUSTOM_MAX_PERCENT = 100

    fun effectiveFloorPercent(currentBatteryPercent: Int?, pauseCapacity: Int): Int =
        maxOf(currentBatteryPercent ?: 0, pauseCapacity)

    fun isCustomTargetActionable(
        targetPercent: Int,
        currentBatteryPercent: Int?,
        pauseCapacity: Int,
    ): Boolean = targetPercent > effectiveFloorPercent(currentBatteryPercent, pauseCapacity)

    fun suggestedInitialTarget(currentBatteryPercent: Int?, pauseCapacity: Int): Int {
        val floor = effectiveFloorPercent(currentBatteryPercent, pauseCapacity)
        return (floor + 10).coerceIn(CUSTOM_MIN_PERCENT, CUSTOM_MAX_PERCENT)
    }
}

/**
 * 还原点文件名来源标签映射。
 */
enum class BackupTagKind {
    MANUAL,
    APPLY,
    PRE_SWITCH_TEST,
    PRE_RESTORE,
    AUTO,
    OTHER,
}

/**
 * 配置草稿 ↔ 阶段 2 `AccConfigSnapshot` / `AccConfigPatch` 双向映射与实时校验器。
 * 落实阶段 3B 前置清单全部核心约束：
 * 1. 温度控制关闭态等效禁用：`ct=90, mt=95`（新版补 `rt=90` 满足 `mt-rt<=10`）；读回 `ct>=90` 判为关闭态并回填本地缓存原值；
 * 2. 周期冷却关闭态：`cooldownCapacity=101, clearCooldownRatio=true`；
 * 3. `pbim` 对新版 `no` 态不静默覆写；
 * 4. 全部滑杆与输入框范围严格对齐原型速查表。
 */
object ConfigDraftMapper {

    const val DISABLED_COOLDOWN_TEMP = 90
    const val DISABLED_MAX_TEMP = 95
    const val DISABLED_RESUME_TEMP = 90
    const val DISABLED_COOLDOWN_CAPACITY = 101
    const val MCC_MIN_MA = 50
    const val MCC_MAX_MA = 12000
    const val MCV_MIN_MV = 3800
    const val MCV_MAX_MV = 4600
    const val CC_MIN_PERCENT = 20
    const val CC_MAX_PERCENT = 95
    const val HIGH_MAX_TEMP_WARN_C = 55

    fun defaultCooldownCapacityFor(pauseCapacity: Int): Int =
        (pauseCapacity - 10).coerceIn(CC_MIN_PERCENT, CC_MAX_PERCENT)

    /**
     * 调整最高温度 `mt` 时自动软联动 `rt`，保持 `rt < mt` 且 `mt - rt <= 10°C`，减少反复触发校验报错。
     */
    fun updateMaxTempWithResumeLink(draft: ConfigDraft, newMt: Int): ConfigDraft {
        val linkedRt = when {
            draft.rt >= newMt -> (newMt - 1).coerceIn(30, 59)
            newMt - draft.rt > ConfigValidator.MAX_TEMP_RESUME_DELTA_C ->
                (newMt - ConfigValidator.MAX_TEMP_RESUME_DELTA_C).coerceIn(30, 59)
            else -> draft.rt
        }
        return draft.copy(mt = newMt, rt = linkedRt)
    }

    /**
     * 从标准备份文件名 `config_YYYYMMDD_HHMMSS_SSS_<tag>.txt` 提取语义来源标签。
     */
    fun parseBackupTagKind(fileName: String): BackupTagKind {
        val base = fileName.removeSuffix(".txt")
        val match = Regex("""^config_\d{8}_\d{6}_\d{3}_(.+)$""").matchEntire(base)
        val tag = match?.groupValues?.getOrNull(1)?.lowercase() ?: return BackupTagKind.OTHER
        return when (tag) {
            "manual" -> BackupTagKind.MANUAL
            "apply" -> BackupTagKind.APPLY
            "pre_switch_test" -> BackupTagKind.PRE_SWITCH_TEST
            "pre_restore" -> BackupTagKind.PRE_RESTORE
            "auto" -> BackupTagKind.AUTO
            else -> BackupTagKind.OTHER
        }
    }

    fun fromSnapshot(
        snapshot: AccConfigSnapshot,
        savedTemp: SavedTempControlDefaults,
    ): ConfigDraft {
        val pc = (snapshot.pauseCapacity ?: 60).coerceIn(40, 100)
        val rc = (snapshot.resumeCapacity ?: 50).coerceIn(10, 95)
        val sc = (snapshot.shutdownCapacity ?: 5).coerceIn(0, 20)

        val rawTempOn = snapshot.cooldownTemp?.let { it < DISABLED_COOLDOWN_TEMP } ?: false
        val ct = if (rawTempOn) {
            snapshot.cooldownTemp.coerceIn(30, 50)
        } else {
            savedTemp.cooldownTemp.coerceIn(30, 50)
        }
        val mt = if (rawTempOn) {
            (snapshot.maxTemp ?: savedTemp.maxTemp).coerceIn(40, 60)
        } else {
            savedTemp.maxTemp.coerceIn(40, 60)
        }
        val mtp = if (rawTempOn) {
            (snapshot.maxTempPauseSeconds ?: savedTemp.maxTempPauseSeconds).coerceIn(10, 300)
        } else {
            savedTemp.maxTempPauseSeconds.coerceIn(10, 300)
        }
        val rt = if (rawTempOn) {
            (snapshot.resumeTemp ?: savedTemp.resumeTemp).coerceIn(30, 59)
        } else {
            savedTemp.resumeTemp.coerceIn(30, 59)
        }

        val cooldownOn = (snapshot.cooldownCapacity ?: DISABLED_COOLDOWN_CAPACITY) <= 100 &&
            snapshot.cooldownChargeSeconds != null &&
            snapshot.cooldownPauseSeconds != null
        val cc = if (cooldownOn) {
            (snapshot.cooldownCapacity ?: defaultCooldownCapacityFor(pc)).coerceIn(CC_MIN_PERCENT, CC_MAX_PERCENT)
        } else {
            defaultCooldownCapacityFor(pc)
        }
        val cch = if (cooldownOn) snapshot.cooldownChargeSeconds.coerceIn(10, 300) else 50
        val cp = if (cooldownOn) snapshot.cooldownPauseSeconds.coerceIn(10, 300) else 10

        val mccOn = snapshot.maxChargingCurrentMa != null
        val mcc = (snapshot.maxChargingCurrentMa ?: 2000).coerceIn(MCC_MIN_MA, MCC_MAX_MA)

        val mcvOn = snapshot.maxChargingVoltageMv != null
        val mcv = (snapshot.maxChargingVoltageMv ?: 4200).coerceIn(MCV_MIN_MV, MCV_MAX_MV)

        val swSpec = snapshot.chargingSwitch
        val (swMode, singleId, multiIds) = when {
            swSpec.isAuto -> Triple(SwitchSelectionMode.AUTO, "", emptyList())
            swSpec.isCombination -> Triple(
                SwitchSelectionMode.MULTI,
                swSpec.triplets.first().toAccTokenString(),
                swSpec.triplets.map { it.toAccTokenString() },
            )
            else -> Triple(
                SwitchSelectionMode.SINGLE,
                swSpec.triplets.first().toAccTokenString(),
                emptyList(),
            )
        }

        val bootText = snapshot.applyOnBoot.joinToString(" ") { it.toAccToken() }
        val plugText = snapshot.applyOnPlug.joinToString(" ") { it.toAccToken() }

        return ConfigDraft(
            pc = pc,
            rc = rc,
            sc = sc,
            idlePriority = snapshot.prioritizeBattIdleMode == IdleModePriority.TRUE,
            originalIdlePriority = snapshot.prioritizeBattIdleMode,
            idlePriorityTouched = false,
            swMode = swMode,
            singleSwId = singleId,
            multiSwIds = multiIds,
            swLock = if (swMode == SwitchSelectionMode.AUTO) false else swSpec.isLocked,
            mccOn = mccOn,
            mcc = mcc,
            mcvOn = mcvOn,
            mcv = mcv,
            tempOn = rawTempOn,
            ct = ct,
            mt = mt,
            mtp = mtp,
            rt = rt,
            cooldownOn = cooldownOn,
            cc = cc,
            cch = cch,
            cp = cp,
            resetPause = snapshot.resetBattStatsOnPause,
            resetUnplug = snapshot.resetBattStatsOnUnplug,
            resetPlug = snapshot.resetBattStatsOnPlug ?: false,
            applyBootText = bootText,
            bootExit = snapshot.applyOnBootExit,
            applyPlugText = plugText,
        )
    }

    /**
     * 校验草稿是否符合原型范围与 ACC `write-config.sh` 钳位规则、白名单脚本规则。
     */
    fun validate(
        draft: ConfigDraft,
        capabilities: AccCapabilities,
    ): ConfigDraftValidation {
        val bad = linkedSetOf<ConfigDraftIssueField>()
        var firstMsg: String? = null
        var firstField: ConfigDraftIssueField? = null

        fun fail(field: ConfigDraftIssueField, msg: String) {
            bad += field
            if (firstMsg == null) {
                firstMsg = msg
                firstField = field
            }
        }

        if (draft.rc !in 10..95 || draft.rc >= draft.pc) {
            fail(ConfigDraftIssueField.RC, "恢复电量需在 10–95% 且低于停充上限（当前 pc=${draft.pc}%）")
        }
        if (draft.sc !in 0..20 || draft.sc >= draft.rc) {
            fail(ConfigDraftIssueField.SC, "关机电量需在 0–20% 且低于恢复电量（当前 rc=${draft.rc}%）")
        }
        if (draft.pc !in 40..100) {
            fail(ConfigDraftIssueField.PC, "停充上限需在 40% – 100% 范围内")
        }
        if (draft.mccOn && draft.mcc !in MCC_MIN_MA..MCC_MAX_MA) {
            fail(ConfigDraftIssueField.MCC, "电流上限需在 $MCC_MIN_MA – $MCC_MAX_MA mA 范围内")
        }
        if (draft.mcvOn && draft.mcv !in MCV_MIN_MV..MCV_MAX_MV) {
            fail(ConfigDraftIssueField.MCV, "电压上限需在 $MCV_MIN_MV – $MCV_MAX_MV mV 范围内")
        }
        if (draft.tempOn) {
            if (draft.ct !in 30..50 || draft.ct >= draft.mt) {
                fail(ConfigDraftIssueField.CT, "冷却温度需在 30–50°C 且低于最高温度（mt=${draft.mt}°C）")
            }
            if (draft.mt !in 40..60) {
                fail(ConfigDraftIssueField.MT, "最高温度需在 40°C – 60°C 范围内")
            }
            if (capabilities.supportsResumeTemp) {
                if (draft.rt !in 30..59 || draft.rt >= draft.mt) {
                    fail(ConfigDraftIssueField.RT, "恢复温度需低于最高温度（mt=${draft.mt}°C）")
                } else if (draft.mt - draft.rt > ConfigValidator.MAX_TEMP_RESUME_DELTA_C) {
                    fail(ConfigDraftIssueField.RT, "最高温度与恢复温度差值不可超过 10°C（mt=${draft.mt}°C）")
                }
            } else {
                if (draft.mtp !in 10..300) {
                    fail(ConfigDraftIssueField.MTP, "温度暂停秒数需在 10 – 300 s 范围内")
                }
            }
        }
        if (draft.cooldownOn) {
            if (draft.cc !in CC_MIN_PERCENT..CC_MAX_PERCENT) {
                fail(ConfigDraftIssueField.CC, "冷却阈值需在 $CC_MIN_PERCENT% – $CC_MAX_PERCENT% 范围内")
            }
            if (draft.cch !in 10..300) {
                fail(ConfigDraftIssueField.CCH, "周期冷却充电秒数需在 10 – 300 s 范围内")
            }
            if (draft.cp !in 10..300) {
                fail(ConfigDraftIssueField.CP, "周期冷却暂停秒数需在 10 – 300 s 范围内")
            }
        }

        val bootParse = parseApplyRulesStrict(draft.applyBootText)
        if (bootParse.isFailure) {
            fail(ConfigDraftIssueField.APPLY_BOOT, "开机脚本格式不合法：仅允许白名单 节点::值 规则")
        }
        val plugParse = parseApplyRulesStrict(draft.applyPlugText)
        if (plugParse.isFailure) {
            fail(ConfigDraftIssueField.APPLY_PLUG, "插电脚本格式不合法：仅允许白名单 节点::值 规则")
        }

        return ConfigDraftValidation(
            invalidFields = bad,
            primaryErrorMessage = firstMsg,
            primaryErrorField = firstField,
            highMaxTempWarning = draft.tempOn && draft.mt > HIGH_MAX_TEMP_WARN_C,
            cooldownAbovePauseWarning = draft.cooldownOn && draft.cc >= draft.pc,
        )
    }

    /**
     * 一键修正当前首要校验错误（对齐底部悬浮条「修正」按钮）。
     */
    fun autoFix(
        draft: ConfigDraft,
        errorField: ConfigDraftIssueField?,
        capabilities: AccCapabilities,
    ): ConfigDraft = when (errorField) {
        ConfigDraftIssueField.PC -> draft.copy(pc = draft.pc.coerceIn(40, 100))
        ConfigDraftIssueField.RC -> draft.copy(rc = (draft.pc - 5).coerceIn(10, 95))
        ConfigDraftIssueField.SC -> draft.copy(sc = (draft.rc - 5).coerceIn(0, 20))
        ConfigDraftIssueField.MCC -> draft.copy(mcc = draft.mcc.coerceIn(MCC_MIN_MA, MCC_MAX_MA))
        ConfigDraftIssueField.MCV -> draft.copy(mcv = draft.mcv.coerceIn(MCV_MIN_MV, MCV_MAX_MV))
        ConfigDraftIssueField.CT -> draft.copy(ct = (draft.mt - 5).coerceIn(30, 50))
        ConfigDraftIssueField.MT -> updateMaxTempWithResumeLink(draft, draft.mt.coerceIn(40, 60))
        ConfigDraftIssueField.MTP -> draft.copy(mtp = draft.mtp.coerceIn(10, 300))
        ConfigDraftIssueField.RT -> {
            val fixedRt = (draft.mt - 5).coerceIn(30, (draft.mt - 1).coerceAtLeast(30))
            draft.copy(rt = fixedRt)
        }
        ConfigDraftIssueField.CC -> draft.copy(cc = draft.cc.coerceIn(CC_MIN_PERCENT, CC_MAX_PERCENT))
        ConfigDraftIssueField.CCH, ConfigDraftIssueField.CP -> draft.copy(
            cch = draft.cch.coerceIn(10, 300),
            cp = draft.cp.coerceIn(10, 300),
        )
        ConfigDraftIssueField.APPLY_BOOT -> draft.copy(applyBootText = "")
        ConfigDraftIssueField.APPLY_PLUG -> draft.copy(applyPlugText = "")
        null -> draft
    }

    /**
     * 差量 Patch：仅下发相对 `savedDraft` 实际发生变更的字段，显著缩短 `acc -s` 写入耗时；
     * 若所有字段语义均未变化（同值保存场景），自动回退为仅下发 1 个同值 `pauseCapacity` 字段，
     * 确保事务链（双落点备份 → `acc -s` → 读回校验）完整执行且零数值改动。
     */
    fun toDiffPatch(
        draft: ConfigDraft,
        savedDraft: ConfigDraft,
        capabilities: AccCapabilities,
        currentSnapshot: AccConfigSnapshot? = null,
        savedTemp: SavedTempControlDefaults = SavedTempControlDefaults(),
    ): AccConfigPatch {
        val scChanged = draft.sc != savedDraft.sc
        val rcChanged = draft.rc != savedDraft.rc
        val pcChanged = draft.pc != savedDraft.pc

        val idlePriorityPatch = if (draft.idlePriority != savedDraft.idlePriority) {
            if (draft.idlePriority) IdleModePriority.TRUE else IdleModePriority.FALSE
        } else {
            null
        }

        val currentSpec = buildSwitchSpec(draft)
        val savedSpec = buildSwitchSpec(savedDraft)
        val switchChanged = currentSpec != savedSpec

        val mccChanged = draft.mccOn != savedDraft.mccOn || (draft.mccOn && draft.mcc != savedDraft.mcc)
        val mcvChanged = draft.mcvOn != savedDraft.mcvOn || (draft.mcvOn && draft.mcv != savedDraft.mcv)

        val tempToggled = draft.tempOn != savedDraft.tempOn
        val ctChanged = tempToggled || (draft.tempOn && draft.ct != savedDraft.ct)
        val mtChanged = tempToggled || (draft.tempOn && draft.mt != savedDraft.mt)
        val rtChanged = capabilities.supportsResumeTemp && (tempToggled || (draft.tempOn && draft.rt != savedDraft.rt))
        val mtpChanged = !capabilities.supportsResumeTemp && (tempToggled || (draft.tempOn && draft.mtp != savedDraft.mtp))
        val effectiveShutdownTemp: Int? = if (tempToggled || mtChanged) {
            if (!draft.tempOn) {
                if (currentSnapshot?.shutdownTemp != null && currentSnapshot.shutdownTemp < DISABLED_MAX_TEMP) {
                    DISABLED_MAX_TEMP
                } else {
                    null
                }
            } else {
                val curSt = currentSnapshot?.shutdownTemp
                if (curSt != null && curSt >= DISABLED_MAX_TEMP) {
                    savedTemp.shutdownTemp.coerceAtLeast(draft.mt).coerceIn(35, 95)
                } else if (curSt != null && curSt < draft.mt) {
                    draft.mt.coerceIn(35, 95)
                } else {
                    null
                }
            }
        } else {
            null
        }

        val cooldownToggled = draft.cooldownOn != savedDraft.cooldownOn
        val ccChanged = cooldownToggled || (draft.cooldownOn && draft.cc != savedDraft.cc)
        val cchChanged = cooldownToggled || (draft.cooldownOn && draft.cch != savedDraft.cch)
        val cpChanged = cooldownToggled || (draft.cooldownOn && draft.cp != savedDraft.cp)

        val resetPauseChanged = draft.resetPause != savedDraft.resetPause
        val resetUnplugChanged = draft.resetUnplug != savedDraft.resetUnplug
        val resetPlugChanged = capabilities.supportsResetBattStatsOnPlug && draft.resetPlug != savedDraft.resetPlug

        val bootRules = parseApplyRulesStrict(draft.applyBootText).getOrDefault(emptyList())
        val savedBootRules = parseApplyRulesStrict(savedDraft.applyBootText).getOrDefault(emptyList())
        val effectiveBootExit = draft.bootExit && bootRules.isNotEmpty()
        val savedEffectiveBootExit = savedDraft.bootExit && savedBootRules.isNotEmpty()
        val bootChanged = bootRules != savedBootRules || effectiveBootExit != savedEffectiveBootExit

        val plugRules = parseApplyRulesStrict(draft.applyPlugText).getOrDefault(emptyList())
        val savedPlugRules = parseApplyRulesStrict(savedDraft.applyPlugText).getOrDefault(emptyList())
        val plugChanged = plugRules != savedPlugRules

        val diffPatch = AccConfigPatch(
            shutdownCapacity = if (scChanged) draft.sc else null,
            cooldownCapacity = if (ccChanged) (if (draft.cooldownOn) draft.cc else DISABLED_COOLDOWN_CAPACITY) else null,
            resumeCapacity = if (rcChanged) draft.rc else null,
            pauseCapacity = if (pcChanged) draft.pc else null,
            cooldownTemp = if (ctChanged) (if (draft.tempOn) draft.ct else DISABLED_COOLDOWN_TEMP) else null,
            maxTemp = if (mtChanged) (if (draft.tempOn) draft.mt else DISABLED_MAX_TEMP) else null,
            resumeTemp = if (rtChanged) (if (draft.tempOn) draft.rt else DISABLED_RESUME_TEMP) else null,
            maxTempPauseSeconds = if (mtpChanged && draft.tempOn) draft.mtp else null,
            shutdownTemp = effectiveShutdownTemp,
            cooldownChargeSeconds = if (draft.cooldownOn && (cchChanged || cpChanged)) draft.cch else null,
            cooldownPauseSeconds = if (draft.cooldownOn && (cchChanged || cpChanged)) draft.cp else null,
            clearCooldownRatio = cooldownToggled && !draft.cooldownOn,
            maxChargingCurrentMa = if (mccChanged && draft.mccOn) draft.mcc else null,
            clearMaxChargingCurrent = mccChanged && !draft.mccOn,
            maxChargingVoltageMv = if (mcvChanged && draft.mcvOn) draft.mcv else null,
            clearMaxChargingVoltage = mcvChanged && !draft.mcvOn,
            chargingSwitch = if (switchChanged) currentSpec else null,
            prioritizeBattIdleMode = idlePriorityPatch,
            resetBattStatsOnPause = if (resetPauseChanged) draft.resetPause else null,
            resetBattStatsOnUnplug = if (resetUnplugChanged) draft.resetUnplug else null,
            resetBattStatsOnPlug = if (resetPlugChanged) draft.resetPlug else null,
            applyOnBoot = if (bootChanged) bootRules else null,
            applyOnBootExit = if (bootChanged) effectiveBootExit else false,
            applyOnPlug = if (plugChanged) plugRules else null,
        )

        val hasAnyKey = io.github.kryxion.accdeck.data.acc.AccCommandBuilder
            .buildValidatedKeyValues(diffPatch, capabilities)
            .isNotEmpty()

        return if (hasAnyKey) diffPatch else AccConfigPatch(pauseCapacity = draft.pc)
    }

    /**
     * 将草稿转换为全量 `AccConfigPatch`（用于情景应用等需要全量下发场景）。
     */
    fun toPatch(
        draft: ConfigDraft,
        capabilities: AccCapabilities,
        currentSnapshot: AccConfigSnapshot? = null,
        savedTemp: SavedTempControlDefaults = SavedTempControlDefaults(),
    ): AccConfigPatch {
        val switchSpec = buildSwitchSpec(draft)
        val idlePriorityPatch = when {
            draft.idlePriority -> IdleModePriority.TRUE
            draft.originalIdlePriority == IdleModePriority.NO && !draft.idlePriorityTouched -> null
            else -> IdleModePriority.FALSE
        }

        val bootRules = parseApplyRulesStrict(draft.applyBootText).getOrDefault(emptyList())
        val plugRules = parseApplyRulesStrict(draft.applyPlugText).getOrDefault(emptyList())

        // 温控关闭写 ct=90 / mt=95 时，若原 shutdown_temp < 95 同步抬高至 95 以满足 ACC st >= mt 约束；
        // 重新开启温控且当前 shutdown_temp==95 时无损恢复缓存的原关机温度（至少 >= mt）。
        val effectiveShutdownTemp: Int? = if (!draft.tempOn) {
            if (currentSnapshot?.shutdownTemp != null && currentSnapshot.shutdownTemp < DISABLED_MAX_TEMP) {
                DISABLED_MAX_TEMP
            } else {
                null
            }
        } else {
            val curSt = currentSnapshot?.shutdownTemp
            if (curSt != null && curSt >= DISABLED_MAX_TEMP) {
                savedTemp.shutdownTemp.coerceAtLeast(draft.mt).coerceIn(35, 95)
            } else if (curSt != null && curSt < draft.mt) {
                draft.mt.coerceIn(35, 95)
            } else {
                null
            }
        }

        return AccConfigPatch(
            shutdownCapacity = draft.sc,
            cooldownCapacity = if (draft.cooldownOn) draft.cc else DISABLED_COOLDOWN_CAPACITY,
            resumeCapacity = draft.rc,
            pauseCapacity = draft.pc,
            cooldownTemp = if (draft.tempOn) draft.ct else DISABLED_COOLDOWN_TEMP,
            maxTemp = if (draft.tempOn) draft.mt else DISABLED_MAX_TEMP,
            resumeTemp = if (capabilities.supportsResumeTemp) {
                if (draft.tempOn) draft.rt else DISABLED_RESUME_TEMP
            } else {
                null
            },
            maxTempPauseSeconds = if (!capabilities.supportsResumeTemp) {
                if (draft.tempOn) draft.mtp else null
            } else {
                null
            },
            shutdownTemp = effectiveShutdownTemp,
            cooldownChargeSeconds = if (draft.cooldownOn) draft.cch else null,
            cooldownPauseSeconds = if (draft.cooldownOn) draft.cp else null,
            clearCooldownRatio = !draft.cooldownOn,
            maxChargingCurrentMa = if (draft.mccOn) draft.mcc else null,
            clearMaxChargingCurrent = !draft.mccOn,
            maxChargingVoltageMv = if (draft.mcvOn) draft.mcv else null,
            clearMaxChargingVoltage = !draft.mcvOn,
            chargingSwitch = switchSpec,
            prioritizeBattIdleMode = idlePriorityPatch,
            resetBattStatsOnPause = draft.resetPause,
            resetBattStatsOnUnplug = draft.resetUnplug,
            resetBattStatsOnPlug = if (capabilities.supportsResetBattStatsOnPlug) draft.resetPlug else null,
            applyOnBoot = bootRules,
            applyOnBootExit = draft.bootExit && bootRules.isNotEmpty(),
            applyOnPlug = plugRules,
        )
    }

    fun buildSwitchSpec(draft: ConfigDraft): ChargingSwitchSpec {
        val triplets: List<SwitchTriplet> = when (draft.swMode) {
            SwitchSelectionMode.AUTO -> emptyList()
            SwitchSelectionMode.SINGLE -> parseSingleTriplet(draft.singleSwId)?.let { listOf(it) }.orEmpty()
            SwitchSelectionMode.MULTI -> draft.multiSwIds.mapNotNull { parseSingleTriplet(it) }
        }
        return ChargingSwitchSpec(
            triplets = triplets,
            isLocked = if (triplets.isEmpty()) false else draft.swLock,
        )
    }

    fun parseSingleTriplet(token: String): SwitchTriplet? {
        val spec = AccConfigParser.parseChargingSwitchSpec(token)
        return spec.triplets.firstOrNull()
    }

    /**
     * 合并已验证开关 + 候选开关 + 当前配置开关，套用 DataStore 保存的顺序与备注。
     */
    fun buildSwitchDisplayList(
        catalog: SwitchCatalog,
        currentSwitch: ChargingSwitchSpec,
        savedOrder: List<String>,
        savedRemarks: Map<String, String>,
    ): List<SwitchDisplayItem> {
        val map = linkedMapOf<String, SwitchDisplayItem>()

        fun addTriplet(triplet: SwitchTriplet, tag: SwitchCapabilityTag?) {
            val id = triplet.toAccTokenString()
            val existing = map[id]
            if (existing == null) {
                map[id] = SwitchDisplayItem(
                    id = id,
                    triplet = triplet,
                    remark = savedRemarks[id].orEmpty(),
                    capabilityTag = tag,
                )
            } else if (existing.capabilityTag == null && tag != null) {
                map[id] = existing.copy(capabilityTag = tag)
            }
        }

        // 优先确保当前生效开关一定可见
        currentSwitch.triplets.forEach { addTriplet(it, null) }
        catalog.verifiedSwitches.forEach { verified ->
            verified.spec.triplets.forEach { addTriplet(it, verified.capability) }
        }
        catalog.candidateSwitches.forEach { candidate ->
            candidate.spec.triplets.forEach { addTriplet(it, null) }
        }

        if (savedOrder.isEmpty()) {
            return map.values.toList()
        }

        val ordered = mutableListOf<SwitchDisplayItem>()
        savedOrder.forEach { id ->
            map.remove(id)?.let { ordered += it }
        }
        ordered += map.values
        return ordered
    }

    fun parseApplyRulesStrict(raw: String): Result<List<ApplyRule>> = runCatching {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return@runCatching emptyList()
        val tokens = trimmed.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        tokens.map { token ->
            val parts = token.split("::")
            if (parts.size !in 2..3 || parts[0].isEmpty() || parts[1].isEmpty()) {
                throw AccInputValidationException("Invalid apply rule token: $token")
            }
            val rule = ApplyRule(
                controlFile = parts[0],
                value = parts[1],
                defaultValue = parts.getOrNull(2)?.takeIf { it.isNotEmpty() },
            )
            AccInputValidator.validateApplyRule(rule)
            rule
        }
    }
}
