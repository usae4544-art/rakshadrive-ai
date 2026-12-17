package com.rakshadrive.ai.engine

import com.rakshadrive.ai.model.AppConfig
import com.rakshadrive.ai.model.SafetyState
import kotlin.math.max

sealed class SafetyEvent {
    object MonitoringStarted : SafetyEvent()
    object MonitoringStopped : SafetyEvent()
    data class DrowsyAlarmStarted(val closedSec: Float) : SafetyEvent()
    object DriverRecovered : SafetyEvent()
    data class GraceStarted(val triggerType: String, val detail: String, val graceSec: Float) : SafetyEvent()
    data class DispatchEmergency(val triggerType: String, val detail: String, val durationSec: Float?) : SafetyEvent()
    data class AlertCancelled(val previousState: SafetyState) : SafetyEvent()
}

/**
 * Pure deterministic safety state machine with strict dual-eye closure logic:
 * Even if ONE eye is slightly open (>= threshold + 0.04f), the driver is treated as AWAKE
 * and the alarm does NOT ring.
 */
class SafetyStateMachine {
    var state: SafetyState = SafetyState.IDLE
        private set
    var eyeClosedMs: Long = 0L
        private set
    var eyeOpenStableMs: Long = 0L
        private set
    var graceRemainingMs: Long = 0L
        private set
    var pendingTrigger: String? = null
        private set
    var pendingDetail: String = ""
        private set

    private var lastEyeTickMs: Long? = null
    private var lastGraceTickMs: Long? = null

    companion object {
        /**
         * Returns Pair(strictlyClosed, slightlyOpen).
         * Strictly closed ONLY when BOTH left and right probabilities are below threshold.
         * Slightly open if EITHER eye >= threshold + 0.04f.
         */
        fun evaluateEyeClosure(leftOpenProb: Float, rightOpenProb: Float, closedThreshold: Float): Pair<Boolean, Boolean> {
            if (leftOpenProb < 0f || rightOpenProb < 0f) {
                return Pair(false, false)
            }
            val openHysteresis = closedThreshold + 0.04f
            if (leftOpenProb >= openHysteresis || rightOpenProb >= openHysteresis) {
                return Pair(false, true)
            }
            val bothStrictlyShut = leftOpenProb < closedThreshold && rightOpenProb < closedThreshold
            return Pair(bothStrictlyShut, !bothStrictlyShut)
        }
    }

    fun start(nowMs: Long = System.currentTimeMillis()): List<SafetyEvent> {
        resetAll()
        state = SafetyState.MONITORING
        lastEyeTickMs = nowMs
        return listOf(SafetyEvent.MonitoringStarted)
    }

    fun stop(): List<SafetyEvent> {
        resetAll()
        return listOf(SafetyEvent.MonitoringStopped)
    }

    fun isGraceState(): Boolean {
        return state == SafetyState.ESCALATION_GRACE ||
            state == SafetyState.ACCIDENT_GRACE ||
            state == SafetyState.FIRE_GRACE
    }

    fun stepEyeObservation(
        faceDetected: Boolean,
        leftOpenProb: Float,
        rightOpenProb: Float,
        nowMs: Long,
        config: AppConfig
    ): List<SafetyEvent> {
        val events = mutableListOf<SafetyEvent>()
        if (state == SafetyState.IDLE ||
            state == SafetyState.ACCIDENT_GRACE ||
            state == SafetyState.FIRE_GRACE ||
            state == SafetyState.EMERGENCY_ACTIVE
        ) {
            lastEyeTickMs = nowMs
            return events
        }

        val prev = lastEyeTickMs ?: nowMs
        val dt = (nowMs - prev).coerceIn(0L, 1000L)
        lastEyeTickMs = nowMs

        if (!config.enableEyeDetector || !faceDetected) {
            return events
        }

        val (strictlyClosed, slightlyOpen) = evaluateEyeClosure(
            leftOpenProb,
            rightOpenProb,
            config.eyeClosedThreshold
        )

        if (strictlyClosed) {
            eyeOpenStableMs = 0L
            eyeClosedMs += dt
        } else if (slightlyOpen) {
            eyeOpenStableMs += dt
            if (eyeOpenStableMs >= config.eyeResetMs) {
                val wasAlerting = state == SafetyState.EYES_CLOSING ||
                    state == SafetyState.DROWSY_ALARM ||
                    state == SafetyState.ESCALATION_GRACE
                eyeClosedMs = 0L
                if (wasAlerting) {
                    state = SafetyState.MONITORING
                    graceRemainingMs = 0L
                    pendingTrigger = null
                    events.add(SafetyEvent.DriverRecovered)
                }
            }
            return events
        } else {
            return events
        }

        if (state == SafetyState.ESCALATION_GRACE) {
            return events
        }

        val closedSec = eyeClosedMs / 1000f
        if (closedSec >= config.eyeCallSeconds) {
            return enterGraceOrDispatch(
                triggerType = "drowsy",
                detail = "Eyes shut continuously for ${String.format("%.1f", closedSec)}s",
                durationSec = closedSec,
                nowMs = nowMs,
                config = config,
                events = events
            )
        }

        if (closedSec >= config.eyeAlarmSeconds) {
            if (state != SafetyState.DROWSY_ALARM) {
                state = SafetyState.DROWSY_ALARM
                events.add(SafetyEvent.DrowsyAlarmStarted(closedSec))
            }
        } else if (closedSec >= 0.45f) {
            if (state == SafetyState.MONITORING) {
                state = SafetyState.EYES_CLOSING
            }
        }

        return events
    }

    fun triggerAccident(gForce: Float, nowMs: Long, config: AppConfig, customDetail: String? = null): List<SafetyEvent> {
        if (state == SafetyState.IDLE) state = SafetyState.MONITORING
        if (state == SafetyState.ACCIDENT_GRACE || state == SafetyState.EMERGENCY_ACTIVE) return emptyList()
        val msg = customDetail ?: "Severe impact detected (${String.format("%.2f", gForce)}G)"
        return enterGraceOrDispatch("accident", msg, null, nowMs, config, mutableListOf())
    }

    fun triggerFire(confidence: Float, nowMs: Long, config: AppConfig, customDetail: String? = null): List<SafetyEvent> {
        if (state == SafetyState.IDLE) state = SafetyState.MONITORING
        if (state == SafetyState.FIRE_GRACE || state == SafetyState.EMERGENCY_ACTIVE) return emptyList()
        val msg = customDetail ?: "Fire flame flicker detected (${(confidence * 100).toInt()}%)"
        return enterGraceOrDispatch("fire", msg, null, nowMs, config, mutableListOf())
    }

    fun triggerManualSos(triggerType: String): List<SafetyEvent> {
        val type = if (triggerType == "fire") "fire" else "accident"
        val msg = if (type == "fire") {
            "Manual Fire Brigade SOS triggered by driver"
        } else {
            "Manual Emergency SOS triggered by driver"
        }
        state = SafetyState.EMERGENCY_ACTIVE
        graceRemainingMs = 0L
        pendingTrigger = type
        pendingDetail = msg
        return listOf(SafetyEvent.DispatchEmergency(type, msg, null))
    }

    fun tickGrace(nowMs: Long): List<SafetyEvent> {
        if (!isGraceState()) {
            lastGraceTickMs = nowMs
            return emptyList()
        }
        val prev = lastGraceTickMs ?: nowMs
        val dt = (nowMs - prev).coerceIn(0L, 1000L)
        lastGraceTickMs = nowMs
        graceRemainingMs = max(0L, graceRemainingMs - dt)

        if (graceRemainingMs <= 0L) {
            val trig = pendingTrigger ?: "drowsy"
            val detail = pendingDetail.ifBlank { "Driver unresponsive" }
            val dur = if (trig == "drowsy") eyeClosedMs / 1000f else null
            state = SafetyState.EMERGENCY_ACTIVE
            return listOf(SafetyEvent.DispatchEmergency(trig, detail, dur))
        }
        return emptyList()
    }

    fun cancelAlert(nowMs: Long): List<SafetyEvent> {
        if (state == SafetyState.IDLE) return emptyList()
        val prev = state
        eyeClosedMs = 0L
        eyeOpenStableMs = 0L
        graceRemainingMs = 0L
        pendingTrigger = null
        pendingDetail = ""
        lastEyeTickMs = nowMs
        lastGraceTickMs = nowMs
        state = SafetyState.MONITORING
        return listOf(SafetyEvent.AlertCancelled(prev))
    }

    private fun resetAll() {
        state = SafetyState.IDLE
        lastEyeTickMs = null
        lastGraceTickMs = null
        eyeClosedMs = 0L
        eyeOpenStableMs = 0L
        graceRemainingMs = 0L
        pendingTrigger = null
        pendingDetail = ""
    }

    private fun enterGraceOrDispatch(
        triggerType: String,
        detail: String,
        durationSec: Float?,
        nowMs: Long,
        config: AppConfig,
        events: MutableList<SafetyEvent>
    ): List<SafetyEvent> {
        val graceMs = (config.graceSeconds * 1000f).toLong()
        pendingTrigger = triggerType
        pendingDetail = detail
        lastGraceTickMs = nowMs

        if (graceMs <= 0L) {
            state = SafetyState.EMERGENCY_ACTIVE
            graceRemainingMs = 0L
            events.add(SafetyEvent.DispatchEmergency(triggerType, detail, durationSec))
            return events
        }

        graceRemainingMs = graceMs
        state = when (triggerType) {
            "drowsy" -> SafetyState.ESCALATION_GRACE
            "accident" -> SafetyState.ACCIDENT_GRACE
            else -> SafetyState.FIRE_GRACE
        }
        events.add(SafetyEvent.GraceStarted(triggerType, detail, graceMs / 1000f))
        return events
    }
}
