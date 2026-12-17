export class AlarmAudioController {
  constructor() {
    this.ctx = null;
    this.loopTimer = null;
    this.activeType = null;
    this.lastSpokenAt = 0;
    this.vibrateTimer = null;
  }

  unlock() {
    const AudioCtx = globalThis.AudioContext || globalThis.webkitAudioContext;
    if (!AudioCtx) return;
    if (!this.ctx) {
      this.ctx = new AudioCtx();
    }
    if (this.ctx.state === 'suspended') {
      this.ctx.resume().catch(() => {});
    }
  }

  startAlarm({ sound = 'siren', volume = 0.88, vibrate = true, voiceText = '', lang = 'en' } = {}) {
    this.unlock();
    this.stopAlarm();
    this.activeType = sound;

    const triggerCycle = () => {
      this.#playCycle(sound, volume);
    };

    triggerCycle();
    const intervalMs = sound === 'pulse' ? 650 : sound === 'horn' ? 900 : 1100;
    this.loopTimer = setInterval(triggerCycle, intervalMs);

    if (vibrate && navigator.vibrate) {
      const pattern = sound === 'fire' ? [400, 150, 400, 150, 600] : [500, 200, 500];
      try {
        navigator.vibrate(pattern);
      } catch {
        // Ignore
      }
      this.vibrateTimer = setInterval(() => {
        try {
          navigator.vibrate(pattern);
        } catch {
          // Ignore
        }
      }, 1800);
    }

    if (voiceText) {
      this.speak(voiceText, lang, true);
    }
  }

  stopAlarm() {
    if (this.loopTimer) {
      clearInterval(this.loopTimer);
      this.loopTimer = null;
    }
    if (this.vibrateTimer) {
      clearInterval(this.vibrateTimer);
      this.vibrateTimer = null;
    }
    if (navigator.vibrate) {
      try {
        navigator.vibrate(0);
      } catch {
        // Ignore
      }
    }
    this.activeType = null;
  }

  playTestBurst(sound = 'siren', volume = 0.88) {
    this.unlock();
    this.#playCycle(sound, volume);
  }

  speak(text, lang = 'en', force = false) {
    if (!text || !globalThis.speechSynthesis) return;
    const now = Date.now();
    if (!force && now - this.lastSpokenAt < 4000) return;
    this.lastSpokenAt = now;

    try {
      globalThis.speechSynthesis.cancel();
      const utter = new SpeechSynthesisUtterance(text);
      utter.lang = lang === 'hi' ? 'hi-IN' : 'en-IN';
      utter.rate = 1.05;
      utter.pitch = 1.05;
      utter.volume = 1.0;
      globalThis.speechSynthesis.speak(utter);
    } catch {
      // Ignore synthesis unavailability
    }
  }

  #playCycle(sound, volume) {
    if (!this.ctx) return;
    const ctx = this.ctx;
    const now = ctx.currentTime;
    const gain = ctx.createGain();
    const vol = Math.max(0.05, Math.min(1, Number(volume) || 0.88));
    gain.gain.setValueAtTime(0.001, now);
    gain.connect(ctx.destination);

    const osc = ctx.createOscillator();
    osc.connect(gain);

    if (sound === 'horn') {
      const osc2 = ctx.createOscillator();
      osc.type = 'sawtooth';
      osc2.type = 'sawtooth';
      osc.frequency.setValueAtTime(415, now);
      osc2.frequency.setValueAtTime(520, now);
      osc2.connect(gain);
      gain.gain.exponentialRampToValueAtTime(vol * 0.65, now + 0.04);
      gain.gain.setValueAtTime(vol * 0.65, now + 0.55);
      gain.gain.exponentialRampToValueAtTime(0.001, now + 0.72);
      osc.start(now);
      osc2.start(now);
      osc.stop(now + 0.74);
      osc2.stop(now + 0.74);
      return;
    }

    if (sound === 'pulse') {
      osc.type = 'square';
      osc.frequency.setValueAtTime(1400, now);
      gain.gain.exponentialRampToValueAtTime(vol * 0.6, now + 0.02);
      gain.gain.setValueAtTime(vol * 0.6, now + 0.16);
      gain.gain.exponentialRampToValueAtTime(0.001, now + 0.22);
      gain.gain.setValueAtTime(0.001, now + 0.28);
      gain.gain.exponentialRampToValueAtTime(vol * 0.6, now + 0.3);
      gain.gain.setValueAtTime(vol * 0.6, now + 0.44);
      gain.gain.exponentialRampToValueAtTime(0.001, now + 0.5);
      osc.start(now);
      osc.stop(now + 0.52);
      return;
    }

    if (sound === 'fire') {
      osc.type = 'sawtooth';
      osc.frequency.setValueAtTime(520, now);
      osc.frequency.setValueAtTime(1040, now + 0.25);
      osc.frequency.setValueAtTime(520, now + 0.5);
      osc.frequency.setValueAtTime(1040, now + 0.75);
      gain.gain.exponentialRampToValueAtTime(vol * 0.75, now + 0.03);
      gain.gain.setValueAtTime(vol * 0.75, now + 0.95);
      gain.gain.exponentialRampToValueAtTime(0.001, now + 1.03);
      osc.start(now);
      osc.stop(now + 1.05);
      return;
    }

    osc.type = 'triangle';
    osc.frequency.setValueAtTime(660, now);
    osc.frequency.linearRampToValueAtTime(1320, now + 0.48);
    osc.frequency.linearRampToValueAtTime(660, now + 0.98);
    gain.gain.exponentialRampToValueAtTime(vol * 0.85, now + 0.04);
    gain.gain.setValueAtTime(vol * 0.85, now + 0.94);
    gain.gain.exponentialRampToValueAtTime(0.001, now + 1.04);
    osc.start(now);
    osc.stop(now + 1.06);
  }
}
