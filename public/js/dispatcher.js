import { formatEmergencyMessage } from './config.js';

export function normalizeTelPhone(phone) {
  return String(phone || '').replace(/[^\d+]/g, '');
}

export function normalizeWaPhone(phone) {
  return String(phone || '').replace(/[^\d]/g, '');
}

export function buildActionUrls(channel, phone, message) {
  const telPhone = normalizeTelPhone(phone);
  const waPhone = normalizeWaPhone(phone);
  const encodedMsg = encodeURIComponent(message || '');

  if (channel === 'call') {
    return { url: `tel:${telPhone}`, displayPhone: telPhone };
  }
  if (channel === 'whatsapp') {
    return { url: `https://wa.me/${waPhone}?text=${encodedMsg}`, displayPhone: telPhone };
  }
  if (channel === 'sms') {
    return { url: `sms:${telPhone}?body=${encodedMsg}`, displayPhone: telPhone };
  }
  return { url: '', displayPhone: telPhone };
}

function resolveServiceTarget(serviceType, fallbackNumber, nearbyList, preferNearby) {
  const nearest = Array.isArray(nearbyList) && nearbyList.length > 0 ? nearbyList[0] : null;
  const hasLocalPhone = Boolean(preferNearby && nearest?.phone);
  const chosenPhone = hasLocalPhone ? nearest.phone : fallbackNumber;
  return {
    phone: normalizeTelPhone(chosenPhone),
    stationName: nearest?.name || (serviceType === 'fire' ? 'Fire Brigade' : 'Police Control'),
    distanceKm: nearest?.distanceKm ?? null,
    usedFallback: !hasLocalPhone,
    mapsUrl: nearest?.mapsUrl || '',
  };
}

export function buildDispatchPlan({
  triggerType,
  detail,
  durationSec,
  config,
  position,
  nearby,
  now = new Date(),
}) {
  const eventLabels = {
    drowsy: 'DROWSY DRIVER UNRESPONSIVE',
    accident: 'VEHICLE ACCIDENT / IMPACT',
    fire: 'VEHICLE FIRE EMERGENCY',
  };

  const eventType = eventLabels[triggerType] || 'DRIVER EMERGENCY';
  const message = formatEmergencyMessage(config, {
    eventType,
    detail,
    duration: durationSec,
    lat: position?.lat ?? null,
    lng: position?.lng ?? null,
    time: now.toLocaleTimeString(),
  });

  const rules = config.routing?.[triggerType] || config.routing?.drowsy || {};
  const actions = [];

  const addServiceCall = (serviceKey, label, targetInfo) => {
    if (!targetInfo.phone) return;
    const { url } = buildActionUrls('call', targetInfo.phone, message);
    actions.push({
      id: `${serviceKey}-call-${actions.length + 1}`,
      category: 'emergency_service',
      channel: 'call',
      label,
      subtitle:
        targetInfo.distanceKm != null
          ? `${targetInfo.stationName} (${targetInfo.distanceKm.toFixed(1)} km)`
          : targetInfo.stationName,
      phone: targetInfo.phone,
      url,
      mapsUrl: targetInfo.mapsUrl,
      message,
      status: 'pending',
    });
  };

  if (triggerType === 'fire' && rules.callFire) {
    const fireTarget = resolveServiceTarget(
      'fire',
      config.fireNumber || '101',
      nearby?.fire,
      config.preferNearbyStationPhone
    );
    addServiceCall('fire', 'Call Fire Brigade', fireTarget);
  }

  if (rules.callPolice) {
    const policeTarget = resolveServiceTarget(
      'police',
      config.policeNumber || '112',
      nearby?.police,
      config.preferNearbyStationPhone
    );
    addServiceCall('police', 'Call Nearby Police', policeTarget);
  }

  if (rules.callAmbulance) {
    const ambPhone = normalizeTelPhone(config.ambulanceNumber || '108');
    if (ambPhone) {
      addServiceCall('ambulance', 'Call Ambulance', {
        phone: ambPhone,
        stationName: 'Medical Emergency',
        distanceKm: nearby?.hospital?.[0]?.distanceKm ?? null,
        mapsUrl: nearby?.hospital?.[0]?.mapsUrl || '',
      });
    }
  }

  for (const contact of config.contacts || []) {
    if (!contact.phone) continue;
    if (rules.callRelatives && contact.call) {
      const { url } = buildActionUrls('call', contact.phone, message);
      actions.push({
        id: `${contact.id}-call`,
        category: 'relative',
        channel: 'call',
        label: `Call ${contact.name}`,
        subtitle: contact.relation || 'Relative',
        phone: normalizeTelPhone(contact.phone),
        url,
        message,
        status: 'pending',
      });
    }
  }

  for (const contact of config.contacts || []) {
    if (!contact.phone) continue;
    if (rules.whatsappRelatives && contact.whatsapp) {
      const { url } = buildActionUrls('whatsapp', contact.phone, message);
      actions.push({
        id: `${contact.id}-whatsapp`,
        category: 'relative',
        channel: 'whatsapp',
        label: `WhatsApp ${contact.name}`,
        subtitle: contact.relation || 'Relative',
        phone: normalizeTelPhone(contact.phone),
        url,
        message,
        status: 'pending',
      });
    }
    if (rules.smsRelatives && contact.sms) {
      const { url } = buildActionUrls('sms', contact.phone, message);
      actions.push({
        id: `${contact.id}-sms`,
        category: 'relative',
        channel: 'sms',
        label: `SMS ${contact.name}`,
        subtitle: contact.relation || 'Relative',
        phone: normalizeTelPhone(contact.phone),
        url,
        message,
        status: 'pending',
      });
    }
  }

  if (triggerType !== 'fire' && rules.callFire) {
    const fireTarget = resolveServiceTarget(
      'fire',
      config.fireNumber || '101',
      nearby?.fire,
      config.preferNearbyStationPhone
    );
    addServiceCall('fire', 'Call Fire Brigade', fireTarget);
  }

  return {
    id: `sos-${now.getTime()}`,
    triggerType,
    eventType,
    detail,
    message,
    createdAt: now.toISOString(),
    location: position ? { lat: position.lat, lng: position.lng } : null,
    actions,
  };
}

export async function executeDispatchPlan(plan, config) {
  const hasNativeBridge = Boolean(globalThis.AndroidSafetyBridge);
  const mode =
    config.automationMode === 'android_native' || (hasNativeBridge && config.automationMode !== 'safe_test')
      ? 'android_native'
      : config.automationMode || 'safe_test';

  if (mode === 'safe_test') {
    for (const action of plan.actions) {
      action.status = 'simulated';
    }
    return { mode, cloudResult: null };
  }

  if (mode === 'android_native' && hasNativeBridge) {
    try {
      const resJson = globalThis.AndroidSafetyBridge.dispatchEmergency(
        JSON.stringify({
          eventType: plan.eventType,
          message: plan.message,
          actions: plan.actions,
        })
      );
      const parsed = resJson ? JSON.parse(resJson) : {};
      for (const action of plan.actions) {
        action.status = parsed.ok ? 'launched' : 'ready';
      }
      return { mode, nativeResult: parsed };
    } catch {
      for (const action of plan.actions) {
        action.status = 'ready';
      }
      return { mode, nativeResult: { ok: false } };
    }
  }

  if (mode === 'cloud_relay') {
    const endpoint = config.relay?.endpointUrl || '/api/dispatch';
    try {
      const resp = await fetch(endpoint, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          event: plan.eventType,
          detail: plan.detail,
          message: plan.message,
          location: plan.location,
          webhookUrl: config.relay?.webhookUrl || '',
          twilio: {
            accountSid: config.relay?.twilioAccountSid || '',
            authToken: config.relay?.twilioAuthToken || '',
            smsFrom: config.relay?.twilioSmsFrom || '',
            whatsappFrom: config.relay?.twilioWhatsappFrom || '',
          },
          actions: plan.actions.map((a) => ({
            channel: a.channel,
            label: a.label,
            phone: a.phone,
            message: a.message,
          })),
        }),
      });
      const json = await resp.json();
      if (json.ok) {
        for (const action of plan.actions) {
          const match = (json.results || []).find(
            (r) => r.channel === action.channel && (r.target === action.label || !r.target)
          );
          action.status = match?.ok ? 'sent_cloud' : 'ready';
        }
      } else {
        for (const action of plan.actions) {
          action.status = 'ready';
        }
      }
      return { mode, cloudResult: json };
    } catch (err) {
      for (const action of plan.actions) {
        action.status = 'ready';
      }
      return { mode, cloudResult: { ok: false, error: err.message } };
    }
  }

  for (const action of plan.actions) {
    action.status = 'ready';
  }
  const firstCall = plan.actions.find((a) => a.channel === 'call');
  if (firstCall && typeof globalThis.document !== 'undefined') {
    try {
      const a = document.createElement('a');
      a.href = firstCall.url;
      a.style.display = 'none';
      document.body.appendChild(a);
      a.click();
      a.remove();
      firstCall.status = 'launched';
    } catch {
      // User can tap the card in the Dispatch Queue
    }
  }

  return { mode, cloudResult: null };
}
