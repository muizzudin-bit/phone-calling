package com.muizweb.akukatsini

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {

    private val REQ_START = 1
    private val REQ_SMS = 2
    private val REQ_REC = 3
    private val ORANGE = Color.parseColor("#FF5722")

    private val main = Handler(Looper.getMainLooper())
    private lateinit var statusTv: TextView
    private lateinit var toggleBtn: Button
    private lateinit var recBtn: Button
    private lateinit var voiceTv: TextView
    private lateinit var smsCheck: CheckBox

    private var recorder: MediaRecorder? = null
    private var preview: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        ListenService.statusListener = { s -> runOnUiThread { statusTv.text = s } }
        // Lepas restart: buka app = hidup semula
        if (Prefs.enabled(this) && ListenService.instance == null && hasMic()) {
            ListenService.start(this)
        }
        refresh()
    }

    override fun onPause() {
        super.onPause()
        ListenService.statusListener = null
    }

    override fun onDestroy() {
        stopRecording(save = false)
        preview?.release()
        super.onDestroy()
    }

    // ---------- UI ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildUi(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(40))
        }

        col.addView(TextView(this).apply {
            text = "📱 Aku Kat Sini"
            textSize = 30f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ORANGE)
        })
        col.addView(note("Jerit \"phone!\" dan phone kau akan jawab \"Aku kat sini!\". Semua offline, tak guna internet."))

        statusTv = TextView(this).apply {
            textSize = 16f
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#FFF3E0"))
            }
        }
        col.addView(statusTv, lp(top = 16))

        toggleBtn = bigButton("HIDUPKAN") { onToggle() }
        col.addView(toggleBtn, lp(top = 12))

        // --- Keyword ---
        col.addView(header("Perkataan panggilan"))
        col.addView(note("Model suara offline ni Bahasa Inggeris, jadi guna perkataan English. Boleh letak lebih dari satu, asingkan dengan koma. Contoh: phone, hello phone"))
        val kwEdit = EditText(this).apply {
            setText(Prefs.keywordRaw(this@MainActivity))
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine()
        }
        col.addView(kwEdit)
        col.addView(smallButton("Simpan perkataan") {
            val v = kwEdit.text.toString().trim().ifEmpty { "phone" }
            Prefs.setKeyword(this, v)
            ListenService.instance?.reloadKeywords()
            toast("Disimpan: $v")
        })
        col.addView(CheckBox(this).apply {
            text = "Kena panggil 2 kali dalam 6 saat (kurangkan salah bunyi bila orang lain sebut \"phone\")"
            isChecked = Prefs.twice(this@MainActivity)
            setOnCheckedChangeListener { _, b -> Prefs.setTwice(this@MainActivity, b) }
        })

        // --- Suara ---
        col.addView(header("Suara jawapan"))
        voiceTv = note("")
        col.addView(voiceTv)
        recBtn = smallButton("🎙 Rekod jeritan aku sendiri (4 saat)") { onRecord() }
        col.addView(recBtn)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(smallButton("▶ Dengar") { playPreview() }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(smallButton("🤖 Guna suara robot") {
            Prefs.voiceFile(this).delete()
            refresh()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row)

        // --- Test ---
        col.addView(header("Test"))
        val testRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        testRow.addView(smallButton("🔊 Test bunyi") {
            val svc = ListenService.instance
            if (svc != null) svc.triggerAlert("test") else AlertPlayer.start(this)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        testRow.addView(smallButton("✋ JUMPA DAH") { AlertPlayer.stop(this) },
            LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(testRow)

        // --- SMS ---
        col.addView(header("Backup: SMS rahsia"))
        col.addView(note("Kalau phone jauh sangat (tertinggal kat kedai, dalam kereta), pinjam phone kawan dan SMS kod rahsia ni ke nombor kau. Phone akan menjerit. Guna rangkaian telco, tak perlu internet."))
        smsCheck = CheckBox(this).apply {
            text = "Hidupkan SMS rahsia"
            isChecked = Prefs.smsOn(this@MainActivity)
            setOnCheckedChangeListener { btn, b ->
                if (b && checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
                    btn.isChecked = false
                    requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS), REQ_SMS)
                } else {
                    Prefs.setSmsOn(this@MainActivity, b)
                }
            }
        }
        col.addView(smsCheck)
        val codeEdit = EditText(this).apply {
            setText(Prefs.smsCode(this@MainActivity))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setSingleLine()
        }
        col.addView(codeEdit)
        col.addView(smallButton("Simpan kod SMS") {
            val v = codeEdit.text.toString().trim()
            if (v.length < 5) {
                toast("Kod kena sekurang-kurangnya 5 huruf")
            } else {
                Prefs.setSmsCode(this, v)
                toast("Kod disimpan: $v")
            }
        })

        // --- Bateri ---
        col.addView(header("Supaya tak kena bunuh"))
        col.addView(note("Sesetengah phone (Xiaomi, Oppo, Vivo, Samsung) suka matikan app latar belakang. Tekan butang ni dan pilih \"Allow\". Kalau ada setting Autostart dalam phone kau, hidupkan juga untuk Aku Kat Sini."))
        col.addView(smallButton("🔋 Bypass penjimat bateri") { askBattery() })

        col.addView(note("\nTips: app ni guna mic sepanjang masa (offline, tiada rakaman disimpan atau dihantar ke mana-mana). Ia makan sikit bateri, jadi matikan bila tak perlu."))

        return ScrollView(this).apply { addView(col) }
    }

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    private fun header(t: String) = TextView(this).apply {
        text = t
        textSize = 18f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(24), 0, dp(4))
    }

    private fun note(t: String) = TextView(this).apply {
        text = t
        textSize = 14f
        setTextColor(Color.DKGRAY)
    }

    private fun smallButton(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun bigButton(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        textSize = 22f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        minHeight = dp(72)
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(ORANGE)
        }
        setOnClickListener { onClick() }
    }

    private fun refresh() {
        val on = ListenService.instance != null
        toggleBtn.text = if (on) "MATIKAN" else "HIDUPKAN"
        (toggleBtn.background as? GradientDrawable)?.setColor(
            if (on) Color.parseColor("#455A64") else ORANGE
        )
        statusTv.text = if (on) ListenService.status else "Mati. Tekan HIDUPKAN untuk mula berjaga."
        val f = Prefs.voiceFile(this)
        voiceTv.text = if (f.exists() && f.length() > 0)
            "Sekarang guna: suara kau sendiri 🎤"
        else
            "Sekarang guna: suara robot mengamuk \"AKU KAT SINI WOIII!\" (kalau phone tak ada suara Bahasa Melayu, dia cakap English). Lagi best rekod suara sendiri."
        smsCheck.isChecked = Prefs.smsOn(this)
    }

    // ---------- Hidup / mati ----------

    private fun hasMic() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun onToggle() {
        if (ListenService.instance != null) {
            Prefs.setEnabled(this, false)
            ListenService.stop(this)
            main.postDelayed({ refresh() }, 300)
            return
        }
        val need = mutableListOf<String>()
        if (!hasMic()) need += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) need += Manifest.permission.POST_NOTIFICATIONS
        if (need.isNotEmpty()) {
            requestPermissions(need.toTypedArray(), REQ_START)
        } else {
            startListening()
        }
    }

    private fun startListening() {
        Prefs.setEnabled(this, true)
        ListenService.start(this)
        statusTv.text = "Tengah hidupkan…"
        main.postDelayed({ refresh() }, 600)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        when (code) {
            REQ_START -> if (hasMic()) startListening() else toast("Kena bagi akses mic, baru boleh dengar panggilan kau")
            REQ_SMS -> if (checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED) {
                Prefs.setSmsOn(this, true)
                refresh()
            } else toast("Tanpa izin SMS, backup SMS tak boleh jalan")
            REQ_REC -> if (hasMic()) onRecord()
        }
    }

    // ---------- Rekod suara sendiri ----------

    private fun onRecord() {
        if (recorder != null) {
            stopRecording(save = true)
            return
        }
        if (!hasMic()) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_REC)
            return
        }
        ListenService.instance?.releaseMic(true)
        main.postDelayed({ beginRecording() }, 400)
    }

    private fun beginRecording() {
        val tmp = File(filesDir, "suara_tmp.m4a")
        try {
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else {
                @Suppress("DEPRECATION") MediaRecorder()
            }
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(96000)
            r.setOutputFile(tmp.absolutePath)
            r.setMaxDuration(4000)
            r.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                    main.post { stopRecording(save = true) }
                }
            }
            r.prepare()
            r.start()
            recorder = r
            recBtn.text = "⏹ Tengah rekod… jerit \"AKU KAT SINI WOIII!\" (tekan untuk stop)"
        } catch (e: Exception) {
            recorder = null
            toast("Tak dapat rekod: ${e.message}")
            ListenService.instance?.releaseMic(false)
        }
    }

    private fun stopRecording(save: Boolean) {
        val r = recorder ?: return
        recorder = null
        var ok = true
        try { r.stop() } catch (e: Exception) { ok = false }
        r.release()
        if (::recBtn.isInitialized) recBtn.text = "🎙 Rekod jeritan aku sendiri (4 saat)"
        val tmp = File(filesDir, "suara_tmp.m4a")
        if (save && ok && tmp.exists() && tmp.length() > 0) {
            val dest = Prefs.voiceFile(this)
            dest.delete()
            tmp.renameTo(dest)
            toast("Suara disimpan! Tekan ▶ Dengar")
        } else {
            tmp.delete()
            if (save) toast("Rakaman terlalu pendek, cuba lagi")
        }
        ListenService.instance?.releaseMic(false)
        if (::voiceTv.isInitialized) refresh()
    }

    private fun playPreview() {
        val f = Prefs.voiceFile(this)
        if (!f.exists()) {
            toast("Belum rekod. Tekan 🔊 Test bunyi untuk dengar suara robot.")
            return
        }
        try {
            preview?.release()
            preview = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
                )
                setDataSource(f.absolutePath)
                prepare()
                start()
            }
        } catch (e: Exception) {
            toast("Tak boleh main: ${e.message}")
        }
    }

    // ---------- Bateri ----------

    private fun askBattery() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            toast("Dah OK, app ni tak kena sekat bateri ✅")
            return
        }
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
}
