package com.rakshadrive.ai

import com.rakshadrive.ai.engine.SafetyEvent
import com.rakshadrive.ai.engine.SafetyStateMachine
import com.rakshadrive.ai.engine.VisionAnalyzer
import com.rakshadrive.ai.model.AppConfig
import com.rakshadrive.ai.model.FireSensitivity
import com.rakshadrive.ai.model.SafetyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyLogicTest {

    @Test
    fun `slightly open eye does NOT trigger alarm`() {
        val sm = SafetyStateMachine()
        val cfg = AppConfig(eyeClosedThreshold = 0.08f, eyeAlarmSeconds = 3.0f, eyeCallSeconds = 8.0f)
        sm.start(1000L)

        // Left eye closed (0.04) but right eye slightly open (0.14) -> must NOT alarm even after 6 seconds!
        val events = mutableListOf<SafetyEvent>()
        var t = 1500L
        while (t <= 7500L) {
            events.addAll(sm.stepEyeObservation(true, 0.04f, 0.14f, t, cfg))
            t += 500L
        }
        assertEquals(SafetyState.MONITORING, sm.state)
        assertEquals(0L, sm.eyeClosedMs)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `fully shut eyes trigger 3s alarm and reset when slightly opened`() {
        val sm = SafetyStateMachine()
        val cfg = AppConfig(eyeClosedThreshold = 0.08f, eyeAlarmSeconds = 3.0f, eyeCallSeconds = 8.0f, eyeResetMs = 450L)
        sm.start(0L)

        var ev = emptyList<SafetyEvent>()
        for (t in 500L..3200L step 500L) {
            ev = sm.stepEyeObservation(true, 0.03f, 0.04f, t, cfg)
        }
        // At 3000ms -> DROWSY_ALARM
        val alarmCheck = sm.stepEyeObservation(true, 0.03f, 0.04f, 3500L, cfg)
        assertEquals(SafetyState.DROWSY_ALARM, sm.state)
        assertTrue(alarmCheck.any { it is SafetyEvent.DrowsyAlarmStarted } || ev.any { it is SafetyEvent.DrowsyAlarmStarted })

        // Slightly open one eye (0.15f) for >= 450ms -> recovers cleanly!
        sm.stepEyeObservation(true, 0.15f, 0.05f, 3800L, cfg)
        val recoverEv = sm.stepEyeObservation(true, 0.16f, 0.05f, 4300L, cfg)
        assertEquals(SafetyState.MONITORING, sm.state)
        assertEquals(0L, sm.eyeClosedMs)
        assertTrue(recoverEv.any { it is SafetyEvent.DriverRecovered })
    }

    @Test
    fun `8s continuous shut eyes escalate through grace to dispatch`() {
        val sm = SafetyStateMachine()
        val cfg = AppConfig(eyeClosedThreshold = 0.08f, eyeAlarmSeconds = 3.0f, eyeCallSeconds = 8.0f, graceSeconds = 2.0f)
        sm.start(0L)

        val events = mutableListOf<SafetyEvent>()
        for (t in 500L..8500L step 500L) {
            events.addAll(sm.stepEyeObservation(true, 0.02f, 0.02f, t, cfg))
        }
        assertEquals(SafetyState.ESCALATION_GRACE, sm.state)
        assertTrue(events.any { it is SafetyEvent.GraceStarted })

        val dispatch = mutableListOf<SafetyEvent>()
        for (t in 8500L..10500L step 500L) {
            dispatch.addAll(sm.tickGrace(t))
        }
        assertEquals(SafetyState.EMERGENCY_ACTIVE, sm.state)
        assertTrue(dispatch.any { it is SafetyEvent.DispatchEmergency && it.triggerType == "drowsy" })
    }

    @Test
    fun `yuv fire detector ignores static red and catches flickering flame`() {
        val w = 20
        val h = 15
        val total = w * h
        val y1 = ByteArray(total)
        val cb1 = ByteArray(total)
        val cr1 = ByteArray(total)
        val y2 = ByteArray(total)

        for (i in 0 until total) {
            if (i < 30) {
                y1[i] = 165.toByte()
                cb1[i] = 70.toByte()
                cr1[i] = 185.toByte()
                y2[i] = 205.toByte() // flickering luma
            } else {
                y1[i] = 40.toByte()
                cb1[i] = 128.toByte()
                cr1[i] = 128.toByte()
                y2[i] = 40.toByte()
            }
        }

        val staticRes = VisionAnalyzer.analyzeYuvFireSamples(y1, cb1, cr1, y1, w, h, FireSensitivity.MEDIUM)
        assertFalse(staticRes.fireDetected)

        val flickerRes = VisionAnalyzer.analyzeYuvFireSamples(y2, cb1, cr1, y1, w, h, FireSensitivity.MEDIUM)
        assertTrue(flickerRes.fireDetected)
        assertTrue(flickerRes.confidence > 0.5f)
    }
}
