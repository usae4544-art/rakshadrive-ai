package com.rakshadrive.ai

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.rakshadrive.ai.data.ConfigStore
import com.rakshadrive.ai.engine.AudioAlertEngine
import com.rakshadrive.ai.engine.EmergencyDispatcher
import com.rakshadrive.ai.engine.LocationPlacesEngine
import com.rakshadrive.ai.engine.SafetyEvent
import com.rakshadrive.ai.engine.SafetyStateMachine
import com.rakshadrive.ai.engine.VisionAnalyzer
import com.rakshadrive.ai.model.AlarmStyle
import com.rakshadrive.ai.model.AppConfig
import com.rakshadrive.ai.model.AppTab
import com.rakshadrive.ai.model.Bilingual
import com.rakshadrive.ai.model.LiveVisionSample
import com.rakshadrive.ai.model.PermissionStatus
import com.rakshadrive.ai.model.SafetyLogEntry
import com.rakshadrive.ai.model.SafetyState
import com.rakshadrive.ai.model.UpdateInfo
import com.rakshadrive.ai.ui.RakshaDriveRootScreen
import com.rakshadrive.ai.ui.UiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.sqrt

class MainActivity : ComponentActivity(), SensorEventListener {

    private lateinit var configStore: ConfigStore
    private lateinit var audioEngine: AudioAlertEngine
    private lateinit var locationEngine: LocationPlacesEngine
    private lateinit var previewView: PreviewView
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var visionAnalyzer: VisionAnalyzer
    private lateinit var sensorManager: SensorManager

    private val machine = SafetyStateMachine()
    private var appConfig by mutableStateOf(AppConfig())
    private var uiState by mutableStateOf(UiState())
    private var cameraProvider: ProcessCameraProvider? = null
    private var lastPerclosWarnAt = 0L
    private var lastPeakResetAt = 0L

    private val eyeWaveBuf = ArrayDeque<Float>()
    private val gWaveBuf = ArrayDeque<Float>()
    private val fireWaveBuf = ArrayDeque<Float>()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshPermissions()
        if (uiState.isMonitoring && hasPerm(Manifest.permission.CAMERA)) {
            bindCamera()
        }
    }

    private val crashReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                SafetyForegroundService.ACTION_CRASH_IMPACT -> {
                    val g = intent.getDoubleExtra(SafetyForegroundService.EXTRA_G_FORCE, 0.0).toFloat()
                    onCrashReading(g)
                }
                SafetyForegroundService.ACTION_ACCEL_TELEMETRY -> {
                    val g = intent.getDoubleExtra(SafetyForegroundService.EXTRA_G_FORCE, 0.0).toFloat()
                    val ax = intent.getDoubleExtra(SafetyForegroundService.EXTRA_AX, 0.0).toFloat()
                    val ay = intent.getDoubleExtra(SafetyForegroundService.EXTRA_AY, 0.0).toFloat()
                    val az = intent.getDoubleExtra(SafetyForegroundService.EXTRA_AZ, 0.0).toFloat()
                    updateAccelUi(g, ax, ay, az)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configStore = ConfigStore(this)
        appConfig = configStore.load()
        audioEngine = AudioAlertEngine(this)
        locationEngine = LocationPlacesEngine(this)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        cameraExecutor = Executors.newSingleThreadExecutor()

        previewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }

        visionAnalyzer = VisionAnalyzer(
            configProvider = { appConfig },
            isFrontCameraProvider = { uiState.isFrontCamera },
            onVisionResult = { sample ->
                runOnUiThread {
                    handleVisionSample(sample)
                }
            }
        )

        refreshPermissions()
        requestSafetyPermissions()

        setContent {
            RakshaDriveRootScreen(
                ui = uiState,
                config = appConfig,
                previewView = previewView,
                onSelectTab = { tab -> uiState = uiState.copy(activeTab = tab) },
                onToggleMonitoring = { if (uiState.isMonitoring) stopMonitoring() else startMonitoring() },
                onFlipCamera = { flipCamera() },
                onCancelEmergency = { cancelEmergency() },
                onSimEyeHoldChanged = { hold ->
                    if (hold && !uiState.isMonitoring) startMonitoring()
                    uiState = uiState.copy(simEyeHold = hold)
                },
                onSimEyeToggle = {
                    val next = !uiState.simEyeToggle
                    if (next && !uiState.isMonitoring) startMonitoring()
                    uiState = uiState.copy(simEyeToggle = next)
                },
                onSimAccident = {
                    if (!uiState.isMonitoring) startMonitoring()
                    val ev = machine.triggerAccident(4.5f, System.currentTimeMillis(), appConfig)
                    handleSafetyEvents(ev)
                    syncMachineUi()
                },
                onSimFire = {
                    if (!uiState.isMonitoring) startMonitoring()
                    val ev = machine.triggerFire(0.95f, System.currentTimeMillis(), appConfig)
                    handleSafetyEvents(ev)
                    syncMachineUi()
                },
                onManualSos = { type ->
                    val ev = machine.triggerManualSos(type)
                    handleSafetyEvents(ev)
                    syncMachineUi()
                },
                onRefreshNearby = {
                    locationEngine.refreshNearby(force = true)
                    showToast("Refreshing nearby Police & Fire Brigade...")
                },
                onResetQueue = {
                    val ev = machine.cancelAlert(System.currentTimeMillis())
                    uiState = uiState.copy(activePlan = null)
                    handleSafetyEvents(ev)
                    syncMachineUi()
                },
                onClearLogs = { uiState = uiState.copy(logs = emptyList()) },
                onUpdateConfig = { next ->
                    appConfig = configStore.save(next)
                },
                onTestAlarm = {
                    audioEngine.playTestBurst(appConfig.alarmStyle, appConfig.alarmVolume)
                },
                onRequestPermissions = { requestSafetyPermissions() },
                onCheckUpdates = { checkUpdates(manual = true) },
                onInstallUpdate = { info -> installUpdate(info) },
                onDismissUpdate = { uiState = uiState.copy(updateInfo = null) }
            )
        }

        // Boot splash + background GitHub update check + UI ticker
        lifecycleScope.launch {
            delay(1100L)
            uiState = uiState.copy(showSplash = false)
            checkUpdates(manual = false)
        }

        lifecycleScope.launch {
            while (isActive) {
                delay(80L)
                if (uiState.isMonitoring) {
                    val now = System.currentTimeMillis()
                    if (uiState.simEyeHold || uiState.simEyeToggle) {
                        val ev = machine.stepEyeObservation(
                            faceDetected = true,
                            leftOpenProb = 0.02f,
                            rightOpenProb = 0.02f,
                            nowMs = now,
                            config = appConfig
                        )
                        handleSafetyEvents(ev)
                    }
                    val graceEvents = machine.tickGrace(now)
                    handleSafetyEvents(graceEvents)
                    pushTelemetryWave()
                    syncMachineUi()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter().apply {
            addAction(SafetyForegroundService.ACTION_CRASH_IMPACT)
            addAction(SafetyForegroundService.ACTION_ACCEL_TELEMETRY)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(crashReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(crashReceiver, filter)
        }
        refreshPermissions()
    }

    override fun onPause() {
        runCatching { unregisterReceiver(crashReceiver) }
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (uiState.isMonitoring && hasPerm(Manifest.permission.CAMERA)) {
            bindCamera()
        }
    }

    override fun onDestroy() {
        stopMonitoring()
        audioEngine.release()
        visionAnalyzer.close()
        cameraExecutor.shutdown()
        super.onDestroy()
    }

    private fun startMonitoring() {
        machine.start(System.currentTimeMillis())
        uiState = uiState.copy(isMonitoring = true, simEyeHold = false, simEyeToggle = false)
        addLog("RakshaDrive Native Guard started (ML Kit + CameraX)", "info")

        if (hasPerm(Manifest.permission.CAMERA)) {
            bindCamera()
        } else {
            requestSafetyPermissions()
            showToast("Grant Camera permission for live eye & flame tracking.")
        }

        locationEngine.start(
            onGps = { gps -> runOnUiThread { uiState = uiState.copy(gps = gps) } },
            onNearby = { nb -> runOnUiThread { uiState = uiState.copy(nearby = nb) } }
        )

        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        accel?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }

        runCatching {
            ContextCompat.startForegroundService(this, Intent(this, SafetyForegroundService::class.java))
        }
        syncMachineUi()
    }

    private fun stopMonitoring() {
        machine.stop()
        audioEngine.stopAlarm()
        locationEngine.stop()
        runCatching { sensorManager.unregisterListener(this) }
        runCatching { cameraProvider?.unbindAll() }
        runCatching { stopService(Intent(this, SafetyForegroundService::class.java)) }

        uiState = uiState.copy(
            isMonitoring = false,
            simEyeHold = false,
            simEyeToggle = false,
            vision = LiveVisionSample(),
            safetyState = SafetyState.IDLE,
            eyeClosedSec = 0f,
            graceRemainingSec = 0f
        )
        addLog("Monitoring stopped", "info")
    }

    private fun flipCamera() {
        uiState = uiState.copy(isFrontCamera = !uiState.isFrontCamera)
        if (uiState.isMonitoring && hasPerm(Manifest.permission.CAMERA)) {
            bindCamera()
        }
        showToast(if (uiState.isFrontCamera) "Switched to Front Driver Camera" else "Switched to Rear Dash Camera")
    }

    private fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            runCatching {
                val provider = future.get()
                cameraProvider = provider
                provider.unbindAll()

                val selector = if (uiState.isFrontCamera) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also {
                        it.setAnalyzer(cameraExecutor, visionAnalyzer)
                    }

                provider.bindToLifecycle(this, selector, preview, analysis)
            }.onFailure { err ->
                showToast("Camera init error: ${err.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun handleVisionSample(sample: LiveVisionSample) {
        if (!uiState.isMonitoring) return
        val effectiveSample = if (uiState.simEyeHold || uiState.simEyeToggle) {
            sample.copy(
                faceDetected = true,
                leftEyeOpenProb = 0.02f,
                rightEyeOpenProb = 0.02f,
                eyesStrictlyClosed = true,
                eyesSlightlyOpen = false
            )
        } else {
            sample
        }

        uiState = uiState.copy(vision = effectiveSample)

        val now = System.currentTimeMillis()
        if (!uiState.simEyeHold && !uiState.simEyeToggle) {
            val ev = machine.stepEyeObservation(
                faceDetected = effectiveSample.faceDetected,
                leftOpenProb = effectiveSample.leftEyeOpenProb,
                rightOpenProb = effectiveSample.rightEyeOpenProb,
                nowMs = now,
                config = appConfig
            )
            handleSafetyEvents(ev)
        }

        if (effectiveSample.fireTriggered && appConfig.enableFireDetector) {
            val fEv = machine.triggerFire(effectiveSample.fireConfidence, now, appConfig)
            handleSafetyEvents(fEv)
        }

        if (effectiveSample.perclosPercent >= appConfig.perclosWarnPercent &&
            now - lastPerclosWarnAt > 45_000L &&
            appConfig.voiceAlerts
        ) {
            lastPerclosWarnAt = now
            audioEngine.speak(Bilingual.str(appConfig.language, "voice_perclos"), appConfig.language)
            addLog("High 60s PERCLOS fatigue (${effectiveSample.perclosPercent}%)", "warn")
        }

        syncMachineUi()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!uiState.isMonitoring || !appConfig.enableAccidentDetector) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val mag = sqrt(x * x + y * y + z * z)
        val gForce = if (event.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION) {
            mag / 9.80665f
        } else {
            abs(mag - 9.80665f) / 9.80665f
        }
        updateAccelUi(gForce, x, y, z)
        onCrashReading(gForce)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun updateAccelUi(gForce: Float, x: Float, y: Float, z: Float) {
        val now = System.currentTimeMillis()
        val newPeak = if (gForce > uiState.gForcePeak || now - lastPeakResetAt > 2000L) {
            lastPeakResetAt = now
            gForce
        } else {
            uiState.gForcePeak
        }
        uiState = uiState.copy(
            gForceNow = gForce,
            gForcePeak = newPeak,
            accelX = x,
            accelY = y,
            accelZ = z
        )
    }

    private fun onCrashReading(gForce: Float) {
        if (!uiState.isMonitoring || !appConfig.enableAccidentDetector) return
        if (gForce >= appConfig.accidentThresholdG) {
            val ev = machine.triggerAccident(gForce, System.currentTimeMillis(), appConfig)
            handleSafetyEvents(ev)
            syncMachineUi()
        }
    }

    private fun cancelEmergency() {
        val ev = machine.cancelAlert(System.currentTimeMillis())
        uiState = uiState.copy(simEyeHold = false, simEyeToggle = false)
        handleSafetyEvents(ev)
        syncMachineUi()
    }

    private fun handleSafetyEvents(events: List<SafetyEvent>) {
        val lang = appConfig.language
        for (ev in events) {
            when (ev) {
                is SafetyEvent.DrowsyAlarmStarted -> {
                    addLog("3s+ Eye-Closed Alarm started (${String.format("%.1fs", ev.closedSec)})", "warn")
                    audioEngine.startAlarm(
                        style = appConfig.alarmStyle,
                        volume = appConfig.alarmVolume,
                        vibrate = appConfig.vibrateEnabled,
                        voiceText = if (appConfig.voiceAlerts) Bilingual.str(lang, "voice_drowsy") else null,
                        lang = lang
                    )
                }
                is SafetyEvent.DriverRecovered -> {
                    addLog("Driver eyes opened — alarm cleared", "info")
                    audioEngine.stopAlarm()
                }
                is SafetyEvent.GraceStarted -> {
                    val style = if (ev.triggerType == "fire") AlarmStyle.FIRE else appConfig.alarmStyle
                    val voiceKey = when (ev.triggerType) {
                        "fire" -> "voice_fire"
                        "accident" -> "voice_accident"
                        else -> "voice_escalation"
                    }
                    addLog("SOS Countdown (${ev.graceSec.toInt()}s): ${ev.detail}", if (ev.triggerType == "fire") "fire" else "danger")
                    audioEngine.startAlarm(
                        style = style,
                        volume = appConfig.alarmVolume,
                        vibrate = appConfig.vibrateEnabled,
                        voiceText = if (appConfig.voiceAlerts) Bilingual.str(lang, voiceKey) else null,
                        lang = lang
                    )
                }
                is SafetyEvent.DispatchEmergency -> {
                    val plan = EmergencyDispatcher.buildPlan(
                        triggerType = ev.triggerType,
                        detail = ev.detail,
                        durationSec = ev.durationSec,
                        config = appConfig,
                        gps = uiState.gps,
                        nearby = uiState.nearby
                    )
                    val executed = EmergencyDispatcher.executePlan(this, plan, appConfig.automationMode)
                    uiState = uiState.copy(activePlan = executed, activeTab = AppTab.DISPATCH)
                    addLog("DISPATCHED [${executed.eventType}] — ${executed.actions.size} actions", if (ev.triggerType == "fire") "fire" else "danger")
                    showToast("${executed.eventType}: ${executed.actions.size} alerts!")
                }
                is SafetyEvent.AlertCancelled -> {
                    addLog("Alert cancelled by driver", "info")
                    audioEngine.stopAlarm()
                }
                else -> {}
            }
        }
    }

    private fun syncMachineUi() {
        uiState = uiState.copy(
            safetyState = machine.state,
            eyeClosedSec = machine.eyeClosedMs / 1000f,
            graceRemainingSec = machine.graceRemainingMs / 1000f,
            statusDetail = machine.pendingDetail
        )
    }

    private fun pushTelemetryWave() {
        val eyeVal = when {
            uiState.simEyeHold || uiState.simEyeToggle -> 0.05f
            uiState.vision.leftEyeOpenProb >= 0f && uiState.vision.rightEyeOpenProb >= 0f ->
                (uiState.vision.leftEyeOpenProb + uiState.vision.rightEyeOpenProb) / 2f
            else -> 0.5f
        }
        val gVal = (uiState.gForceNow / appConfig.accidentThresholdG.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val fireVal = uiState.vision.fireConfidence.coerceIn(0f, 1f)

        eyeWaveBuf.addLast(eyeVal)
        gWaveBuf.addLast(gVal)
        fireWaveBuf.addLast(fireVal)
        while (eyeWaveBuf.size > 70) eyeWaveBuf.removeFirst()
        while (gWaveBuf.size > 70) gWaveBuf.removeFirst()
        while (fireWaveBuf.size > 70) fireWaveBuf.removeFirst()

        uiState = uiState.copy(
            eyeWave = eyeWaveBuf.toList(),
            gWave = gWaveBuf.toList(),
            fireWave = fireWaveBuf.toList()
        )
    }

    private fun addLog(message: String, level: String) {
        val time = SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date())
        val updated = (listOf(SafetyLogEntry(time, message, level)) + uiState.logs).take(60)
        uiState = uiState.copy(logs = updated)
    }

    private fun showToast(msg: String) {
        uiState = uiState.copy(toastMsg = msg)
        lifecycleScope.launch {
            delay(3000L)
            if (uiState.toastMsg == msg) {
                uiState = uiState.copy(toastMsg = null)
            }
        }
    }

    private fun checkUpdates(manual: Boolean) {
        if (manual) showToast("Checking GitHub Releases...")
        UpdateManager.checkLatestRelease(manual) { infoJson ->
            runOnUiThread {
                val info = UpdateInfo(
                    hasUpdate = infoJson.optBoolean("hasUpdate", false),
                    version = infoJson.optString("version", ""),
                    notes = infoJson.optString("notes", ""),
                    downloadUrl = infoJson.optString("downloadUrl", ""),
                    message = infoJson.optString("message", ""),
                    manual = infoJson.optBoolean("manual", false)
                )
                if (info.hasUpdate) {
                    uiState = uiState.copy(updateInfo = info)
                } else if (manual) {
                    showToast(info.message.ifBlank { "Already on latest v${BuildConfig.VERSION_NAME}" })
                }
            }
        }
    }

    private fun installUpdate(info: UpdateInfo) {
        UpdateManager.downloadAndInstallApk(this, info.downloadUrl, info.version) { msg ->
            runOnUiThread {
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun requestSafetyPermissions() {
        val list = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.SEND_SMS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = list.filter { !hasPerm(it) }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun refreshPermissions() {
        val canInstall = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            packageManager.canRequestPackageInstalls()
        } else {
            true
        }
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPerm(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        uiState = uiState.copy(
            perms = PermissionStatus(
                camera = hasPerm(Manifest.permission.CAMERA),
                location = hasPerm(Manifest.permission.ACCESS_FINE_LOCATION) || hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION),
                call = hasPerm(Manifest.permission.CALL_PHONE),
                sms = hasPerm(Manifest.permission.SEND_SMS),
                notifications = notif,
                installPackages = canInstall
            )
        )
    }

    private fun hasPerm(perm: String): Boolean {
        return ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
    }
}
