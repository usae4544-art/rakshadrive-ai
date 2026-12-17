package com.rakshadrive.ai.engine

import android.annotation.SuppressLint
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.rakshadrive.ai.model.AppConfig
import com.rakshadrive.ai.model.FireSensitivity
import com.rakshadrive.ai.model.LiveVisionSample
import com.rakshadrive.ai.model.NormalizedPoint
import com.rakshadrive.ai.model.NormalizedRect
import java.nio.ByteBuffer
import kotlin.math.abs

data class YuvFireResult(
    val fireDetected: Boolean,
    val confidence: Float,
    val fireRatio: Float,
    val flickerScore: Float,
    val centerX: Float?,
    val centerY: Float?
)

class VisionAnalyzer(
    private val configProvider: () -> AppConfig,
    private val isFrontCameraProvider: () -> Boolean,
    private val onVisionResult: (LiveVisionSample) -> Unit
) : ImageAnalysis.Analyzer {

    private val detector: FaceDetector by lazy {
        val opts = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.18f)
            .enableTracking()
            .build()
        FaceDetection.getClient(opts)
    }

    private var smoothLeftOpen = -1f
    private var smoothRightOpen = -1f
    private var lastFramePerfMs = 0L
    private var fpsEma = 0f

    private var prevFireLuma: ByteArray? = null
    private var fireSustainMs = 0L
    private var lastFireTickMs = 0L
    private val perclosWindow = ArrayDeque<Pair<Long, Boolean>>()

    companion object {
        /**
         * Çelik-style YCbCr + Temporal Flicker fire detector operating on sampled Y, Cb, Cr arrays.
         * Isolates orange-red outer flame and bright yellow-white core while rejecting static red/skin objects.
         */
        fun analyzeYuvFireSamples(
            ySamples: ByteArray,
            cbSamples: ByteArray,
            crSamples: ByteArray,
            prevYSamples: ByteArray?,
            gridW: Int,
            gridH: Int,
            sensitivity: FireSensitivity
        ): YuvFireResult {
            val total = ySamples.size
            if (total == 0 || gridW <= 0 || gridH <= 0) {
                return YuvFireResult(false, 0f, 0f, 0f, null, null)
            }

            var fireCount = 0
            var flickerSum = 0L
            var sumX = 0f
            var sumY = 0f

            for (i in 0 until total) {
                val y = ySamples[i].toInt() and 0xFF
                val cb = cbSamples[i].toInt() and 0xFF
                val cr = crSamples[i].toInt() and 0xFF

                val outerFlame = y > 130 && cr > 154 && cb < 112 && (cr - cb) >= 48
                val hotCore = y > 188 && cb < 118 && cr >= 144 && (cr - cb) >= 60

                if (outerFlame || hotCore) {
                    fireCount++
                    val gx = i % gridW
                    val gy = i / gridW
                    sumX += gx.toFloat()
                    sumY += gy.toFloat()
                    if (prevYSamples != null && prevYSamples.size == total) {
                        val prevY = prevYSamples[i].toInt() and 0xFF
                        flickerSum += abs(y - prevY)
                    }
                }
            }

            val ratio = fireCount.toFloat() / total.toFloat()
            val flicker = if (fireCount > 0) flickerSum.toFloat() / fireCount.toFloat() else 0f
            val hasPrev = prevYSamples != null && prevYSamples.size == total

            val flameDetected = ratio >= sensitivity.extremeRatio ||
                (ratio >= sensitivity.minRatio && (!hasPrev || flicker >= sensitivity.minFlicker))

            val ratioStrength = (ratio / (sensitivity.minRatio * 2.4f)).coerceIn(0f, 1f)
            val flickerStrength = if (hasPrev) (flicker / (sensitivity.minFlicker * 2f)).coerceIn(0f, 1f) else 0.7f
            val conf = if (flameDetected) {
                (ratioStrength * 0.65f + flickerStrength * 0.35f).coerceIn(0f, 1f)
            } else {
                ratioStrength * 0.4f
            }

            val cx = if (fireCount > 0) (sumX / fireCount) / gridW else null
            val cy = if (fireCount > 0) (sumY / fireCount) / gridH else null

            return YuvFireResult(flameDetected, conf, ratio, flicker, cx, cy)
        }
    }

    @SuppressLint("UnsafeOptInUsageError")
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val config = configProvider()
        val nowWall = System.currentTimeMillis()
        val dt = if (lastFramePerfMs > 0L) (nowWall - lastFramePerfMs).coerceIn(1L, 500L) else 33L
        lastFramePerfMs = nowWall
        val instFps = 1000f / dt
        fpsEma = if (fpsEma > 0f) fpsEma * 0.82f + instFps * 0.18f else instFps

        val rotation = imageProxy.imageInfo.rotationDegrees
        val isFront = isFrontCameraProvider()
        val uprightW = if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width
        val uprightH = if (rotation == 90 || rotation == 270) imageProxy.width else imageProxy.height

        // 1. Fast native YCbCr + Flicker Fire analysis directly on YUV_420_888 planes
        var fireConfidence = 0f
        var fireTriggered = false
        var fireHotCenter: NormalizedPoint? = null

        if (config.enableFireDetector && imageProxy.planes.size >= 3) {
            val fireRes = runYuvFireDetection(imageProxy, config, nowWall)
            fireConfidence = fireRes.confidence
            fireTriggered = fireRes.triggered
            if (fireRes.centerX != null && fireRes.centerY != null) {
                fireHotCenter = mapRawPointToPreview(fireRes.centerX, fireRes.centerY, rotation, isFront)
            }
        }

        // 2. ML Kit Face + Eye Open Probability Detection
        val inputImage = InputImage.fromMediaImage(mediaImage, rotation)
        detector.process(inputImage)
            .addOnSuccessListener { faces ->
                if (!config.enableEyeDetector || faces.isEmpty()) {
                    smoothLeftOpen = -1f
                    smoothRightOpen = -1f
                    onVisionResult(
                        LiveVisionSample(
                            faceDetected = false,
                            perclosPercent = computePerclos(nowWall),
                            fireConfidence = fireConfidence,
                            fireHotCenter = fireHotCenter,
                            fireTriggered = fireTriggered,
                            fps = fpsEma.toInt(),
                            imageWidth = uprightW,
                            imageHeight = uprightH
                        )
                    )
                    return@addOnSuccessListener
                }

                val face = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }!!
                val rawL = face.leftEyeOpenProbability ?: -1f
                val rawR = face.rightEyeOpenProbability ?: -1f

                if (rawL >= 0f) {
                    smoothLeftOpen = if (smoothLeftOpen < 0f) rawL else smoothLeftOpen * 0.45f + rawL * 0.55f
                }
                if (rawR >= 0f) {
                    smoothRightOpen = if (smoothRightOpen < 0f) rawR else smoothRightOpen * 0.45f + rawR * 0.55f
                }

                val (strictClosed, slightlyOpen) = SafetyStateMachine.evaluateEyeClosure(
                    smoothLeftOpen,
                    smoothRightOpen,
                    config.eyeClosedThreshold
                )

                recordPerclos(nowWall, strictClosed)

                val bb = face.boundingBox
                val normLeft = (bb.left.toFloat() / uprightW).coerceIn(0f, 1f)
                val normRight = (bb.right.toFloat() / uprightW).coerceIn(0f, 1f)
                val normTop = (bb.top.toFloat() / uprightH).coerceIn(0f, 1f)
                val normBottom = (bb.bottom.toFloat() / uprightH).coerceIn(0f, 1f)

                val mappedBox = if (isFront) {
                    NormalizedRect(1f - normRight, normTop, 1f - normLeft, normBottom)
                } else {
                    NormalizedRect(normLeft, normTop, normRight, normBottom)
                }

                val leftLm = face.getLandmark(FaceLandmark.LEFT_EYE)?.position?.let { pt ->
                    val nx = (pt.x / uprightW).coerceIn(0f, 1f)
                    val ny = (pt.y / uprightH).coerceIn(0f, 1f)
                    NormalizedPoint(if (isFront) 1f - nx else nx, ny)
                }
                val rightLm = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position?.let { pt ->
                    val nx = (pt.x / uprightW).coerceIn(0f, 1f)
                    val ny = (pt.y / uprightH).coerceIn(0f, 1f)
                    NormalizedPoint(if (isFront) 1f - nx else nx, ny)
                }

                onVisionResult(
                    LiveVisionSample(
                        faceDetected = true,
                        leftEyeOpenProb = smoothLeftOpen,
                        rightEyeOpenProb = smoothRightOpen,
                        eyesStrictlyClosed = strictClosed,
                        eyesSlightlyOpen = slightlyOpen,
                        perclosPercent = computePerclos(nowWall),
                        headPitchDeg = face.headEulerAngleX,
                        faceBox = mappedBox,
                        leftEyePos = leftLm,
                        rightEyePos = rightLm,
                        fireConfidence = fireConfidence,
                        fireHotCenter = fireHotCenter,
                        fireTriggered = fireTriggered,
                        fps = fpsEma.toInt(),
                        imageWidth = uprightW,
                        imageHeight = uprightH
                    )
                )
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }

    private data class FireStepResult(
        val confidence: Float,
        val triggered: Boolean,
        val centerX: Float?,
        val centerY: Float?
    )

    private fun runYuvFireDetection(imageProxy: ImageProxy, config: AppConfig, nowMs: Long): FireStepResult {
        val yPlane = imageProxy.planes[0]
        val uPlane = imageProxy.planes[1]
        val vPlane = imageProxy.planes[2]

        val w = imageProxy.width
        val h = imageProxy.height
        val step = 6
        val gridW = (w + step - 1) / step
        val gridH = (h + step - 1) / step
        val total = gridW * gridH

        val yBuf: ByteBuffer = yPlane.buffer
        val uBuf: ByteBuffer = uPlane.buffer
        val vBuf: ByteBuffer = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixStride = vPlane.pixelStride

        val yArr = ByteArray(total)
        val cbArr = ByteArray(total)
        val crArr = ByteArray(total)

        var idx = 0
        var py = 0
        while (py < h) {
            var px = 0
            val uvRow = py shr 1
            while (px < w) {
                val uvCol = px shr 1
                val yOffset = py * yRowStride + px * yPixStride
                val uOffset = uvRow * uRowStride + uvCol * uPixStride
                val vOffset = uvRow * vRowStride + uvCol * vPixStride

                if (idx < total && yOffset < yBuf.limit() && uOffset < uBuf.limit() && vOffset < vBuf.limit()) {
                    yArr[idx] = yBuf.get(yOffset)
                    cbArr[idx] = uBuf.get(uOffset)
                    crArr[idx] = vBuf.get(vOffset)
                }
                idx++
                px += step
            }
            py += step
        }

        val res = analyzeYuvFireSamples(
            ySamples = yArr,
            cbSamples = cbArr,
            crSamples = crArr,
            prevYSamples = prevFireLuma,
            gridW = gridW,
            gridH = gridH,
            sensitivity = config.fireSensitivity
        )
        prevFireLuma = yArr

        val dt = if (lastFireTickMs > 0L) (nowMs - lastFireTickMs).coerceIn(1L, 500L) else 40L
        lastFireTickMs = nowMs

        var triggered = false
        if (res.fireDetected) {
            fireSustainMs += dt
            if (fireSustainMs >= (config.fireSustainSeconds * 1000f).toLong()) {
                triggered = true
                fireSustainMs = 0L
            }
        } else {
            fireSustainMs = (fireSustainMs - (dt * 1.5f).toLong()).coerceAtLeast(0L)
        }

        return FireStepResult(res.confidence, triggered, res.centerX, res.centerY)
    }

    private fun mapRawPointToPreview(rx: Float, ry: Float, rotation: Int, isFront: Boolean): NormalizedPoint {
        val (ux, uy) = when (rotation) {
            90 -> Pair(1f - ry, rx)
            180 -> Pair(1f - rx, 1f - ry)
            270 -> Pair(ry, 1f - rx)
            else -> Pair(rx, ry)
        }
        return NormalizedPoint(if (isFront) 1f - ux else ux, uy)
    }

    private fun recordPerclos(ts: Long, closed: Boolean) {
        perclosWindow.addLast(Pair(ts, closed))
        val cutoff = ts - 60_000L
        while (perclosWindow.isNotEmpty() && perclosWindow.first().first < cutoff) {
            perclosWindow.removeFirst()
        }
    }

    private fun computePerclos(nowMs: Long): Int {
        val cutoff = nowMs - 60_000L
        var total = 0
        var closedCount = 0
        for ((ts, closed) in perclosWindow) {
            if (ts >= cutoff) {
                total++
                if (closed) closedCount++
            }
        }
        return if (total == 0) 0 else ((closedCount * 100f) / total).toInt().coerceIn(0, 100)
    }

    fun close() {
        runCatching { detector.close() }
    }
}
