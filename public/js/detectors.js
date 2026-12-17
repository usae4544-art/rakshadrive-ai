export const LEFT_EYE_INDICES = [33, 160, 158, 133, 153, 144];
export const RIGHT_EYE_INDICES = [362, 385, 387, 263, 373, 380];
export const MOUTH_INDICES = [78, 308, 13, 14];

function dist2D(a, b) {
  return Math.hypot((a.x ?? 0) - (b.x ?? 0), (a.y ?? 0) - (b.y ?? 0));
}

export function computeSingleEyeEAR(landmarks, indices) {
  const [p1, p2, p3, p4, p5, p6] = indices.map((idx) => landmarks[idx]);
  if (!p1 || !p2 || !p3 || !p4 || !p5 || !p6) return null;
  const horiz = dist2D(p1, p4);
  if (horiz <= 1e-6) return null;
  const vert = dist2D(p2, p6) + dist2D(p3, p5);
  return vert / (2 * horiz);
}

export function computeEyeAspectRatio(landmarks) {
  if (!Array.isArray(landmarks) || landmarks.length < 388) return null;
  const left = computeSingleEyeEAR(landmarks, LEFT_EYE_INDICES);
  const right = computeSingleEyeEAR(landmarks, RIGHT_EYE_INDICES);
  if (left == null && right == null) return null;
  if (left == null) return right;
  if (right == null) return left;
  return (left + right) / 2;
}

/**
 * Mouth Aspect Ratio (MAR) to detect driver yawning (fatigue indicator).
 */
export function computeMouthAspectRatio(landmarks) {
  if (!Array.isArray(landmarks) || landmarks.length < 309) return null;
  const [leftCorner, rightCorner, upperInner, lowerInner] = MOUTH_INDICES.map((i) => landmarks[i]);
  if (!leftCorner || !rightCorner || !upperInner || !lowerInner) return null;
  const horiz = dist2D(leftCorner, rightCorner);
  if (horiz <= 1e-6) return null;
  return dist2D(upperInner, lowerInner) / horiz;
}

/**
 * Compute PERCLOS P80 over a rolling window (default 60s).
 * @param {Array<{ ts: number, closed: boolean }>} samples
 * @param {number} nowMs
 * @param {number} windowMs
 */
export function computePerclos(samples, nowMs, windowMs = 60000) {
  if (!Array.isArray(samples) || samples.length === 0) return 0;
  const cutoff = nowMs - windowMs;
  let total = 0;
  let closedCount = 0;
  for (const s of samples) {
    if (s.ts >= cutoff) {
      total++;
      if (s.closed) closedCount++;
    }
  }
  return total === 0 ? 0 : Math.round((closedCount / total) * 100);
}

/**
 * Pure-JS YCbCr face & eye-strip contrast analyzer for offline / fallback mode.
 */
export function analyzeEyeRegionCV(rgba, width, height, baselineContrast = null, cvDropRatio = 0.72) {
  let minX = width;
  let maxX = 0;
  let minY = height;
  let maxY = 0;
  let skinCount = 0;

  for (let y = 0; y < height; y += 2) {
    for (let x = 0; x < width; x += 2) {
      const idx = (y * width + x) * 4;
      const r = rgba[idx];
      const g = rgba[idx + 1];
      const b = rgba[idx + 2];
      const cb = 128 - 0.168736 * r - 0.331264 * g + 0.5 * b;
      const cr = 128 + 0.5 * r - 0.418688 * g - 0.081312 * b;
      const luma = 0.299 * r + 0.587 * g + 0.114 * b;
      if (luma > 35 && cb >= 77 && cb <= 129 && cr >= 133 && cr <= 175) {
        skinCount++;
        if (x < minX) minX = x;
        if (x > maxX) maxX = x;
        if (y < minY) minY = y;
        if (y > maxY) maxY = y;
      }
    }
  }

  const sampledPixels = (width * height) / 4;
  if (skinCount < sampledPixels * 0.04 || maxX - minX < width * 0.14 || maxY - minY < height * 0.18) {
    return {
      faceDetected: false,
      contrastScore: 0,
      eyesClosed: false,
      faceBox: null,
    };
  }

  const boxW = maxX - minX;
  const boxH = maxY - minY;
  const eyeTop = Math.max(0, Math.floor(minY + boxH * 0.22));
  const eyeBottom = Math.min(height - 1, Math.floor(minY + boxH * 0.46));
  const eyeLeft = Math.max(0, Math.floor(minX + boxW * 0.16));
  const eyeRight = Math.min(width - 1, Math.floor(minX + boxW * 0.84));

  let sum = 0;
  let sumSq = 0;
  let count = 0;
  let darkPixels = 0;
  let avgSkinLuma = 0;

  const cheekY = Math.min(height - 1, Math.floor(minY + boxH * 0.58));
  let cheekCount = 0;
  for (let x = eyeLeft; x <= eyeRight; x += 2) {
    const idx = (cheekY * width + x) * 4;
    avgSkinLuma += 0.299 * rgba[idx] + 0.587 * rgba[idx + 1] + 0.114 * rgba[idx + 2];
    cheekCount++;
  }
  const cheekLuma = cheekCount > 0 ? avgSkinLuma / cheekCount : 120;

  for (let y = eyeTop; y <= eyeBottom; y++) {
    for (let x = eyeLeft; x <= eyeRight; x++) {
      const idx = (y * width + x) * 4;
      const luma = 0.299 * rgba[idx] + 0.587 * rgba[idx + 1] + 0.114 * rgba[idx + 2];
      sum += luma;
      sumSq += luma * luma;
      if (luma < cheekLuma * 0.65) {
        darkPixels++;
      }
      count++;
    }
  }

  if (count === 0) {
    return { faceDetected: true, contrastScore: 0, eyesClosed: false, faceBox: { x: minX, y: minY, w: boxW, h: boxH } };
  }

  const mean = sum / count;
  const variance = Math.max(0, sumSq / count - mean * mean);
  const stdDev = Math.sqrt(variance);
  const darkRatio = darkPixels / count;
  const contrastScore = stdDev * 0.6 + darkRatio * 100 * 0.4;

  const threshold = baselineContrast ? baselineContrast * cvDropRatio : 16;
  const eyesClosed = contrastScore < threshold;

  return {
    faceDetected: true,
    contrastScore,
    eyesClosed,
    faceBox: {
      x: minX,
      y: minY,
      w: boxW,
      h: boxH,
      eyeRect: { x: eyeLeft, y: eyeTop, w: eyeRight - eyeLeft, h: eyeBottom - eyeTop },
    },
  };
}

const FIRE_SENSITIVITY_PRESETS = {
  low: { minRatio: 0.08, minFlicker: 10, extremeRatio: 0.30 },
  medium: { minRatio: 0.045, minFlicker: 6, extremeRatio: 0.22 },
  high: { minRatio: 0.02, minFlicker: 3.5, extremeRatio: 0.14 },
};

/**
 * Çelik-inspired RGB + YCbCr + Temporal Flicker Fire Detector.
 * Rejects static red shirts/signs and non-flame warm lighting.
 */
export function analyzeFireFrame(rgba, prevLuma, width, height, sensitivity = 'medium') {
  const preset = FIRE_SENSITIVITY_PRESETS[sensitivity] || FIRE_SENSITIVITY_PRESETS.medium;
  const totalPixels = width * height;
  const nextLuma = new Uint8Array(totalPixels);

  let firePixels = 0;
  let flickerSum = 0;
  let sumX = 0;
  let sumY = 0;

  for (let i = 0, p = 0; p < totalPixels; i += 4, p++) {
    const r = rgba[i];
    const g = rgba[i + 1];
    const b = rgba[i + 2];

    const y = Math.round(0.299 * r + 0.587 * g + 0.114 * b);
    const cb = 128 - 0.168736 * r - 0.331264 * g + 0.5 * b;
    const cr = 128 + 0.5 * r - 0.418688 * g - 0.081312 * b;
    nextLuma[p] = y;

    const rgbDominant = r > 195 && r >= g && g > b && r - b > 105;
    const outerFlame = y > cb && cr > y && cr - cb >= 38;
    const hotCoreFlame = y > 175 && y > cb && cr >= 145 && cr - cb >= 60;
    const ycbcrFire = outerFlame || hotCoreFlame;

    if (rgbDominant && ycbcrFire) {
      firePixels++;
      const px = p % width;
      const py = (p - px) / width;
      sumX += px;
      sumY += py;
      if (prevLuma && prevLuma.length === totalPixels) {
        flickerSum += Math.abs(y - prevLuma[p]);
      }
    }
  }

  const fireRatio = totalPixels > 0 ? firePixels / totalPixels : 0;
  const flickerScore = firePixels > 0 ? flickerSum / firePixels : 0;
  const hasPrev = Boolean(prevLuma && prevLuma.length === totalPixels);

  const flameCondition =
    fireRatio >= preset.extremeRatio ||
    (fireRatio >= preset.minRatio && (!hasPrev || flickerScore >= preset.minFlicker));

  const ratioStrength = Math.min(1, fireRatio / (preset.minRatio * 2.5));
  const flickerStrength = hasPrev ? Math.min(1, flickerScore / (preset.minFlicker * 2)) : 0.7;
  const confidence = flameCondition
    ? Math.min(1, ratioStrength * 0.65 + flickerStrength * 0.35)
    : ratioStrength * 0.4;

  return {
    fireDetected: flameCondition,
    fireRatio,
    flickerScore,
    confidence,
    nextLuma,
    hotCenter: firePixels > 0 ? { x: sumX / firePixels / width, y: sumY / firePixels / height } : null,
  };
}

/**
 * Compute crash G-force magnitude from DeviceMotionEvent acceleration structures.
 */
export function analyzeAcceleration(acc, accWithGravity, prevAccWithGravity = null) {
  const G = 9.80665;
  let linearG = 0;

  if (acc && acc.x != null && acc.y != null && acc.z != null) {
    linearG = Math.hypot(acc.x, acc.y, acc.z) / G;
  }

  let gravityDeltaG = 0;
  if (accWithGravity && accWithGravity.x != null && accWithGravity.y != null && accWithGravity.z != null) {
    const mag = Math.hypot(accWithGravity.x, accWithGravity.y, accWithGravity.z);
    gravityDeltaG = Math.abs(mag - G) / G;

    if (prevAccWithGravity && prevAccWithGravity.x != null) {
      const jerkG =
        Math.hypot(
          accWithGravity.x - prevAccWithGravity.x,
          accWithGravity.y - prevAccWithGravity.y,
          accWithGravity.z - prevAccWithGravity.z
        ) / G;
      gravityDeltaG = Math.max(gravityDeltaG, jerkG * 0.85);
    }
  }

  return {
    gForce: Math.max(linearG, gravityDeltaG),
  };
}

export class VisionEngine {
  constructor() {
    this.video = null;
    this.overlayCanvas = null;
    this.workCanvas = null;
    this.workCtx = null;
    this.stream = null;
    this.cameraReady = false;
    this.facingMode = 'user';
    this.faceLandmarker = null;
    this.engineMode = 'cv-fallback'; // 'mediapipe' | 'cv-fallback' | 'virtual-hud'
    this.baselineEAR = null;
    this.baselineContrast = null;
    this.autoCalibSamples = [];
    this.calibratingSamples = [];
    this.calibratingUntil = 0;
    this.prevFireLuma = null;
    this.fireSustainMs = 0;
    this.lastFrameMs = 0;
    this.perclosHistory = [];
    this.fpsEma = 0;
  }

  async initCamera(videoEl, overlayCanvas, facingMode = this.facingMode) {
    this.video = videoEl;
    this.overlayCanvas = overlayCanvas;
    this.facingMode = facingMode;

    if (!this.workCanvas) {
      this.workCanvas = document.createElement('canvas');
      this.workCanvas.width = 160;
      this.workCanvas.height = 120;
      this.workCtx = this.workCanvas.getContext('2d', { willReadFrequently: true });
    }

    this.stopCamera();

    if (!navigator.mediaDevices?.getUserMedia) {
      this.engineMode = 'virtual-hud';
      throw new Error('Camera API unavailable');
    }

    this.stream = await navigator.mediaDevices.getUserMedia({
      video: {
        facingMode,
        width: { ideal: 640 },
        height: { ideal: 480 },
      },
      audio: false,
    });

    this.video.srcObject = this.stream;
    await this.video.play();
    this.cameraReady = true;
    this.autoCalibSamples = [];
    this.syncOverlaySize();

    this.#tryLoadMediaPipe().catch(() => {
      this.engineMode = 'cv-fallback';
    });
  }

  syncOverlaySize() {
    if (!this.overlayCanvas) return;
    if (this.video && this.video.videoWidth > 0 && this.video.videoHeight > 0) {
      this.overlayCanvas.width = this.video.videoWidth;
      this.overlayCanvas.height = this.video.videoHeight;
    } else if (this.overlayCanvas.clientWidth > 0 && this.overlayCanvas.clientHeight > 0) {
      this.overlayCanvas.width = this.overlayCanvas.clientWidth;
      this.overlayCanvas.height = this.overlayCanvas.clientHeight;
    }
  }

  stopCamera() {
    this.cameraReady = false;
    if (this.stream) {
      for (const track of this.stream.getTracks()) {
        track.stop();
      }
      this.stream = null;
    }
    if (this.video) {
      this.video.srcObject = null;
    }
  }

  startCalibration(durationMs = 1500) {
    this.calibratingSamples = [];
    this.calibratingUntil = performance.now() + durationMs;
  }

  async #tryLoadMediaPipe() {
    if (this.faceLandmarker) {
      this.engineMode = 'mediapipe';
      return;
    }
    const timeoutPromise = new Promise((_, reject) =>
      setTimeout(() => reject(new Error('MediaPipe load timeout')), 6500)
    );

    const visionMod = await Promise.race([
      import('https://cdn.jsdelivr.net/npm/@mediapipe/tasks-vision@0.10.14/+esm'),
      timeoutPromise,
    ]);
    const { FaceLandmarker, FilesetResolver } = visionMod;
    const filesetResolver = await Promise.race([
      FilesetResolver.forVisionTasks(
        'https://cdn.jsdelivr.net/npm/@mediapipe/tasks-vision@0.10.14/wasm'
      ),
      timeoutPromise,
    ]);
    this.faceLandmarker = await Promise.race([
      FaceLandmarker.createFromOptions(filesetResolver, {
        baseOptions: {
          modelAssetPath:
            'https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task',
          delegate: 'GPU',
        },
        outputFaceBlendshapes: false,
        runningMode: 'VIDEO',
        numFaces: 1,
      }),
      timeoutPromise,
    ]);
    this.engineMode = 'mediapipe';
  }

  processFrame(config, nowPerfMs = performance.now(), simOptions = {}) {
    const dt = this.lastFrameMs ? Math.max(1, Math.min(500, nowPerfMs - this.lastFrameMs)) : 33;
    this.lastFrameMs = nowPerfMs;
    const instFps = 1000 / dt;
    this.fpsEma = this.fpsEma ? this.fpsEma * 0.85 + instFps * 0.15 : instFps;
    const nowWallMs = Date.now();

    const hasLiveVideo = Boolean(this.cameraReady && this.video && this.video.readyState >= 2 && this.workCtx);

    if (!hasLiveVideo) {
      this.syncOverlaySize();
      this.#drawVirtualDriverHud({
        eyesClosed: Boolean(simOptions.simEyesClosed),
        simFire: Boolean(simOptions.simFire),
        simAccident: Boolean(simOptions.simAccident),
        nowPerfMs,
      });

      const simEar = simOptions.simEyesClosed ? 0.11 : 0.31;
      this.#recordPerclos(nowWallMs, Boolean(simOptions.simEyesClosed));
      return {
        ready: true,
        virtualMode: true,
        fps: Math.round(this.fpsEma),
        engineMode: 'virtual-hud',
        faceDetected: true,
        eyesClosed: Boolean(simOptions.simEyesClosed),
        ear: simEar,
        mar: 0.18,
        yawning: false,
        perclos: computePerclos(this.perclosHistory, nowWallMs),
        contrastScore: simOptions.simEyesClosed ? 9 : 29,
        calibrationDone: false,
        fireConfidence: simOptions.simFire ? 0.94 : 0,
        fireTriggered: false,
      };
    }

    this.syncOverlaySize();
    const w = this.workCanvas.width;
    const h = this.workCanvas.height;
    this.workCtx.drawImage(this.video, 0, 0, w, h);
    const frameData = this.workCtx.getImageData(0, 0, w, h).data;

    let faceDetected = false;
    let eyesClosed = false;
    let ear = null;
    let mar = null;
    let yawning = false;
    let contrastScore = 0;
    let landmarks = null;
    let cvBox = null;

    if (config.enableEyeDetector) {
      if (this.faceLandmarker && this.engineMode === 'mediapipe') {
        try {
          const result = this.faceLandmarker.detectForVideo(this.video, nowPerfMs);
          if (result?.faceLandmarks?.length > 0) {
            landmarks = result.faceLandmarks[0];
            ear = computeEyeAspectRatio(landmarks);
            mar = computeMouthAspectRatio(landmarks);
            if (ear != null) {
              faceDetected = true;
              if (this.baselineEAR == null && ear > 0.22 && this.autoCalibSamples.length < 20) {
                this.autoCalibSamples.push(ear);
                if (this.autoCalibSamples.length === 20) {
                  this.baselineEAR = this.autoCalibSamples.reduce((a, b) => a + b, 0) / 20;
                }
              }
              const effectiveThreshold = this.baselineEAR
                ? Math.min(config.earThreshold, this.baselineEAR * 0.76)
                : config.earThreshold;
              eyesClosed = ear < effectiveThreshold;
              yawning = mar != null && mar > 0.55;

              if (nowPerfMs <= this.calibratingUntil) {
                this.calibratingSamples.push({ type: 'ear', value: ear });
              }
            }
          }
        } catch {
          this.engineMode = 'cv-fallback';
        }
      }

      if (!faceDetected && this.engineMode !== 'mediapipe') {
        const cv = analyzeEyeRegionCV(
          frameData,
          w,
          h,
          this.baselineContrast,
          config.cvDropRatio
        );
        faceDetected = cv.faceDetected;
        eyesClosed = cv.eyesClosed;
        contrastScore = cv.contrastScore;
        cvBox = cv.faceBox;

        if (faceDetected && this.baselineContrast == null && contrastScore > 14 && this.autoCalibSamples.length < 20) {
          this.autoCalibSamples.push(contrastScore);
          if (this.autoCalibSamples.length === 20) {
            this.baselineContrast = this.autoCalibSamples.reduce((a, b) => a + b, 0) / 20;
          }
        }

        if (faceDetected && nowPerfMs <= this.calibratingUntil) {
          this.calibratingSamples.push({ type: 'cv', value: contrastScore });
        }
      }
    }

    if (faceDetected) {
      this.#recordPerclos(nowWallMs, eyesClosed);
    }

    let calibrationDone = false;
    if (this.calibratingUntil > 0 && nowPerfMs > this.calibratingUntil) {
      if (this.calibratingSamples.length >= 4) {
        const firstType = this.calibratingSamples[0].type;
        const avg =
          this.calibratingSamples.reduce((s, item) => s + item.value, 0) /
          this.calibratingSamples.length;
        if (firstType === 'ear') {
          this.baselineEAR = avg;
        } else {
          this.baselineContrast = avg;
        }
        calibrationDone = true;
      }
      this.calibratingUntil = 0;
      this.calibratingSamples = [];
    }

    let fireConfidence = 0;
    let fireTriggered = false;
    let hotCenter = null;

    if (config.enableFireDetector) {
      const fire = analyzeFireFrame(
        frameData,
        this.prevFireLuma,
        w,
        h,
        config.fireSensitivity
      );
      this.prevFireLuma = fire.nextLuma;
      fireConfidence = fire.confidence;
      hotCenter = fire.hotCenter;

      if (fire.fireDetected) {
        this.fireSustainMs += dt;
        if (this.fireSustainMs >= (config.fireSustainSeconds ?? 2.5) * 1000) {
          fireTriggered = true;
          this.fireSustainMs = 0;
        }
      } else {
        this.fireSustainMs = Math.max(0, this.fireSustainMs - dt * 1.5);
      }
    }

    this.#drawOverlay({ landmarks, cvBox, eyesClosed, faceDetected, hotCenter, fireConfidence, w, h });

    return {
      ready: true,
      virtualMode: false,
      fps: Math.round(this.fpsEma),
      engineMode: this.engineMode,
      faceDetected,
      eyesClosed,
      ear,
      mar,
      yawning,
      perclos: computePerclos(this.perclosHistory, nowWallMs),
      contrastScore,
      calibrationDone,
      fireConfidence,
      fireTriggered,
    };
  }

  #recordPerclos(ts, closed) {
    this.perclosHistory.push({ ts, closed });
    const cutoff = ts - 65000;
    while (this.perclosHistory.length > 0 && this.perclosHistory[0].ts < cutoff) {
      this.perclosHistory.shift();
    }
  }

  #drawVirtualDriverHud({ eyesClosed, simFire, simAccident, nowPerfMs }) {
    if (!this.overlayCanvas) return;
    const cw = this.overlayCanvas.width || 640;
    const ch = this.overlayCanvas.height || 480;
    const ctx = this.overlayCanvas.getContext('2d');
    if (!ctx) return;

    ctx.fillStyle = '#060c18';
    ctx.fillRect(0, 0, cw, ch);

    // Subtle HUD telemetry grid
    ctx.strokeStyle = 'rgba(56, 189, 248, 0.1)';
    ctx.lineWidth = 1;
    for (let x = 40; x < cw; x += 40) {
      ctx.beginPath();
      ctx.moveTo(x, 0);
      ctx.lineTo(x, ch);
      ctx.stroke();
    }
    for (let y = 40; y < ch; y += 40) {
      ctx.beginPath();
      ctx.moveTo(0, y);
      ctx.lineTo(cw, y);
      ctx.stroke();
    }

    const cx = cw / 2;
    const cy = ch / 2 + 6;
    const pulse = Math.sin(nowPerfMs / 350) * 3;

    // Driver head silhouette outline
    ctx.strokeStyle = simAccident ? '#ef4444' : eyesClosed ? '#f59e0b' : '#38bdf8';
    ctx.lineWidth = 2.5;
    ctx.beginPath();
    ctx.ellipse(cx, cy, 92, 118, 0, 0, Math.PI * 2);
    ctx.stroke();

    // Eyes (open vs closed slit)
    for (const ex of [cx - 38, cx + 38]) {
      const ey = cy - 22;
      ctx.strokeStyle = eyesClosed ? '#ef4444' : '#10b981';
      ctx.lineWidth = 3;
      ctx.beginPath();
      if (eyesClosed) {
        ctx.moveTo(ex - 20, ey);
        ctx.lineTo(ex + 20, ey);
      } else {
        ctx.ellipse(ex, ey, 20, 10 + pulse * 0.15, 0, 0, Math.PI * 2);
      }
      ctx.stroke();
      if (!eyesClosed) {
        ctx.fillStyle = '#10b981';
        ctx.beginPath();
        ctx.arc(ex, ey, 5, 0, Math.PI * 2);
        ctx.fill();
      }
    }

    // Animated fire visualization when simulating fire
    if (simFire) {
      const fPulse = Math.sin(nowPerfMs / 85) * 10;
      ctx.fillStyle = 'rgba(249, 115, 22, 0.45)';
      ctx.beginPath();
      ctx.arc(cx, ch - 70, 58 + fPulse, 0, Math.PI * 2);
      ctx.fill();
      ctx.fillStyle = '#fb923c';
      ctx.font = 'bold 16px sans-serif';
      ctx.textAlign = 'center';
      ctx.fillText('FLAME FLICKER DETECTED', cx, ch - 65);
      ctx.textAlign = 'start';
    }
  }

  #drawOverlay({ landmarks, cvBox, eyesClosed, faceDetected, hotCenter, fireConfidence, w, h }) {
    if (!this.overlayCanvas || !this.video) return;
    const cw = this.overlayCanvas.width || 640;
    const ch = this.overlayCanvas.height || 480;
    const ctx = this.overlayCanvas.getContext('2d');
    if (!ctx) return;

    const mirror = this.facingMode === 'user';
    const mapNormX = (nx) => (mirror ? (1 - nx) * cw : nx * cw);

    ctx.clearRect(0, 0, cw, ch);

    if (landmarks && faceDetected) {
      ctx.strokeStyle = eyesClosed ? '#fb7185' : '#34d399';
      ctx.lineWidth = 2.4;
      for (const eye of [LEFT_EYE_INDICES, RIGHT_EYE_INDICES]) {
        ctx.beginPath();
        eye.forEach((idx, i) => {
          const pt = landmarks[idx];
          const px = mapNormX(pt.x);
          const py = pt.y * ch;
          if (i === 0) ctx.moveTo(px, py);
          else ctx.lineTo(px, py);
        });
        ctx.closePath();
        ctx.stroke();
      }
    } else if (cvBox) {
      const sx = cw / w;
      const sy = ch / h;
      const boxX = mirror ? cw - (cvBox.x + cvBox.w) * sx : cvBox.x * sx;
      ctx.strokeStyle = eyesClosed ? '#fb7185' : '#34d399';
      ctx.lineWidth = 2.2;
      ctx.strokeRect(boxX, cvBox.y * sy, cvBox.w * sx, cvBox.h * sy);
      if (cvBox.eyeRect) {
        const er = cvBox.eyeRect;
        const eyeX = mirror ? cw - (er.x + er.w) * sx : er.x * sx;
        ctx.strokeStyle = eyesClosed ? '#fda4af' : '#6ee7b7';
        ctx.strokeRect(eyeX, er.y * sy, er.w * sx, er.h * sy);
      }
    }

    if (hotCenter && fireConfidence > 0.35) {
      const fx = mapNormX(hotCenter.x);
      const fy = hotCenter.y * ch;
      ctx.strokeStyle = '#fb923c';
      ctx.lineWidth = 3;
      ctx.beginPath();
      ctx.arc(fx, fy, 34, 0, Math.PI * 2);
      ctx.stroke();
      ctx.fillStyle = 'rgba(251, 146, 60, 0.95)';
      ctx.font = 'bold 13px sans-serif';
      ctx.fillText(
        `FLAME ${Math.round(fireConfidence * 100)}%`,
        Math.max(8, fx - 40),
        Math.max(20, fy - 42)
      );
    }
  }
}
