package com.rakshadrive.ai.ui

import androidx.camera.view.PreviewView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.rakshadrive.ai.R
import com.rakshadrive.ai.model.LiveVisionSample
import com.rakshadrive.ai.model.SafetyState

object NovaColors {
    val DeepBg = Color(0xFF050914)
    val GlassTop = Color(0xCC12254E)
    val GlassBottom = Color(0xE0081128)
    val GlassSub = Color(0xB8102044)
    val ElectricCyan = Color(0xFF38BDF8)
    val PlasmaBlue = Color(0xFF2563EB)
    val LuminousViolet = Color(0xFF8B5CF6)
    val MintSecure = Color(0xFF34D399)
    val AmberWarn = Color(0xFFFBBF24)
    val CoralDanger = Color(0xFFFB7185)
    val FireOrange = Color(0xFFFB923C)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextMuted = Color(0xFF94A3B8)
}

@Composable
fun LivingLiquidGlassBackdrop(
    safetyState: SafetyState,
    flashOn: Boolean,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "orbs")
    val drift by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(14000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "drift"
    )
    val flashAlpha by infinite.animateFloat(
        initialValue = 0f,
        targetValue = if (flashOn && (safetyState == SafetyState.DROWSY_ALARM || safetyState == SafetyState.ESCALATION_GRACE || safetyState == SafetyState.ACCIDENT_GRACE || safetyState == SafetyState.FIRE_GRACE || safetyState == SafetyState.EMERGENCY_ACTIVE)) 0.34f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(420, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "flash"
    )

    Box(modifier = modifier.fillMaxSize().background(NovaColors.DeepBg)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            val cyanCenter = Offset(w * (0.18f + 0.14f * drift), h * (0.12f + 0.08f * drift))
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(NovaColors.ElectricCyan.copy(alpha = 0.25f), Color.Transparent),
                    center = cyanCenter,
                    radius = w * 0.65f
                ),
                radius = w * 0.65f,
                center = cyanCenter
            )

            val violetCenter = Offset(w * (0.86f - 0.14f * drift), h * (0.38f + 0.12f * drift))
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(NovaColors.LuminousViolet.copy(alpha = 0.22f), Color.Transparent),
                    center = violetCenter,
                    radius = w * 0.6f
                ),
                radius = w * 0.6f,
                center = violetCenter
            )

            val mintCenter = Offset(w * (0.35f + 0.2f * drift), h * 0.88f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(NovaColors.MintSecure.copy(alpha = 0.18f), Color.Transparent),
                    center = mintCenter,
                    radius = w * 0.55f
                ),
                radius = w * 0.55f,
                center = mintCenter
            )

            // Subtle HUD grid lines
            val step = 36.dp.toPx()
            var x = 0f
            while (x < w) {
                drawLine(Color(0x0A38BDF8), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                x += step
            }
            var y = 0f
            while (y < h) {
                drawLine(Color(0x0A8B5CF6), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                y += step
            }
        }

        if (flashAlpha > 0.01f) {
            val alertColor = if (safetyState == SafetyState.FIRE_GRACE) NovaColors.FireOrange else Color(0xFFEF4444)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(alertColor.copy(alpha = flashAlpha))
            )
        }
    }
}

@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    accentBorder: Color? = null,
    padding: PaddingValues = PaddingValues(14.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val shape: Shape = RoundedCornerShape(cornerRadius)
    val borderBrush = remember(accentBorder) {
        if (accentBorder != null) {
            Brush.linearGradient(
                listOf(
                    accentBorder.copy(alpha = 0.85f),
                    Color.White.copy(alpha = 0.28f),
                    accentBorder.copy(alpha = 0.55f)
                )
            )
        } else {
            Brush.linearGradient(
                listOf(
                    NovaColors.ElectricCyan.copy(alpha = 0.45f),
                    Color.White.copy(alpha = 0.18f),
                    NovaColors.LuminousViolet.copy(alpha = 0.36f)
                )
            )
        }
    }

    Box(
        modifier = modifier
            .shadow(14.dp, shape, ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = (accentBorder ?: NovaColors.ElectricCyan).copy(alpha = 0.3f))
            .clip(shape)
            .background(Brush.linearGradient(listOf(NovaColors.GlassTop, NovaColors.GlassBottom)))
            .drawWithCache {
                val topRim = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.11f), Color.Transparent),
                    startY = 0f,
                    endY = (size.height * 0.24f).coerceAtLeast(16f)
                )
                val sheen = Brush.linearGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.05f), Color.Transparent),
                    start = Offset(0f, 0f),
                    end = Offset(size.width * 0.75f, size.height)
                )
                onDrawWithContent {
                    drawRect(topRim)
                    drawRect(sheen)
                    drawContent()
                }
            }
            .border(1.dp, borderBrush, shape)
            .padding(padding),
        content = content
    )
}

@Composable
fun LiquidGlassPill(
    modifier: Modifier = Modifier,
    accentStart: Color = NovaColors.ElectricCyan,
    accentEnd: Color = NovaColors.LuminousViolet,
    padding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val pillShape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .shadow(12.dp, pillShape, spotColor = accentStart.copy(alpha = 0.35f))
            .clip(pillShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        Color(0xEB0F2954),
                        Color(0xF00B1C3D),
                        Color(0xEB132552)
                    )
                )
            )
            .drawWithCache {
                val topGlow = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                    startY = 0f,
                    endY = size.height * 0.5f
                )
                onDrawWithContent {
                    drawRect(topGlow)
                    drawContent()
                }
            }
            .border(
                1.dp,
                Brush.linearGradient(listOf(accentStart.copy(alpha = 0.7f), Color.White.copy(alpha = 0.25f), accentEnd.copy(alpha = 0.6f))),
                pillShape
            )
            .padding(padding),
        content = content
    )
}

@Composable
fun LiquidGlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    startColor: Color = Color(0xFF1D3566),
    endColor: Color = Color(0xFF122347),
    textColor: Color = NovaColors.TextPrimary,
    borderColor: Color = NovaColors.ElectricCyan.copy(alpha = 0.5f),
    fontSizeSp: Int = 13,
    verticalPadding: Dp = 10.dp,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "btnScale"
    )

    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.55f
            }
            .shadow(10.dp, shape, spotColor = startColor.copy(alpha = 0.4f))
            .clip(shape)
            .background(Brush.linearGradient(listOf(startColor, endColor)))
            .border(1.dp, Brush.linearGradient(listOf(borderColor, Color.White.copy(alpha = 0.28f))), shape)
            .clickable(enabled = enabled, interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = verticalPadding),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
fun CameraVisionHud(
    previewView: PreviewView,
    vision: LiveVisionSample,
    isMonitoring: Boolean,
    isFrontCamera: Boolean,
    onFlipCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "scan")
    val scanY by infinite.animateFloat(
        initialValue = 0.04f,
        targetValue = 0.96f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scanY"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(4f / 3f)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF030712))
            .border(1.dp, NovaColors.ElectricCyan.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // Native ML Kit Eye + Face + Flame Canvas Overlay
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            if (isMonitoring) {
                val beamY = h * scanY
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, NovaColors.ElectricCyan, NovaColors.MintSecure, Color.Transparent)
                    ),
                    start = Offset(0f, beamY),
                    end = Offset(w, beamY),
                    strokeWidth = 3.5f
                )
            }

            if (vision.faceDetected && vision.faceBox != null) {
                val b = vision.faceBox
                val l = b.left * w
                val t = b.top * h
                val r = b.right * w
                val bot = b.bottom * h
                val boxColor = if (vision.eyesStrictlyClosed) NovaColors.CoralDanger else NovaColors.MintSecure
                val cornerLen = ((r - l) * 0.22f).coerceIn(14f, 38f)

                // Corner brackets for clean HUD tracking
                val sw = 4.5f
                drawLine(boxColor, Offset(l, t), Offset(l + cornerLen, t), sw)
                drawLine(boxColor, Offset(l, t), Offset(l, t + cornerLen), sw)
                drawLine(boxColor, Offset(r - cornerLen, t), Offset(r, t), sw)
                drawLine(boxColor, Offset(r, t), Offset(r, t + cornerLen), sw)
                drawLine(boxColor, Offset(l, bot - cornerLen), Offset(l, bot), sw)
                drawLine(boxColor, Offset(l, bot), Offset(l + cornerLen, bot), sw)
                drawLine(boxColor, Offset(r - cornerLen, bot), Offset(r, bot), sw)
                drawLine(boxColor, Offset(r, bot - cornerLen), Offset(r, bot), sw)
            }

            val eyeColor = if (vision.eyesStrictlyClosed) NovaColors.CoralDanger else NovaColors.MintSecure
            vision.leftEyePos?.let { p ->
                val c = Offset(p.x * w, p.y * h)
                drawCircle(eyeColor, radius = 20f, center = c, style = Stroke(width = 3.5f))
                drawCircle(eyeColor.copy(alpha = 0.25f), radius = 10f, center = c)
            }
            vision.rightEyePos?.let { p ->
                val c = Offset(p.x * w, p.y * h)
                drawCircle(eyeColor, radius = 20f, center = c, style = Stroke(width = 3.5f))
                drawCircle(eyeColor.copy(alpha = 0.25f), radius = 10f, center = c)
            }

            if (vision.fireConfidence > 0.35f && vision.fireHotCenter != null) {
                val fc = Offset(vision.fireHotCenter.x * w, vision.fireHotCenter.y * h)
                drawCircle(NovaColors.FireOrange, radius = 44f, center = fc, style = Stroke(width = 5f))
                drawCircle(NovaColors.FireOrange.copy(alpha = 0.22f), radius = 34f, center = fc)
            }
        }

        // Top HUD Telemetry Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val eyeChipText = when {
                !isMonitoring -> "CAMERA STANDBY"
                !vision.faceDetected -> "SCANNING FACE..."
                vision.eyesStrictlyClosed -> "EYES SHUT"
                vision.eyesSlightlyOpen -> "EYES OPEN"
                else -> "TRACKING"
            }
            val eyeChipColor = when {
                vision.eyesStrictlyClosed -> NovaColors.CoralDanger
                vision.faceDetected -> NovaColors.MintSecure
                else -> NovaColors.ElectricCyan
            }
            HudGlassChip(text = eyeChipText, borderColor = eyeChipColor)

            val lPct = if (vision.leftEyeOpenProb >= 0f) "${(vision.leftEyeOpenProb * 100).toInt()}%" else "--"
            val rPct = if (vision.rightEyeOpenProb >= 0f) "${(vision.rightEyeOpenProb * 100).toInt()}%" else "--"
            HudGlassChip(
                text = "L:$lPct R:$rPct • ${vision.fps} FPS",
                borderColor = NovaColors.ElectricCyan
            )
        }

        // Bottom Camera Flip Pill
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
        ) {
            LiquidGlassButton(
                text = if (isFrontCamera) "Front Cam ↻" else "Rear Cam ↻",
                onClick = onFlipCamera,
                fontSizeSp = 11,
                verticalPadding = 6.dp
            )
        }
    }
}

@Composable
fun HudGlassChip(text: String, borderColor: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0xC8050914))
            .border(1.dp, borderColor.copy(alpha = 0.7f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = NovaColors.TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun EyeClosedTimerRing(
    closedSec: Float,
    alarmSec: Float,
    callSec: Float,
    modifier: Modifier = Modifier
) {
    val progress = (closedSec / callSec.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val ringColor = when {
        closedSec >= alarmSec -> NovaColors.CoralDanger
        closedSec >= 0.45f -> NovaColors.AmberWarn
        else -> NovaColors.MintSecure
    }
    val infinite = rememberInfiniteTransition(label = "orbit")
    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing)),
        label = "orbitDeg"
    )

    Box(
        modifier = modifier.size(168.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeW = 13.dp.toPx()
            val inset = strokeW / 2f + 6f
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)

            // Dashed orbital inner ring
            drawCircle(
                color = NovaColors.ElectricCyan.copy(alpha = 0.28f),
                radius = arcSize.width * 0.38f,
                style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), orbitAngle))
            )

            // Track
            drawArc(
                color = Color(0xFF1E293B),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )

            // Progress arc
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * progress,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = String.format("%.1fs", closedSec),
                color = NovaColors.TextPrimary,
                fontSize = 32.sp,
                fontWeight = FontWeight.Black
            )
            Text(
                text = "EYE CLOSED",
                color = NovaColors.TextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun LiveTelemetryOscilloscope(
    eyeSeries: List<Float>,
    gSeries: List<Float>,
    fireSeries: List<Float>,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x99060C1C))
            .border(1.dp, NovaColors.ElectricCyan.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
    ) {
        val w = size.width
        val h = size.height

        drawLine(Color(0x2238BDF8), Offset(0f, h / 2f), Offset(w, h / 2f), 1.5f)

        fun drawLineSeries(series: List<Float>, color: Color) {
            if (series.size < 2) return
            val path = Path()
            val maxIdx = (series.size - 1).coerceAtLeast(1)
            series.forEachIndexed { idx, v ->
                val x = (idx.toFloat() / maxIdx) * w
                val y = h - 6f - v.coerceIn(0f, 1f) * (h - 12f)
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = color, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
        }

        drawLineSeries(eyeSeries, NovaColors.MintSecure)
        drawLineSeries(gSeries, NovaColors.ElectricCyan)
        drawLineSeries(fireSeries, NovaColors.FireOrange)
    }
}

@Composable
fun SplashScreenOverlay(visible: Boolean) {
    if (!visible) return
    val infinite = rememberInfiniteTransition(label = "splash")
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
        label = "spin"
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(Color(0xFF10244D), NovaColors.DeepBg))),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(modifier = Modifier.size(116.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawArc(
                        brush = Brush.sweepGradient(listOf(NovaColors.ElectricCyan, NovaColors.FireOrange, NovaColors.LuminousViolet, NovaColors.ElectricCyan)),
                        startAngle = spin,
                        sweepAngle = 290f,
                        useCenter = false,
                        style = Stroke(width = 6f, cap = StrokeCap.Round)
                    )
                }
                Image(
                    painter = painterResource(id = R.drawable.logo_rakshadrive),
                    contentDescription = "RakshaDrive AI",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(92.dp).clip(RoundedCornerShape(24.dp))
                )
            }
            Text(
                text = "RakshaDrive AI",
                color = NovaColors.ElectricCyan,
                fontSize = 24.sp,
                fontWeight = FontWeight.Black
            )
            Text(
                text = "Initializing ML Kit Vision, Crash & Fire Guard...",
                color = NovaColors.TextMuted,
                fontSize = 12.sp
            )
        }
    }
}
