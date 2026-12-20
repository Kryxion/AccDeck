package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.domain.model.BattStatusOverride
import io.github.kryxion.accdeck.domain.model.IdleModePriority
import io.github.kryxion.accdeck.domain.model.SwitchCapabilityTag
import io.github.kryxion.accdeck.domain.model.SwitchControlHint
import io.github.kryxion.accdeck.testing.AccFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccConfigAndSwitchParserTest {

    @Test
    fun parse_v2021LegacyConfig_detectsLegacyMaxTempPauseAndLockedSwitch() {
        val cfg = AccConfigParser.parse(AccFixtures.CONFIG_V2021_08_LEGACY, detectedVersionCode = 202108310)

        assertEquals(5, cfg.shutdownCapacity)
        assertEquals(70, cfg.resumeCapacity)
        assertEquals(80, cfg.pauseCapacity)
        assertEquals(40, cfg.cooldownTemp)
        assertEquals(45, cfg.maxTemp)
        assertNull(cfg.resumeTemp)
        assertEquals(90, cfg.maxTempPauseSeconds)
        assertFalse(cfg.capabilities.supportsResumeTemp)
        assertTrue(cfg.capabilities.usesLegacyMaxTempPause)
        assertTrue(cfg.chargingSwitch.isLocked)
        assertEquals(1, cfg.chargingSwitch.triplets.size)
        assertEquals("battery/charging_enabled", cfg.chargingSwitch.triplets[0].controlFile)
        assertEquals("1", cfg.chargingSwitch.triplets[0].onValue)
        assertEquals("0", cfg.chargingSwitch.triplets[0].offValue)
        assertEquals(IdleModePriority.TRUE, cfg.prioritizeBattIdleMode)
    }

    @Test
    fun parse_v2023Config_doesNotMisidentifySwitchLockFromOtherLinesWithDoubleDash() {
        val cfg = AccConfigParser.parse(AccFixtures.CONFIG_V2023_10_16)

        // apply_on_boot 含 `--exit`，但 charging_switch 本身不含末尾 `--`，绝不误判为锁定！
        assertTrue(cfg.applyOnBootExit)
        assertEquals(1, cfg.applyOnBoot.size)
        assertFalse(cfg.chargingSwitch.isLocked)
        assertEquals("battery/input_suspend 0 1", cfg.chargingSwitch.toAccConfigValue())

        assertTrue(cfg.capabilities.supportsResumeTemp)
        assertFalse(cfg.capabilities.usesLegacyMaxTempPause)
        assertEquals(40, cfg.resumeTemp)
        assertEquals(40, cfg.maxTempPauseSeconds)
        assertEquals("false", cfg.unknownFields["capacity_sync"])
    }

    @Test
    fun parse_v2024Config_stripsQuotesAndParsesCombinationSwitch() {
        val cfg = AccConfigParser.parse(AccFixtures.CONFIG_V2024_4_26_RC)

        assertTrue(cfg.chargingSwitch.isLocked)
        assertTrue(cfg.chargingSwitch.isCombination)
        assertEquals(2, cfg.chargingSwitch.triplets.size)
        assertEquals("battery/input_suspend", cfg.chargingSwitch.triplets[0].controlFile)
        assertEquals("usb/input_suspend", cfg.chargingSwitch.triplets[1].controlFile)
        assertEquals("battery/input_suspend 0 1 usb/input_suspend 0 1 --", cfg.chargingSwitch.toAccConfigValue())
        assertEquals(BattStatusOverride.IDLE, cfg.battStatusOverride)
        assertEquals(listOf("com.example.game", "com.example.nav"), cfg.idleApps)
        assertTrue(cfg.capabilities.supportsIdleApps)
        assertTrue(cfg.capabilities.supportsResumeTemp)
        assertEquals(42, cfg.resumeTemp)
    }

    @Test
    fun parse_v2025Config_handlesNoMaxTempPauseTriStateIdleAndCustomLines() {
        val cfg = AccConfigParser.parse(AccFixtures.CONFIG_V2025_5_18_DEV)

        assertEquals(202505180, cfg.accVersionCode)
        assertNull(cfg.maxTempPauseSeconds)
        assertEquals(40, cfg.resumeTemp)
        assertTrue(cfg.capabilities.supportsResumeTemp)
        assertFalse(cfg.capabilities.usesLegacyMaxTempPause)
        assertTrue(cfg.capabilities.supportsAllowIdleAbovePcap)
        assertTrue(cfg.capabilities.supportsOffMid)
        assertTrue(cfg.capabilities.supportsPrioritizeIdleNoOption)
        assertEquals(IdleModePriority.NO, cfg.prioritizeBattIdleMode)
        assertEquals(BattStatusOverride.DISCHARGING, cfg.battStatusOverride)
        assertEquals(false, cfg.allowIdleAbovePcap)
        assertEquals(true, cfg.offMid)
        assertEquals(20, cfg.tempLevel)
        assertEquals(listOf("com.miHoYo.Yuanshen", "com.android.chrome"), cfg.idleApps)
        assertEquals("echo paused", cfg.unknownFields["run_cmd_on_pause"])
        assertEquals(listOf(": custom_rule; at 22:30 acc -n night"), cfg.rawCustomLines)
    }

    @Test
    fun parse_nonWhitelistBattStatusOverrideScript_preservesRawReadOnlyWithoutCrash() {
        val raw = """
batt_status_override="[ $(cat main/cool_mode) -eq 1 ] && printf Idle || :"
pause_capacity=80
resume_capacity=70
"""
        val cfg = AccConfigParser.parse(raw)
        assertEquals(BattStatusOverride.NONE, cfg.battStatusOverride)
        assertEquals("[ $(cat main/cool_mode) -eq 1 ] && printf Idle || :", cfg.rawBattStatusOverride)
    }

    @Test
    fun switchParser_parsesWorkingSwitchesLogWithTagsHintsAndCombos() {
        val catalog = SwitchParser.buildCatalog(
            workingSwitchesLog = AccFixtures.WORKING_SWITCHES_LOG_V2025,
            candidateSwitchesOutput = AccFixtures.CANDIDATE_SWITCHES_V2025,
        )

        assertTrue(catalog.hasWorkingSwitchesLog)
        assertEquals(6, catalog.verifiedSwitches.size)
        assertEquals(4, catalog.candidateSwitches.size)

        val singleIdle = catalog.verifiedSwitches[0]
        assertEquals(SwitchCapabilityTag.IDLE_SUPPORTED, singleIdle.capability)
        assertEquals(SwitchControlHint.NONE, singleIdle.controlHint)
        assertEquals("battery/input_suspend 0 1", singleIdle.spec.toAccConfigValue())

        val comboIdle = catalog.verifiedSwitches[1]
        assertTrue(comboIdle.spec.isCombination)
        assertEquals(2, comboIdle.spec.triplets.size)

        val dischargeOnly = catalog.verifiedSwitches[2]
        assertEquals(SwitchCapabilityTag.DISCHARGE_ONLY, dischargeOnly.capability)

        val mccHint = catalog.verifiedSwitches[3]
        assertEquals(SwitchControlHint.MAX_CHARGING_CURRENT, mccHint.controlHint)

        val tlHint = catalog.verifiedSwitches[4]
        assertEquals(SwitchControlHint.TEMP_LEVEL, tlHint.controlHint)

        val mcvHint = catalog.verifiedSwitches[5]
        assertEquals(SwitchControlHint.MAX_CHARGING_VOLTAGE, mcvHint.controlHint)
        assertEquals("3600mV", mcvHint.spec.triplets[0].offValue)
    }

    @Test
    fun switchParser_hidesVerifiedGroupWhenLogMissing() {
        val catalog = SwitchParser.buildCatalog(
            workingSwitchesLog = null,
            candidateSwitchesOutput = AccFixtures.CANDIDATE_SWITCHES_V2025,
        )
        assertFalse(catalog.hasWorkingSwitchesLog)
        assertTrue(catalog.verifiedSwitches.isEmpty())
        assertEquals(4, catalog.candidateSwitches.size)
    }

    @Test
    fun parse_modernResumeTempBelowMaxTemp_preservesResumeTempEvenWhenMaxTempPausePresent() {
        val v2024 = AccConfigParser.parse(AccFixtures.CONFIG_V2024_4_26_RC)
        assertTrue(v2024.capabilities.supportsResumeTemp)
        assertFalse(v2024.capabilities.usesLegacyMaxTempPause)
        assertEquals(42, v2024.resumeTemp)
        assertEquals(60, v2024.maxTempPauseSeconds)

        val v2025 = AccConfigParser.parse(AccFixtures.CONFIG_V2025_5_18_DEV)
        assertTrue(v2025.capabilities.supportsResumeTemp)
        assertEquals(40, v2025.resumeTemp)
        assertNull(v2025.maxTempPauseSeconds)
    }
}
