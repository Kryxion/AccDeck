package io.github.kryxion.accdeck.domain

import io.github.kryxion.accdeck.domain.model.BatteryTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleBypassEvaluatorTest {

    private fun pluggedTelemetry(
        status: String = "Idle",
        currentMa: Double? = 10.0,
        onlineSupplies: Map<String, Boolean> = mapOf("usb" to true),
    ) = BatteryTelemetry(
        capacityPercent = 80,
        status = status,
        currentMa = currentMa,
        voltageMv = 4120.0,
        onlineSupplies = onlineSupplies,
    )

    @Test
    fun thirtySecondWindow_staysSettlingDuringPmicDecayAndConvergesToTrueBypass() {
        val evaluator = IdleBypassEvaluator(IdleEvaluatorConfig(windowDurationSeconds = 30, idleCurrentThresholdMa = 50.0))

        // 0s..10s：PMIC 电流衰减过渡期（1200mA -> 150mA），全程必须为 SETTLING，绝不抢跑
        val decaySamplesMa = listOf(
            1200.0, 900.0, 620.0, 380.0, 190.0, 80.0, // 0s..10s (every 2s)
            25.0, 14.0, 10.0, 8.0, 7.0, 6.0, 5.0, 6.0, 8.0, // 12s..28s
        )
        for ((idx, ma) in decaySamplesMa.withIndex()) {
            val ts = idx * 2_000L
            val eval = evaluator.evaluate(pluggedTelemetry(status = "Idle", currentMa = ma), ts)
            assertEquals("At ${ts / 1000}s should remain SETTLING", PowerSemanticState.SETTLING, eval.state)
            assertTrue(eval.remainingSettlingSeconds > 0)
            assertTrue(eval.evidenceSummary.contains("稳定检测中"))
        }

        // 第 30s（满 30s 时间窗口）：后半段稳态绝对电流约 6~8mA <= 50mA，收敛为真旁路
        val converged = evaluator.evaluate(pluggedTelemetry(status = "Idle", currentMa = 6.0), 30_000L)
        assertEquals(PowerSemanticState.TRUE_BYPASS_IDLE, converged.state)
        assertEquals(0, converged.remainingSettlingSeconds)
        assertTrue(converged.steadyAbsCurrentMa!! <= 50.0)
        assertTrue(converged.evidenceSummary.contains("30s 稳态净电流"))
        assertTrue(converged.evidenceSummary.contains("外接在线(usb)"))
    }

    @Test
    fun thirtySecondWindow_detectsPausedDischargingRegardlessOfCurrentPolarity() {
        val evaluator = IdleBypassEvaluator(IdleEvaluatorConfig(windowDurationSeconds = 30, idleCurrentThresholdMa = 50.0))

        // 模拟 v2025.5 移除正负号归一化后的正值/负值持续 320mA 净放电，即使 ACC 误报 Not charging
        var latest: IdleEvaluation? = null
        for (sec in 0..30 step 2) {
            val signedMa = if (sec % 4 == 0) -320.0 else 320.0
            latest = evaluator.evaluate(pluggedTelemetry(status = "Not charging", currentMa = signedMa), sec * 1_000L)
        }
        assertEquals(PowerSemanticState.PAUSED_DISCHARGING, latest!!.state)
        assertEquals(320.0, latest.steadyAbsCurrentMa!!, 0.1)
        assertTrue(latest.evidenceSummary.contains(">"))
    }

    @Test
    fun configurableWindow15sAndWirelessOnlineSupply_worksWithoutUsbOnline() {
        val evaluator = IdleBypassEvaluator(IdleEvaluatorConfig(windowDurationSeconds = 15, idleCurrentThresholdMa = 50.0))
        val wirelessSupplies = mapOf("usb" to false, "wireless" to true, "ac" to false)

        // 0s..14s 保持 SETTLING
        for (sec in 0..14 step 2) {
            val eval = evaluator.evaluate(
                pluggedTelemetry(status = "Idle", currentMa = 12.0, onlineSupplies = wirelessSupplies),
                sec * 1_000L,
            )
            assertEquals(PowerSemanticState.SETTLING, eval.state)
        }

        // 16s >= 15s 收敛为真旁路且依据显示 wireless
        val eval16 = evaluator.evaluate(
            pluggedTelemetry(status = "Idle", currentMa = 12.0, onlineSupplies = wirelessSupplies),
            16_000L,
        )
        assertEquals(PowerSemanticState.TRUE_BYPASS_IDLE, eval16.state)
        assertEquals(listOf("wireless"), eval16.activeOnlineSupplies)
        assertTrue(eval16.evidenceSummary.contains("wireless"))
    }

    @Test
    fun unplugOrResumeCharging_resetsSettlingWindowImmediately() {
        val evaluator = IdleBypassEvaluator()
        assertEquals(PowerSemanticState.SETTLING, evaluator.evaluate(pluggedTelemetry("Idle", 10.0), 0L).state)
        assertEquals(PowerSemanticState.SETTLING, evaluator.evaluate(pluggedTelemetry("Idle", 10.0), 20_000L).state)

        // 拔线立即切回 DISCHARGING 并清空窗口
        val unplugged = BatteryTelemetry(capacityPercent = 80, status = "Discharging", currentMa = -250.0, onlineSupplies = mapOf("usb" to false))
        assertEquals(PowerSemanticState.DISCHARGING, evaluator.evaluate(unplugged, 22_000L).state)

        // 重新插电停充，窗口必须从 0 重新计 30s
        val reSettling = evaluator.evaluate(pluggedTelemetry("Idle", 10.0), 24_000L)
        assertEquals(PowerSemanticState.SETTLING, reSettling.state)
        assertEquals(30, reSettling.remainingSettlingSeconds)

        // 切回主动充电也重置窗口
        assertEquals(PowerSemanticState.CHARGING, evaluator.evaluate(pluggedTelemetry("Charging", 1500.0), 26_000L).state)
    }

    @Test
    fun disabledCurrentVerification_usesAccStatusDirectly() {
        val evaluator = IdleBypassEvaluator(IdleEvaluatorConfig(verifyCurrentWindow = false))

        val idleEval = evaluator.evaluate(pluggedTelemetry(status = "Idle", currentMa = -400.0), 0L)
        assertEquals(PowerSemanticState.TRUE_BYPASS_IDLE, idleEval.state)
        assertTrue(idleEval.evidenceSummary.contains("仅以 ACC 原始状态为准"))

        val dischargingEval = evaluator.evaluate(pluggedTelemetry(status = "Discharging", currentMa = -10.0), 2_000L)
        assertEquals(PowerSemanticState.PAUSED_DISCHARGING, dischargingEval.state)
    }

    @Test
    fun sampleGapLargerThanThreshold_restartsSettlingWindow() {
        val evaluator = IdleBypassEvaluator(IdleEvaluatorConfig(windowDurationSeconds = 30, maxSampleGapMs = 10_000L))
        assertEquals(PowerSemanticState.SETTLING, evaluator.evaluate(pluggedTelemetry("Idle", 10.0), 0L).state)

        // 模拟 App 退到后台 40 秒后恢复，不得直接用单次新样本抢跑为真旁路
        val afterResume = evaluator.evaluate(pluggedTelemetry("Idle", 10.0), 40_000L)
        assertEquals(PowerSemanticState.SETTLING, afterResume.state)
        assertEquals(30, afterResume.remainingSettlingSeconds)
    }

    @Test
    fun transientLowCurrentChargingGlitch_doesNotResetSettlingOrTrueBypass() {
        val evaluator = IdleBypassEvaluator(IdleEvaluatorConfig(windowDurationSeconds = 30, idleCurrentThresholdMa = 50.0))

        // 模拟小米 10 Ultra (cas) 真旁路 bbc/charging_enabled=0 实机现象：
        // bq28z610 电量计每 5~6s 刷新一帧，单次 -58mA/-100mA 会连续占 3~5 轮 2s 轮询，
        // 期间 ACC 持续报 STATUS=Charging，但 BatteryService 全程报 status=3(Discharging)
        for (sec in 0..28 step 2) {
            val isBucketGlitch = sec in 6..14 // 连续 5 轮 STATUS=Charging
            val sample = BatteryTelemetry(
                capacityPercent = 67,
                status = if (isBucketGlitch) "Charging" else "Idle",
                androidBatteryStatus = 3,
                currentMa = when {
                    sec in 6..10 -> -58.0
                    sec in 12..14 -> -100.0
                    else -> -28.0
                },
                onlineSupplies = mapOf("ac" to true),
            )
            val eval = evaluator.evaluate(sample, sec * 1_000L)
            assertEquals("At ${sec}s status=3 glitch should not reset SETTLING", PowerSemanticState.SETTLING, eval.state)
        }

        // 第 30s 后半段稳态均值 <= 50mA，正常收敛为真旁路
        val converged = evaluator.evaluate(
            BatteryTelemetry(
                capacityPercent = 67,
                status = "Idle",
                androidBatteryStatus = 3,
                currentMa = -28.0,
                onlineSupplies = mapOf("ac" to true),
            ),
            30_000L,
        )
        assertEquals(PowerSemanticState.TRUE_BYPASS_IDLE, converged.state)

        // 收敛后再出现连续 4 轮 -58mA STATUS=Charging（但 status=3），必须稳态保持 TRUE_BYPASS_IDLE
        for (offsetSec in listOf(32, 34, 36, 38)) {
            val glitchAfterIdle = evaluator.evaluate(
                BatteryTelemetry(
                    capacityPercent = 67,
                    status = "Charging",
                    androidBatteryStatus = 3,
                    currentMa = -58.0,
                    onlineSupplies = mapOf("ac" to true),
                ),
                offsetSec * 1_000L,
            )
            assertEquals(PowerSemanticState.TRUE_BYPASS_IDLE, glitchAfterIdle.state)
        }

        // 真正的主动充电（status=2，或弱 USB 下 status=2 且 STATUS=Discharging）立即切换为 CHARGING
        val realCharging = evaluator.evaluate(
            BatteryTelemetry(
                capacityPercent = 67,
                status = "Discharging",
                androidBatteryStatus = 2,
                currentMa = 195.0,
                onlineSupplies = mapOf("ac" to true),
            ),
            40_000L,
        )
        assertEquals(PowerSemanticState.CHARGING, realCharging.state)
    }

    @Test
    fun sustainedLowCurrentCharging_transitionsToChargingAfterConfirmPolls() {
        val evaluator = IdleBypassEvaluator(IdleEvaluatorConfig(windowDurationSeconds = 30, idleCurrentThresholdMa = 50.0))

        // 无 Battery Service 的新版 ACC：先进入 SETTLING
        assertEquals(PowerSemanticState.SETTLING, evaluator.evaluate(pluggedTelemetry("Idle", -15.0), 0L).state)
        // 连续 5 次低电流 STATUS=Charging 视为电量计桶毛刺观察
        for (step in 1..5) {
            assertEquals(
                PowerSemanticState.SETTLING,
                evaluator.evaluate(pluggedTelemetry("Charging", -60.0), step * 2_000L).state,
            )
        }
        // 连续第 6 次仍为 STATUS=Charging（~12s 持续涓流充电），确认为 CHARGING
        assertEquals(PowerSemanticState.CHARGING, evaluator.evaluate(pluggedTelemetry("Charging", -60.0), 12_000L).state)
    }
}
