import http from 'node:http';
import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PUBLIC_DIR = path.join(__dirname, 'public');
const PORT = Number(process.env.PORT || 8765);

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.mjs': 'application/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.webmanifest': 'application/manifest+json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.ico': 'image/x-icon',
};

function sendJson(res, status, data) {
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Access-Control-Allow-Origin': '*',
    'Access-Control-Allow-Headers': 'Content-Type',
    'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
  });
  res.end(JSON.stringify(data));
}

async function readJsonBody(req) {
  const chunks = [];
  let size = 0;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > 1024 * 256) {
      throw new Error('Payload too large');
    }
    chunks.push(chunk);
  }
  const raw = Buffer.concat(chunks).toString('utf8').trim();
  return raw ? JSON.parse(raw) : {};
}

async function sendTwilioForm(endpoint, authHeader, params) {
  const body = new URLSearchParams(params);
  const response = await fetch(endpoint, {
    method: 'POST',
    headers: {
      Authorization: authHeader,
      'Content-Type': 'application/x-www-form-urlencoded',
    },
    body: body.toString(),
  });
  const text = await response.text();
  if (!response.ok) {
    throw new Error(`Twilio HTTP ${response.status}: ${text}`);
  }
  return JSON.parse(text);
}

/**
 * Optional server-side emergency dispatcher (Twilio SMS/WhatsApp/Voice + Custom Webhook).
 */
async function handleApiDispatch(payload) {
  const results = [];
  const twilioSid = payload.twilio?.accountSid || process.env.TWILIO_ACCOUNT_SID || '';
  const twilioToken = payload.twilio?.authToken || process.env.TWILIO_AUTH_TOKEN || '';
  const twilioFromSms = payload.twilio?.smsFrom || process.env.TWILIO_PHONE_NUMBER || '';
  const twilioFromWa = payload.twilio?.whatsappFrom || process.env.TWILIO_WHATSAPP_NUMBER || '';
  const webhookUrl = payload.webhookUrl || process.env.DISPATCH_WEBHOOK_URL || '';

  if (webhookUrl) {
    try {
      const resp = await fetch(webhookUrl, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          source: 'rakshadrive-ai',
          timestamp: new Date().toISOString(),
          event: payload.event,
          detail: payload.detail,
          message: payload.message,
          location: payload.location,
          actions: payload.actions,
        }),
      });
      results.push({ channel: 'webhook', ok: resp.ok, status: resp.status });
    } catch (err) {
      results.push({ channel: 'webhook', ok: false, error: err.message });
    }
  }

  if (twilioSid && twilioToken && Array.isArray(payload.actions)) {
    const authHeader = `Basic ${Buffer.from(`${twilioSid}:${twilioToken}`).toString('base64')}`;
    const msgBase = `https://api.twilio.com/2010-04-01/Accounts/${encodeURIComponent(twilioSid)}/Messages.json`;
    const callBase = `https://api.twilio.com/2010-04-01/Accounts/${encodeURIComponent(twilioSid)}/Calls.json`;

    for (const action of payload.actions) {
      if (!action.phone) continue;
      try {
        if (action.channel === 'sms' && twilioFromSms) {
          const data = await sendTwilioForm(msgBase, authHeader, {
            From: twilioFromSms,
            To: action.phone,
            Body: action.message || payload.message,
          });
          results.push({ channel: 'sms', target: action.label, ok: true, sid: data.sid });
        } else if (action.channel === 'whatsapp' && twilioFromWa) {
          const toWa = action.phone.startsWith('whatsapp:') ? action.phone : `whatsapp:${action.phone}`;
          const fromWa = twilioFromWa.startsWith('whatsapp:') ? twilioFromWa : `whatsapp:${twilioFromWa}`;
          const data = await sendTwilioForm(msgBase, authHeader, {
            From: fromWa,
            To: toWa,
            Body: action.message || payload.message,
          });
          results.push({ channel: 'whatsapp', target: action.label, ok: true, sid: data.sid });
        } else if (action.channel === 'call' && twilioFromSms) {
          const safeText = String(action.voicePrompt || payload.message || 'Driver emergency alert')
            .replace(/[<>&"']/g, ' ')
            .slice(0, 450);
          const twiml = `<Response><Say voice="alice">${safeText}</Say></Response>`;
          const data = await sendTwilioForm(callBase, authHeader, {
            From: twilioFromSms,
            To: action.phone,
            Twiml: twiml,
          });
          results.push({ channel: 'call', target: action.label, ok: true, sid: data.sid });
        }
      } catch (err) {
        results.push({ channel: action.channel, target: action.label, ok: false, error: err.message });
      }
    }
  }

  return {
    ok: results.length > 0 && results.some((r) => r.ok),
    configured: Boolean(webhookUrl || (twilioSid && twilioToken)),
    results,
  };
}

export function createAppServer() {
  return http.createServer(async (req, res) => {
    const urlPath = (req.url || '/').split('?')[0];

    if (req.method === 'OPTIONS') {
      return sendJson(res, 204, {});
    }

    if (urlPath === '/api/health' && req.method === 'GET') {
      return sendJson(res, 200, {
        ok: true,
        service: 'rakshadrive-ai',
        version: '2.2.0',
        envRelayConfigured: Boolean(
          process.env.DISPATCH_WEBHOOK_URL ||
            (process.env.TWILIO_ACCOUNT_SID && process.env.TWILIO_AUTH_TOKEN)
        ),
      });
    }

    if (urlPath === '/api/dispatch' && req.method === 'POST') {
      try {
        const body = await readJsonBody(req);
        const outcome = await handleApiDispatch(body);
        return sendJson(res, 200, outcome);
      } catch (err) {
        return sendJson(res, 400, { ok: false, error: err.message });
      }
    }

    const safeRel = urlPath === '/' ? 'index.html' : urlPath.replace(/^\/+/, '');
    const resolved = path.resolve(PUBLIC_DIR, safeRel);
    if (!resolved.startsWith(PUBLIC_DIR)) {
      res.writeHead(403);
      return res.end('Forbidden');
    }

    try {
      const stat = await fs.stat(resolved);
      const filePath = stat.isDirectory() ? path.join(resolved, 'index.html') : resolved;
      const ext = path.extname(filePath).toLowerCase();
      const content = await fs.readFile(filePath);
      res.writeHead(200, { 'Content-Type': MIME_TYPES[ext] || 'application/octet-stream' });
      return res.end(content);
    } catch {
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      return res.end('Not found');
    }
  });
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const server = createAppServer();
  server.listen(PORT, () => {
    console.log(`RakshaDrive AI server running at http://localhost:${PORT}`);
  });
}
