import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import { createDefaultConfig, sanitizeConfig } from '../public/js/config.js';
import { buildDispatchPlan } from '../public/js/dispatcher.js';
import { parseOverpassNearby } from '../public/js/geo-places.js';
import { TRANSLATIONS } from '../public/js/i18n.js';
import { createAppServer } from '../server.mjs';
import { buildStandalone } from '../scripts/build-standalone.mjs';

test('parseOverpassNearby sorts police and fire stations by Haversine distance', () => {
  const sample = {
    elements: [
      {
        type: 'node',
        id: 1,
        lat: 28.65,
        lon: 77.22,
        tags: { amenity: 'police', name: 'Far Police Chowki', phone: '+911122223333' },
      },
      {
        type: 'node',
        id: 2,
        lat: 28.615,
        lon: 77.211,
        tags: { amenity: 'police', name: 'Central Police Station', phone: '+911199998888' },
      },
      {
        type: 'way',
        id: 3,
        center: { lat: 28.616, lon: 77.215 },
        tags: { amenity: 'fire_station', name: 'Connaught Fire Brigade', phone: '101' },
      },
    ],
  };

  const parsed = parseOverpassNearby(sample, 28.6139, 77.209);
  assert.equal(parsed.police.length, 2);
  assert.equal(parsed.police[0].name, 'Central Police Station');
  assert.equal(parsed.fire[0].name, 'Connaught Fire Brigade');
  assert.ok(parsed.police[0].distanceKm < parsed.police[1].distanceKm);
});

test('buildDispatchPlan builds calls, WhatsApp, SMS, nearby police & fire brigade actions', () => {
  const cfg = sanitizeConfig({
    ...createDefaultConfig(),
    driverName: 'Aarav',
    vehicleInfo: 'DL-01-AB-1234',
    preferNearbyStationPhone: true,
    contacts: [
      { id: 'c1', name: 'Mom', relation: 'Mother', phone: '+91 98765-43210', call: true, whatsapp: true, sms: true },
    ],
  });

  const nearby = {
    police: [{ name: 'Sector 18 Police', phone: '+911202555100', distanceKm: 1.2, mapsUrl: 'https://maps.google.com/?q=1,1' }],
    fire: [{ name: 'Sector 2 Fire Brigade', phone: '+911202555101', distanceKm: 2.1, mapsUrl: 'https://maps.google.com/?q=2,2' }],
    hospital: [],
  };

  const drowsyPlan = buildDispatchPlan({
    triggerType: 'drowsy',
    detail: 'Eyes closed for 8.5s',
    durationSec: 8.5,
    config: cfg,
    position: { lat: 28.57, lng: 77.32 },
    nearby,
  });

  assert.ok(drowsyPlan.actions.some((a) => a.channel === 'call' && a.phone === '+911202555100'));
  assert.ok(drowsyPlan.actions.some((a) => a.channel === 'call' && a.phone === '+919876543210'));
  assert.ok(drowsyPlan.actions.some((a) => a.channel === 'whatsapp' && a.url.startsWith('https://wa.me/919876543210?text=')));
  assert.ok(drowsyPlan.actions.some((a) => a.channel === 'sms' && a.url.startsWith('sms:+919876543210?body=')));
  assert.ok(drowsyPlan.message.includes('Aarav'));

  const firePlan = buildDispatchPlan({
    triggerType: 'fire',
    detail: 'Flame detected',
    config: cfg,
    position: { lat: 28.57, lng: 77.32 },
    nearby,
  });
  assert.equal(firePlan.actions[0].label, 'Call Fire Brigade');
  assert.equal(firePlan.actions[0].phone, '+911202555101');
});

test('HTTP server serves RakshaDrive AI HTML and API endpoints', async () => {
  const server = createAppServer();
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const addr = server.address();
  const baseUrl = `http://127.0.0.1:${addr.port}`;

  try {
    const healthResp = await fetch(`${baseUrl}/api/health`);
    assert.equal(healthResp.status, 200);
    const health = await healthResp.json();
    assert.equal(health.ok, true);
    assert.equal(health.service, 'rakshadrive-ai');

    const htmlResp = await fetch(`${baseUrl}/`);
    assert.equal(htmlResp.status, 200);
    const html = await htmlResp.text();
    assert.ok(html.includes('RakshaDrive AI'));

    const dispatchResp = await fetch(`${baseUrl}/api/dispatch`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ event: 'TEST', message: 'Test SOS', actions: [] }),
    });
    assert.equal(dispatchResp.status, 200);
    const dispatchJson = await dispatchResp.json();
    assert.equal(dispatchJson.configured, false);
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
});

test('buildStandalone produces self-contained HTML without module script tags', async () => {
  const outPath = await buildStandalone();
  const content = await fs.readFile(outPath, 'utf8');
  assert.ok(content.includes('RakshaDrive AI'));
  assert.ok(content.includes('data:image/png;base64,'));
  assert.ok(!content.includes('<script type="module"'));
});

test('Bilingual i18n dictionary has full parity between English and Hindi/Hinglish', () => {
  const enKeys = Object.keys(TRANSLATIONS.en).sort();
  const hiKeys = Object.keys(TRANSLATIONS.hi).sort();
  assert.deepEqual(enKeys, hiKeys);
});
