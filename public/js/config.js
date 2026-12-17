export const STORAGE_KEY = 'rakshadrive_ai_settings_v2';

export const COUNTRY_PRESETS = {
  IN: {
    label: 'India (Police 112/100, Fire 101, Ambulance 108)',
    policeNumber: '112',
    fireNumber: '101',
    ambulanceNumber: '108',
  },
  US: {
    label: 'USA / Canada (911)',
    policeNumber: '911',
    fireNumber: '911',
    ambulanceNumber: '911',
  },
  UK: {
    label: 'UK (999)',
    policeNumber: '999',
    fireNumber: '999',
    ambulanceNumber: '999',
  },
  CUSTOM: {
    label: 'Custom Numbers',
    policeNumber: '112',
    fireNumber: '101',
    ambulanceNumber: '108',
  },
};

export const DEFAULT_TEMPLATE =
  '🚨 EMERGENCY ({eventType})! Driver: {driverName} | Vehicle: {vehicleInfo} | Blood: {bloodGroup}. {detail}. Live Location: {mapsLink} ({lat}, {lng}) at {time}. Please respond immediately!';

export function createDefaultConfig() {
  return {
    language: 'en',
    automationMode: 'safe_test', // 'safe_test' | 'device_links' | 'cloud_relay' | 'android_native'
    driverName: 'Driver',
    vehicleInfo: 'Personal Car',
    bloodGroup: 'O+',
    eyeAlarmSeconds: 3.0,
    eyeCallSeconds: 8.0,
    graceSeconds: 4.0,
    eyeResetMs: 700,
    earThreshold: 0.21,
    cvDropRatio: 0.72,
    perclosWarnPercent: 25,
    enableEyeDetector: true,
    enableAccidentDetector: true,
    enableFireDetector: true,
    accidentThresholdG: 4.0,
    fireSensitivity: 'medium', // 'low' | 'medium' | 'high'
    fireSustainSeconds: 2.5,
    alarmSound: 'siren', // 'siren' | 'horn' | 'pulse' | 'fire'
    alarmVolume: 0.88,
    voiceAlerts: true,
    screenFlash: true,
    vibrateEnabled: true,
    countryPreset: 'IN',
    policeNumber: '112',
    fireNumber: '101',
    ambulanceNumber: '108',
    preferNearbyStationPhone: true,
    messageTemplate: DEFAULT_TEMPLATE,
    contacts: [
      {
        id: 'rel-1',
        name: 'Home / Family',
        relation: 'Family',
        phone: '+919876543210',
        call: true,
        whatsapp: true,
        sms: true,
      },
      {
        id: 'rel-2',
        name: 'Emergency Contact 2',
        relation: 'Relative',
        phone: '+919811112233',
        call: true,
        whatsapp: true,
        sms: true,
      },
    ],
    routing: {
      drowsy: {
        callRelatives: true,
        whatsappRelatives: true,
        smsRelatives: true,
        callPolice: true,
        callFire: false,
        callAmbulance: false,
      },
      accident: {
        callRelatives: true,
        whatsappRelatives: true,
        smsRelatives: true,
        callPolice: true,
        callFire: false,
        callAmbulance: true,
      },
      fire: {
        callRelatives: true,
        whatsappRelatives: true,
        smsRelatives: true,
        callPolice: true,
        callFire: true,
        callAmbulance: false,
      },
    },
    relay: {
      endpointUrl: '/api/dispatch',
      webhookUrl: '',
      twilioAccountSid: '',
      twilioAuthToken: '',
      twilioSmsFrom: '',
      twilioWhatsappFrom: '',
    },
  };
}

export function sanitizeConfig(raw = {}) {
  const base = createDefaultConfig();
  const merged = {
    ...base,
    ...raw,
    routing: {
      drowsy: { ...base.routing.drowsy, ...(raw.routing?.drowsy || {}) },
      accident: { ...base.routing.accident, ...(raw.routing?.accident || {}) },
      fire: { ...base.routing.fire, ...(raw.routing?.fire || {}) },
    },
    relay: {
      ...base.relay,
      ...(raw.relay || {}),
    },
  };

  merged.eyeAlarmSeconds = Math.max(1, Math.min(15, Number(merged.eyeAlarmSeconds) || 3));
  merged.eyeCallSeconds = Math.max(
    merged.eyeAlarmSeconds + 1,
    Math.min(60, Number(merged.eyeCallSeconds) || 8)
  );
  merged.graceSeconds = Math.max(0, Math.min(20, Number(merged.graceSeconds) ?? 4));
  merged.accidentThresholdG = Math.max(1.5, Math.min(10, Number(merged.accidentThresholdG) || 4.0));
  merged.fireSustainSeconds = Math.max(1, Math.min(10, Number(merged.fireSustainSeconds) || 2.5));
  merged.alarmVolume = Math.max(0.1, Math.min(1, Number(merged.alarmVolume) || 0.88));
  merged.earThreshold = Math.max(0.12, Math.min(0.32, Number(merged.earThreshold) || 0.21));
  merged.cvDropRatio = Math.max(0.45, Math.min(0.92, Number(merged.cvDropRatio) || 0.72));

  if (!Array.isArray(merged.contacts)) {
    merged.contacts = base.contacts;
  } else {
    merged.contacts = merged.contacts
      .filter((c) => c && typeof c === 'object')
      .map((c, idx) => ({
        id: String(c.id || `rel-${idx + 1}`),
        name: String(c.name || 'Relative').trim(),
        relation: String(c.relation || 'Relative').trim(),
        phone: String(c.phone || '').trim(),
        call: Boolean(c.call),
        whatsapp: Boolean(c.whatsapp),
        sms: Boolean(c.sms),
      }));
  }

  return merged;
}

export function loadConfig() {
  try {
    const raw = globalThis.localStorage?.getItem(STORAGE_KEY);
    if (!raw) return createDefaultConfig();
    return sanitizeConfig(JSON.parse(raw));
  } catch {
    return createDefaultConfig();
  }
}

export function saveConfig(config) {
  const clean = sanitizeConfig(config);
  try {
    globalThis.localStorage?.setItem(STORAGE_KEY, JSON.stringify(clean));
  } catch {
    // Ignore storage quota errors in restricted sandboxes
  }
  return clean;
}

export function formatEmergencyMessage(config, context = {}) {
  const template = config.messageTemplate?.trim() || DEFAULT_TEMPLATE;
  const lat = context.lat != null ? Number(context.lat).toFixed(5) : 'Unknown';
  const lng = context.lng != null ? Number(context.lng).toFixed(5) : 'Unknown';
  const hasCoords = context.lat != null && context.lng != null;
  const mapsLink = hasCoords
    ? `https://maps.google.com/?q=${Number(context.lat).toFixed(5)},${Number(context.lng).toFixed(5)}`
    : 'GPS unavailable';
  const timeStr = context.time || new Date().toLocaleTimeString();

  const vars = {
    eventType: context.eventType || 'EMERGENCY',
    driverName: config.driverName || 'Driver',
    vehicleInfo: config.vehicleInfo || 'Vehicle',
    bloodGroup: config.bloodGroup || 'N/A',
    detail: context.detail || 'Immediate assistance needed',
    duration: context.duration != null ? `${Number(context.duration).toFixed(1)}s` : 'N/A',
    lat,
    lng,
    mapsLink,
    time: timeStr,
    policeNumber: config.policeNumber || '112',
    fireNumber: config.fireNumber || '101',
  };

  return template.replace(/\{(\w+)\}/g, (_, key) =>
    Object.prototype.hasOwnProperty.call(vars, key) ? String(vars[key]) : `{${key}}`
  );
}
