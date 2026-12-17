import test from 'node:test';
import assert from 'node:assert/strict';
import {
  LEFT_EYE_INDICES,
  MOUTH_INDICES,
  RIGHT_EYE_INDICES,
  analyzeAcceleration,
  analyzeEyeRegionCV,
  analyzeFireFrame,
  computeEyeAspectRatio,
  computeMouthAspectRatio,
  computePerclos,
} from '../public/js/detectors.js';

function makeLandmarks(openVerticalGap, mouthGap = 0.01) {
  const arr = Array.from({ length: 400 }, () => ({ x: 0.5, y: 0.5 }));
  const setEye = (indices, cx) => {
    const [p1, p2, p3, p4, p5, p6] = indices;
    arr[p1] = { x: cx - 0.05, y: 0.4 };
    arr[p4] = { x: cx + 0.05, y: 0.4 };
    arr[p2] = { x: cx - 0.02, y: 0.4 - openVerticalGap / 2 };
    arr[p6] = { x: cx - 0.02, y: 0.4 + openVerticalGap / 2 };
    arr[p3] = { x: cx + 0.02, y: 0.4 - openVerticalGap / 2 };
    arr[p5] = { x: cx + 0.02, y: 0.4 + openVerticalGap / 2 };
  };
  setEye(LEFT_EYE_INDICES, 0.35);
  setEye(RIGHT_EYE_INDICES, 0.65);

  const [mLeft, mRight, mUp, mLow] = MOUTH_INDICES;
  arr[mLeft] = { x: 0.42, y: 0.72 };
  arr[mRight] = { x: 0.58, y: 0.72 };
  arr[mUp] = { x: 0.50, y: 0.72 - mouthGap / 2 };
  arr[mLow] = { x: 0.50, y: 0.72 + mouthGap / 2 };
  return arr;
}

test('computeEyeAspectRatio & computeMouthAspectRatio detect closed eyes and yawning', () => {
  const openEar = computeEyeAspectRatio(makeLandmarks(0.032, 0.015));
  const closedEar = computeEyeAspectRatio(makeLandmarks(0.008, 0.015));
  assert.ok(openEar > 0.28 && openEar < 0.36);
  assert.ok(closedEar < 0.12);

  const normalMar = computeMouthAspectRatio(makeLandmarks(0.03, 0.02));
  const yawnMar = computeMouthAspectRatio(makeLandmarks(0.03, 0.11));
  assert.ok(normalMar < 0.25);
  assert.ok(yawnMar > 0.55);
});

test('computePerclos computes rolling 60-second eye closure percentage', () => {
  const now = 100000;
  const samples = [
    { ts: 10000, closed: true }, // expired outside 60s window
    { ts: 60000, closed: true },
    { ts: 70000, closed: true },
    { ts: 80000, closed: false },
    { ts: 90000, closed: false },
  ];
  assert.equal(computePerclos(samples, now, 60000), 50);
});

test('analyzeFireFrame uses YCbCr + RGB + flicker to ignore static red objects and catch real flames', () => {
  const w = 40;
  const h = 30;
  const frame1 = new Uint8ClampedArray(w * h * 4);
  const frame2 = new Uint8ClampedArray(w * h * 4);

  for (let p = 0; p < w * h; p++) {
    const i = p * 4;
    if (p < 120) {
      frame1[i] = 245;
      frame1[i + 1] = 140;
      frame1[i + 2] = 20;
      frame1[i + 3] = 255;

      frame2[i] = 250;
      frame2[i + 1] = 195;
      frame2[i + 2] = 35;
      frame2[i + 3] = 255;
    } else {
      frame1[i] = frame2[i] = 20;
      frame1[i + 1] = frame2[i + 1] = 25;
      frame1[i + 2] = frame2[i + 2] = 35;
      frame1[i + 3] = frame2[i + 3] = 255;
    }
  }

  const first = analyzeFireFrame(frame1, null, w, h, 'medium');
  const staticCheck = analyzeFireFrame(frame1, first.nextLuma, w, h, 'medium');
  assert.equal(staticCheck.fireDetected, false);

  const flickerCheck = analyzeFireFrame(frame2, first.nextLuma, w, h, 'medium');
  assert.equal(flickerCheck.fireDetected, true);
  assert.ok(flickerCheck.confidence > 0.5);
});

test('analyzeAcceleration detects severe impact above 4.0G', () => {
  const calm = analyzeAcceleration({ x: 0.2, y: 0.1, z: 0.2 }, { x: 0.2, y: 0.1, z: 9.81 });
  assert.ok(calm.gForce < 0.2);

  const crash = analyzeAcceleration({ x: 35, y: 26, z: 12 }, null);
  assert.ok(crash.gForce > 4.0);
});

test('analyzeEyeRegionCV detects face and distinguishes open-eye contrast vs closed eyelid', () => {
  const w = 80;
  const h = 60;
  const makeFaceFrame = (withDarkPupils) => {
    const rgba = new Uint8ClampedArray(w * h * 4);
    for (let y = 0; y < h; y++) {
      for (let x = 0; x < w; x++) {
        const i = (y * w + x) * 4;
        const inFace = x >= 20 && x <= 60 && y >= 10 && y <= 50;
        if (inFace) {
          rgba[i] = 215;
          rgba[i + 1] = 165;
          rgba[i + 2] = 135;
          rgba[i + 3] = 255;
          if (withDarkPupils && y >= 21 && y <= 26 && ((x >= 28 && x <= 35) || (x >= 45 && x <= 52))) {
            rgba[i] = 28;
            rgba[i + 1] = 22;
            rgba[i + 2] = 20;
          }
        } else {
          rgba[i] = 15;
          rgba[i + 1] = 20;
          rgba[i + 2] = 30;
          rgba[i + 3] = 255;
        }
      }
    }
    return rgba;
  };

  const openRes = analyzeEyeRegionCV(makeFaceFrame(true), w, h, null, 0.72);
  assert.equal(openRes.faceDetected, true);
  assert.equal(openRes.eyesClosed, false);

  const closedRes = analyzeEyeRegionCV(makeFaceFrame(false), w, h, openRes.contrastScore, 0.72);
  assert.equal(closedRes.faceDetected, true);
  assert.equal(closedRes.eyesClosed, true);
});
