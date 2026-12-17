import {
  COUNTRY_PRESETS,
  createDefaultConfig,
  loadConfig,
  saveConfig,
} from './config.js';
import { t } from './i18n.js';
import { STATES, SafetyStateMachine } from './state-machine.js';
import { VisionEngine, analyzeAcceleration } from './detectors.js';
import { AlarmAudioController } from './audio.js';
import { GeoPlacesService } from './geo-places.js';
import { buildDispatchPlan, executeDispatchPlan } from './dispatcher.js';

const RING_CIRCUMFERENCE = 2 * Math.PI * 52;

let config = loadConfig();
const machine = new SafetyStateMachine();
const vision = new VisionEngine();
const audio = new AlarmAudioController();
const geo = new GeoPlacesService();

let monitoringLoopId = null;
let driveActive = false;
let simEyeClosedHold = false;
let simEyeClosedToggle = false;
let simFireActiveUntil = 0;
let simAccidentActiveUntil = 0;
let lastPerclosWarnAt = 0;
let motionAttached = false;
let prevAccGravity = null;
let peakG = 0;
let lastPeakResetMs = 0;
let activePlan = null;
let wakeLock = null;
let pendingUpdateInfo = null;
const APP_VERSION = '2.2.0';
const GITHUB_REPO = 'usae4544-art/rakshadrive-ai';
const eventLogs = [];
const waveSamples = [];
let latestGForce = 0;
let latestXyz = { x: 0, y: 0, z: 0 };

const $ = (id) => document.getElementById(id);

function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function showToast(msg) {
  const el = $('toast');
  if (!el) return;
  el.textContent = msg;
  el.classList.add('visible');
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(() => el.classList.remove('visible'), 3200);
}

function addLog(message, level = 'info') {
  const entry = {
    time: new Date().toLocaleTimeString(),
    message,
    level,
  };
  eventLogs.unshift(entry);
  if (eventLogs.length > 80) eventLogs.pop();
  renderLogs();
}

function renderLogs() {
  const list = $('eventLogList');
  if (!list) return;
  if (eventLogs.length === 0) {
    list.innerHTML = '<div class="meta-sub">No safety events logged yet.</div>';
    return;
  }
  list.innerHTML = eventLogs
    .map(
      (item) =>
        `<div class="log-item ${escapeHtml(item.level)}"><strong>${escapeHtml(item.time)}</strong> — ${escapeHtml(item.message)}</div>`
    )
    .join('');
}

function applyLanguage() {
  const lang = config.language || 'en';
  document.querySelectorAll('[data-i18n]').forEach((el) => {
    const key = el.getAttribute('data-i18n');
    if (key) el.textContent = t(lang, key);
  });
  document.querySelectorAll('.lang-btn').forEach((btn) => {
    btn.classList.toggle('active', btn.dataset.lang === lang);
  });
  $('btnSimEyeToggle').textContent = simEyeClosedToggle
    ? t(lang, 'toggleEyeSimOn')
    : t(lang, 'toggleEyeSimOff');
  updateTopModeBadge();
  updateStatusUI();
}

function updateTopModeBadge() {
  const badge = $('modeBadge');
  if (!badge) return;
  const mode = globalThis.AndroidSafetyBridge && config.automationMode === 'android_native'
    ? 'android_native'
    : config.automationMode || 'safe_test';
  badge.className = `mode-pill ${mode}`;
  const lang = config.language || 'en';
  if (mode === 'safe_test') badge.textContent = t(lang, 'safeTestBadge');
  else if (mode === 'device_links') badge.textContent = t(lang, 'liveModeBadge');
  else if (mode === 'android_native') badge.textContent = t(lang, 'nativeModeBadge');
  else badge.textContent = t(lang, 'cloudModeBadge');
}

function switchTab(tabName) {
  document.querySelectorAll('.tab-btn').forEach((btn) => {
    btn.classList.toggle('active', btn.dataset.tab === tabName);
  });
  document.querySelectorAll('.tab-panel').forEach((panel) => {
    panel.classList.toggle('active', panel.id === `tab-${tabName}`);
  });
}

function updateStatusUI() {
  const lang = config.language || 'en';
  const banner = $('statusBanner');
  const title = $('statusTitle');
  const sub = $('statusSub');
  const graceEl = $('graceCounter');
  const cancelWrap = $('emergencyCancelWrap');
  const cancelBtn = $('btnCancelEmergency');
  const toggleBtn = $('btnToggleDrive');

  banner.className = `status-banner state-${machine.state}`;
  toggleBtn.textContent = driveActive ? t(lang, 'stopDriving') : t(lang, 'startDriving');
  toggleBtn.className = driveActive ? 'btn btn-danger' : 'btn btn-primary';

  $('lblAlarmAt').textContent = `${config.eyeAlarmSeconds.toFixed(1)}s`;
  $('lblCallAt').textContent = `${config.eyeCallSeconds.toFixed(1)}s`;

  document.body.classList.remove('flash-red', 'flash-fire');

  const stateMap = {
    [STATES.IDLE]: ['statusIdle', 'EAR + PERCLOS eye tracker, crash G-sensor & YCbCr flame monitor ready.'],
    [STATES.MONITORING]: ['statusMonitoring', `Alarm @ ${config.eyeAlarmSeconds}s • Auto-SOS @ ${config.eyeCallSeconds}s`],
    [STATES.EYES_CLOSING]: ['statusEyesClosing', 'Keep your eyes on the road!'],
    [STATES.DROWSY_ALARM]: ['statusDrowsyAlarm', `Auto-call & WhatsApp triggers at ${config.eyeCallSeconds}s!`],
    [STATES.ESCALATION_GRACE]: ['statusEscalationGrace', machine.pendingDetail || 'Preparing emergency calls & WhatsApp!'],
    [STATES.ACCIDENT_GRACE]: ['statusAccidentGrace', machine.pendingDetail || 'Crash impact detected!'],
    [STATES.FIRE_GRACE]: ['statusFireGrace', machine.pendingDetail || 'Fire / flame detected!'],
    [STATES.EMERGENCY_ACTIVE]: ['statusEmergencyActive', machine.activeEmergency?.detail || 'Check Alerts & Queue tab'],
  };

  const [titleKey, subtitleText] = stateMap[machine.state] || stateMap[STATES.IDLE];
  title.textContent = t(lang, titleKey);
  sub.textContent = subtitleText;

  if (machine.isGraceState()) {
    graceEl.classList.remove('hidden');
    graceEl.textContent = `${(machine.graceRemainingMs / 1000).toFixed(1)}s`;
  } else {
    graceEl.classList.add('hidden');
  }

  const showCancel =
    machine.state === STATES.DROWSY_ALARM ||
    machine.isGraceState() ||
    machine.state === STATES.EMERGENCY_ACTIVE;
  cancelWrap.classList.toggle('hidden', !showCancel);

  if (machine.state === STATES.EMERGENCY_ACTIVE) {
    cancelBtn.textContent = t(lang, 'resetEmergencyBtn');
    cancelBtn.className = 'btn btn-danger btn-giant';
  } else if (machine.isGraceState()) {
    cancelBtn.textContent = t(lang, 'falseAlarmBtn');
    cancelBtn.className = 'btn btn-amber btn-giant';
  } else {
    cancelBtn.textContent = t(lang, 'awakeBtn');
    cancelBtn.className = 'btn btn-amber btn-giant';
  }

  if (config.screenFlash) {
    if (
      machine.state === STATES.FIRE_GRACE ||
      (machine.state === STATES.EMERGENCY_ACTIVE && machine.activeEmergency?.triggerType === 'fire')
    ) {
      document.body.classList.add('flash-fire');
    } else if (
      machine.state === STATES.DROWSY_ALARM ||
      machine.state === STATES.ESCALATION_GRACE ||
      machine.state === STATES.ACCIDENT_GRACE ||
      machine.state === STATES.EMERGENCY_ACTIVE
    ) {
      document.body.classList.add('flash-red');
    }
  }

  const closedSec = machine.eyeClosedMs / 1000;
  $('eyeClosedTimeText').textContent = `${closedSec.toFixed(1)}s`;
  const ratio = Math.min(1, closedSec / Math.max(1, config.eyeCallSeconds));
  const ring = $('ringProgress');
  ring.style.strokeDashoffset = String(RING_CIRCUMFERENCE * (1 - ratio));
  if (closedSec >= config.eyeAlarmSeconds) ring.style.stroke = '#ef4444';
  else if (closedSec >= 0.4) ring.style.stroke = '#f59e0b';
  else ring.style.stroke = '#10b981';
}

function handleStateEvents(events) {
  const lang = config.language || 'en';
  for (const ev of events) {
    if (ev.type === 'DROWSY_ALARM_STARTED') {
      addLog(`3s+ Eye-Closed Alarm started (${ev.closedSec.toFixed(1)}s)`, 'warn');
      try {
        globalThis.AndroidSafetyBridge?.boostAlarmVolume?.();
      } catch {
        // Ignore
      }
      audio.startAlarm({
        sound: config.alarmSound,
        volume: config.alarmVolume,
        vibrate: config.vibrateEnabled,
        voiceText: config.voiceAlerts ? t(lang, 'voiceDrowsy') : '',
        lang,
      });
    } else if (ev.type === 'DRIVER_RECOVERED') {
      addLog('Driver eyes opened — alarm cleared', 'info');
      audio.stopAlarm();
    } else if (ev.type === 'GRACE_STARTED') {
      const soundChoice = ev.triggerType === 'fire' ? 'fire' : config.alarmSound;
      const voiceKey =
        ev.triggerType === 'fire'
          ? 'voiceFire'
          : ev.triggerType === 'accident'
            ? 'voiceAccident'
            : 'voiceEscalation';
      addLog(`Grace countdown (${ev.graceSeconds}s): ${ev.detail}`, ev.triggerType === 'fire' ? 'fire' : 'danger');
      try {
        globalThis.AndroidSafetyBridge?.boostAlarmVolume?.();
      } catch {
        // Ignore
      }
      audio.startAlarm({
        sound: soundChoice,
        volume: config.alarmVolume,
        vibrate: config.vibrateEnabled,
        voiceText: config.voiceAlerts ? t(lang, voiceKey) : '',
        lang,
      });
    } else if (ev.type === 'DISPATCH_EMERGENCY') {
      dispatchEmergency(ev);
    } else if (ev.type === 'ALERT_CANCELLED') {
      addLog(`Alert cancelled by driver (from ${ev.previousState})`, 'info');
      audio.stopAlarm();
    }
  }
}

async function dispatchEmergency(ev) {
  const lang = config.language || 'en';
  if (!audio.activeType) {
    audio.startAlarm({
      sound: ev.triggerType === 'fire' ? 'fire' : config.alarmSound,
      volume: config.alarmVolume,
      vibrate: config.vibrateEnabled,
      voiceText: '',
      lang,
    });
  }

  const plan = buildDispatchPlan({
    triggerType: ev.triggerType,
    detail: ev.detail,
    durationSec: ev.durationSec,
    config,
    position: geo.position,
    nearby: geo.nearby,
  });
  activePlan = plan;
  addLog(
    `EMERGENCY DISPATCHED [${plan.eventType}] — ${plan.actions.length} actions queued`,
    ev.triggerType === 'fire' ? 'fire' : 'danger'
  );

  const execRes = await executeDispatchPlan(plan, config);
  if (execRes.cloudResult) {
    addLog(
      execRes.cloudResult.ok
        ? 'Cloud Relay executed automatic messages/calls.'
        : `Cloud Relay note: ${execRes.cloudResult.error || 'Not configured; use queue buttons.'}`,
      execRes.cloudResult.ok ? 'info' : 'warn'
    );
  }

  renderDispatchQueue();
  switchTab('dispatch');
  showToast(`${plan.eventType} — ${plan.actions.length} actions ready!`);
}

function renderDispatchQueue() {
  const list = $('dispatchQueueList');
  const msgBox = $('dispatchMessageBox');
  const copyBtn = $('btnCopySosMsg');
  const resetBtn = $('btnResetQueue');
  const badge = $('queueBadge');

  if (!activePlan) {
    badge.classList.add('hidden');
    msgBox.classList.add('hidden');
    copyBtn.classList.add('hidden');
    resetBtn.classList.add('hidden');
    list.innerHTML = `<p class="meta-sub">${escapeHtml(t(config.language, 'dispatchEmpty'))}</p>`;
    return;
  }

  badge.textContent = String(activePlan.actions.length);
  badge.classList.remove('hidden');
  msgBox.textContent = activePlan.message;
  msgBox.classList.remove('hidden');
  copyBtn.classList.remove('hidden');
  resetBtn.classList.remove('hidden');

  if (activePlan.actions.length === 0) {
    list.innerHTML = '<p class="meta-sub">No actions enabled in routing matrix. Enable contacts or services in Customize.</p>';
    return;
  }

  list.innerHTML = activePlan.actions
    .map((act) => {
      const btnText =
        act.channel === 'call' ? 'Call Now' : act.channel === 'whatsapp' ? 'Send WhatsApp' : 'Send SMS';
      const btnClass =
        act.channel === 'call' ? 'btn-danger' : act.channel === 'whatsapp' ? 'btn-primary' : 'btn-sky';
      return `
        <div class="action-card">
          <div>
            <div style="font-weight:750;">${escapeHtml(act.label)} <span class="status-tag ${escapeHtml(act.status)}">${escapeHtml(act.status.toUpperCase())}</span></div>
            <div class="meta-sub">${escapeHtml(act.subtitle)} • ${escapeHtml(act.phone)}</div>
          </div>
          <div class="btn-row">
            <a class="btn btn-sm ${btnClass}" href="${escapeHtml(act.url)}">${btnText}</a>
            ${act.mapsUrl ? `<a class="btn btn-sm" href="${escapeHtml(act.mapsUrl)}">Maps</a>` : ''}
          </div>
        </div>
      `;
    })
    .join('');
}

function updateGeoUI({ position, nearby, status }) {
  if (position) {
    $('gpsCoordsText').textContent = `${position.lat.toFixed(5)}, ${position.lng.toFixed(5)}`;
    $('gpsAccuracyText').textContent = `Accuracy ±${position.accuracy}m • Nearby: ${status}`;
    $('speedValue').textContent = position.speedKmh != null ? `${position.speedKmh} km/h` : '-- km/h';
  }

  const police = nearby?.police?.[0];
  const fire = nearby?.fire?.[0];

  if (police) {
    $('nearestPoliceName').textContent = `${police.name} (${police.distanceKm.toFixed(1)} km)`;
    $('nearestPoliceMeta').textContent = police.phone
      ? `Phone: ${police.phone}`
      : `No local phone listed — fallback ${config.policeNumber}`;
    $('btnCallPoliceQuick').href = `tel:${config.preferNearbyStationPhone && police.phone ? police.phone : config.policeNumber}`;
    $('btnMapPoliceQuick').href = police.mapsUrl;
  } else {
    $('nearestPoliceName').textContent = `Fallback: ${config.policeNumber}`;
    $('nearestPoliceMeta').textContent =
      status === 'searching' ? 'Searching nearby stations...' : 'Tap Maps to view nearby stations';
    $('btnCallPoliceQuick').href = `tel:${config.policeNumber}`;
    $('btnMapPoliceQuick').href = geo.getMapsSearchUrl('police');
  }

  if (fire) {
    $('nearestFireName').textContent = `${fire.name} (${fire.distanceKm.toFixed(1)} km)`;
    $('nearestFireMeta').textContent = fire.phone
      ? `Phone: ${fire.phone}`
      : `No local phone listed — fallback ${config.fireNumber}`;
    $('btnCallFireQuick').href = `tel:${config.preferNearbyStationPhone && fire.phone ? fire.phone : config.fireNumber}`;
    $('btnMapFireQuick').href = fire.mapsUrl;
  } else {
    $('nearestFireName').textContent = `Fallback: ${config.fireNumber}`;
    $('nearestFireMeta').textContent =
      status === 'searching' ? 'Searching nearby stations...' : 'Tap Maps to view fire brigades';
    $('btnCallFireQuick').href = `tel:${config.fireNumber}`;
    $('btnMapFireQuick').href = geo.getMapsSearchUrl('fire');
  }

  renderNearbyDetailList(nearby);
}

function renderNearbyDetailList(nearby) {
  const container = $('nearbyListDetail');
  if (!container) return;
  const rows = [
    ...(nearby?.police || []).slice(0, 3).map((s) => ({ ...s, kind: 'Police' })),
    ...(nearby?.fire || []).slice(0, 3).map((s) => ({ ...s, kind: 'Fire Brigade' })),
    ...(nearby?.hospital || []).slice(0, 2).map((s) => ({ ...s, kind: 'Hospital' })),
  ];
  if (rows.length === 0) {
    container.innerHTML = '<div class="meta-sub">Nearby GPS stations will appear here once GPS locks.</div>';
    return;
  }
  container.innerHTML = rows
    .map(
      (s) => `
      <div class="action-card">
        <div>
          <div style="font-weight:700;">[${escapeHtml(s.kind)}] ${escapeHtml(s.name)}</div>
          <div class="meta-sub">${s.distanceKm.toFixed(2)} km away ${s.phone ? `• ${escapeHtml(s.phone)}` : ''} ${s.address ? `• ${escapeHtml(s.address)}` : ''}</div>
        </div>
        <div class="btn-row">
          ${s.phone ? `<a class="btn btn-sm btn-danger" href="tel:${escapeHtml(s.phone)}">Call</a>` : ''}
          <a class="btn btn-sm" href="${escapeHtml(s.mapsUrl)}">Maps</a>
        </div>
      </div>`
    )
    .join('');
}

function updateGForceTelemetry(gForce, x = 0, y = 0, z = 0) {
  latestGForce = gForce;
  latestXyz = { x, y, z };
  const now = Date.now();
  if (gForce > peakG || now - lastPeakResetMs > 2000) {
    peakG = gForce;
    lastPeakResetMs = now;
  }

  $('gForceValue').textContent = `${peakG.toFixed(2)}G / ${config.accidentThresholdG.toFixed(1)}G`;
  const pct = Math.min(100, (peakG / config.accidentThresholdG) * 100);
  const bar = $('gForceBar');
  bar.style.width = `${pct}%`;
  bar.style.backgroundColor = pct >= 100 ? '#ef4444' : pct >= 65 ? '#f59e0b' : '#34d399';
}

function attachMotionSensor() {
  if (motionAttached || typeof globalThis.DeviceMotionEvent === 'undefined') return;
  globalThis.addEventListener('devicemotion', (ev) => {
    if (!driveActive || !config.enableAccidentDetector) return;
    const { gForce } = analyzeAcceleration(
      ev.acceleration,
      ev.accelerationIncludingGravity,
      prevAccGravity
    );
    const ag = ev.accelerationIncludingGravity || ev.acceleration;
    if (ev.accelerationIncludingGravity?.x != null) {
      prevAccGravity = {
        x: ev.accelerationIncludingGravity.x,
        y: ev.accelerationIncludingGravity.y,
        z: ev.accelerationIncludingGravity.z,
      };
    }
    updateGForceTelemetry(gForce, ag?.x || 0, ag?.y || 0, ag?.z || 0);

    if (gForce >= config.accidentThresholdG) {
      const events = machine.triggerAccident({ gForce, nowMs: Date.now() }, config);
      handleStateEvents(events);
      updateStatusUI();
    }
  });
  motionAttached = true;
  $('motionStatusText').textContent = t(config.language, 'motionActive');
}

async function enableMotionPermission() {
  audio.unlock();
  if (
    typeof globalThis.DeviceMotionEvent !== 'undefined' &&
    typeof globalThis.DeviceMotionEvent.requestPermission === 'function'
  ) {
    try {
      const perm = await globalThis.DeviceMotionEvent.requestPermission();
      if (perm === 'granted') {
        attachMotionSensor();
        showToast('Crash accelerometer enabled!');
      } else {
        showToast('Motion permission denied — Sim Accident still works.');
      }
    } catch {
      showToast('Motion permission unavailable here.');
    }
  } else {
    attachMotionSensor();
    showToast('Crash sensor listener active.');
  }
}

async function startDriveGuard() {
  audio.unlock();
  driveActive = true;
  const startEvents = machine.start(Date.now());
  handleStateEvents(startEvents);
  addLog('RakshaDrive monitoring started', 'info');

  geo.startWatch(updateGeoUI);
  attachMotionSensor();
  try {
    globalThis.AndroidSafetyBridge?.setMonitoringActive?.(true);
  } catch {
    // Web browser mode
  }

  try {
    if (navigator.wakeLock?.request) {
      wakeLock = await navigator.wakeLock.request('screen');
    }
  } catch {
    // Optional wake lock
  }

  try {
    await vision.initCamera($('cameraVideo'), $('overlayCanvas'), vision.facingMode);
    $('detectorModeChip').textContent = 'Camera Active';
  } catch {
    $('detectorModeChip').textContent = 'Virtual HUD + Sensors';
    showToast('Camera unavailable — Virtual Driver HUD & Sensor Sim active!');
  }

  if (monitoringLoopId) clearInterval(monitoringLoopId);
  monitoringLoopId = setInterval(runMonitoringTick, 80);
  $('scanBeam')?.classList.add('active');
  updateStatusUI();
}

function stopDriveGuard() {
  driveActive = false;
  simEyeClosedHold = false;
  simEyeClosedToggle = false;
  $('btnSimEyeToggle').textContent = t(config.language, 'toggleEyeSimOff');

  if (monitoringLoopId) {
    clearInterval(monitoringLoopId);
    monitoringLoopId = null;
  }
  vision.stopCamera();
  geo.stopWatch();
  audio.stopAlarm();
  try {
    globalThis.AndroidSafetyBridge?.setMonitoringActive?.(false);
  } catch {
    // Web browser mode
  }
  if (wakeLock) {
    wakeLock.release().catch(() => {});
    wakeLock = null;
  }

  machine.stop();
  $('scanBeam')?.classList.remove('active');
  $('detectorModeChip').textContent = 'Standby';
  $('eyeStateChip').textContent = 'NO FACE';
  $('eyeStateChip').className = 'hud-chip';
  addLog('RakshaDrive monitoring stopped', 'info');
  updateStatusUI();
}

function drawLiveTelemetryWave(eyeOpenVal, gForceVal, fireVal) {
  const canvas = $('telemetryWaveCanvas');
  if (!canvas) return;
  if (canvas.clientWidth > 0 && canvas.width !== canvas.clientWidth) {
    canvas.width = canvas.clientWidth;
  }
  const ctx = canvas.getContext('2d');
  if (!ctx) return;

  waveSamples.push({
    eye: Math.max(0, Math.min(1, eyeOpenVal)),
    g: Math.max(0, Math.min(1, gForceVal / Math.max(1, config.accidentThresholdG))),
    fire: Math.max(0, Math.min(1, fireVal)),
  });
  if (waveSamples.length > 90) waveSamples.shift();

  const w = canvas.width;
  const h = canvas.height;
  ctx.clearRect(0, 0, w, h);

  // Center baseline
  ctx.strokeStyle = 'rgba(125, 211, 252, 0.14)';
  ctx.lineWidth = 1;
  ctx.beginPath();
  ctx.moveTo(0, h / 2);
  ctx.lineTo(w, h / 2);
  ctx.stroke();

  const drawCurve = (getter, color) => {
    if (waveSamples.length < 2) return;
    ctx.strokeStyle = color;
    ctx.lineWidth = 2;
    ctx.beginPath();
    waveSamples.forEach((s, i) => {
      const x = (i / 89) * w;
      const y = h - 6 - getter(s) * (h - 12);
      if (i === 0) ctx.moveTo(x, y);
      else ctx.lineTo(x, y);
    });
    ctx.stroke();
  };

  drawCurve((s) => s.eye, '#34d399');
  drawCurve((s) => s.g, '#38bdf8');
  drawCurve((s) => s.fire, '#fb923c');
}

function runMonitoringTick() {
  const now = Date.now();
  const perfNow = performance.now();
  const lang = config.language || 'en';
  const simEyes = simEyeClosedHold || simEyeClosedToggle;

  const frame = vision.processFrame(config, perfNow, {
    simEyesClosed: simEyes,
    simFire: now < simFireActiveUntil,
    simAccident: now < simAccidentActiveUntil,
  });

  if (frame.calibrationDone) {
    showToast(t(lang, 'calibratedMsg'));
    addLog('Personalized open-eye EAR baseline calibrated', 'info');
  }

  const fpsSuffix = frame.fps ? ` • ${frame.fps} FPS` : '';
  if (frame.ready) {
    $('detectorModeChip').textContent =
      frame.engineMode === 'mediapipe'
        ? 'AI 468-pt EAR'
        : frame.engineMode === 'virtual-hud'
          ? 'Virtual HUD Ready'
          : 'Built-in CV Tracker';
    $('earScoreChip').textContent =
      (frame.ear != null ? `EAR: ${frame.ear.toFixed(2)}` : `CV: ${Math.round(frame.contrastScore)}`) + fpsSuffix;
  }

  const eyeOpenMetric = simEyes
    ? 0.1
    : frame.ear != null
      ? Math.min(1, frame.ear / 0.34)
      : frame.faceDetected
        ? frame.eyesClosed ? 0.15 : 0.85
        : 0.5;
  drawLiveTelemetryWave(eyeOpenMetric, latestGForce, frame.fireConfidence || 0);
  const xyzEl = $('accelXyzText');
  if (xyzEl) {
    xyzEl.textContent = `Eye: ${frame.eyesClosed || simEyes ? 'CLOSED' : 'OPEN'} • G XYZ: ${latestXyz.x.toFixed(1)}, ${latestXyz.y.toFixed(1)}, ${latestXyz.z.toFixed(1)} (${latestGForce.toFixed(2)}G) • Flame: ${Math.round((frame.fireConfidence || 0) * 100)}%`;
  }

  // PERCLOS 60s fatigue meter + yawn indicator
  const perclos = frame.perclos ?? 0;
  $('perclosValue').textContent = `${perclos}%`;
  const perclosBar = $('perclosBar');
  perclosBar.style.width = `${Math.min(100, perclos * 2)}%`;
  perclosBar.style.backgroundColor =
    perclos >= (config.perclosWarnPercent || 25) ? '#ef4444' : perclos >= 12 ? '#f59e0b' : '#10b981';

  if (frame.yawning) {
    $('yawnStatusText').textContent = 'Yawn detected — fatigue rising';
  } else if (perclos >= (config.perclosWarnPercent || 25)) {
    $('yawnStatusText').textContent = 'High 60s PERCLOS fatigue!';
    if (now - lastPerclosWarnAt > 45000 && config.voiceAlerts) {
      lastPerclosWarnAt = now;
      audio.speak(t(lang, 'voicePerclos'), lang);
      addLog(`PERCLOS fatigue warning (${perclos}%)`, 'warn');
    }
  } else {
    $('yawnStatusText').textContent = 'Alertness optimal';
  }

  // Fire readout & trigger
  const firePct = Math.round((frame.fireConfidence || 0) * 100);
  $('fireScoreValue').textContent = `${firePct}%`;
  const fireBar = $('fireScoreBar');
  fireBar.style.width = `${firePct}%`;
  fireBar.style.backgroundColor = firePct >= 65 ? '#f97316' : firePct >= 35 ? '#f59e0b' : '#10b981';

  if (frame.fireTriggered && config.enableFireDetector) {
    const fEvents = machine.triggerFire({ confidence: frame.fireConfidence, nowMs: now }, config);
    handleStateEvents(fEvents);
  }

  const faceDetected = simEyes ? true : frame.faceDetected;
  const eyesClosed = simEyes ? true : frame.eyesClosed;

  const eyeChip = $('eyeStateChip');
  if (!faceDetected) {
    eyeChip.textContent = t(lang, 'eyeStateNoFace');
    eyeChip.className = 'hud-chip';
  } else if (eyesClosed) {
    eyeChip.textContent = t(lang, 'eyeStateClosed');
    eyeChip.className = 'hud-chip closed';
  } else {
    eyeChip.textContent = t(lang, 'eyeStateOpen');
    eyeChip.className = 'hud-chip open';
  }

  const eyeEvents = machine.stepEyeObservation({ faceDetected, eyesClosed, nowMs: now }, config);
  handleStateEvents(eyeEvents);

  const graceEvents = machine.tickGrace(now);
  handleStateEvents(graceEvents);

  updateStatusUI();
}

function renderContacts() {
  const container = $('contactsList');
  if (!container) return;
  if (config.contacts.length === 0) {
    container.innerHTML = '<div class="meta-sub">No relatives added yet. Add an emergency contact below.</div>';
    return;
  }
  container.innerHTML = config.contacts
    .map(
      (c, idx) => `
      <div class="contact-row">
        <div>
          <div style="font-weight:750;">${escapeHtml(c.name)} <span class="meta-sub">(${escapeHtml(c.relation)})</span></div>
          <div class="meta-sub">${escapeHtml(c.phone)}</div>
        </div>
        <div class="btn-row">
          <label class="check-row"><input type="checkbox" data-contact-idx="${idx}" data-field="call" ${c.call ? 'checked' : ''} /> Call</label>
          <label class="check-row"><input type="checkbox" data-contact-idx="${idx}" data-field="whatsapp" ${c.whatsapp ? 'checked' : ''} /> WhatsApp</label>
          <label class="check-row"><input type="checkbox" data-contact-idx="${idx}" data-field="sms" ${c.sms ? 'checked' : ''} /> SMS</label>
          <button type="button" class="btn btn-sm btn-danger" data-delete-contact="${idx}">Remove</button>
        </div>
      </div>`
    )
    .join('');

  container.querySelectorAll('input[data-contact-idx]').forEach((inp) => {
    inp.addEventListener('change', (e) => {
      const idx = Number(e.target.dataset.contactIdx);
      const field = e.target.dataset.field;
      if (config.contacts[idx]) {
        config.contacts[idx][field] = e.target.checked;
        config = saveConfig(config);
      }
    });
  });

  container.querySelectorAll('button[data-delete-contact]').forEach((btn) => {
    btn.addEventListener('click', (e) => {
      const idx = Number(e.target.dataset.deleteContact);
      config.contacts.splice(idx, 1);
      config = saveConfig(config);
      renderContacts();
      showToast('Contact removed.');
    });
  });
}

function renderRoutingTable() {
  const tbody = $('routingTableBody');
  if (!tbody) return;
  const rows = [
    { key: 'drowsy', label: 'Eyes Closed (Escalation)' },
    { key: 'accident', label: 'Accident / Crash' },
    { key: 'fire', label: 'Fire / Flame' },
  ];
  const cols = [
    'callRelatives',
    'whatsappRelatives',
    'smsRelatives',
    'callPolice',
    'callFire',
    'callAmbulance',
  ];

  tbody.innerHTML = rows
    .map(
      (r) => `
      <tr>
        <td>${escapeHtml(r.label)}</td>
        ${cols
          .map(
            (c) => `
          <td>
            <input type="checkbox" data-route-trigger="${r.key}" data-route-col="${c}" ${config.routing[r.key]?.[c] ? 'checked' : ''} />
          </td>`
          )
          .join('')}
      </tr>`
    )
    .join('');
}

function populateSettingsInputs() {
  $('cfgCountryPreset').value = config.countryPreset || 'IN';
  $('cfgPoliceNumber').value = config.policeNumber;
  $('cfgFireNumber').value = config.fireNumber;
  $('cfgAmbulanceNumber').value = config.ambulanceNumber;
  $('cfgPreferNearby').checked = config.preferNearbyStationPhone;

  $('cfgDriverName').value = config.driverName;
  $('cfgVehicleInfo').value = config.vehicleInfo;
  $('cfgBloodGroup').value = config.bloodGroup;

  $('cfgEyeAlarmSec').value = config.eyeAlarmSeconds;
  $('cfgEyeCallSec').value = config.eyeCallSeconds;
  $('cfgGraceSec').value = config.graceSeconds;
  $('cfgEarThreshold').value = config.earThreshold;

  $('cfgEnableEye').checked = config.enableEyeDetector;
  $('cfgEnableAccident').checked = config.enableAccidentDetector;
  $('cfgEnableFire').checked = config.enableFireDetector;
  $('cfgAccidentG').value = config.accidentThresholdG;
  $('cfgFireSens').value = config.fireSensitivity;
  $('cfgFireSustain').value = config.fireSustainSeconds;

  $('cfgAlarmSound').value = config.alarmSound;
  $('cfgAlarmVolume').value = config.alarmVolume;
  $('lblVolumePct').textContent = `${Math.round(config.alarmVolume * 100)}%`;
  $('cfgVoiceAlerts').checked = config.voiceAlerts;
  $('cfgScreenFlash').checked = config.screenFlash;
  $('cfgVibrate').checked = config.vibrateEnabled;

  $('cfgAutomationMode').value = config.automationMode;
  $('cfgRelayEndpoint').value = config.relay.endpointUrl;
  $('cfgWebhookUrl').value = config.relay.webhookUrl;
  $('cfgTwilioSid').value = config.relay.twilioAccountSid;
  $('cfgTwilioToken').value = config.relay.twilioAuthToken;
  $('cfgTwilioSmsFrom').value = config.relay.twilioSmsFrom;
  $('cfgTwilioWaFrom').value = config.relay.twilioWhatsappFrom;
  $('cfgMessageTemplate').value = config.messageTemplate;

  renderContacts();
  renderRoutingTable();
  updateTopModeBadge();
  updateGeoUI({ position: geo.position, nearby: geo.nearby, status: geo.lookupStatus });
}

function readSettingsFromInputs() {
  const next = {
    ...config,
    countryPreset: $('cfgCountryPreset').value,
    policeNumber: $('cfgPoliceNumber').value.trim() || '112',
    fireNumber: $('cfgFireNumber').value.trim() || '101',
    ambulanceNumber: $('cfgAmbulanceNumber').value.trim() || '108',
    preferNearbyStationPhone: $('cfgPreferNearby').checked,
    driverName: $('cfgDriverName').value.trim() || 'Driver',
    vehicleInfo: $('cfgVehicleInfo').value.trim() || 'Car',
    bloodGroup: $('cfgBloodGroup').value.trim(),
    eyeAlarmSeconds: Number($('cfgEyeAlarmSec').value),
    eyeCallSeconds: Number($('cfgEyeCallSec').value),
    graceSeconds: Number($('cfgGraceSec').value),
    earThreshold: Number($('cfgEarThreshold').value),
    enableEyeDetector: $('cfgEnableEye').checked,
    enableAccidentDetector: $('cfgEnableAccident').checked,
    enableFireDetector: $('cfgEnableFire').checked,
    accidentThresholdG: Number($('cfgAccidentG').value),
    fireSensitivity: $('cfgFireSens').value,
    fireSustainSeconds: Number($('cfgFireSustain').value),
    alarmSound: $('cfgAlarmSound').value,
    alarmVolume: Number($('cfgAlarmVolume').value),
    voiceAlerts: $('cfgVoiceAlerts').checked,
    screenFlash: $('cfgScreenFlash').checked,
    vibrateEnabled: $('cfgVibrate').checked,
    automationMode: $('cfgAutomationMode').value,
    messageTemplate: $('cfgMessageTemplate').value,
    relay: {
      endpointUrl: $('cfgRelayEndpoint').value.trim() || '/api/dispatch',
      webhookUrl: $('cfgWebhookUrl').value.trim(),
      twilioAccountSid: $('cfgTwilioSid').value.trim(),
      twilioAuthToken: $('cfgTwilioToken').value.trim(),
      twilioSmsFrom: $('cfgTwilioSmsFrom').value.trim(),
      twilioWhatsappFrom: $('cfgTwilioWaFrom').value.trim(),
    },
  };

  document.querySelectorAll('input[data-route-trigger]').forEach((chk) => {
    const trig = chk.dataset.routeTrigger;
    const col = chk.dataset.routeCol;
    if (next.routing[trig]) {
      next.routing[trig][col] = chk.checked;
    }
  });

  config = saveConfig(next);
  populateSettingsInputs();
  updateStatusUI();
}

function bindEvents() {
  document.querySelectorAll('.tab-btn').forEach((btn) => {
    btn.addEventListener('click', () => switchTab(btn.dataset.tab));
  });

  document.querySelectorAll('.lang-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      config.language = btn.dataset.lang;
      config = saveConfig(config);
      applyLanguage();
    });
  });

  $('btnToggleDrive').addEventListener('click', () => {
    if (driveActive) stopDriveGuard();
    else startDriveGuard();
  });

  $('btnEnableMotion').addEventListener('click', enableMotionPermission);

  $('btnCancelEmergency').addEventListener('click', () => {
    const events = machine.cancelAlert(Date.now());
    simEyeClosedHold = false;
    simEyeClosedToggle = false;
    simFireActiveUntil = 0;
    simAccidentActiveUntil = 0;
    $('btnSimEyeToggle').textContent = t(config.language, 'toggleEyeSimOff');
    handleStateEvents(events);
    updateStatusUI();
  });

  $('btnCalibrate').addEventListener('click', () => {
    if (!driveActive) {
      showToast('Start RakshaDrive first to calibrate camera eyes.');
      return;
    }
    vision.startCalibration(1500);
    showToast(t(config.language, 'calibratingMsg'));
  });

  $('btnFlipCamera').addEventListener('click', async () => {
    vision.facingMode = vision.facingMode === 'user' ? 'environment' : 'user';
    $('cameraWrap')?.classList.toggle('mirror', vision.facingMode === 'user');
    if (driveActive) {
      try {
        await vision.initCamera($('cameraVideo'), $('overlayCanvas'), vision.facingMode);
        showToast(`Switched to ${vision.facingMode === 'user' ? 'Front' : 'Rear'} camera`);
      } catch {
        showToast('Could not switch camera — Virtual HUD stays active.');
      }
    } else {
      showToast(`Next start will use ${vision.facingMode === 'user' ? 'Front' : 'Rear'} camera`);
    }
  });

  const holdBtn = $('btnHoldEyeSim');
  const startHold = (e) => {
    e.preventDefault();
    if (!driveActive) startDriveGuard();
    simEyeClosedHold = true;
  };
  const endHold = () => {
    simEyeClosedHold = false;
  };
  holdBtn.addEventListener('pointerdown', startHold);
  holdBtn.addEventListener('pointerup', endHold);
  holdBtn.addEventListener('pointerleave', endHold);
  holdBtn.addEventListener('pointercancel', endHold);

  $('btnSimEyeToggle').addEventListener('click', () => {
    if (!driveActive) startDriveGuard();
    simEyeClosedToggle = !simEyeClosedToggle;
    $('btnSimEyeToggle').textContent = simEyeClosedToggle
      ? t(config.language, 'toggleEyeSimOn')
      : t(config.language, 'toggleEyeSimOff');
  });

  $('btnSimAccident').addEventListener('click', () => {
    audio.unlock();
    if (!driveActive) startDriveGuard();
    simAccidentActiveUntil = Date.now() + 6000;
    const events = machine.triggerAccident({ gForce: 4.5, nowMs: Date.now() }, config);
    handleStateEvents(events);
    updateStatusUI();
  });

  $('btnSimFire').addEventListener('click', () => {
    audio.unlock();
    if (!driveActive) startDriveGuard();
    simFireActiveUntil = Date.now() + 6000;
    const events = machine.triggerFire({ confidence: 0.94, nowMs: Date.now() }, config);
    handleStateEvents(events);
    updateStatusUI();
  });

  $('btnManualSos').addEventListener('click', () => {
    audio.unlock();
    const events = machine.triggerManualSos('accident', Date.now());
    handleStateEvents(events);
    updateStatusUI();
  });

  $('btnManualFireSos').addEventListener('click', () => {
    audio.unlock();
    const events = machine.triggerManualSos('fire', Date.now());
    handleStateEvents(events);
    updateStatusUI();
  });

  $('btnRefreshNearby').addEventListener('click', async () => {
    if (!geo.position) {
      geo.startWatch(updateGeoUI);
      showToast('Requesting GPS coordinates...');
      return;
    }
    showToast('Refreshing nearby Police & Fire Brigade...');
    await geo.maybeRefreshNearby(updateGeoUI, true);
  });

  $('btnCopySosMsg').addEventListener('click', async () => {
    if (!activePlan) return;
    try {
      await navigator.clipboard.writeText(activePlan.message);
      showToast('SOS message copied to clipboard.');
    } catch {
      showToast('Select and copy the message box above.');
    }
  });

  $('btnResetQueue').addEventListener('click', () => {
    const events = machine.cancelAlert(Date.now());
    activePlan = null;
    handleStateEvents(events);
    renderDispatchQueue();
    updateStatusUI();
  });

  $('btnClearLog').addEventListener('click', () => {
    eventLogs.length = 0;
    renderLogs();
  });

  $('btnAddContact').addEventListener('click', () => {
    const name = $('newContactName').value.trim();
    const relation = $('newContactRelation').value.trim() || 'Relative';
    const phone = $('newContactPhone').value.trim();
    if (!name || !phone) {
      showToast('Please enter both Name and Phone number.');
      return;
    }
    config.contacts.push({
      id: `rel-${Date.now()}`,
      name,
      relation,
      phone,
      call: $('newContactCall').checked,
      whatsapp: $('newContactWa').checked,
      sms: $('newContactSms').checked,
    });
    config = saveConfig(config);
    $('newContactName').value = '';
    $('newContactRelation').value = '';
    $('newContactPhone').value = '';
    renderContacts();
    showToast(`Added ${name} to emergency contacts.`);
  });

  $('cfgCountryPreset').addEventListener('change', (e) => {
    const preset = COUNTRY_PRESETS[e.target.value];
    if (preset && e.target.value !== 'CUSTOM') {
      $('cfgPoliceNumber').value = preset.policeNumber;
      $('cfgFireNumber').value = preset.fireNumber;
      $('cfgAmbulanceNumber').value = preset.ambulanceNumber;
      readSettingsFromInputs();
    }
  });

  ['cfgPoliceNumber', 'cfgFireNumber', 'cfgAmbulanceNumber', 'cfgPreferNearby'].forEach((id) => {
    $(id).addEventListener('change', readSettingsFromInputs);
  });

  $('cfgAlarmVolume').addEventListener('input', (e) => {
    $('lblVolumePct').textContent = `${Math.round(Number(e.target.value) * 100)}%`;
  });

  $('btnTestAlarm').addEventListener('click', () => {
    audio.playTestBurst($('cfgAlarmSound').value, Number($('cfgAlarmVolume').value));
  });

  $('btnSaveSettings').addEventListener('click', () => {
    readSettingsFromInputs();
    showToast(t(config.language, 'settingsSavedMsg'));
    addLog('Custom settings saved', 'info');
  });

  $('btnResetDefaults').addEventListener('click', () => {
    $('resetConfirmBar').classList.remove('hidden');
  });

  $('btnConfirmResetNo').addEventListener('click', () => {
    $('resetConfirmBar').classList.add('hidden');
  });

  $('btnConfirmResetYes').addEventListener('click', () => {
    $('resetConfirmBar').classList.add('hidden');
    config = saveConfig(createDefaultConfig());
    populateSettingsInputs();
    applyLanguage();
    showToast('Settings reset to defaults.');
  });

  $('btnExportJson').addEventListener('click', () => {
    const blob = new Blob([JSON.stringify(config, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'rakshadrive-settings.json';
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  });

  $('inputImportJson').addEventListener('change', async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    try {
      const text = await file.text();
      config = saveConfig(JSON.parse(text));
      populateSettingsInputs();
      applyLanguage();
      showToast('Settings imported successfully!');
    } catch {
      showToast('Invalid JSON settings file.');
    }
    e.target.value = '';
  });
}

function registerServiceWorkerSafe() {
  if (
    'serviceWorker' in navigator &&
    (location.protocol === 'https:' ||
      location.hostname === 'localhost' ||
      location.hostname === '127.0.0.1')
  ) {
    navigator.serviceWorker.register('./sw.js').catch(() => {});
  }
}

function compareSemver(a, b) {
  const pa = String(a || '').replace(/^v/i, '').split('.').map((n) => parseInt(n, 10) || 0);
  const pb = String(b || '').replace(/^v/i, '').split('.').map((n) => parseInt(n, 10) || 0);
  for (let i = 0; i < 3; i++) {
    if ((pa[i] || 0) > (pb[i] || 0)) return 1;
    if ((pa[i] || 0) < (pb[i] || 0)) return -1;
  }
  return 0;
}

function showUpdateBanner(info) {
  pendingUpdateInfo = info;
  $('updateBannerTitle').textContent = `RakshaDrive AI ${info.version} Update Ready!`;
  $('updateBannerNotes').textContent = info.notes || 'Tap Update Now to install the latest release from GitHub.';
  $('updateBanner').classList.remove('hidden');
}

async function checkForAppUpdate(manual = false) {
  if (globalThis.AndroidSafetyBridge?.checkForUpdates) {
    try {
      globalThis.AndroidSafetyBridge.checkForUpdates(manual);
      if (manual) showToast('Checking GitHub Releases for updates...');
      return;
    } catch {
      // Fallback to fetch
    }
  }

  try {
    if (manual) showToast('Checking GitHub Releases...');
    const resp = await fetch(`https://api.github.com/repos/${GITHUB_REPO}/releases/latest`, {
      headers: { Accept: 'application/vnd.github+json' },
    });
    if (!resp.ok) {
      if (manual) showToast('No published release found yet on GitHub.');
      return;
    }
    const rel = await resp.json();
    const latestTag = rel.tag_name || '';
    const apkAsset = (rel.assets || []).find((a) => String(a.name || '').endsWith('.apk'));
    const currentVer = globalThis.AndroidSafetyBridge?.getAppVersion?.() || APP_VERSION;

    if (compareSemver(latestTag, currentVer) > 0) {
      showUpdateBanner({
        version: latestTag,
        notes: (rel.body || '').slice(0, 140),
        downloadUrl: apkAsset?.browser_download_url || rel.html_url,
      });
    } else if (manual) {
      showToast(`You are on the latest version (v${currentVer}).`);
    }
  } catch {
    if (manual) showToast('Unable to reach GitHub Releases right now.');
  }
}

function refreshNativePermissionUI() {
  const box = $('nativePermSummary');
  if (!box) return;
  if (!globalThis.AndroidSafetyBridge?.getPermissionStatus) {
    box.textContent = `Web / PWA Mode (v${APP_VERSION}) • Install the Android APK from GitHub Releases for background SMS, direct CALL_PHONE & in-app updates.`;
    return;
  }
  try {
    const status = JSON.parse(globalThis.AndroidSafetyBridge.getPermissionStatus());
    const ver = status.version || APP_VERSION;
    const fmt = (ok) => (ok ? '✓' : '✕');
    box.innerHTML =
      `<strong>Android APK v${escapeHtml(ver)}</strong> • Camera ${fmt(status.camera)} • GPS ${fmt(status.location)} • Auto-Call ${fmt(status.call)} • Auto-SMS ${fmt(status.sms)} • Notifications ${fmt(status.notifications)} • APK Updates ${fmt(status.installPackages)}`;
  } catch {
    box.textContent = `Android APK v${APP_VERSION} connected.`;
  }
}

function registerNativeCallbacks() {
  globalThis.onNativeAccelSample = (gForce, x, y, z) => {
    if (!driveActive || !config.enableAccidentDetector) return;
    updateGForceTelemetry(Number(gForce) || 0, Number(x) || 0, Number(y) || 0, Number(z) || 0);
  };

  globalThis.onNativeCrashImpact = (gForce) => {
    if (!driveActive || !config.enableAccidentDetector) return;
    const val = Number(gForce) || 0;
    if (val >= config.accidentThresholdG) {
      const events = machine.triggerAccident({ gForce: val, nowMs: Date.now() }, config);
      handleStateEvents(events);
      updateStatusUI();
    }
  };

  globalThis.onNativeUpdateInfo = (rawJson) => {
    try {
      const info = typeof rawJson === 'string' ? JSON.parse(rawJson) : rawJson;
      if (info.hasUpdate) {
        showUpdateBanner(info);
      } else if (info.manual) {
        showToast(info.message || `Up to date (v${info.currentVersion || APP_VERSION})`);
      }
    } catch {
      // Ignore malformed payload
    }
  };

  globalThis.onNativePermissions = () => {
    refreshNativePermissionUI();
  };
}

function init() {
  registerNativeCallbacks();
  populateSettingsInputs();
  applyLanguage();
  renderLogs();
  renderDispatchQueue();
  bindEvents();
  refreshNativePermissionUI();
  registerServiceWorkerSafe();

  $('modeBadge').style.cursor = 'pointer';
  $('modeBadge').title = 'Tap to toggle Safe Test / Live Mode';
  $('modeBadge').addEventListener('click', () => {
    const hasNative = Boolean(globalThis.AndroidSafetyBridge);
    const liveMode = hasNative ? 'android_native' : 'device_links';
    config.automationMode = config.automationMode === 'safe_test' ? liveMode : 'safe_test';
    config = saveConfig(config);
    populateSettingsInputs();
    updateTopModeBadge();
    showToast(`Switched to ${config.automationMode === 'safe_test' ? 'Safe Test Mode' : 'Live Auto-Emergency Mode'}`);
  });

  $('btnCheckUpdateTop')?.addEventListener('click', () => checkForAppUpdate(true));
  $('btnCheckUpdatesSettings')?.addEventListener('click', () => checkForAppUpdate(true));
  $('btnGrantAllPerms')?.addEventListener('click', () => {
    if (globalThis.AndroidSafetyBridge?.requestAllPermissions) {
      globalThis.AndroidSafetyBridge.requestAllPermissions();
    } else {
      enableMotionPermission();
      geo.startWatch(updateGeoUI);
      showToast('Requested browser GPS & motion sensor permissions.');
    }
  });
  $('btnInstallUpdateNow')?.addEventListener('click', () => {
    if (!pendingUpdateInfo) return;
    if (globalThis.AndroidSafetyBridge?.downloadAndInstallUpdate) {
      globalThis.AndroidSafetyBridge.downloadAndInstallUpdate(
        pendingUpdateInfo.downloadUrl,
        pendingUpdateInfo.version
      );
      showToast('Downloading APK update...');
    } else if (pendingUpdateInfo.downloadUrl) {
      location.href = pendingUpdateInfo.downloadUrl;
    }
  });
  $('btnDismissUpdate')?.addEventListener('click', () => {
    $('updateBanner').classList.add('hidden');
  });

  // Handle portrait/landscape rotation cleanly
  const onRotate = () => {
    vision.syncOverlaySize();
  };
  globalThis.addEventListener('orientationchange', onRotate);
  globalThis.addEventListener('resize', onRotate);

  // Dismiss splash overlay smoothly after boot animation
  setTimeout(() => {
    $('splashOverlay')?.classList.add('done');
  }, 1050);

  // Silent background check for GitHub Releases update on startup
  setTimeout(() => checkForAppUpdate(false), 2500);
}

init();
