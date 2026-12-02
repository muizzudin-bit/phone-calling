package com.muizweb.akukatsini

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService

/**
 * Service latar depan yang dengar mic secara offline (Vosk).
 * Bila dengar keyword (default "phone"), dia bunyikan AlertPlayer.
 */
class ListenService : Service(), RecognitionListener {

    companion object {
        const val CH_LISTEN = "listen"
        const val CH_ALERT = "alert"
        const val CH_INFO = "info"
        const val NOTIF_LISTEN = 1
        const val NOTIF_ALERT = 2
        const val NOTIF_INFO = 3
        const val ACTION_STOP_ALERT = "com.muizweb.akukatsini.STOP_ALERT"
        const val ACTION_TEST = "com.muizweb.akukatsini.TEST"

        @Volatile
        var instance: ListenService? = null
            private set

        var status: String = "Mati"
            private set
        var statusListener: ((String) -> Unit)? = null

        fun start(c: Context) {
            c.startForegroundService(Intent(c, ListenService::class.java))
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, ListenService::class.java))
        }

        fun createChannels(c: Context) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CH_LISTEN, "Mod dengar", NotificationManager.IMPORTANCE_LOW)
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_ALERT, "Phone tengah menjerit", NotificationManager.IMPORTANCE_HIGH)
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_INFO, "Info", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }

        fun openAppIntent(c: Context): PendingIntent = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private val main = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var speech: SpeechService? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var destroyed = false
    private val hits = ArrayDeque<Long>()
    private var cooldownUntil = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels(this)
        try {
            val n = listenNotif("Tengah bersedia…")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_LISTEN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_LISTEN, n)
            }
        } catch (e: Exception) {
            // Contoh: Android tak benarkan mic dihidupkan dari latar belakang (lepas restart)
            postInfo("Aku Kat Sini dah berhenti", "Tap untuk hidupkan semula")
            destroyed = true
            stopSelf()
            return
        }
        instance = this
        AlertPlayer.init(this)
        AlertPlayer.onStop = {
            main.post {
                cancelAlertNotif()
                cooldownUntil = System.currentTimeMillis() + 3000
                speech?.setPause(false)
                if (speech != null) setStatus("Tengah dengar 👂")
            }
        }
        try {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AkuKatSini:listen").also {
                it.setReferenceCounted(false)
                it.acquire()
            }
        } catch (e: Exception) { }

        setStatus("Tengah load model suara…")
        Thread { loadModel() }.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALERT -> AlertPlayer.stop(this)
            ACTION_TEST -> triggerAlert("test")
        }
        return START_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        if (instance === this) instance = null
        AlertPlayer.onStop = null
        AlertPlayer.stop(this)
        cancelAlertNotif()
        stopRecognizer()
        try { model?.close() } catch (e: Exception) { }
        model = null
        try { wakeLock?.release() } catch (e: Exception) { }
        setStatus("Mati")
        super.onDestroy()
    }

    // ---------- Pengecaman suara ----------

    private fun loadModel() {
        try {
            val dir = ModelInstaller.ensure(this)
            val m = Model(dir.absolutePath)
            main.post {
                if (destroyed) {
                    m.close()
                } else {
                    model = m
                    startRecognizer()
                }
            }
        } catch (e: Exception) {
            setStatus("Ralat model: ${e.message}")
        }
    }

    private fun startRecognizer() {
        val m = model ?: return
        if (destroyed || speech != null) return
        try {
            val grammar = JSONArray()
            Prefs.keywords(this).forEach { grammar.put(it) }
            grammar.put("[unk]")
            val rec = Recognizer(m, 16000f, grammar.toString())
            rec.setWords(true)
            val s = SpeechService(rec, 16000f)
            s.startListening(this)
            speech = s
            hits.clear()
            setStatus("Tengah dengar 👂")
        } catch (e: Exception) {
            setStatus("Ralat mic: ${e.message}")
        }
    }

    private fun stopRecognizer() {
        try { speech?.stop() } catch (e: Exception) { }
        try { speech?.shutdown() } catch (e: Exception) { }
        speech = null
    }

    /** Dipanggil bila keyword ditukar. */
    fun reloadKeywords() {
        main.post {
            stopRecognizer()
            startRecognizer()
        }
    }

    /** Lepaskan mic sekejap (contoh masa rekod suara dalam app). */
    fun releaseMic(release: Boolean) {
        main.post {
            if (release) {
                stopRecognizer()
                setStatus("Mic dipinjam sekejap…")
            } else {
                startRecognizer()
            }
        }
    }

    override fun onPartialResult(hypothesis: String?) {}
    override fun onResult(hypothesis: String?) = handle(hypothesis)
    override fun onFinalResult(hypothesis: String?) = handle(hypothesis)
    override fun onTimeout() {}

    override fun onError(exception: Exception?) {
        setStatus("Ralat: ${exception?.message}. Cuba semula…")
        stopRecognizer()
        main.postDelayed({ startRecognizer() }, 3000)
    }

    private fun handle(json: String?) {
        if (json == null || AlertPlayer.isPlaying) return
        val o = try { JSONObject(json) } catch (e: Exception) { return }
        val text = o.optString("text", "").trim()
        if (text.isEmpty()) return

        val kws = Prefs.keywords(this)
        val firstWords = kws.map { it.split(" ").first() }.toSet()
        val words = o.optJSONArray("result")
        var count = 0
        if (words != null) {
            for (i in 0 until words.length()) {
                val w = words.optJSONObject(i) ?: continue
                if (w.optString("word") in firstWords && w.optDouble("conf", 1.0) >= 0.80) count++
            }
        } else {
            val padded = " $text "
            kws.forEach { kw -> if (padded.contains(" $kw ")) count++ }
        }
        if (count == 0) return

        val now = System.currentTimeMillis()
        if (now < cooldownUntil) return
        repeat(count) { hits.addLast(now) }
        while (hits.isNotEmpty() && now - hits.first() > 6000) hits.removeFirst()

        val need = if (Prefs.twice(this)) 2 else 1
        if (hits.size >= need) {
            triggerAlert("suara")
        } else {
            setStatus("Dengar \"$text\"… panggil sekali lagi!")
        }
    }

    // ---------- Alert ----------

    fun triggerAlert(source: String) {
        main.post {
            hits.clear()
            speech?.setPause(true)
            setStatus("AKU KAT SINI!!! 📢 ($source)")
            showAlertNotif()
            AlertPlayer.start(this)
        }
    }

    // ---------- Notifikasi ----------

    private fun listenNotif(text: String): Notification =
        Notification.Builder(this, CH_LISTEN)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Aku Kat Sini sedang berjaga")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openAppIntent(this))
            .build()

    private fun showAlertNotif() {
        val stopPi = PendingIntent.getService(
            this, 1, Intent(this, ListenService::class.java).setAction(ACTION_STOP_ALERT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val action = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_stat), "JUMPA DAH!", stopPi
        ).build()
        val n = Notification.Builder(this, CH_ALERT)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Aku kat sini!!! 📢")
            .setContentText("Tekan JUMPA DAH untuk diamkan")
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(openAppIntent(this))
            .setDeleteIntent(stopPi)
            .addAction(action)
            .setAutoCancel(true)
            .build()
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ALERT, n)
        } catch (e: Exception) { }
    }

    private fun cancelAlertNotif() {
        try { getSystemService(NotificationManager::class.java).cancel(NOTIF_ALERT) } catch (e: Exception) { }
    }

    private fun postInfo(title: String, text: String) {
        try {
            val n = Notification.Builder(this, CH_INFO)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openAppIntent(this))
                .setAutoCancel(true)
                .build()
            getSystemService(NotificationManager::class.java).notify(NOTIF_INFO, n)
        } catch (e: Exception) { }
    }

    private fun setStatus(s: String) {
        main.post {
            status = s
            statusListener?.invoke(s)
            if (!destroyed && instance === this) {
                try {
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIF_LISTEN, listenNotif(s))
                } catch (e: Exception) { }
            }
        }
    }
}
