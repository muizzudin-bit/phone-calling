package com.muizweb.akukatsini

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Bunyi "Aku kat sini!" berulang guna stream ALARM (tetap bunyi walaupun mod senyap),
 * volume max, getar dan lampu flash berkelip. Berhenti sendiri lepas 30 saat.
 */
object AlertPlayer {
    private const val DURATION_MS = 30_000L

    private val AMUK_MS = listOf(
        "AKU KAT SINI WOIII! WOIII!",
        "WOI! AKU KAT SINI LAH! BUTA KE?!",
        "AKU KAT SINI WOIII! CEPAT SIKIT!",
        "WOIII! SINI! SINI! AKU KAT SINI!",
        "HOI! KAU CARI APA? AKU KAT SINI LAH WOIII!"
    )
    private val AMUK_EN = listOf(
        "I'M HERE! HEY! I'M RIGHT HERE!",
        "HEY! OVER HERE! ARE YOU BLIND?!",
        "I'M HERE! HURRY UP!"
    )

    private val handler = Handler(Looper.getMainLooper())
    private var playing = false
    private var endAt = 0L

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsMalay = false

    private var mp: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var oldVolume = -1
    private var torchId: String? = null
    private var torchOn = false

    var onStop: (() -> Unit)? = null
    val isPlaying: Boolean get() = playing

    private fun alarmAttrs(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    fun init(ctx: Context) {
        if (tts != null) return
        val app = ctx.applicationContext
        tts = TextToSpeech(app) { status ->
            val t = tts
            if (status == TextToSpeech.SUCCESS && t != null) {
                val r = t.setLanguage(Locale("ms", "MY"))
                ttsMalay = r >= 0
                if (!ttsMalay) t.setLanguage(Locale.US)
                t.setAudioAttributes(alarmAttrs())
                // Mod mengamuk: laju dan nada tinggi macam orang menjerit
                t.setSpeechRate(1.3f)
                t.setPitch(1.4f)
                ttsReady = true
            }
        }
    }

    fun start(ctx: Context) {
        val c = ctx.applicationContext
        if (playing) {
            endAt = System.currentTimeMillis() + DURATION_MS
            return
        }
        init(c)
        playing = true
        endAt = System.currentTimeMillis() + DURATION_MS

        val am = c.getSystemService(AudioManager::class.java)
        try {
            oldVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            am.setStreamVolume(
                AudioManager.STREAM_ALARM,
                am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0
            )
        } catch (e: Exception) {
            oldVolume = -1
        }
        tone = try {
            ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
        } catch (e: Exception) {
            null
        }
        startVibrate(c)
        cycle(c)
    }

    private fun cycle(c: Context) {
        if (!playing) return
        if (System.currentTimeMillis() > endAt) {
            stop(c)
            return
        }
        setTorch(c, !torchOn)
        val speakMs = speak(c)
        handler.postDelayed({
            if (playing) {
                try { tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 600) } catch (e: Exception) { }
                setTorch(c, !torchOn)
            }
        }, speakMs)
        handler.postDelayed({ cycle(c) }, speakMs + 900)
    }

    /** Main suara. Pulangkan anggaran tempoh (ms). */
    private fun speak(c: Context): Long {
        val f = Prefs.voiceFile(c)
        if (f.exists() && f.length() > 0) {
            try {
                mp?.release()
                val p = MediaPlayer()
                p.setAudioAttributes(alarmAttrs())
                p.setDataSource(f.absolutePath)
                p.prepare()
                p.start()
                mp = p
                return p.duration.toLong().coerceIn(500L, 5000L) + 200L
            } catch (e: Exception) {
                mp = null
            }
        }
        val t = tts
        if (t != null && ttsReady) {
            val text = if (ttsMalay) AMUK_MS.random() else AMUK_EN.random()
            t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "aks")
            return 2800L
        }
        return 300L
    }

    fun stop(ctx: Context) {
        if (!playing) return
        val c = ctx.applicationContext
        playing = false
        handler.removeCallbacksAndMessages(null)
        try { mp?.stop() } catch (e: Exception) { }
        mp?.release()
        mp = null
        try { tts?.stop() } catch (e: Exception) { }
        tone?.release()
        tone = null
        try { c.getSystemService(Vibrator::class.java)?.cancel() } catch (e: Exception) { }
        setTorch(c, false)
        if (oldVolume >= 0) {
            try {
                c.getSystemService(AudioManager::class.java)
                    .setStreamVolume(AudioManager.STREAM_ALARM, oldVolume, 0)
            } catch (e: Exception) { }
        }
        onStop?.invoke()
    }

    private fun startVibrate(c: Context) {
        try {
            val v = c.getSystemService(Vibrator::class.java) ?: return
            v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 400), 0))
        } catch (e: Exception) { }
    }

    private fun setTorch(c: Context, on: Boolean) {
        try {
            val cm = c.getSystemService(CameraManager::class.java) ?: return
            var id = torchId
            if (id == null) {
                id = cm.cameraIdList.firstOrNull {
                    cm.getCameraCharacteristics(it)
                        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }
                torchId = id
            }
            if (id == null) return
            cm.setTorchMode(id, on)
            torchOn = on
        } catch (e: Exception) { }
    }
}
