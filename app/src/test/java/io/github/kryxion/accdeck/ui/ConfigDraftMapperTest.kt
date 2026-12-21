package io.github.kryxion.accdeck.ui

import io.github.kryxion.accdeck.data.acc.AccConfigParser
import io.github.kryxion.accdeck.data.local.SavedTempControlDefaults
import io.github.kryxion.accdeck.domain.ConfigValidator
import io.github.kryxion.accdeck.domain.model.AccCapabilities
import io.github.kryxion.accdeck.domain.model.ChargingSwitchSpec
import io.github.kryxion.accdeck.domain.model.IdleModePriority
import io.github.kryxion.accdeck.domain.model.SwitchTriplet
import io.github.kryxion.accdeck.testing.AccFixtures
import io.github.kryxion.accdeck.testing.CasRealDeviceFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigDraftMapperTest {

    @Test
    fun tempControlOff_writesEquivalentDisableThresholdsAndRestoresSavedValues() {
        val casSnapDisabled = AccConfigParser.parse(
            CasRealDeviceFixtures.ACC_SP_CAS_V2023_10_16
                .replace("cooldown_temp=40", "cooldown_temp=90")
                .replace("max_temp=60", "max_temp=95"),
        )
        val savedTemp = SavedTempControlDefaults(cooldownTemp = 44, maxTemp = 51, maxTempPauseSeconds = 80, resumeTemp = 46)

        // 读回 cooldown_temp>=90 -> 判定为温控关闭态，并从 DataStore 恢复预设原值
        val draft = ConfigDraftMapper.fromSnapshot(casSnapDisabled, savedTemp)
        assertFalse(draft.tempOn)
        assertEquals(44, draft.ct)
        assertEquals(51, draft.mt)
        assertEquals(80, draft.mtp)

        // 关闭态写入 ACC 应生成 ct=90, mt=95 且同步抬高 shutdown_temp=95 通过 ConfigValidator
        val patchOff = ConfigDraftMapper.toPatch(draft, casSnapDisabled.capabilities, casSnapDisabled, savedTemp)
        assertEquals(90, patchOff.cooldownTemp)
        assertEquals(95, patchOff.maxTemp)
        assertEquals(95, patchOff.shutdownTemp)
        assertTrue(ConfigValidator.validate(patchOff, casSnapDisabled).isValid)

        // 新版 ACC（支持 resume_temp）关闭温控时同时写 rt=90 与 st=95，避免 mt-rt>10 或 st<mt 被校验拦截
        val modernSnap = AccConfigParser.parse(AccFixtures.CONFIG_V2025_5_18_DEV)
        val modernDraftOff = ConfigDraftMapper.fromSnapshot(modernSnap, savedTemp).copy(tempOn = false)
        val modernPatchOff = ConfigDraftMapper.toPatch(modernDraftOff, modernSnap.capabilities, modernSnap, savedTemp)
        assertEquals(90, modernPatchOff.cooldownTemp)
        assertEquals(95, modernPatchOff.maxTemp)
        assertEquals(90, modernPatchOff.resumeTemp)
        assertEquals(95, modernPatchOff.shutdownTemp)
        assertTrue(ConfigValidator.validate(modernPatchOff, modernSnap).isValid)
    }

    @Test
    fun pbimNoState_isNotSilentlyOverwrittenUnlessTouched() {
        val modernSnap = AccConfigParser.parse(
            AccFixtures.CONFIG_V2025_5_18_DEV.replace("prioritize_batt_idle_mode=true", "prioritize_batt_idle_mode=no"),
        )
        assertEquals(IdleModePriority.NO, modernSnap.prioritizeBattIdleMode)

        val draft = ConfigDraftMapper.fromSnapshot(modernSnap, SavedTempControlDefaults())
        assertFalse(draft.idlePriority)
        assertFalse(draft.idlePriorityTouched)

        // 未主动拨动开关时不覆写原值 no
        val untouchedPatch = ConfigDraftMapper.toPatch(draft, modernSnap.capabilities)
        assertNull(untouchedPatch.prioritizeBattIdleMode)

        // 主动打开后写入 TRUE
        val enabledPatch = ConfigDraftMapper.toPatch(
            draft.copy(idlePriority = true, idlePriorityTouched = true),
            modernSnap.capabilities,
        )
        assertEquals(IdleModePriority.TRUE, enabledPatch.prioritizeBattIdleMode)
    }

    @Test
    fun cooldownOff_clearsRatioAndSets101() {
        val caps = AccCapabilities(usesLegacyMaxTempPause = true)
        val draft = ConfigDraft(cooldownOn = false)
        val patch = ConfigDraftMapper.toPatch(draft, caps)
        assertEquals(101, patch.cooldownCapacity)
        assertTrue(patch.clearCooldownRatio)
        assertNull(patch.cooldownChargeSeconds)
        assertNull(patch.cooldownPauseSeconds)
    }

    @Test
    fun validation_enforcesPrototypeRangesAndRejectsScriptInjection() {
        val caps = AccCapabilities(usesLegacyMaxTempPause = true)

        val badRc = ConfigDraft(pc = 60, rc = 60, sc = 5)
        val resRc = ConfigDraftMapper.validate(badRc, caps)
        assertFalse(resRc.isValid)
        assertTrue(ConfigDraftIssueField.RC in resRc.invalidFields)

        val fixed = ConfigDraftMapper.autoFix(badRc, resRc.primaryErrorField, caps)
        assertEquals(55, fixed.rc)
        assertTrue(ConfigDraftMapper.validate(fixed, caps).isValid)

        val badScript = ConfigDraft(applyBootText = "charging_enabled::1; rm -rf /")
        val resScript = ConfigDraftMapper.validate(badScript, caps)
        assertFalse(resScript.isValid)
        assertTrue(ConfigDraftIssueField.APPLY_BOOT in resScript.invalidFields)
    }

    @Test
    fun switchList_appliesCustomOrderAndRemarks() {
        val catalog = io.github.kryxion.accdeck.domain.model.SwitchCatalog(
            verifiedSwitches = emptyList(),
            candidateSwitches = listOf(
                io.github.kryxion.accdeck.domain.model.CandidateSwitch(
                    ChargingSwitchSpec(listOf(SwitchTriplet("bbc/charging_enabled", "1", "0"))),
                    "bbc/charging_enabled 1 0",
                ),
                io.github.kryxion.accdeck.domain.model.CandidateSwitch(
                    ChargingSwitchSpec(listOf(SwitchTriplet("battery/input_suspend", "0", "1"))),
                    "battery/input_suspend 0 1",
                ),
            ),
            hasWorkingSwitchesLog = false,
        )
        val items = ConfigDraftMapper.buildSwitchDisplayList(
            catalog = catalog,
            currentSwitch = ChargingSwitchSpec(),
            savedOrder = listOf("battery/input_suspend 0 1", "bbc/charging_enabled 1 0"),
            savedRemarks = mapOf("battery/input_suspend 0 1" to "备用旁路"),
        )
        assertEquals(2, items.size)
        assertEquals("battery/input_suspend 0 1", items[0].id)
        assertEquals("备用旁路", items[0].remark)
        assertEquals("bbc/charging_enabled 1 0", items[1].id)
    }

    @Test
    fun diffPatch_emitsOnlyChangedFieldsAndFallsBackToSinglePcOnSameValue() {
        val casSnap = AccConfigParser.parse(CasRealDeviceFixtures.ACC_SP_CAS_V2023_10_16)
        val savedTemp = SavedTempControlDefaults()
        val saved = ConfigDraftMapper.fromSnapshot(casSnap, savedTemp)

        // 1. 仅改 pc=61 时，差量 Patch 应只包含 1 个键值对 pause_capacity=61
        val singleChange = ConfigDraftMapper.toDiffPatch(
            draft = saved.copy(pc = 61),
            savedDraft = saved,
            capabilities = casSnap.capabilities,
            currentSnapshot = casSnap,
            savedTemp = savedTemp,
        )
        val singlePairs = io.github.kryxion.accdeck.data.acc.AccCommandBuilder
            .buildValidatedKeyValues(singleChange, casSnap.capabilities)
        assertEquals(listOf("pause_capacity" to "61"), singlePairs)

        // 2. 同值保存（如在空 applyBootText 输入纯空格）应回退为仅下发 1 个同值 pause_capacity=60
        val sameValuePatch = ConfigDraftMapper.toDiffPatch(
            draft = saved.copy(applyBootText = "   "),
            savedDraft = saved,
            capabilities = casSnap.capabilities,
            currentSnapshot = casSnap,
            savedTemp = savedTemp,
        )
        val samePairs = io.github.kryxion.accdeck.data.acc.AccCommandBuilder
            .buildValidatedKeyValues(sameValuePatch, casSnap.capabilities)
        assertEquals(listOf("pause_capacity" to "60"), samePairs)
    }

    @Test
    fun relaxedRanges_acceptHighPowerMccMcvAndCooldown95() {
        val caps = AccCapabilities(supportsResumeTemp = true)

        // mcc 支持手动输入 50..12000 mA；mcv 支持 3800..4600 mV；cc 支持 20..95%
        val validHigh = ConfigDraft(
            pc = 95,
            rc = 80,
            sc = 5,
            mccOn = true,
            mcc = 12000,
            mcvOn = true,
            mcv = 4600,
            cooldownOn = true,
            cc = 95,
            cch = 45,
            cp = 15,
        )
        val highRes = ConfigDraftMapper.validate(validHigh, caps)
        assertTrue(highRes.isValid)
        assertTrue(highRes.cooldownAbovePauseWarning) // cc == pc 给出非阻塞提醒

        val validLowMcc = validHigh.copy(mcc = 50, cc = 85)
        val lowRes = ConfigDraftMapper.validate(validLowMcc, caps)
        assertTrue(lowRes.isValid)
        assertFalse(lowRes.cooldownAbovePauseWarning)

        // 越界拦截
        val badMccLow = validHigh.copy(mcc = 49)
        assertTrue(ConfigDraftIssueField.MCC in ConfigDraftMapper.validate(badMccLow, caps).invalidFields)
        val badMccHigh = validHigh.copy(mcc = 12001)
        assertTrue(ConfigDraftIssueField.MCC in ConfigDraftMapper.validate(badMccHigh, caps).invalidFields)
        val badMcvHigh = validHigh.copy(mcv = 4610)
        assertTrue(ConfigDraftIssueField.MCV in ConfigDraftMapper.validate(badMcvHigh, caps).invalidFields)
        val badCcHigh = validHigh.copy(cc = 96)
        assertTrue(ConfigDraftIssueField.CC in ConfigDraftMapper.validate(badCcHigh, caps).invalidFields)
    }

    @Test
    fun maxTempSoftLink_keepsResumeTempWithin10CAndWarnsAbove55C() {
        val caps = AccCapabilities(supportsResumeTemp = true)
        val base = ConfigDraft(tempOn = true, ct = 40, mt = 50, rt = 45)

        // 上拉 mt 至 58°C -> rt 自动跟进到 48°C（mt - rt == 10°C），且触发 >55°C 非阻塞高温提示
        val raised = ConfigDraftMapper.updateMaxTempWithResumeLink(base, 58)
        assertEquals(58, raised.mt)
        assertEquals(48, raised.rt)
        val raisedVal = ConfigDraftMapper.validate(raised, caps)
        assertTrue(raisedVal.isValid)
        assertTrue(raisedVal.highMaxTempWarning)

        // 下拉 mt 至 44°C（低于原 rt=45）-> rt 自动压低至 43°C（rt < mt），且无高温提示
        val lowered = ConfigDraftMapper.updateMaxTempWithResumeLink(base, 44)
        assertEquals(44, lowered.mt)
        assertEquals(43, lowered.rt)
        val loweredVal = ConfigDraftMapper.validate(lowered, caps)
        assertTrue(loweredVal.isValid)
        assertFalse(loweredVal.highMaxTempWarning)

        // 在合法差值内微调 mt=52°C -> rt 维持 45°C 不动
        val mild = ConfigDraftMapper.updateMaxTempWithResumeLink(base, 52)
        assertEquals(45, mild.rt)
    }

    @Test
    fun chargeOncePolicy_validatesAgainstCurrentSocAndPauseCapacity() {
        assertEquals(68, ChargeOncePolicy.effectiveFloorPercent(currentBatteryPercent = 68, pauseCapacity = 60))
        assertEquals(80, ChargeOncePolicy.effectiveFloorPercent(currentBatteryPercent = 55, pauseCapacity = 80))

        // 目标 <= max(当前电量, pc) 不可启动；严格大于才可启动
        assertFalse(ChargeOncePolicy.isCustomTargetActionable(targetPercent = 68, currentBatteryPercent = 68, pauseCapacity = 60))
        assertFalse(ChargeOncePolicy.isCustomTargetActionable(targetPercent = 60, currentBatteryPercent = 55, pauseCapacity = 60))
        assertTrue(ChargeOncePolicy.isCustomTargetActionable(targetPercent = 69, currentBatteryPercent = 68, pauseCapacity = 60))
        assertEquals(78, ChargeOncePolicy.suggestedInitialTarget(currentBatteryPercent = 68, pauseCapacity = 60))
        assertEquals(100, ChargeOncePolicy.suggestedInitialTarget(currentBatteryPercent = 96, pauseCapacity = 80))
    }

    @Test
    fun backupTagMapping_classifiesAllStandardBackupFileNames() {
        assertEquals(BackupTagKind.MANUAL, ConfigDraftMapper.parseBackupTagKind("config_20261221_041121_441_manual.txt"))
        assertEquals(BackupTagKind.APPLY, ConfigDraftMapper.parseBackupTagKind("config_20261221_040919_011_apply.txt"))
        assertEquals(BackupTagKind.PRE_SWITCH_TEST, ConfigDraftMapper.parseBackupTagKind("config_20261221_045905_966_pre_switch_test.txt"))
        assertEquals(BackupTagKind.PRE_RESTORE, ConfigDraftMapper.parseBackupTagKind("config_20261221_050000_000_pre_restore.txt"))
        assertEquals(BackupTagKind.AUTO, ConfigDraftMapper.parseBackupTagKind("config_20261221_050000_000_auto.txt"))
        assertEquals(BackupTagKind.OTHER, ConfigDraftMapper.parseBackupTagKind("custom_snapshot.txt"))
    }

    @Test
    fun cooldownDefaultCapacity_staysBelowPauseCapacityAndTempDefaultsAreGentle() {
        val casSnap = AccConfigParser.parse(CasRealDeviceFixtures.ACC_SP_CAS_V2023_10_16)
        val draft = ConfigDraftMapper.fromSnapshot(casSnap, SavedTempControlDefaults())
        // cas 默认 pc=60、周期冷却关闭 -> 回填默认 cc=50（低于 pc，打开周期冷却不立刻撞上 cc>=pc 提醒）
        assertFalse(draft.cooldownOn)
        assertEquals(50, draft.cc)
        assertFalse(ConfigDraftMapper.validate(draft.copy(cooldownOn = true), casSnap.capabilities).cooldownAbovePauseWarning)

        // pc=80 -> 动态默认 cc=70；pc=25 -> 下限钳位 20
        assertEquals(70, ConfigDraftMapper.defaultCooldownCapacityFor(80))
        assertEquals(20, ConfigDraftMapper.defaultCooldownCapacityFor(25))

        // 温控默认回填值为温和护电 40/45/40（mtp=90 / st=65 保持不变）
        val gentle = SavedTempControlDefaults()
        assertEquals(40, gentle.cooldownTemp)
        assertEquals(45, gentle.maxTemp)
        assertEquals(40, gentle.resumeTemp)
        assertEquals(90, gentle.maxTempPauseSeconds)
        assertEquals(65, gentle.shutdownTemp)
    }
}
