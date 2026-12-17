package com.rakshadrive.ai.engine

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.rakshadrive.ai.data.ConfigStore
import com.rakshadrive.ai.model.AppConfig
import com.rakshadrive.ai.model.AutomationMode
import com.rakshadrive.ai.model.DispatchAction
import com.rakshadrive.ai.model.DispatchPlan
import com.rakshadrive.ai.model.GpsState
import com.rakshadrive.ai.model.NearbyStation
import java.net.URLEncoder

object EmergencyDispatcher {

    fun normalizeTel(phone: String): String = phone.replace(Regex("[^\\d+]"), "")

    fun normalizeWa(phone: String): String = phone.replace(Regex("[^\\d]"), "")

    fun buildPlan(
        triggerType: String,
        detail: String,
        durationSec: Float?,
        config: AppConfig,
        gps: GpsState,
        nearby: NearbyPlacesResult
    ): DispatchPlan {
        val eventType = when (triggerType) {
            "drowsy" -> "DROWSY DRIVER UNRESPONSIVE"
            "accident" -> "VEHICLE ACCIDENT / IMPACT"
            "fire" -> "VEHICLE FIRE EMERGENCY"
            else -> "DRIVER EMERGENCY"
        }

        val message = ConfigStore.formatEmergencyMessage(
            config = config,
            eventType = eventType,
            detail = detail,
            durationSec = durationSec,
            lat = gps.lat,
            lng = gps.lng
        )

        val rules = when (triggerType) {
            "accident" -> config.accidentRouting
            "fire" -> config.fireRouting
            else -> config.drowsyRouting
        }

        val actions = mutableListOf<DispatchAction>()
        val encodedMsg = URLEncoder.encode(message, "UTF-8").replace("+", "%20")

        fun addServiceCall(key: String, label: String, fallbackPhone: String, nearest: NearbyStation?, defaultSubtitle: String) {
            val chosenPhone = if (config.preferNearbyStationPhone && !nearest?.phone.isNullOrBlank()) {
                nearest!!.phone
            } else {
                fallbackPhone
            }
            val clean = normalizeTel(chosenPhone)
            if (clean.isBlank()) return
            val sub = if (nearest != null) {
                "${nearest.name} (${String.format("%.1f", nearest.distanceKm)} km)"
            } else {
                defaultSubtitle
            }
            actions.add(
                DispatchAction(
                    id = "$key-call-${actions.size}",
                    channel = "call",
                    label = label,
                    subtitle = sub,
                    phone = clean,
                    url = "tel:$clean",
                    mapsUrl = nearest?.mapsUrl.orEmpty(),
                    message = message,
                    status = if (config.automationMode == AutomationMode.SAFE_TEST) "SIMULATED" else "PENDING"
                )
            )
        }

        if (triggerType == "fire" && rules.callFire) {
            addServiceCall("fire", "Call Fire Brigade", config.fireNumber, nearby.fire.firstOrNull(), "Fire Brigade Control")
        }
        if (rules.callPolice) {
            addServiceCall("police", "Call Nearby Police", config.policeNumber, nearby.police.firstOrNull(), "Police Control")
        }
        if (rules.callAmbulance) {
            addServiceCall("ambulance", "Call Ambulance", config.ambulanceNumber, nearby.hospital.firstOrNull(), "Medical Emergency")
        }

        if (rules.callRelatives) {
            for (c in config.contacts) {
                val p = normalizeTel(c.phone)
                if (c.call && p.isNotBlank()) {
                    actions.add(
                        DispatchAction(
                            id = "${c.id}-call",
                            channel = "call",
                            label = "Call ${c.name}",
                            subtitle = c.relation,
                            phone = p,
                            url = "tel:$p",
                            mapsUrl = "",
                            message = message,
                            status = if (config.automationMode == AutomationMode.SAFE_TEST) "SIMULATED" else "PENDING"
                        )
                    )
                }
            }
        }

        for (c in config.contacts) {
            val pTel = normalizeTel(c.phone)
            val pWa = normalizeWa(c.phone)
            if (pTel.isBlank()) continue
            if (rules.whatsappRelatives && c.whatsapp && pWa.isNotBlank()) {
                actions.add(
                    DispatchAction(
                        id = "${c.id}-wa",
                        channel = "whatsapp",
                        label = "WhatsApp ${c.name}",
                        subtitle = c.relation,
                        phone = pTel,
                        url = "https://wa.me/$pWa?text=$encodedMsg",
                        mapsUrl = "",
                        message = message,
                        status = if (config.automationMode == AutomationMode.SAFE_TEST) "SIMULATED" else "READY"
                    )
                )
            }
            if (rules.smsRelatives && c.sms) {
                actions.add(
                    DispatchAction(
                        id = "${c.id}-sms",
                        channel = "sms",
                        label = "SMS ${c.name}",
                        subtitle = c.relation,
                        phone = pTel,
                        url = "sms:$pTel?body=$encodedMsg",
                        mapsUrl = "",
                        message = message,
                        status = if (config.automationMode == AutomationMode.SAFE_TEST) "SIMULATED" else "PENDING"
                    )
                )
            }
        }

        if (triggerType != "fire" && rules.callFire) {
            addServiceCall("fire", "Call Fire Brigade", config.fireNumber, nearby.fire.firstOrNull(), "Fire Brigade Control")
        }

        return DispatchPlan(
            id = "sos-${System.currentTimeMillis()}",
            triggerType = triggerType,
            eventType = eventType,
            detail = detail,
            message = message,
            actions = actions
        )
    }

    fun executePlan(context: Context, plan: DispatchPlan, mode: AutomationMode): DispatchPlan {
        if (mode == AutomationMode.SAFE_TEST) {
            return plan
        }

        var callPlaced = false
        var waLaunched = false
        val updatedActions = plan.actions.map { act ->
            when (act.channel) {
                "sms" -> {
                    if (hasPerm(context, Manifest.permission.SEND_SMS)) {
                        val sent = runCatching {
                            val smsMgr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                context.getSystemService(SmsManager::class.java)
                            } else {
                                @Suppress("DEPRECATION")
                                SmsManager.getDefault()
                            }
                            val parts = smsMgr.divideMessage(act.message)
                            smsMgr.sendMultipartTextMessage(act.phone, null, parts, null, null)
                            true
                        }.getOrDefault(false)
                        act.copy(status = if (sent) "SENT SMS" else "TAP TO SEND")
                    } else {
                        act.copy(status = "NO SMS PERM")
                    }
                }
                "call" -> {
                    if (!callPlaced) {
                        val launched = launchUrl(
                            context,
                            if (hasPerm(context, Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL,
                            act.url
                        )
                        if (launched) {
                            callPlaced = true
                            act.copy(status = "CALLING")
                        } else {
                            act.copy(status = "TAP TO CALL")
                        }
                    } else {
                        act.copy(status = "QUEUED")
                    }
                }
                "whatsapp" -> {
                    if (!waLaunched) {
                        val launched = launchUrl(context, Intent.ACTION_VIEW, act.url)
                        if (launched) {
                            waLaunched = true
                            act.copy(status = "OPENED WA")
                        } else {
                            act.copy(status = "TAP FOR WA")
                        }
                    } else {
                        act.copy(status = "READY")
                    }
                }
                else -> act
            }
        }

        return plan.copy(actions = updatedActions)
    }

    fun launchUrl(context: Context, intentAction: String, uriStr: String): Boolean {
        return runCatching {
            val intent = Intent(intentAction, Uri.parse(uriStr)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun hasPerm(context: Context, perm: String): Boolean {
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }
}
