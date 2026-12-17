import test from 'node:test';
import assert from 'node:assert/strict';
import { SafetyStateMachine, STATES } from '../public/js/state-machine.js';
import { createDefaultConfig } from '../public/js/config.js';

test('Eye-closed triggers alarm at >= 3s and resets on sustained open eyes', () => {
  const sm = new SafetyStateMachine();
  const cfg = createDefaultConfig();
  cfg.eyeAlarmSeconds = 3.0;
  cfg.eyeCallSeconds = 8.0;
  cfg.eyeResetMs = 700;

  sm.start(1000);
  assert.equal(sm.state, STATES.MONITORING);

  let ev = [];
  for (let t = 1500; t <= 3500; t += 500) {
    ev.push(...sm.stepEyeObservation({ faceDetected: true, eyesClosed: true, nowMs: t }, cfg));
  }
  assert.equal(sm.state, STATES.EYES_CLOSING);
  assert.equal(ev.length, 0);

  ev = sm.stepEyeObservation({ faceDetected: true, eyesClosed: true, nowMs: 4100 }, cfg);
  assert.equal(sm.state, STATES.DROWSY_ALARM);
  assert.equal(ev[0].type, 'DROWSY_ALARM_STARTED');

  ev = sm.stepEyeObservation({ faceDetected: true, eyesClosed: false, nowMs: 4300 }, cfg);
  assert.equal(sm.state, STATES.DROWSY_ALARM);

  ev = sm.stepEyeObservation({ faceDetected: true, eyesClosed: false, nowMs: 5100 }, cfg);
  assert.equal(sm.state, STATES.MONITORING);
  assert.equal(sm.eyeClosedMs, 0);
  assert.equal(ev[0].type, 'DRIVER_RECOVERED');
});

test('Eye-closed >= eyeCallSeconds escalates through grace to DISPATCH_EMERGENCY', () => {
  const sm = new SafetyStateMachine();
  const cfg = createDefaultConfig();
  cfg.eyeAlarmSeconds = 3.0;
  cfg.eyeCallSeconds = 6.0;
  cfg.graceSeconds = 2.0;

  sm.start(0);
  let events = [];
  for (let t = 500; t <= 6500; t += 500) {
    events.push(...sm.stepEyeObservation({ faceDetected: true, eyesClosed: true, nowMs: t }, cfg));
  }

  assert.ok(events.some((e) => e.type === 'DROWSY_ALARM_STARTED'));
  assert.ok(events.some((e) => e.type === 'GRACE_STARTED' && e.triggerType === 'drowsy'));
  assert.equal(sm.state, STATES.ESCALATION_GRACE);

  let gEvents = sm.tickGrace(7000);
  assert.equal(gEvents.length, 0);

  gEvents = sm.tickGrace(8600);
  assert.equal(sm.state, STATES.EMERGENCY_ACTIVE);
  assert.equal(gEvents[0].type, 'DISPATCH_EMERGENCY');
  assert.equal(gEvents[0].triggerType, 'drowsy');
});

test('Accident and Fire triggers respect grace cancellation and instant dispatch when graceSeconds=0', () => {
  const sm = new SafetyStateMachine();
  const cfg = createDefaultConfig();
  cfg.graceSeconds = 4.0;
  sm.start(1000);

  let ev = sm.triggerAccident({ gForce: 4.5, nowMs: 2000 }, cfg);
  assert.equal(sm.state, STATES.ACCIDENT_GRACE);
  assert.equal(ev[0].triggerType, 'accident');

  ev = sm.cancelAlert(2500);
  assert.equal(sm.state, STATES.MONITORING);
  assert.equal(ev[0].type, 'ALERT_CANCELLED');

  cfg.graceSeconds = 0;
  ev = sm.triggerFire({ confidence: 0.92, nowMs: 3000 }, cfg);
  assert.equal(sm.state, STATES.EMERGENCY_ACTIVE);
  assert.equal(ev[0].type, 'DISPATCH_EMERGENCY');
  assert.equal(ev[0].triggerType, 'fire');
});
