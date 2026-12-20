package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.domain.ConfigValidator
import io.github.kryxion.accdeck.domain.model.AccConfigPatch
import io.github.kryxion.accdeck.domain.model.IdleModePriority
import io.github.kryxion.accdeck.testing.CasRealDeviceFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 基于小米 10 Ultra（cas）/ ACC v2023.10.16 真机脱敏夹具的回归单测。
 */
class CasRealDeviceFixtureParserTest {

    @Test
    fun parse_casRealAccI_extractsFullUnitsAndBatteryServicePoweredFlags() {
        val info = BatteryInfoParser.parse(CasRealDeviceFixtures.ACC_I_CAS_V2023_10_16)

        assertEquals(60, info.capacityPercent)
        assertEquals("Idle", info.status)
        assertEquals("Good", info.health)
        assertEquals("Li-poly", info.technology)
        assertEquals("BBC", info.chargeType)
        assertEquals(-10.0, info.currentMa!!, 0.01)
        assertEquals(7890.0, info.voltageMv!!, 0.01)
        assertEquals(-80.0, info.powerMw!!, 0.01)
        assertEquals(31.4, info.temperatureCelsius!!, 0.01)
        assertEquals(36.3, info.chargerTempCelsius!!, 0.01)
        assertEquals(1945, info.cycleCount)
        assertEquals(
            mapOf("ac" to true, "usb" to false, "wireless" to false, "dock" to false),
            info.onlineSupplies,
        )
        assertEquals(listOf("ac"), info.activeOnlineSupplies)
        assertTrue(info.isExternalPowerOnline)
    }

    @Test
    fun parse_casRealAccSp_stripsTrailingSwitchLockAndTreatsResumeTemp90AsLegacyAlias() {
        val cfg = AccConfigParser.parse(
            rawOutput = CasRealDeviceFixtures.ACC_SP_CAS_V2023_10_16,
            detectedVersionCode = 202310160,
        )

        assertEquals(202310160, cfg.accVersionCode)
        assertEquals(60, cfg.pauseCapacity)
        assertEquals(50, cfg.resumeCapacity)
        assertEquals(5, cfg.shutdownCapacity)
        assertEquals(101, cfg.cooldownCapacity)
        assertEquals(40, cfg.cooldownTemp)
        assertEquals(60, cfg.maxTemp)
        assertNull(cfg.resumeTemp)
        assertEquals(90, cfg.maxTempPauseSeconds)
        assertFalse(cfg.capabilities.supportsResumeTemp)
        assertTrue(cfg.capabilities.usesLegacyMaxTempPause)
        assertEquals("90", cfg.unknownFields["resume_temp_legacy_alias"])
        assertEquals(65, cfg.shutdownTemp)

        // 修改 max_temp 不再因旧版 resume_temp=90 别名误报 rt < mt
        val validation = ConfigValidator.validate(AccConfigPatch(maxTemp = 55), cfg)
        assertTrue(validation.isValid)

        assertFalse(cfg.chargingSwitch.isAuto)
        assertTrue(cfg.chargingSwitch.isLocked)
        assertEquals(1, cfg.chargingSwitch.triplets.size)
        assertEquals("bbc/charging_enabled", cfg.chargingSwitch.triplets[0].controlFile)
        assertEquals("1", cfg.chargingSwitch.triplets[0].onValue)
        assertEquals("0", cfg.chargingSwitch.triplets[0].offValue)
        assertEquals("bbc/charging_enabled 1 0", cfg.chargingSwitch.toRawSwitchExpression())
        assertEquals("bbc/charging_enabled 1 0 --", cfg.chargingSwitch.toAccConfigValue())

        assertEquals(IdleModePriority.TRUE, cfg.prioritizeBattIdleMode)
        assertEquals(true, cfg.allowIdleAbovePcap)
        assertEquals(true, cfg.battStatusWorkaround)
        assertEquals(true, cfg.offMid)
        assertEquals(false, cfg.forceOff)
        assertEquals("+", cfg.unknownFields["discharge_polarity"])
        assertEquals("40", cfg.unknownFields["idle_threshold"])
    }

    @Test
    fun parse_casRealMissingWorkingSwitchesLog_fallsBackGracefully() {
        val catalog = SwitchParser.buildCatalog(
            workingSwitchesLog = CasRealDeviceFixtures.WORKING_SWITCHES_LOG_CAS_V2023_10_16,
            candidateSwitchesOutput = "",
        )

        assertFalse(catalog.hasWorkingSwitchesLog)
        assertTrue(catalog.verifiedSwitches.isEmpty())
    }
}
