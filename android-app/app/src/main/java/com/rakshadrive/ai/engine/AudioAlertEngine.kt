package com.rakshadrive.ai.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import com.rakshadrive.ai.model.AlarmStyle
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

class AudioAlertEngine(private val context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var alarmThread: Thread? = null

    @Volatile
    private var running = false
    private var lastSpokenAt = 0L

    init {
        runCatching {
            tts = TextToSpeech(context.applicationContext, this)
        }
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
    }

    fun boostVolume(volumeFraction: Float) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val target = (max * volumeFraction.coerceIn(0.3f, 1.0f)).toInt().coerceAtLeast(1)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
    }

    fun startAlarm(style: AlarmStyle, volume: Float, vibrate: Boolean, voiceText: String?, lang: String) {
        stopAlarm()
        boostVolume(volume)
        running = true

        alarmThread = thread(start = true, isDaemon = true) {
            val sampleRate = 22050
            val durationSamples = sampleRate // 1-second loop buffer
            val pcm = ShortArray(durationSamples)
            var phase = 0.0

            for (i in 0 until durationSamples) {
                val t = i.toDouble() / sampleRate
                val freq = when (style) {
                    AlarmStyle.SIREN -> 680.0 + 620.0 * sin(2.0 * PI * 1.1 * t)
                    AlarmStyle.HORN -> if (t < 0.72) 440.0 else 0.0
                    AlarmStyle.PULSE -> if ((t * 4).toInt() % 2 == 0) 1420.0 else 0.0
                    AlarmStyle.FIRE -> if ((t * 2).toInt() % 2 == 0) 980.0 else 540.0
                }
                val amp = if (freq <= 0.0) 0.0 else volume.coerceIn(0.1f, 1.0f) * 28000.0
                phase += 2.0 * PI * freq / sampleRate
                val sampleVal = if (style == AlarmStyle.HORN) {
                    (sin(phase) * 0.6 + sin(phase * 1.25) * 0.4) * amp
                } else {
                    sin(phase) * amp
                }
                pcm[i] = sampleVal.toInt().coerceIn(-32767, 32767).toShort()
            }

            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuf, pcm.size * 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            runCatching {
                track.play()
                while (running) {
                    track.write(pcm, 0, pcm.size)
                }
                track.stop()
            }
            runCatching { track.release() }
        }

        if (vibrate) {
            startVibration(style == AlarmStyle.FIRE)
        }

        if (!voiceText.isNullOrBlank()) {
            speak(voiceText, lang, force = true)
        }
    }

    fun playTestBurst(style: AlarmStyle, volume: Float) {
        boostVolume(volume)
        thread(start = true, isDaemon = true) {
            val sampleRate = 22050
            val count = (sampleRate * 0.7).toInt()
            val pcm = ShortArray(count)
            var phase = 0.0
            for (i in 0 until count) {
                val t = i.toDouble() / sampleRate
                val freq = when (style) {
                    AlarmStyle.SIREN -> 680.0 + 600.0 * sin(2.0 * PI * 1.4 * t)
                    AlarmStyle.HORN -> 440.0
                    AlarmStyle.PULSE -> if ((t * 4).toInt() % 2 == 0) 1400.0 else 0.0
                    AlarmStyle.FIRE -> if ((t * 3).toInt() % 2 == 0) 980.0 else 540.0
                }
                phase += 2.0 * PI * freq / sampleRate
                pcm[i] = (sin(phase) * volume * 26000.0).toInt().coerceIn(-32767, 32767).toShort()
            }
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuf, pcm.size * 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            runCatching {
                track.play()
                track.write(pcm, 0, pcm.size)
                track.stop()
                track.release()
            }
        }
    }

    fun speak(text: String, lang: String, force: Boolean = false) {
        if (!ttsReady || text.isBlank()) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSpokenAt < 4500L) return
        lastSpokenAt = now
        runCatching {
            tts?.language = if (lang == "hi") Locale("hi", "IN") else Locale("en", "IN")
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "rakshadrive_tts")
        }
    }

    fun stopAlarm() {
        running = false
        alarmThread?.interrupt()
        alarmThread = null
        stopVibration()
    }

    private fun startVibration(firePattern: Boolean) {
        runCatching {
            val pattern = if (firePattern) longArrayOf(0, 350, 140, 350, 140, 550) else longArrayOf(0, 500, 220, 500)
            val vib = getVibrator()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vib?.vibrate(pattern, 0)
            }
        }
    }

    private fun stopVibration() {
        runCatching { getVibrator()?.cancel() }
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    fun release() {
        stopAlarm()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
    }
}
