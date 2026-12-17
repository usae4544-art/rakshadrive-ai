package com.rakshadrive.ai.ui

import android.content.Intent
import android.content.res.Configuration
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rakshadrive.ai.BuildConfig
import com.rakshadrive.ai.R
import com.rakshadrive.ai.engine.EmergencyDispatcher
import com.rakshadrive.ai.engine.NearbyPlacesResult
import com.rakshadrive.ai.model.AlarmStyle
import com.rakshadrive.ai.model.AppConfig
import com.rakshadrive.ai.model.AppTab
import com.rakshadrive.ai.model.AutomationMode
import com.rakshadrive.ai.model.Bilingual
import com.rakshadrive.ai.model.DispatchPlan
import com.rakshadrive.ai.model.FireSensitivity
import com.rakshadrive.ai.model.GpsState
import com.rakshadrive.ai.model.LiveVisionSample
import com.rakshadrive.ai.model.PermissionStatus
import com.rakshadrive.ai.model.RelativeContact
import com.rakshadrive.ai.model.SafetyLogEntry
import com.rakshadrive.ai.model.SafetyState
import com.rakshadrive.ai.model.TriggerRouting
import com.rakshadrive.ai.model.UpdateInfo
import kotlin.math.roundToInt

data class UiState(
    val showSplash: Boolean = true,
    val activeTab: AppTab = AppTab.COCKPIT,
    val safetyState: SafetyState = SafetyState.IDLE,
    val isMonitoring: Boolean = false,
    val isFrontCamera: Boolean = true,
    val eyeClosedSec: Float = 0f,
    val graceRemainingSec: Float = 0f,
    val statusDetail: String = "",
    val gForceNow: Float = 0f,
    val gForcePeak: Float = 0f,
    val accelX: Float = 0f,
    val accelY: Float = 0f,
    val accelZ: Float = 0f,
    val vision: LiveVisionSample = LiveVisionSample(),
    val gps: GpsState = GpsState(),
    val nearby: NearbyPlacesResult = NearbyPlacesResult(),
    val activePlan: DispatchPlan? = null,
    val logs: List<SafetyLogEntry> = emptyList(),
    val eyeWave: List<Float> = emptyList(),
    val gWave: List<Float> = emptyList(),
    val fireWave: List<Float> = emptyList(),
    val simEyeHold: Boolean = false,
    val simEyeToggle: Boolean = false,
    val perms: PermissionStatus = PermissionStatus(),
    val updateInfo: UpdateInfo? = null,
    val toastMsg: String? = null
)

@Composable
fun RakshaDriveRootScreen(
    ui: UiState,
    config: AppConfig,
    previewView: PreviewView,
    onSelectTab: (AppTab) -> Unit,
    onToggleMonitoring: () -> Unit,
    onFlipCamera: () -> Unit,
    onCancelEmergency: () -> Unit,
    onSimEyeHoldChanged: (Boolean) -> Unit,
    onSimEyeToggle: () -> Unit,
    onSimAccident: () -> Unit,
    onSimFire: () -> Unit,
    onManualSos: (String) -> Unit,
    onRefreshNearby: () -> Unit,
    onResetQueue: () -> Unit,
    onClearLogs: () -> Unit,
    onUpdateConfig: (AppConfig) -> Unit,
    onTestAlarm: () -> Unit,
    onRequestPermissions: () -> Unit,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: (UpdateInfo) -> Unit,
    onDismissUpdate: () -> Unit
) {
    val configScreen = LocalConfiguration.current
    val isLandscape = configScreen.orientation == Configuration.ORIENTATION_LANDSCAPE
    val lang = config.language

    Box(modifier = Modifier.fillMaxSize()) {
        LivingLiquidGlassBackdrop(
            safetyState = ui.safetyState,
            flashOn = config.screenFlash
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            // Nova Liquid Glass Floating Top Bar
            LiquidGlassPill(
                modifier = Modifier.fillMaxWidth(),
                padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Image(
                            painter = painterResource(id = R.drawable.logo_rakshadrive),
                            contentDescription = "RakshaDrive AI",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .border(1.dp, NovaColors.ElectricCyan.copy(alpha = 0.6f), RoundedCornerShape(11.dp))
                        )
                        Spacer(Modifier.width(9.dp))
                        Column {
                            Text(
                                text = "RakshaDrive AI",
                                color = NovaColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                            Text(
                                text = Bilingual.str(lang, "subtitle"),
                                color = NovaColors.TextMuted,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        val isSafe = config.automationMode == AutomationMode.SAFE_TEST
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (isSafe) NovaColors.AmberWarn.copy(alpha = 0.18f) else NovaColors.MintSecure.copy(alpha = 0.2f))
                                .border(1.dp, if (isSafe) NovaColors.AmberWarn else NovaColors.MintSecure, RoundedCornerShape(50))
                                .clickable {
                                    val next = if (isSafe) AutomationMode.LIVE_NATIVE else AutomationMode.SAFE_TEST
                                    onUpdateConfig(config.copy(automationMode = next))
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (isSafe) "SAFE TEST" else "LIVE SOS",
                                color = if (isSafe) NovaColors.AmberWarn else NovaColors.MintSecure,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(NovaColors.ElectricCyan.copy(alpha = 0.18f))
                                .border(1.dp, NovaColors.ElectricCyan.copy(alpha = 0.55f), RoundedCornerShape(50))
                                .clickable {
                                    val nextLang = if (lang == "en") "hi" else "en"
                                    onUpdateConfig(config.copy(language = nextLang))
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (lang == "en") "EN" else "HI",
                                color = NovaColors.ElectricCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }

            // GitHub Update Banner
            AnimatedVisibility(visible = ui.updateInfo?.hasUpdate == true) {
                ui.updateInfo?.let { info ->
                    LiquidGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        accentBorder = NovaColors.ElectricCyan,
                        padding = PaddingValues(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Update Available: ${info.version}",
                                    color = NovaColors.ElectricCyan,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = info.notes.ifBlank { "Tap Update Now to install from GitHub Releases." },
                                    color = NovaColors.TextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                LiquidGlassButton(
                                    text = "Update",
                                    onClick = { onInstallUpdate(info) },
                                    startColor = Color(0xFF10B981),
                                    endColor = Color(0xFF059669),
                                    textColor = Color(0xFF022015),
                                    fontSizeSp = 11,
                                    verticalPadding = 6.dp
                                )
                                LiquidGlassButton(
                                    text = "✕",
                                    onClick = onDismissUpdate,
                                    fontSizeSp = 11,
                                    verticalPadding = 6.dp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Main Tab Content
            Box(modifier = Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = ui.activeTab,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "tabTransition"
                ) { tab ->
                    when (tab) {
                        AppTab.COCKPIT -> CockpitTab(
                            ui = ui,
                            config = config,
                            isLandscape = isLandscape,
                            previewView = previewView,
                            onToggleMonitoring = onToggleMonitoring,
                            onFlipCamera = onFlipCamera,
                            onCancelEmergency = onCancelEmergency,
                            onSimEyeHoldChanged = onSimEyeHoldChanged,
                            onSimEyeToggle = onSimEyeToggle,
                            onSimAccident = onSimAccident,
                            onSimFire = onSimFire,
                            onManualSos = onManualSos,
                            onRefreshNearby = onRefreshNearby
                        )
                        AppTab.DISPATCH -> DispatchQueueTab(
                            ui = ui,
                            onResetQueue = onResetQueue,
                            onClearLogs = onClearLogs
                        )
                        AppTab.CONTACTS -> ContactsTab(
                            ui = ui,
                            config = config,
                            onUpdateConfig = onUpdateConfig,
                            onRefreshNearby = onRefreshNearby
                        )
                        AppTab.SETTINGS -> CustomizeTab(
                            ui = ui,
                            config = config,
                            onUpdateConfig = onUpdateConfig,
                            onTestAlarm = onTestAlarm,
                            onRequestPermissions = onRequestPermissions,
                            onCheckUpdates = onCheckUpdates
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Floating Nova Liquid Glass Bottom Capsule Navigation
            LiquidGlassPill(
                modifier = Modifier.fillMaxWidth(),
                padding = PaddingValues(horizontal = 6.dp, vertical = 5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    val items = listOf(
                        Triple(AppTab.COCKPIT, Bilingual.str(lang, "tab_cockpit"), Icons.Rounded.DirectionsCar),
                        Triple(AppTab.DISPATCH, Bilingual.str(lang, "tab_queue"), Icons.Rounded.NotificationsActive),
                        Triple(AppTab.CONTACTS, Bilingual.str(lang, "tab_contacts"), Icons.Rounded.Contacts),
                        Triple(AppTab.SETTINGS, Bilingual.str(lang, "tab_settings"), Icons.Rounded.Settings)
                    )
                    for ((tab, title, icon) in items) {
                        val selected = ui.activeTab == tab
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (selected) NovaColors.ElectricCyan.copy(alpha = 0.24f) else Color.Transparent
                                )
                                .border(
                                    width = if (selected) 1.dp else 0.dp,
                                    color = if (selected) NovaColors.ElectricCyan.copy(alpha = 0.65f) else Color.Transparent,
                                    shape = RoundedCornerShape(50)
                                )
                                .clickable { onSelectTab(tab) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = title,
                                tint = if (selected) NovaColors.ElectricCyan else NovaColors.TextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = title,
                                color = if (selected) NovaColors.TextPrimary else NovaColors.TextMuted,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                maxLines = 1
                            )
                            if (tab == AppTab.DISPATCH && (ui.activePlan?.actions?.size ?: 0) > 0) {
                                Spacer(Modifier.width(4.dp))
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFEF4444)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${ui.activePlan?.actions?.size}",
                                        color = Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating Toast
        AnimatedVisibility(
            visible = ui.toastMsg != null,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 86.dp)
        ) {
            LiquidGlassPill(
                padding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = ui.toastMsg.orEmpty(),
                    color = NovaColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        SplashScreenOverlay(visible = ui.showSplash)
    }
}

@Composable
private fun CockpitTab(
    ui: UiState,
    config: AppConfig,
    isLandscape: Boolean,
    previewView: PreviewView,
    onToggleMonitoring: () -> Unit,
    onFlipCamera: () -> Unit,
    onCancelEmergency: () -> Unit,
    onSimEyeHoldChanged: (Boolean) -> Unit,
    onSimEyeToggle: () -> Unit,
    onSimAccident: () -> Unit,
    onSimFire: () -> Unit,
    onManualSos: (String) -> Unit,
    onRefreshNearby: () -> Unit
) {
    val context = LocalContext.current
    val lang = config.language
    val scroll = rememberScrollState()

    val stateAccent = when (ui.safetyState) {
        SafetyState.MONITORING -> NovaColors.MintSecure
        SafetyState.EYES_CLOSING -> NovaColors.AmberWarn
        SafetyState.FIRE_GRACE -> NovaColors.FireOrange
        SafetyState.DROWSY_ALARM,
        SafetyState.ESCALATION_GRACE,
        SafetyState.ACCIDENT_GRACE,
        SafetyState.EMERGENCY_ACTIVE -> NovaColors.CoralDanger
        else -> NovaColors.ElectricCyan
    }

    val stateHeadline = when (ui.safetyState) {
        SafetyState.IDLE -> Bilingual.str(lang, "status_idle")
        SafetyState.MONITORING -> Bilingual.str(lang, "status_monitoring")
        SafetyState.EYES_CLOSING -> Bilingual.str(lang, "status_closing")
        SafetyState.DROWSY_ALARM -> Bilingual.str(lang, "status_alarm")
        SafetyState.ESCALATION_GRACE -> Bilingual.str(lang, "status_escalation")
        SafetyState.ACCIDENT_GRACE -> Bilingual.str(lang, "status_accident")
        SafetyState.FIRE_GRACE -> Bilingual.str(lang, "status_fire")
        SafetyState.EMERGENCY_ACTIVE -> Bilingual.str(lang, "status_active")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Status Banner
        LiquidGlassCard(accentBorder = stateAccent) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stateHeadline,
                        color = stateAccent,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        text = ui.statusDetail.ifBlank {
                            "Alarm @ ${config.eyeAlarmSeconds}s • Auto-Call @ ${config.eyeCallSeconds}s • Strict Eye <= ${(config.eyeClosedThreshold * 100).toInt()}%"
                        },
                        color = NovaColors.TextMuted,
                        fontSize = 11.sp
                    )
                }
                if (ui.graceRemainingSec > 0f) {
                    Text(
                        text = String.format("%.1fs", ui.graceRemainingSec),
                        color = NovaColors.AmberWarn,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
                LiquidGlassButton(
                    text = if (ui.isMonitoring) Bilingual.str(lang, "stop_guard") else Bilingual.str(lang, "start_guard"),
                    onClick = onToggleMonitoring,
                    startColor = if (ui.isMonitoring) Color(0xFFEF4444) else Color(0xFF34D399),
                    endColor = if (ui.isMonitoring) Color(0xFFB91C1C) else Color(0xFF059669),
                    textColor = if (ui.isMonitoring) Color.White else Color(0xFF022015),
                    fontSizeSp = 12,
                    verticalPadding = 9.dp
                )
            }
        }

        // Giant Cancel / Awake Button
        val showCancel = ui.safetyState == SafetyState.DROWSY_ALARM ||
            ui.safetyState == SafetyState.ESCALATION_GRACE ||
            ui.safetyState == SafetyState.ACCIDENT_GRACE ||
            ui.safetyState == SafetyState.FIRE_GRACE ||
            ui.safetyState == SafetyState.EMERGENCY_ACTIVE

        AnimatedVisibility(visible = showCancel) {
            val btnLabel = when (ui.safetyState) {
                SafetyState.EMERGENCY_ACTIVE -> Bilingual.str(lang, "btn_reset_sos")
                SafetyState.DROWSY_ALARM -> Bilingual.str(lang, "btn_awake")
                else -> Bilingual.str(lang, "btn_false_alarm")
            }
            LiquidGlassButton(
                text = btnLabel,
                onClick = onCancelEmergency,
                modifier = Modifier.fillMaxWidth(),
                startColor = if (ui.safetyState == SafetyState.EMERGENCY_ACTIVE) Color(0xFFEF4444) else Color(0xFFFBBF24),
                endColor = if (ui.safetyState == SafetyState.EMERGENCY_ACTIVE) Color(0xFFDC2626) else Color(0xFFD97706),
                textColor = if (ui.safetyState == SafetyState.EMERGENCY_ACTIVE) Color.White else Color(0xFF1A1000),
                fontSizeSp = 15,
                verticalPadding = 16.dp
            )
        }

        // Responsive Split: Side-by-side in Landscape, Stacked in Portrait
        if (isLandscape) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidGlassCard(modifier = Modifier.weight(1.1f)) {
                    CameraVisionHud(
                        previewView = previewView,
                        vision = ui.vision,
                        isMonitoring = ui.isMonitoring,
                        isFrontCamera = ui.isFrontCamera,
                        onFlipCamera = onFlipCamera
                    )
                }
                LiquidGlassCard(modifier = Modifier.weight(0.9f)) {
                    RingAndSimControls(
                        ui = ui,
                        config = config,
                        onSimEyeHoldChanged = onSimEyeHoldChanged,
                        onSimEyeToggle = onSimEyeToggle,
                        onSimAccident = onSimAccident,
                        onSimFire = onSimFire,
                        onManualSos = onManualSos
                    )
                }
            }
        } else {
            LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                CameraVisionHud(
                    previewView = previewView,
                    vision = ui.vision,
                    isMonitoring = ui.isMonitoring,
                    isFrontCamera = ui.isFrontCamera,
                    onFlipCamera = onFlipCamera
                )
            }
            LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                RingAndSimControls(
                    ui = ui,
                    config = config,
                    onSimEyeHoldChanged = onSimEyeHoldChanged,
                    onSimEyeToggle = onSimEyeToggle,
                    onSimAccident = onSimAccident,
                    onSimFire = onSimFire,
                    onManualSos = onManualSos
                )
            }
        }

        // Live Real-Time Telemetry & Nearby Services
        LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "REAL-TIME TELEMETRY & NEARBY SOS",
                        color = NovaColors.ElectricCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    LiquidGlassButton(
                        text = "Refresh GPS",
                        onClick = onRefreshNearby,
                        fontSizeSp = 11,
                        verticalPadding = 5.dp
                    )
                }

                LiveTelemetryOscilloscope(
                    eyeSeries = ui.eyeWave,
                    gSeries = ui.gWave,
                    fireSeries = ui.fireWave
                )

                Text(
                    text = "Eye Open L/R: ${if (ui.vision.leftEyeOpenProb >= 0) "${(ui.vision.leftEyeOpenProb * 100).toInt()}%" else "--"}/${if (ui.vision.rightEyeOpenProb >= 0) "${(ui.vision.rightEyeOpenProb * 100).toInt()}%" else "--"} • PERCLOS: ${ui.vision.perclosPercent}% • G-XYZ: ${String.format("%.1f, %.1f, %.1f", ui.accelX, ui.accelY, ui.accelZ)} (${String.format("%.2fG", ui.gForceNow)}) • Flame: ${(ui.vision.fireConfidence * 100).toInt()}%",
                    color = NovaColors.TextMuted,
                    fontSize = 11.sp
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TelemetryBarCard(
                        title = "60s PERCLOS",
                        valueText = "${ui.vision.perclosPercent}%",
                        progress = (ui.vision.perclosPercent / 50f).coerceIn(0f, 1f),
                        barColor = if (ui.vision.perclosPercent >= config.perclosWarnPercent) NovaColors.CoralDanger else NovaColors.MintSecure,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryBarCard(
                        title = "Crash G-Force",
                        valueText = String.format("%.2fG / %.1fG", ui.gForcePeak, config.accidentThresholdG),
                        progress = (ui.gForcePeak / config.accidentThresholdG).coerceIn(0f, 1f),
                        barColor = if (ui.gForcePeak >= config.accidentThresholdG) NovaColors.CoralDanger else NovaColors.ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryBarCard(
                        title = "Flame Flicker",
                        valueText = "${(ui.vision.fireConfidence * 100).toInt()}%",
                        progress = ui.vision.fireConfidence.coerceIn(0f, 1f),
                        barColor = if (ui.vision.fireConfidence >= 0.55f) NovaColors.FireOrange else NovaColors.MintSecure,
                        modifier = Modifier.weight(1f)
                    )
                }

                // GPS readout
                Text(
                    text = if (ui.gps.lat != null && ui.gps.lng != null) {
                        "GPS: ${String.format("%.5f, %.5f", ui.gps.lat, ui.gps.lng)} • Speed: ${ui.gps.speedKmh ?: 0} km/h (${ui.gps.status})"
                    } else {
                        "GPS: ${ui.gps.status}"
                    },
                    color = NovaColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )

                // Nearest Police & Fire Brigade Quick Cards
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val police = ui.nearby.police.firstOrNull()
                    val fire = ui.nearby.fire.firstOrNull()
                    NearbyServiceMiniCard(
                        title = "Nearest Police",
                        stationName = police?.let { "${it.name} (${String.format("%.1f", it.distanceKm)} km)" }
                            ?: "Fallback: ${config.policeNumber}",
                        phone = if (config.preferNearbyStationPhone && !police?.phone.isNullOrBlank()) police!!.phone else config.policeNumber,
                        mapsUrl = police?.mapsUrl ?: "https://www.google.com/maps/search/police+station+near+me",
                        accent = NovaColors.CoralDanger,
                        onCall = { p -> EmergencyDispatcher.launchUrl(context, Intent.ACTION_DIAL, "tel:$p") },
                        onMaps = { u -> EmergencyDispatcher.launchUrl(context, Intent.ACTION_VIEW, u) },
                        modifier = Modifier.weight(1f)
                    )
                    NearbyServiceMiniCard(
                        title = "Nearest Fire Brigade",
                        stationName = fire?.let { "${it.name} (${String.format("%.1f", it.distanceKm)} km)" }
                            ?: "Fallback: ${config.fireNumber}",
                        phone = if (config.preferNearbyStationPhone && !fire?.phone.isNullOrBlank()) fire!!.phone else config.fireNumber,
                        mapsUrl = fire?.mapsUrl ?: "https://www.google.com/maps/search/fire+station+near+me",
                        accent = NovaColors.FireOrange,
                        onCall = { p -> EmergencyDispatcher.launchUrl(context, Intent.ACTION_DIAL, "tel:$p") },
                        onMaps = { u -> EmergencyDispatcher.launchUrl(context, Intent.ACTION_VIEW, u) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun RingAndSimControls(
    ui: UiState,
    config: AppConfig,
    onSimEyeHoldChanged: (Boolean) -> Unit,
    onSimEyeToggle: () -> Unit,
    onSimAccident: () -> Unit,
    onSimFire: () -> Unit,
    onManualSos: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        EyeClosedTimerRing(
            closedSec = ui.eyeClosedSec,
            alarmSec = config.eyeAlarmSeconds,
            callSec = config.eyeCallSeconds
        )
        Text(
            text = "Alarm: ${config.eyeAlarmSeconds}s  •  Auto-SOS: ${config.eyeCallSeconds}s",
            color = NovaColors.TextMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiquidGlassButton(
                text = "Police SOS",
                onClick = { onManualSos("accident") },
                startColor = Color(0xFFEF4444),
                endColor = Color(0xFFB91C1C),
                modifier = Modifier.weight(1f),
                fontSizeSp = 12
            )
            LiquidGlassButton(
                text = "Fire Brigade SOS",
                onClick = { onManualSos("fire") },
                startColor = Color(0xFFFB923C),
                endColor = Color(0xFFEA580C),
                textColor = Color(0xFF1C0800),
                modifier = Modifier.weight(1f),
                fontSizeSp = 12
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (ui.simEyeHold) NovaColors.AmberWarn else Color(0xFF283A63))
                    .border(1.dp, NovaColors.AmberWarn.copy(alpha = 0.65f), RoundedCornerShape(50))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                onSimEyeHoldChanged(true)
                                tryAwaitRelease()
                                onSimEyeHoldChanged(false)
                            }
                        )
                    }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Hold Eye-Off Sim",
                    color = if (ui.simEyeHold) Color(0xFF1A1000) else NovaColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            LiquidGlassButton(
                text = if (ui.simEyeToggle) "Sim Eye: ON" else "Sim Eye: OFF",
                onClick = onSimEyeToggle,
                modifier = Modifier.weight(1f),
                fontSizeSp = 11,
                verticalPadding = 8.dp
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LiquidGlassButton(
                text = "Sim Accident (4.5G)",
                onClick = onSimAccident,
                modifier = Modifier.weight(1f),
                fontSizeSp = 11,
                verticalPadding = 8.dp
            )
            LiquidGlassButton(
                text = "Sim Fire Flame",
                onClick = onSimFire,
                modifier = Modifier.weight(1f),
                fontSizeSp = 11,
                verticalPadding = 8.dp
            )
        }
    }
}

@Composable
private fun TelemetryBarCard(
    title: String,
    valueText: String,
    progress: Float,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x990D1A38))
            .border(1.dp, NovaColors.ElectricCyan.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            .padding(9.dp)
    ) {
        Text(text = title, color = NovaColors.TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text(text = valueText, color = NovaColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { progress },
            color = barColor,
            trackColor = Color(0xFF1E293B),
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50))
        )
    }
}

@Composable
private fun NearbyServiceMiniCard(
    title: String,
    stationName: String,
    phone: String,
    mapsUrl: String,
    accent: Color,
    onCall: (String) -> Unit,
    onMaps: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x990D1A38))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(text = title, color = NovaColors.TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text(text = stationName, color = NovaColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LiquidGlassButton(
                text = "Call $phone",
                onClick = { onCall(phone) },
                startColor = accent,
                endColor = accent.copy(alpha = 0.7f),
                textColor = Color.Black,
                fontSizeSp = 10,
                verticalPadding = 5.dp,
                modifier = Modifier.weight(1f)
            )
            LiquidGlassButton(
                text = "Maps",
                onClick = { onMaps(mapsUrl) },
                fontSizeSp = 10,
                verticalPadding = 5.dp
            )
        }
    }
}

@Composable
private fun DispatchQueueTab(
    ui: UiState,
    onResetQueue: () -> Unit,
    onClearLogs: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Active Emergency Dispatch Queue",
                        color = NovaColors.ElectricCyan,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (ui.activePlan != null) {
                        LiquidGlassButton(
                            text = "Reset SOS",
                            onClick = onResetQueue,
                            startColor = Color(0xFFEF4444),
                            endColor = Color(0xFFB91C1C),
                            fontSizeSp = 11,
                            verticalPadding = 5.dp
                        )
                    }
                }

                if (ui.activePlan == null) {
                    Text(
                        text = "No active emergency dispatches. When an alarm escalates or Accident/Fire triggers, every Call, WhatsApp & SMS action appears here.",
                        color = NovaColors.TextMuted,
                        fontSize = 12.sp
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xAA081124))
                            .border(1.dp, NovaColors.ElectricCyan.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(text = ui.activePlan.message, color = NovaColors.TextPrimary, fontSize = 12.sp)
                            LiquidGlassButton(
                                text = "Copy SOS Message",
                                onClick = { clipboard.setText(AnnotatedString(ui.activePlan.message)) },
                                fontSizeSp = 11,
                                verticalPadding = 5.dp
                            )
                        }
                    }

                    for (act in ui.activePlan.actions) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x99122347))
                                .border(1.dp, NovaColors.ElectricCyan.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${act.label} [${act.status}]",
                                    color = NovaColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${act.subtitle} • ${act.phone}",
                                    color = NovaColors.TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            LiquidGlassButton(
                                text = when (act.channel) {
                                    "call" -> "Call"
                                    "whatsapp" -> "WhatsApp"
                                    else -> "SMS"
                                },
                                onClick = {
                                    val intentAct = if (act.channel == "call") Intent.ACTION_CALL else Intent.ACTION_VIEW
                                    if (!EmergencyDispatcher.launchUrl(context, intentAct, act.url)) {
                                        EmergencyDispatcher.launchUrl(context, Intent.ACTION_VIEW, act.url)
                                    }
                                },
                                startColor = when (act.channel) {
                                    "call" -> Color(0xFFEF4444)
                                    "whatsapp" -> Color(0xFF10B981)
                                    else -> Color(0xFF38BDF8)
                                },
                                endColor = when (act.channel) {
                                    "call" -> Color(0xFFB91C1C)
                                    "whatsapp" -> Color(0xFF059669)
                                    else -> Color(0xFF2563EB)
                                },
                                fontSizeSp = 11,
                                verticalPadding = 6.dp
                            )
                        }
                    }
                }
            }
        }

        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Safety Event Log",
                        color = NovaColors.ElectricCyan,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    LiquidGlassButton(
                        text = "Clear",
                        onClick = onClearLogs,
                        fontSizeSp = 11,
                        verticalPadding = 5.dp
                    )
                }
                if (ui.logs.isEmpty()) {
                    Text("No safety events yet.", color = NovaColors.TextMuted, fontSize = 12.sp)
                } else {
                    for (entry in ui.logs.take(25)) {
                        val bar = when (entry.level) {
                            "warn" -> NovaColors.AmberWarn
                            "danger" -> NovaColors.CoralDanger
                            "fire" -> NovaColors.FireOrange
                            else -> NovaColors.ElectricCyan
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x880B162D))
                                .border(1.dp, bar.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "${entry.time} — ${entry.message}",
                                color = NovaColors.TextPrimary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactsTab(
    ui: UiState,
    config: AppConfig,
    onUpdateConfig: (AppConfig) -> Unit,
    onRefreshNearby: () -> Unit
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    var newName by remember { mutableStateOf("") }
    var newRel by remember { mutableStateOf("") }
    var newPhone by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Emergency Contacts (Relatives)",
                    color = NovaColors.ElectricCyan,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                for ((idx, c) in config.contacts.withIndex()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x99122347))
                            .border(1.dp, NovaColors.ElectricCyan.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("${c.name} (${c.relation})", color = NovaColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(c.phone, color = NovaColors.TextMuted, fontSize = 12.sp)
                            }
                            LiquidGlassButton(
                                text = "Remove",
                                onClick = {
                                    val updated = config.contacts.toMutableList().apply { removeAt(idx) }
                                    onUpdateConfig(config.copy(contacts = updated))
                                },
                                startColor = Color(0xFFEF4444),
                                endColor = Color(0xFFB91C1C),
                                fontSizeSp = 10,
                                verticalPadding = 5.dp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            MiniCheck("Call", c.call) { v ->
                                val list = config.contacts.toMutableList()
                                list[idx] = c.copy(call = v)
                                onUpdateConfig(config.copy(contacts = list))
                            }
                            MiniCheck("WhatsApp", c.whatsapp) { v ->
                                val list = config.contacts.toMutableList()
                                list[idx] = c.copy(whatsapp = v)
                                onUpdateConfig(config.copy(contacts = list))
                            }
                            MiniCheck("SMS", c.sms) { v ->
                                val list = config.contacts.toMutableList()
                                list[idx] = c.copy(sms = v)
                                onUpdateConfig(config.copy(contacts = list))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                GlassTextField("Relative Name", newName) { newName = it }
                GlassTextField("Relation (Mom / Brother / Spouse)", newRel) { newRel = it }
                GlassTextField("Phone (+91...)", newPhone) { newPhone = it }
                LiquidGlassButton(
                    text = "Add Relative Contact",
                    onClick = {
                        if (newName.isNotBlank() && newPhone.isNotBlank()) {
                            val added = RelativeContact(
                                id = "rel-${System.currentTimeMillis()}",
                                name = newName.trim(),
                                relation = newRel.trim().ifBlank { "Relative" },
                                phone = newPhone.trim(),
                                call = true,
                                whatsapp = true,
                                sms = true
                            )
                            onUpdateConfig(config.copy(contacts = config.contacts + added))
                            newName = ""
                            newRel = ""
                            newPhone = ""
                        }
                    },
                    startColor = Color(0xFF34D399),
                    endColor = Color(0xFF059669),
                    textColor = Color(0xFF022015),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Police, Fire Brigade & Ambulance Numbers",
                    color = NovaColors.ElectricCyan,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((code, label, nums) in listOf(
                        Triple("IN", "India (112/101)", Triple("112", "101", "108")),
                        Triple("US", "USA (911)", Triple("911", "911", "911")),
                        Triple("UK", "UK (999)", Triple("999", "999", "999"))
                    )) {
                        val active = config.countryPreset == code
                        LiquidGlassButton(
                            text = label,
                            onClick = {
                                onUpdateConfig(
                                    config.copy(
                                        countryPreset = code,
                                        policeNumber = nums.first,
                                        fireNumber = nums.second,
                                        ambulanceNumber = nums.third
                                    )
                                )
                            },
                            startColor = if (active) Color(0xFF38BDF8) else Color(0xFF1D3566),
                            endColor = if (active) Color(0xFF2563EB) else Color(0xFF122347),
                            fontSizeSp = 11,
                            verticalPadding = 6.dp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                GlassTextField("Police Fallback Number", config.policeNumber) {
                    onUpdateConfig(config.copy(policeNumber = it))
                }
                GlassTextField("Fire Brigade Number", config.fireNumber) {
                    onUpdateConfig(config.copy(fireNumber = it))
                }
                GlassTextField("Ambulance Number", config.ambulanceNumber) {
                    onUpdateConfig(config.copy(ambulanceNumber = it))
                }
                MiniCheck("Prefer GPS-found local station phone when available", config.preferNearbyStationPhone) {
                    onUpdateConfig(config.copy(preferNearbyStationPhone = it))
                }

                LiquidGlassButton(
                    text = "Scan Nearby Police & Fire Stations",
                    onClick = onRefreshNearby,
                    modifier = Modifier.fillMaxWidth()
                )

                val stations = (ui.nearby.police.take(3) + ui.nearby.fire.take(3) + ui.nearby.hospital.take(2))
                for (st in stations) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x99122347))
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("[${st.amenity.uppercase()}] ${st.name}", color = NovaColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text("${String.format("%.2f", st.distanceKm)} km ${if (st.phone.isNotBlank()) "• ${st.phone}" else ""}", color = NovaColors.TextMuted, fontSize = 11.sp)
                        }
                        LiquidGlassButton(
                            text = "Maps",
                            onClick = { EmergencyDispatcher.launchUrl(context, Intent.ACTION_VIEW, st.mapsUrl) },
                            fontSizeSp = 10,
                            verticalPadding = 5.dp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomizeTab(
    ui: UiState,
    config: AppConfig,
    onUpdateConfig: (AppConfig) -> Unit,
    onTestAlarm: () -> Unit,
    onRequestPermissions: () -> Unit,
    onCheckUpdates: () -> Unit
) {
    val scroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Android Permissions & Updates Card
        LiquidGlassCard(accentBorder = NovaColors.ElectricCyan) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "App Updates & Android Permissions (v${BuildConfig.VERSION_NAME})",
                    color = NovaColors.ElectricCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                val p = ui.perms
                val mark = { ok: Boolean -> if (ok) "✓" else "✕" }
                Text(
                    text = "Camera ${mark(p.camera)} • GPS ${mark(p.location)} • Auto-Call ${mark(p.call)} • Auto-SMS ${mark(p.sms)} • Notify ${mark(p.notifications)} • APK Update ${mark(p.installPackages)}",
                    color = NovaColors.TextMuted,
                    fontSize = 12.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidGlassButton(
                        text = "Grant All Permissions",
                        onClick = onRequestPermissions,
                        modifier = Modifier.weight(1f),
                        fontSizeSp = 11
                    )
                    LiquidGlassButton(
                        text = "Check GitHub Update",
                        onClick = onCheckUpdates,
                        startColor = Color(0xFF34D399),
                        endColor = Color(0xFF059669),
                        textColor = Color(0xFF022015),
                        modifier = Modifier.weight(1f),
                        fontSizeSp = 11
                    )
                }
            }
        }

        // Driver Profile
        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Driver & Vehicle Profile", color = NovaColors.ElectricCyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                GlassTextField("Driver Name", config.driverName) { onUpdateConfig(config.copy(driverName = it)) }
                GlassTextField("Vehicle Model / Plate", config.vehicleInfo) { onUpdateConfig(config.copy(vehicleInfo = it)) }
                GlassTextField("Blood Group / Medical Note", config.bloodGroup) { onUpdateConfig(config.copy(bloodGroup = it)) }
            }
        }

        // Strict Eye Threshold & Timings
        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Eye-Closed & Escalation Timings", color = NovaColors.ElectricCyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)

                SliderSetting(
                    label = "Strict Eye-Closed Threshold: ${(config.eyeClosedThreshold * 100).roundToInt()}% (Lower = only triggers when fully shut!)",
                    value = config.eyeClosedThreshold,
                    range = 0.04f..0.25f
                ) { onUpdateConfig(config.copy(eyeClosedThreshold = it)) }

                SliderSetting(
                    label = "Eye-Closed Alarm Time: ${String.format("%.1fs", config.eyeAlarmSeconds)} (default 3.0s)",
                    value = config.eyeAlarmSeconds,
                    range = 1.5f..10.0f
                ) {
                    val v = (it * 2).roundToInt() / 2f
                    onUpdateConfig(config.copy(eyeAlarmSeconds = v, eyeCallSeconds = maxOf(v + 1f, config.eyeCallSeconds)))
                }

                SliderSetting(
                    label = "Auto-Call & WhatsApp Time: ${String.format("%.1fs", config.eyeCallSeconds)} (default 8.0s)",
                    value = config.eyeCallSeconds,
                    range = 4.0f..30.0f
                ) {
                    val v = (it * 2).roundToInt() / 2f
                    onUpdateConfig(config.copy(eyeCallSeconds = maxOf(config.eyeAlarmSeconds + 1f, v)))
                }

                SliderSetting(
                    label = "Cancel Grace Countdown: ${config.graceSeconds.toInt()}s (0 = instant)",
                    value = config.graceSeconds,
                    range = 0f..15f
                ) { onUpdateConfig(config.copy(graceSeconds = it.roundToInt().toFloat())) }
            }
        }

        // Accident & Fire Settings
        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Accident & Fire Sensors", color = NovaColors.ElectricCyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                MiniCheck("Enable ML Kit Eye Detector", config.enableEyeDetector) { onUpdateConfig(config.copy(enableEyeDetector = it)) }
                MiniCheck("Enable Crash G-Force Detector", config.enableAccidentDetector) { onUpdateConfig(config.copy(enableAccidentDetector = it)) }
                MiniCheck("Enable YCbCr Flame Detector", config.enableFireDetector) { onUpdateConfig(config.copy(enableFireDetector = it)) }

                SliderSetting(
                    label = "Crash Threshold: ${String.format("%.1fG", config.accidentThresholdG)}",
                    value = config.accidentThresholdG,
                    range = 2.0f..8.0f
                ) { onUpdateConfig(config.copy(accidentThresholdG = (it * 2).roundToInt() / 2f)) }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (sens in FireSensitivity.entries) {
                        val sel = config.fireSensitivity == sens
                        LiquidGlassButton(
                            text = "Fire: ${sens.name}",
                            onClick = { onUpdateConfig(config.copy(fireSensitivity = sens)) },
                            startColor = if (sel) NovaColors.FireOrange else Color(0xFF1D3566),
                            endColor = if (sel) Color(0xFFEA580C) else Color(0xFF122347),
                            textColor = if (sel) Color.Black else NovaColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                            fontSizeSp = 10,
                            verticalPadding = 6.dp
                        )
                    }
                }
            }
        }

        // Alarm Style & Routing
        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Alarm Sound & Alerts", color = NovaColors.ElectricCyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (style in AlarmStyle.entries) {
                        val sel = config.alarmStyle == style
                        LiquidGlassButton(
                            text = style.name,
                            onClick = { onUpdateConfig(config.copy(alarmStyle = style)) },
                            startColor = if (sel) NovaColors.ElectricCyan else Color(0xFF1D3566),
                            endColor = if (sel) NovaColors.PlasmaBlue else Color(0xFF122347),
                            modifier = Modifier.weight(1f),
                            fontSizeSp = 10,
                            verticalPadding = 6.dp
                        )
                    }
                }
                SliderSetting(
                    label = "Alarm Volume: ${(config.alarmVolume * 100).toInt()}%",
                    value = config.alarmVolume,
                    range = 0.2f..1.0f
                ) { onUpdateConfig(config.copy(alarmVolume = it)) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    MiniCheck("Voice", config.voiceAlerts) { onUpdateConfig(config.copy(voiceAlerts = it)) }
                    MiniCheck("Flash", config.screenFlash) { onUpdateConfig(config.copy(screenFlash = it)) }
                    MiniCheck("Vibrate", config.vibrateEnabled) { onUpdateConfig(config.copy(vibrateEnabled = it)) }
                    LiquidGlassButton(text = "Test Siren", onClick = onTestAlarm, fontSizeSp = 11, verticalPadding = 5.dp)
                }
            }
        }

        // Routing Rules
        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Auto-Action Rules (Drowsy / Accident / Fire)", color = NovaColors.ElectricCyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                RoutingEditorRow("Eyes Closed 8s+", config.drowsyRouting) { onUpdateConfig(config.copy(drowsyRouting = it)) }
                RoutingEditorRow("Accident Crash", config.accidentRouting) { onUpdateConfig(config.copy(accidentRouting = it)) }
                RoutingEditorRow("Fire Flame", config.fireRouting) { onUpdateConfig(config.copy(fireRouting = it)) }

                GlassTextField("Custom SOS Message Template", config.messageTemplate) {
                    onUpdateConfig(config.copy(messageTemplate = it))
                }
            }
        }
    }
}

@Composable
private fun RoutingEditorRow(
    title: String,
    routing: TriggerRouting,
    onChange: (TriggerRouting) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x990D1A38))
            .padding(8.dp)
    ) {
        Text(title, color = NovaColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MiniCheck("Call", routing.callRelatives) { onChange(routing.copy(callRelatives = it)) }
            MiniCheck("WA", routing.whatsappRelatives) { onChange(routing.copy(whatsappRelatives = it)) }
            MiniCheck("SMS", routing.smsRelatives) { onChange(routing.copy(smsRelatives = it)) }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MiniCheck("Police", routing.callPolice) { onChange(routing.copy(callPolice = it)) }
            MiniCheck("Fire Brg", routing.callFire) { onChange(routing.copy(callFire = it)) }
            MiniCheck("Amb", routing.callAmbulance) { onChange(routing.copy(callAmbulance = it)) }
        }
    }
}

@Composable
private fun SliderSetting(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Text(text = label, color = NovaColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = NovaColors.ElectricCyan,
                activeTrackColor = NovaColors.ElectricCyan,
                inactiveTrackColor = Color(0xFF1E293B)
            )
        )
    }
}

@Composable
private fun MiniCheck(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clickable { onCheckedChange(!checked) }
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = NovaColors.ElectricCyan,
                uncheckedColor = NovaColors.TextMuted
            ),
            modifier = Modifier.size(30.dp)
        )
        Text(text = label, color = NovaColors.TextPrimary, fontSize = 11.sp)
    }
}

@Composable
private fun GlassTextField(label: String, value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 11.sp) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = label != "Custom SOS Message Template",
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = NovaColors.ElectricCyan,
            unfocusedBorderColor = NovaColors.ElectricCyan.copy(alpha = 0.3f),
            focusedTextColor = NovaColors.TextPrimary,
            unfocusedTextColor = NovaColors.TextPrimary,
            focusedLabelColor = NovaColors.ElectricCyan,
            unfocusedLabelColor = NovaColors.TextMuted
        ),
        shape = RoundedCornerShape(14.dp)
    )
}
