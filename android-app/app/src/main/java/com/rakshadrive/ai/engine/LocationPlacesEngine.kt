package com.rakshadrive.ai.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import androidx.core.content.ContextCompat
import com.rakshadrive.ai.model.GpsState
import com.rakshadrive.ai.model.NearbyStation
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class NearbyPlacesResult(
    val police: List<NearbyStation> = emptyList(),
    val fire: List<NearbyStation> = emptyList(),
    val hospital: List<NearbyStation> = emptyList()
)

class LocationPlacesEngine(private val context: Context) : LocationListener {

    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var lastLookupAt = 0L
    private var lastLookupLat = 0.0
    private var lastLookupLng = 0.0
    private var onGpsUpdate: ((GpsState) -> Unit)? = null
    private var onNearbyUpdate: ((NearbyPlacesResult) -> Unit)? = null

    var currentGps: GpsState = GpsState()
        private set
    var currentNearby: NearbyPlacesResult = NearbyPlacesResult()
        private set

    companion object {
        fun haversineKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val r = 6371.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
            return r * 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        }

        fun parseOverpassJson(raw: String, originLat: Double, originLng: Double): NearbyPlacesResult {
            val root = JSONObject(raw)
            val elements = root.optJSONArray("elements") ?: return NearbyPlacesResult()
            val police = mutableListOf<NearbyStation>()
            val fire = mutableListOf<NearbyStation>()
            val hospital = mutableListOf<NearbyStation>()

            for (i in 0 until elements.length()) {
                val el = elements.getJSONObject(i)
                val tags = el.optJSONObject("tags") ?: continue
                val center = el.optJSONObject("center")
                val lat = if (el.has("lat")) el.getDouble("lat") else center?.optDouble("lat") ?: continue
                val lng = if (el.has("lon")) el.getDouble("lon") else center?.optDouble("lon") ?: continue
                val amenity = tags.optString("amenity")
                val rawPhone = tags.optString("phone")
                    .ifBlank { tags.optString("contact:phone") }
                    .ifBlank { tags.optString("contact:mobile") }
                    .ifBlank { tags.optString("emergency:phone") }
                val cleanPhone = rawPhone.split(';', ',', '/').firstOrNull()?.trim().orEmpty()
                val name = tags.optString("name")
                    .ifBlank { tags.optString("name:en") }
                    .ifBlank {
                        when (amenity) {
                            "fire_station" -> "Nearby Fire Brigade"
                            "police" -> "Nearby Police Station"
                            else -> "Nearby Hospital"
                        }
                    }
                val address = listOf(
                    tags.optString("addr:street"),
                    tags.optString("addr:suburb"),
                    tags.optString("addr:city")
                ).filter { it.isNotBlank() }.joinToString(", ")

                val dist = haversineKm(originLat, originLng, lat, lng)
                val mapsUrl = String.format(Locale.US, "https://maps.google.com/?q=%.5f,%.5f", lat, lng)
                val item = NearbyStation(
                    id = "${el.optString("type")}-${el.optLong("id")}",
                    name = name,
                    amenity = amenity,
                    phone = cleanPhone,
                    address = address,
                    lat = lat,
                    lng = lng,
                    distanceKm = dist,
                    mapsUrl = mapsUrl
                )

                when (amenity) {
                    "police" -> police.add(item)
                    "fire_station" -> fire.add(item)
                    "hospital" -> hospital.add(item)
                }
            }

            return NearbyPlacesResult(
                police = police.sortedBy { it.distanceKm },
                fire = fire.sortedBy { it.distanceKm },
                hospital = hospital.sortedBy { it.distanceKm }
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun start(
        onGps: (GpsState) -> Unit,
        onNearby: (NearbyPlacesResult) -> Unit
    ) {
        onGpsUpdate = onGps
        onNearbyUpdate = onNearby

        if (!hasLocationPerm()) {
            currentGps = currentGps.copy(status = "Location permission needed")
            onGps(currentGps)
            return
        }

        runCatching {
            val lastKnown = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (lastKnown != null) {
                onLocationChanged(lastKnown)
            }
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2500L, 5f, this)
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 4000L, 10f, this)
            }
        }
    }

    fun stop() {
        runCatching { locationManager.removeUpdates(this) }
    }

    fun refreshNearby(force: Boolean = false) {
        val lat = currentGps.lat ?: return
        val lng = currentGps.lng ?: return
        val now = System.currentTimeMillis()
        val movedKm = if (lastLookupAt > 0L) haversineKm(lastLookupLat, lastLookupLng, lat, lng) else 999.0
        if (!force && now - lastLookupAt < 10 * 60 * 1000L && movedKm < 2.0) return

        lastLookupAt = now
        lastLookupLat = lat
        lastLookupLng = lng

        thread(start = true, isDaemon = true) {
            try {
                val fLat = String.format(Locale.US, "%.5f", lat)
                val fLng = String.format(Locale.US, "%.5f", lng)
                val query = """
                    [out:json][timeout:12];
                    (
                      node["amenity"="police"](around:15000,$fLat,$fLng);
                      way["amenity"="police"](around:15000,$fLat,$fLng);
                      node["amenity"="fire_station"](around:15000,$fLat,$fLng);
                      way["amenity"="fire_station"](around:15000,$fLat,$fLng);
                      node["amenity"="hospital"](around:15000,$fLat,$fLng);
                    );
                    out center 40;
                """.trimIndent()

                val conn = (URL("https://overpass-api.de/api/interpreter").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 8000
                    readTimeout = 9000
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                }
                conn.outputStream.use {
                    it.write(("data=" + URLEncoder.encode(query, "UTF-8")).toByteArray())
                }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    currentNearby = parseOverpassJson(body, lat, lng)
                    currentGps = currentGps.copy(status = "GPS + Nearby Ready")
                    onGpsUpdate?.invoke(currentGps)
                    onNearbyUpdate?.invoke(currentNearby)
                }
            } catch (_: Exception) {
                currentGps = currentGps.copy(status = "GPS Active (Offline fallback)")
                onGpsUpdate?.invoke(currentGps)
            }
        }
    }

    override fun onLocationChanged(location: Location) {
        val speedKmh = if (location.hasSpeed()) (location.speed * 3.6f).toInt() else null
        currentGps = GpsState(
            lat = location.latitude,
            lng = location.longitude,
            accuracyMeters = location.accuracy.toInt(),
            speedKmh = speedKmh,
            status = "GPS Locked (±${location.accuracy.toInt()}m)"
        )
        onGpsUpdate?.invoke(currentGps)
        refreshNearby(force = false)
    }

    @Deprecated("Deprecated in Android API 29")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    private fun hasLocationPerm(): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}
