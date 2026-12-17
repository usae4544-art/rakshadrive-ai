package com.rakshadrive.ai.model

enum class SafetyState {
    IDLE,
    MONITORING,
    EYES_CLOSING,
    DROWSY_ALARM,
    ESCALATION_GRACE,
    ACCIDENT_GRACE,
    FIRE_GRACE,
    EMERGENCY_ACTIVE
}

enum class AppTab {
    COCKPIT,
    DISPATCH,
    CONTACTS,
    SETTINGS
}

enum class AutomationMode {
    SAFE_TEST,
    LIVE_NATIVE
}

enum class AlarmStyle(val id: String, val labelEn: String, val labelHi: String) {
    SIREN("siren", "Emergency Siren", "Emergency Siren"),
    HORN("horn", "Dual Car Horn", "Tez Car Horn"),
    PULSE("pulse", "Cockpit Pulse", "Cockpit Beep"),
    FIRE("fire", "Fire Brigade Klaxon", "Fire Brigade Siren")
}

enum class FireSensitivity(val id: String, val minRatio: Float, val minFlicker: Float, val extremeRatio: Float) {
    LOW("low", 0.065f, 9.0f, 0.28f),
    MEDIUM("medium", 0.035f, 5.5f, 0.20f),
    HIGH("high", 0.018f, 3.2f, 0.12f)
}

data class RelativeContact(
    val id: String,
    val name: String,
    val relation: String,
    val phone: String,
    val call: Boolean = true,
    val whatsapp: Boolean = true,
    val sms: Boolean = true
)

data class TriggerRouting(
    val callRelatives: Boolean = true,
    val whatsappRelatives: Boolean = true,
    val smsRelatives: Boolean = true,
    val callPolice: Boolean = true,
    val callFire: Boolean = false,
    val callAmbulance: Boolean = false
)

data class AppConfig(
    val language: String = "en",
    val automationMode: AutomationMode = AutomationMode.SAFE_TEST,
    val driverName: String = "Driver",
    val vehicleInfo: String = "Personal Car",
    val bloodGroup: String = "O+",
    val eyeAlarmSeconds: Float = 3.0f,
    val eyeCallSeconds: Float = 8.0f,
    val graceSeconds: Float = 4.0f,
    val eyeResetMs: Long = 450L,
    /**
     * Strict closed threshold on ML Kit eyeOpenProbability (0.0..1.0).
     * Default 0.08f means BOTH eyes must be >92% shut; if either eye is even slightly open (>= 0.12f), no alarm rings.
     */
    val eyeClosedThreshold: Float = 0.08f,
    val perclosWarnPercent: Int = 28,
    val enableEyeDetector: Boolean = true,
    val enableAccidentDetector: Boolean = true,
    val enableFireDetector: Boolean = true,
    val accidentThresholdG: Float = 4.0f,
    val fireSensitivity: FireSensitivity = FireSensitivity.MEDIUM,
    val fireSustainSeconds: Float = 2.5f,
    val alarmStyle: AlarmStyle = AlarmStyle.SIREN,
    val alarmVolume: Float = 0.90f,
    val voiceAlerts: Boolean = true,
    val screenFlash: Boolean = true,
    val vibrateEnabled: Boolean = true,
    val countryPreset: String = "IN",
    val policeNumber: String = "112",
    val fireNumber: String = "101",
    val ambulanceNumber: String = "108",
    val preferNearbyStationPhone: Boolean = true,
    val messageTemplate: String = DEFAULT_TEMPLATE,
    val contacts: List<RelativeContact> = DEFAULT_CONTACTS,
    val drowsyRouting: TriggerRouting = TriggerRouting(
        callRelatives = true,
        whatsappRelatives = true,
        smsRelatives = true,
        callPolice = true,
        callFire = false,
        callAmbulance = false
    ),
    val accidentRouting: TriggerRouting = TriggerRouting(
        callRelatives = true,
        whatsappRelatives = true,
        smsRelatives = true,
        callPolice = true,
        callFire = false,
        callAmbulance = true
    ),
    val fireRouting: TriggerRouting = TriggerRouting(
        callRelatives = true,
        whatsappRelatives = true,
        smsRelatives = true,
        callPolice = true,
        callFire = true,
        callAmbulance = false
    )
) {
    companion object {
        const val DEFAULT_TEMPLATE =
            "EMERGENCY ({eventType})! Driver: {driverName} | Vehicle: {vehicleInfo} | Blood: {bloodGroup}. {detail}. Live Location: {mapsLink} ({lat}, {lng}) at {time}. Please respond immediately!"

        val DEFAULT_CONTACTS = listOf(
            RelativeContact("rel-1", "Home / Family", "Family", "+919876543210", true, true, true),
            RelativeContact("rel-2", "Emergency Contact 2", "Relative", "+919811112233", true, true, true)
        )
    }
}

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class NormalizedPoint(
    val x: Float,
    val y: Float
)

data class LiveVisionSample(
    val faceDetected: Boolean = false,
    val leftEyeOpenProb: Float = -1f,
    val rightEyeOpenProb: Float = -1f,
    val eyesStrictlyClosed: Boolean = false,
    val eyesSlightlyOpen: Boolean = false,
    val perclosPercent: Int = 0,
    val headPitchDeg: Float = 0f,
    val faceBox: NormalizedRect? = null,
    val leftEyePos: NormalizedPoint? = null,
    val rightEyePos: NormalizedPoint? = null,
    val fireConfidence: Float = 0f,
    val fireHotCenter: NormalizedPoint? = null,
    val fireTriggered: Boolean = false,
    val fps: Int = 0,
    val imageWidth: Int = 640,
    val imageHeight: Int = 480
)

data class NearbyStation(
    val id: String,
    val name: String,
    val amenity: String,
    val phone: String,
    val address: String,
    val lat: Double,
    val lng: Double,
    val distanceKm: Double,
    val mapsUrl: String
)

data class GpsState(
    val lat: Double? = null,
    val lng: Double? = null,
    val accuracyMeters: Int = 0,
    val speedKmh: Int? = null,
    val status: String = "Waiting for GPS..."
)

data class DispatchAction(
    val id: String,
    val channel: String, // "call" | "whatsapp" | "sms"
    val label: String,
    val subtitle: String,
    val phone: String,
    val url: String,
    val mapsUrl: String,
    val message: String,
    val status: String
)

data class DispatchPlan(
    val id: String,
    val triggerType: String,
    val eventType: String,
    val detail: String,
    val message: String,
    val actions: List<DispatchAction>
)

data class SafetyLogEntry(
    val time: String,
    val message: String,
    val level: String // "info" | "warn" | "danger" | "fire"
)

data class PermissionStatus(
    val camera: Boolean = false,
    val location: Boolean = false,
    val call: Boolean = false,
    val sms: Boolean = false,
    val notifications: Boolean = false,
    val installPackages: Boolean = false
)

data class UpdateInfo(
    val hasUpdate: Boolean = false,
    val version: String = "",
    val notes: String = "",
    val downloadUrl: String = "",
    val message: String = "",
    val manual: Boolean = false
)

object Bilingual {
    fun str(lang: String, key: String): String {
        val hi = lang == "hi"
        return when (key) {
            "subtitle" -> if (hi) "Native AI Driver Suraksha Co-Pilot" else "Native AI Driver Safety Co-Pilot"
            "safe_mode" -> "SAFE TEST MODE"
            "live_mode" -> "LIVE AUTO CALL & SMS"
            "tab_cockpit" -> if (hi) "Drive HUD" else "Cockpit"
            "tab_queue" -> if (hi) "Call & Msg" else "SOS Queue"
            "tab_contacts" -> if (hi) "Relatives" else "Contacts"
            "tab_settings" -> if (hi) "Customize" else "Customize"
            "start_guard" -> if (hi) "Drive Guard Shuru Karein" else "Start RakshaDrive"
            "stop_guard" -> if (hi) "Monitoring Band Karein" else "Stop Monitoring"
            "status_idle" -> if (hi) "STANDBY — Start Dabayein" else "STANDBY — Tap Start"
            "status_monitoring" -> if (hi) "SAFE DRIVING — ML Kit Live" else "MONITORING — ML Kit Live"
            "status_closing" -> if (hi) "CHETAVNI — Aankh Band Ho Rahi Hai!" else "WARNING — Eyes Closing!"
            "status_alarm" -> if (hi) "JAAGIYE! AANKH BAND ALARM!" else "WAKE UP! EYES CLOSED ALARM!"
            "status_escalation" -> if (hi) "AUTO-CALL & WHATSAPP COUNTDOWN!" else "ESCALATING — Auto-Call & SOS!"
            "status_accident" -> if (hi) "ACCIDENT DETECTED! SOS Countdown" else "CRASH DETECTED! SOS Countdown"
            "status_fire" -> if (hi) "AAG / FIRE DETECTED! Fire Brigade" else "FIRE DETECTED! Fire Brigade SOS"
            "status_active" -> if (hi) "EMERGENCY SOS BHEJA JA CHUKA HAI" else "EMERGENCY SOS DISPATCHED"
            "btn_awake" -> if (hi) "MAIN JAAG RAHA HOON — ALARM BAND" else "I'M AWAKE — CANCEL ALARM"
            "btn_false_alarm" -> if (hi) "SAB THEEK HAI — CANCEL SOS" else "FALSE ALARM — I'M OK"
            "btn_reset_sos" -> if (hi) "SOS RESET KAREIN" else "RESET / END SOS"
            "voice_drowsy" -> if (hi) "Jaagiye! Aapki aankhein band hain. Kripya gaadi par dhyan dein!" else "Wake up! Your eyes are fully closed. Focus on the road!"
            "voice_perclos" -> if (hi) "Thakan zyada badh rahi hai. Kripya break lein!" else "High fatigue detected! Please take a rest break soon!"
            "voice_escalation" -> if (hi) "Khatra! Driver jawab nahi de raha. Parivar aur nazdeeki police ko call ho raha hai!" else "Critical alert! Driver unresponsive. Calling relatives and nearby police!"
            "voice_accident" -> if (hi) "Accident detect hua hai! Parivar aur police ko alert bheja ja raha hai!" else "Crash impact detected! Alerting relatives and police!"
            "voice_fire" -> if (hi) "Gaadi mein aag detect hui hai! Fire Brigade aur parivar ko call ho raha hai!" else "Fire detected! Calling Fire Brigade and alerting relatives!"
            else -> key
        }
    }
}
