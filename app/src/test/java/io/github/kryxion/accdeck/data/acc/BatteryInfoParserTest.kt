package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.domain.model.AccInfoGeneration
import io.github.kryxion.accdeck.testing.AccFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class BatteryInfoParserTest {

    @Test
    fun parse_v2023UpperEqFormat_normalizesUnitsAndUsesPostProcessedValues() {
        val info = BatteryInfoParser.parse(AccFixtures.BATT_INFO_V2023_10_16_CHARGING)

        assertEquals(AccInfoGeneration.LEGACY_UPPER_EQ, info.formatGeneration)
        assertEquals(78, info.capacityPercent)
        assertEquals("Charging", info.status)
        assertEquals("Good", info.health)
        assertEquals("Li-poly", info.technology)
        assertEquals("USB_PD", info.chargeType)
        assertEquals(1420.0, info.currentMa!!, 0.01)
        assertEquals(4180.0, info.voltageMv!!, 0.01)
        assertEquals(5940.0, info.powerMw!!, 0.01)
        assertEquals(32.0, info.temperatureCelsius!!, 0.01)
        assertEquals(34.5, info.chargerTempCelsius!!, 0.01)
        assertEquals(182, info.cycleCount)
        assertTrue(info.isExternalPowerOnline)
    }

    @Test
    fun parse_v2023DischargingWithoutOnlineLines_detectsUnplugged() {
        val info = BatteryInfoParser.parse(AccFixtures.BATT_INFO_V2023_10_16_DISCHARGING)

        assertEquals(64, info.capacityPercent)
        assertEquals("Discharging", info.status)
        assertEquals(-350.0, info.currentMa!!, 0.01)
        assertEquals(3920.0, info.voltageMv!!, 0.01)
        assertEquals(29.5, info.temperatureCelsius!!, 0.01)
        assertFalse(info.isExternalPowerOnline)
    }

    @Test
    fun parse_v2024LowerEqFormat_parsesColonOnlineSuppliesAndExcludesBms() {
        val info = BatteryInfoParser.parse(AccFixtures.BATT_INFO_V2024_4_26_RC_IDLE)

        assertEquals(AccInfoGeneration.MODERN_LOWER_EQ, info.formatGeneration)
        assertEquals(80, info.capacityPercent)
        assertEquals("Idle", info.status)
        assertEquals("Good", info.health)
        assertEquals(10.0, info.currentMa!!, 0.01)
        assertEquals(4120.0, info.voltageMv!!, 0.01)
        assertEquals(40.0, info.powerMw!!, 0.01)
        assertEquals(31.0, info.temperatureCelsius!!, 0.01)
        assertTrue(info.isExternalPowerOnline)
        assertEquals(listOf("usb"), info.activeOnlineSupplies)
    }

    @Test
    fun parse_v2025SpaceSeparatedFormat_handlesMissingHealthAndWirelessOnline() {
        val info = BatteryInfoParser.parse(AccFixtures.BATT_INFO_V2025_5_18_DEV_WIRELESS_IDLE)

        assertEquals(AccInfoGeneration.MODERN_SPACE_SEP, info.formatGeneration)
        assertEquals(80, info.capacityPercent)
        assertEquals("Idle", info.status)
        assertNull(info.health)
        assertNull(info.technology)
        assertEquals(32.0, info.temperatureCelsius!!, 0.01)
        assertEquals(10.0, info.currentMa!!, 0.01)
        assertEquals(4120.0, info.voltageMv!!, 0.01)
        assertEquals(40.0, info.powerMw!!, 0.01)
        assertTrue(info.isExternalPowerOnline)
        assertEquals(listOf("wireless"), info.activeOnlineSupplies)
    }

    @Test
    fun parse_onlyBmsOnline_doesNotReportExternalPowerOnline() {
        val raw = """
level 55%
status Discharging
temp 30℃
current_now -0.40A
voltage_now 3.85V

bms/online 1
usb/online 0
ac/online 0
wireless/online 0
"""
        val info = BatteryInfoParser.parse(raw)
        assertFalse(info.isExternalPowerOnline)
        assertTrue(info.activeOnlineSupplies.isEmpty())
    }

    @Test
    fun parse_multipleNonUsbOnlineSupplies_detectsAcDcMains() {
        val raw = """
level 72%
status Idle
temp 33℃
current_now 0.02A
voltage_now 4.05V

usb/online 0
dc/online 1
mains/online 1
"""
        val info = BatteryInfoParser.parse(raw)
        assertTrue(info.isExternalPowerOnline)
        assertEquals(listOf("dc", "mains"), info.activeOnlineSupplies)
    }

    @Test
    fun parse_nonEnglishLocaleAndCommaDecimals_neverCrashAndNormalizeCorrectly() {
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val raw = """
level 81%
status Idle
temp 32,5℃
current_now -0,04A
voltage_now 4,15V
power_now -0,17W
usb/online 1
"""
            val info = BatteryInfoParser.parse(raw)
            assertEquals(81, info.capacityPercent)
            assertEquals(32.5, info.temperatureCelsius!!, 0.01)
            assertEquals(-40.0, info.currentMa!!, 0.01)
            assertEquals(4150.0, info.voltageMv!!, 0.01)
            assertEquals(-170.0, info.powerMw!!, 0.01)
            assertEquals("0.04", AccCommandBuilder.formatDecimalUs(0.04, 2))
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun parse_emptyOrMalformedInput_degradesGracefullyToNulls() {
        val info = BatteryInfoParser.parse("corrupted line without values\nTEMP=notanumber\nCAPACITY=999")
        assertNull(info.capacityPercent)
        assertNull(info.temperatureCelsius)
        assertNull(info.currentMa)
        assertNull(info.voltageMv)
        assertNull(info.status)
        assertFalse(info.isExternalPowerOnline)
    }

    @Test
    fun parse_fullWordUnitsCaseInsensitive_prefersTrailingFormattedLines() {
        val raw = """
CAPACITY=60
CURRENT_NOW=-15000
VOLTAGE_NOW=7890000
CURRENT_NOW=-0.01 amps
VOLTAGE_NOW=7.89 VOLTS
POWER_NOW=-0.08 Watts
"""
        val info = BatteryInfoParser.parse(raw)
        assertEquals(-10.0, info.currentMa!!, 0.01)
        assertEquals(7890.0, info.voltageMv!!, 0.01)
        assertEquals(-80.0, info.powerMw!!, 0.01)
    }

    @Test
    fun parse_externalPowerOnlinePriority_onlineBeatsPoweredBeatsChargeType() {
        // 1) online 行优先于 powered 标志（即使 AC powered: true，只要 */online 全为 0 则离线）
        val onlineOverridesPowered = """
Battery Service
  AC powered: true
  USB powered: false
Uevent
  CAPACITY=60
  STATUS=Discharging
  CHARGE_TYPE=USB_PD
usb/online 0
ac/online 0
wireless/online 0
"""
        val info1 = BatteryInfoParser.parse(onlineOverridesPowered)
        assertFalse(info1.isExternalPowerOnline)
        assertTrue(info1.activeOnlineSupplies.isEmpty())

        // 2) 无 */online 行时，powered 标志优先于 CHARGE_TYPE 兜底（全 false 即使有 CHARGE_TYPE 也判离线）
        val poweredOverridesChargeType = """
Battery Service
  AC powered: false
  USB powered: false
  Wireless powered: false
  Dock powered: false
Uevent
  CAPACITY=60
  STATUS=Discharging
  CHARGE_TYPE=BBC
"""
        val info2 = BatteryInfoParser.parse(poweredOverridesChargeType)
        assertFalse(info2.isExternalPowerOnline)
        assertTrue(info2.activeOnlineSupplies.isEmpty())

        // 3) 无 */online 行且无 CHARGE_TYPE 时，Wireless powered: true 仍正确判在线
        val poweredWirelessOnly = """
Battery Service
  AC powered: false
  USB powered: false
  Wireless powered: true
  Dock powered: false
Uevent
  CAPACITY=60
  STATUS=Idle
"""
        val info3 = BatteryInfoParser.parse(poweredWirelessOnly)
        assertTrue(info3.isExternalPowerOnline)
        assertEquals(listOf("wireless"), info3.activeOnlineSupplies)
    }
}
