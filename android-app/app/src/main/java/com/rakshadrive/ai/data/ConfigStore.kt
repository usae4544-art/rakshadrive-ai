package com.rakshadrive.ai.data

import android.content.Context
import com.rakshadrive.ai.model.AlarmStyle
import com.rakshadrive.ai.model.AppConfig
import com.rakshadrive.ai.model.AutomationMode
import com.rakshadrive.ai.model.FireSensitivity
import com.rakshadrive.ai.model.RelativeContact
import com.rakshadrive.ai.model.TriggerRouting
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("rakshadrive_native_v3", Context.MODE_PRIVATE)

    fun load(): AppConfig {
        val raw = prefs.getString("config_json", null) ?: return AppConfig()
        return try {
            fromJson(JSONObject(raw))
        } catch (_: Exception) {
            AppConfig()
        }
    }

    fun save(config: AppConfig): AppConfig {
        val clean = sanitize(config)
        prefs.edit().putString("config_json", toJson(clean).toString()).apply()
        return clean
    }

    private fun sanitize(c: AppConfig): AppConfig {
        val alarmSec = c.eyeAlarmSeconds.coerceIn(1.0f, 15.0f)
        val callSec = c.eyeCallSeconds.coerceIn(alarmSec + 1.0f, 60.0f)
        return c.copy(
            eyeAlarmSeconds = alarmSec,
            eyeCallSeconds = callSec,
            graceSeconds = c.graceSeconds.coerceIn(0f, 20f),
            eyeClosedThreshold = c.eyeClosedThreshold.coerceIn(0.03f, 0.30f),
            accidentThresholdG = c.accidentThresholdG.coerceIn(1.5f, 10.0f),
            fireSustainSeconds = c.fireSustainSeconds.coerceIn(1.0f, 10.0f),
            alarmVolume = c.alarmVolume.coerceIn(0.1f, 1.0f)
        )
    }

    private fun routingToJson(r: TriggerRouting): JSONObject = JSONObject().apply {
        put("callRelatives", r.callRelatives)
        put("whatsappRelatives", r.whatsappRelatives)
        put("smsRelatives", r.smsRelatives)
        put("callPolice", r.callPolice)
        put("callFire", r.callFire)
        put("callAmbulance", r.callAmbulance)
    }

    private fun routingFromJson(o: JSONObject?, def: TriggerRouting): TriggerRouting {
        if (o == null) return def
        return TriggerRouting(
            callRelatives = o.optBoolean("callRelatives", def.callRelatives),
            whatsappRelatives = o.optBoolean("whatsappRelatives", def.whatsappRelatives),
            smsRelatives = o.optBoolean("smsRelatives", def.smsRelatives),
            callPolice = o.optBoolean("callPolice", def.callPolice),
            callFire = o.optBoolean("callFire", def.callFire),
            callAmbulance = o.optBoolean("callAmbulance", def.callAmbulance)
        )
    }

    private fun toJson(c: AppConfig): JSONObject = JSONObject().apply {
        put("language", c.language)
        put("automationMode", c.automationMode.name)
        put("driverName", c.driverName)
        put("vehicleInfo", c.vehicleInfo)
        put("bloodGroup", c.bloodGroup)
        put("eyeAlarmSeconds", c.eyeAlarmSeconds.toDouble())
        put("eyeCallSeconds", c.eyeCallSeconds.toDouble())
        put("graceSeconds", c.graceSeconds.toDouble())
        put("eyeResetMs", c.eyeResetMs)
        put("eyeClosedThreshold", c.eyeClosedThreshold.toDouble())
        put("perclosWarnPercent", c.perclosWarnPercent)
        put("enableEyeDetector", c.enableEyeDetector)
        put("enableAccidentDetector", c.enableAccidentDetector)
        put("enableFireDetector", c.enableFireDetector)
        put("accidentThresholdG", c.accidentThresholdG.toDouble())
        put("fireSensitivity", c.fireSensitivity.name)
        put("fireSustainSeconds", c.fireSustainSeconds.toDouble())
        put("alarmStyle", c.alarmStyle.name)
        put("alarmVolume", c.alarmVolume.toDouble())
        put("voiceAlerts", c.voiceAlerts)
        put("screenFlash", c.screenFlash)
        put("vibrateEnabled", c.vibrateEnabled)
        put("countryPreset", c.countryPreset)
        put("policeNumber", c.policeNumber)
        put("fireNumber", c.fireNumber)
        put("ambulanceNumber", c.ambulanceNumber)
        put("preferNearbyStationPhone", c.preferNearbyStationPhone)
        put("messageTemplate", c.messageTemplate)
        put("drowsyRouting", routingToJson(c.drowsyRouting))
        put("accidentRouting", routingToJson(c.accidentRouting))
        put("fireRouting", routingToJson(c.fireRouting))

        val arr = JSONArray()
        for (contact in c.contacts) {
            arr.put(JSONObject().apply {
                put("id", contact.id)
                put("name", contact.name)
                put("relation", contact.relation)
                put("phone", contact.phone)
                put("call", contact.call)
                put("whatsapp", contact.whatsapp)
                put("sms", contact.sms)
            })
        }
        put("contacts", arr)
    }

    private fun fromJson(o: JSONObject): AppConfig {
        val def = AppConfig()
        val contactsArr = o.optJSONArray("contacts")
        val contacts = if (contactsArr != null) {
            (0 until contactsArr.length()).map { i ->
                val item = contactsArr.getJSONObject(i)
                RelativeContact(
                    id = item.optString("id", "rel-$i"),
                    name = item.optString("name", "Relative"),
                    relation = item.optString("relation", "Family"),
                    phone = item.optString("phone", ""),
                    call = item.optBoolean("call", true),
                    whatsapp = item.optBoolean("whatsapp", true),
                    sms = item.optBoolean("sms", true)
                )
            }
        } else {
            def.contacts
        }

        return AppConfig(
            language = o.optString("language", def.language),
            automationMode = runCatching {
                AutomationMode.valueOf(o.optString("automationMode", def.automationMode.name))
            }.getOrDefault(def.automationMode),
            driverName = o.optString("driverName", def.driverName),
            vehicleInfo = o.optString("vehicleInfo", def.vehicleInfo),
            bloodGroup = o.optString("bloodGroup", def.bloodGroup),
            eyeAlarmSeconds = o.optDouble("eyeAlarmSeconds", def.eyeAlarmSeconds.toDouble()).toFloat(),
            eyeCallSeconds = o.optDouble("eyeCallSeconds", def.eyeCallSeconds.toDouble()).toFloat(),
            graceSeconds = o.optDouble("graceSeconds", def.graceSeconds.toDouble()).toFloat(),
            eyeResetMs = o.optLong("eyeResetMs", def.eyeResetMs),
            eyeClosedThreshold = o.optDouble("eyeClosedThreshold", def.eyeClosedThreshold.toDouble()).toFloat(),
            perclosWarnPercent = o.optInt("perclosWarnPercent", def.perclosWarnPercent),
            enableEyeDetector = o.optBoolean("enableEyeDetector", def.enableEyeDetector),
            enableAccidentDetector = o.optBoolean("enableAccidentDetector", def.enableAccidentDetector),
            enableFireDetector = o.optBoolean("enableFireDetector", def.enableFireDetector),
            accidentThresholdG = o.optDouble("accidentThresholdG", def.accidentThresholdG.toDouble()).toFloat(),
            fireSensitivity = runCatching {
                FireSensitivity.valueOf(o.optString("fireSensitivity", def.fireSensitivity.name))
            }.getOrDefault(def.fireSensitivity),
            fireSustainSeconds = o.optDouble("fireSustainSeconds", def.fireSustainSeconds.toDouble()).toFloat(),
            alarmStyle = runCatching {
                AlarmStyle.valueOf(o.optString("alarmStyle", def.alarmStyle.name))
            }.getOrDefault(def.alarmStyle),
            alarmVolume = o.optDouble("alarmVolume", def.alarmVolume.toDouble()).toFloat(),
            voiceAlerts = o.optBoolean("voiceAlerts", def.voiceAlerts),
            screenFlash = o.optBoolean("screenFlash", def.screenFlash),
            vibrateEnabled = o.optBoolean("vibrateEnabled", def.vibrateEnabled),
            countryPreset = o.optString("countryPreset", def.countryPreset),
            policeNumber = o.optString("policeNumber", def.policeNumber),
            fireNumber = o.optString("fireNumber", def.fireNumber),
            ambulanceNumber = o.optString("ambulanceNumber", def.ambulanceNumber),
            preferNearbyStationPhone = o.optBoolean("preferNearbyStationPhone", def.preferNearbyStationPhone),
            messageTemplate = o.optString("messageTemplate", def.messageTemplate),
            contacts = contacts,
            drowsyRouting = routingFromJson(o.optJSONObject("drowsyRouting"), def.drowsyRouting),
            accidentRouting = routingFromJson(o.optJSONObject("accidentRouting"), def.accidentRouting),
            fireRouting = routingFromJson(o.optJSONObject("fireRouting"), def.fireRouting)
        )
    }

    companion object {
        fun formatEmergencyMessage(
            config: AppConfig,
            eventType: String,
            detail: String,
            durationSec: Float?,
            lat: Double?,
            lng: Double?
        ): String {
            val latStr = lat?.let { String.format(Locale.US, "%.5f", it) } ?: "Unknown"
            val lngStr = lng?.let { String.format(Locale.US, "%.5f", it) } ?: "Unknown"
            val mapsLink = if (lat != null && lng != null) {
                "https://maps.google.com/?q=$latStr,$lngStr"
            } else {
                "GPS unavailable"
            }
            val timeStr = SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date())
            val durStr = durationSec?.let { String.format(Locale.US, "%.1fs", it) } ?: "N/A"

            return config.messageTemplate
                .replace("{eventType}", eventType)
                .replace("{driverName}", config.driverName)
                .replace("{vehicleInfo}", config.vehicleInfo)
                .replace("{bloodGroup}", config.bloodGroup.ifBlank { "N/A" })
                .replace("{detail}", detail)
                .replace("{duration}", durStr)
                .replace("{lat}", latStr)
                .replace("{lng}", lngStr)
                .replace("{mapsLink}", mapsLink)
                .replace("{time}", timeStr)
                .replace("{policeNumber}", config.policeNumber)
                .replace("{fireNumber}", config.fireNumber)
        }
    }
}
