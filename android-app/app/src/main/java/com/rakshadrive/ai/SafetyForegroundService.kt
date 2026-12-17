package com.rakshadrive.ai

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.sqrt

class SafetyForegroundService : Service(), SensorEventListener {

    companion object {
        const val CHANNEL_ID = "rakshadrive_monitor_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_CRASH_IMPACT = "com.rakshadrive.ai.CRASH_IMPACT"
        const val ACTION_ACCEL_TELEMETRY = "com.rakshadrive.ai.ACCEL_TELEMETRY"
        const val EXTRA_G_FORCE = "g_force"
        const val EXTRA_AX = "ax"
        const val EXTRA_AY = "ay"
        const val EXTRA_AZ = "az"
    }

    private lateinit var sensorManager: SensorManager
    private var accelSensor: Sensor? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastImpactBroadcastAt = 0L
    private var lastTelemetryAt = 0L

    override fun onCreate() {
        super.onCreate()
        createChannel()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RakshaDrive::SafetyGuard")
        wakeLock?.acquire(6 * 60 * 60 * 1000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var serviceType = 0
            if (hasPerm(Manifest.permission.CAMERA)) {
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            if (hasPerm(Manifest.permission.ACCESS_FINE_LOCATION) || hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION)) {
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
            if (serviceType != 0) {
                startForeground(NOTIFICATION_ID, notification, serviceType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        accelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        sensorManager.unregisterListener(this)
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onSensorChanged(event: SensorEvent) {
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val mag = sqrt(x * x + y * y + z * z)
        val gForce = if (event.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION) {
            mag / 9.80665f
        } else {
            abs(mag - 9.80665f) / 9.80665f
        }

        val now = System.currentTimeMillis()
        if (now - lastTelemetryAt >= 100L) {
            lastTelemetryAt = now
            val telem = Intent(ACTION_ACCEL_TELEMETRY).apply {
                setPackage(packageName)
                putExtra(EXTRA_G_FORCE, gForce.toDouble())
                putExtra(EXTRA_AX, x.toDouble())
                putExtra(EXTRA_AY, y.toDouble())
                putExtra(EXTRA_AZ, z.toDouble())
            }
            sendBroadcast(telem)
        }

        if (gForce >= 3.5f && now - lastImpactBroadcastAt > 3000L) {
            lastImpactBroadcastAt = now
            val broadcast = Intent(ACTION_CRASH_IMPACT).apply {
                setPackage(packageName)
                putExtra(EXTRA_G_FORCE, gForce.toDouble())
            }
            sendBroadcast(broadcast)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun hasPerm(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "RakshaDrive Safety Monitor",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active drowsiness, crash, and fire protection"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("RakshaDrive AI Active")
            .setContentText("Real-time eye, G-force crash & flame protection running")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }
}
