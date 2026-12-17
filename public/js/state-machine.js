export const STATES = {
  IDLE: 'IDLE',
  MONITORING: 'MONITORING',
  EYES_CLOSING: 'EYES_CLOSING',
  DROWSY_ALARM: 'DROWSY_ALARM',
  ESCALATION_GRACE: 'ESCALATION_GRACE',
  ACCIDENT_GRACE: 'ACCIDENT_GRACE',
  FIRE_GRACE: 'FIRE_GRACE',
  EMERGENCY_ACTIVE: 'EMERGENCY_ACTIVE',
};

export class SafetyStateMachine {
  constructor() {
    this.resetAll();
  }

  resetAll() {
    this.state = STATES.IDLE;
    this.lastEyeTickMs = null;
    this.lastGraceTickMs = null;
    this.eyeClosedMs = 0;
    this.eyeOpenStableMs = 0;
    this.graceRemainingMs = 0;
    this.pendingTrigger = null;
    this.pendingDetail = '';
    this.activeEmergency = null;
  }

  start(nowMs = Date.now()) {
    this.resetAll();
    this.state = STATES.MONITORING;
    this.lastEyeTickMs = nowMs;
    return [{ type: 'MONITORING_STARTED' }];
  }

  stop() {
    this.resetAll();
    return [{ type: 'MONITORING_STOPPED' }];
  }

  isGraceState() {
    return (
      this.state === STATES.ESCALATION_GRACE ||
      this.state === STATES.ACCIDENT_GRACE ||
      this.state === STATES.FIRE_GRACE
    );
  }

  stepEyeObservation(obs, config) {
    const events = [];
    const nowMs = obs.nowMs ?? Date.now();

    if (
      this.state === STATES.IDLE ||
      this.state === STATES.ACCIDENT_GRACE ||
      this.state === STATES.FIRE_GRACE ||
      this.state === STATES.EMERGENCY_ACTIVE
    ) {
      this.lastEyeTickMs = nowMs;
      return events;
    }

    const prevTick = this.lastEyeTickMs ?? nowMs;
    const dt = Math.max(0, Math.min(1000, nowMs - prevTick));
    this.lastEyeTickMs = nowMs;

    if (!config.enableEyeDetector) {
      return events;
    }

    if (obs.faceDetected && obs.eyesClosed) {
      this.eyeOpenStableMs = 0;
      this.eyeClosedMs += dt;
    } else if (obs.faceDetected && !obs.eyesClosed) {
      this.eyeOpenStableMs += dt;
      if (this.eyeOpenStableMs >= (config.eyeResetMs ?? 700)) {
        const wasAlarmOrClosing =
          this.state === STATES.EYES_CLOSING ||
          this.state === STATES.DROWSY_ALARM ||
          this.state === STATES.ESCALATION_GRACE;
        this.eyeClosedMs = 0;
        if (wasAlarmOrClosing) {
          this.state = STATES.MONITORING;
          this.graceRemainingMs = 0;
          this.pendingTrigger = null;
          events.push({ type: 'DRIVER_RECOVERED' });
        }
      }
      return events;
    } else {
      return events;
    }

    if (this.state === STATES.ESCALATION_GRACE) {
      return events;
    }

    const closedSec = this.eyeClosedMs / 1000;
    const alarmSec = config.eyeAlarmSeconds ?? 3.0;
    const callSec = config.eyeCallSeconds ?? 8.0;

    if (closedSec >= callSec) {
      return this.#enterGraceOrDispatch(
        'drowsy',
        `Eyes closed continuously for ${closedSec.toFixed(1)}s`,
        closedSec,
        nowMs,
        config,
        events
      );
    }

    if (closedSec >= alarmSec) {
      if (this.state !== STATES.DROWSY_ALARM) {
        this.state = STATES.DROWSY_ALARM;
        events.push({ type: 'DROWSY_ALARM_STARTED', closedSec });
      }
    } else if (closedSec >= 0.4) {
      if (this.state === STATES.MONITORING) {
        this.state = STATES.EYES_CLOSING;
      }
    }

    return events;
  }

  triggerAccident({ gForce, nowMs = Date.now(), detail }, config) {
    if (this.state === STATES.IDLE) {
      this.state = STATES.MONITORING;
    }
    if (this.state === STATES.ACCIDENT_GRACE || this.state === STATES.EMERGENCY_ACTIVE) {
      return [];
    }
    const msg = detail || `Severe impact detected (${Number(gForce || 0).toFixed(2)}G)`;
    return this.#enterGraceOrDispatch('accident', msg, null, nowMs, config, []);
  }

  triggerFire({ confidence, nowMs = Date.now(), detail }, config) {
    if (this.state === STATES.IDLE) {
      this.state = STATES.MONITORING;
    }
    if (this.state === STATES.FIRE_GRACE || this.state === STATES.EMERGENCY_ACTIVE) {
      return [];
    }
    const msg =
      detail ||
      `Fire / flame signature detected (${Math.round((confidence ?? 1) * 100)}% confidence)`;
    return this.#enterGraceOrDispatch('fire', msg, null, nowMs, config, []);
  }

  triggerManualSos(triggerType, nowMs = Date.now()) {
    const type = triggerType === 'fire' ? 'fire' : 'accident';
    const msg =
      type === 'fire'
        ? 'Manual Fire Brigade SOS triggered by driver'
        : 'Manual Emergency SOS triggered by driver';
    this.state = STATES.EMERGENCY_ACTIVE;
    this.graceRemainingMs = 0;
    this.pendingTrigger = type;
    this.pendingDetail = msg;
    this.activeEmergency = { triggerType: type, detail: msg, triggeredAtMs: nowMs };
    return [{ type: 'DISPATCH_EMERGENCY', triggerType: type, detail: msg }];
  }

  tickGrace(nowMs = Date.now()) {
    if (!this.isGraceState()) {
      this.lastGraceTickMs = nowMs;
      return [];
    }
    const prev = this.lastGraceTickMs ?? nowMs;
    const dt = Math.max(0, Math.min(1000, nowMs - prev));
    this.lastGraceTickMs = nowMs;
    this.graceRemainingMs = Math.max(0, this.graceRemainingMs - dt);

    if (this.graceRemainingMs <= 0) {
      const triggerType = this.pendingTrigger || 'drowsy';
      const detail = this.pendingDetail || 'Driver unresponsive';
      const durationSec = triggerType === 'drowsy' ? this.eyeClosedMs / 1000 : null;
      this.state = STATES.EMERGENCY_ACTIVE;
      this.activeEmergency = {
        triggerType,
        detail,
        durationSec,
        triggeredAtMs: nowMs,
      };
      return [{ type: 'DISPATCH_EMERGENCY', triggerType, detail, durationSec }];
    }
    return [];
  }

  cancelAlert(nowMs = Date.now()) {
    if (this.state === STATES.IDLE) return [];
    const prev = this.state;
    this.eyeClosedMs = 0;
    this.eyeOpenStableMs = 0;
    this.graceRemainingMs = 0;
    this.pendingTrigger = null;
    this.pendingDetail = '';
    this.activeEmergency = null;
    this.lastEyeTickMs = nowMs;
    this.lastGraceTickMs = nowMs;
    this.state = STATES.MONITORING;
    return [{ type: 'ALERT_CANCELLED', previousState: prev }];
  }

  #enterGraceOrDispatch(triggerType, detail, durationSec, nowMs, config, events) {
    const graceMs = Math.round((config.graceSeconds ?? 4) * 1000);
    this.pendingTrigger = triggerType;
    this.pendingDetail = detail;
    this.lastGraceTickMs = nowMs;

    if (graceMs <= 0) {
      this.state = STATES.EMERGENCY_ACTIVE;
      this.graceRemainingMs = 0;
      this.activeEmergency = { triggerType, detail, durationSec, triggeredAtMs: nowMs };
      events.push({ type: 'DISPATCH_EMERGENCY', triggerType, detail, durationSec });
      return events;
    }

    this.graceRemainingMs = graceMs;
    if (triggerType === 'drowsy') {
      this.state = STATES.ESCALATION_GRACE;
    } else if (triggerType === 'accident') {
      this.state = STATES.ACCIDENT_GRACE;
    } else {
      this.state = STATES.FIRE_GRACE;
    }
    events.push({
      type: 'GRACE_STARTED',
      triggerType,
      detail,
      graceSeconds: graceMs / 1000,
    });
    return events;
  }
}
