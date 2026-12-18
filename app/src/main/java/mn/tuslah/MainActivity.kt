package mn.tuslah

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Тохиргооны дэлгэц: зөвшөөрөл, Accessibility, дуу бүртгэл, асаах/унтраах. */
class MainActivity : Activity() {

    private lateinit var checks: TextView
    private lateinit var logView: TextView
    private lateinit var startBtn: Button
    private lateinit var voiceBtn: Button
    private var voiceProgress = -1
    private val logLines = ArrayDeque<String>()

    private val perms = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.CALL_PHONE)
        add(Manifest.permission.SEND_SMS)
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.ANSWER_PHONE_CALLS)
        add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad * 2, pad, pad) }

        col.addView(TextView(this).apply {
            text = "🎙 Туслах"; textSize = 30f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#1E5BD8"))
        })
        col.addView(TextView(this).apply { text = "Утсаа дуу хоолойгоороо удирдах туслах"; textSize = 15f; setPadding(0, 0, 0, pad) })

        checks = TextView(this).apply { textSize = 16f; setLineSpacing(0f, 1.3f); setPadding(0, 0, 0, pad) }
        col.addView(checks)

        fun button(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label; isAllCaps = false; textSize = 16f; setOnClickListener { onClick() }
        }.also { col.addView(it) }

        button("1. Зөвшөөрлүүд олгох") { requestPermissions(perms, 1) }
        button("2. Хүртээмж (Accessibility) эрх асаах") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        button("3. Миний дуу хоолойг бүртгэх") { startActivity(Intent(this, EnrollActivity::class.java)) }
        voiceBtn = button("4. Монгол хоолой татах (~140 MB, Wi-Fi-аар)") { downloadVoice() }
        button("5. Батарейн хязгаарлалтаас чөлөөлөх") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }

        col.addView(Switch(this).apply {
            text = "\"Туслах\" гэж эхлүүлж байж командыг хүлээж авах"
            textSize = 15f
            isChecked = getSharedPreferences("settings", 0).getBoolean("wake", true)
            setOnCheckedChangeListener { _, v -> getSharedPreferences("settings", 0).edit().putBoolean("wake", v).apply() }
            setPadding(0, pad, 0, pad)
        })

        val thr = TextView(this).apply { textSize = 14f }
        fun showThr() { thr.text = "Дуу таних нарийвчлал (босго): %.2f — их байх тусам хатуу".format(VoicePrint.threshold(this)) }
        showThr()
        col.addView(thr)
        col.addView(LinearLayout(this).apply {
            addView(Button(this@MainActivity).apply { text = "− Зөөлрүүлэх"; isAllCaps = false; setOnClickListener {
                VoicePrint.setThreshold(this@MainActivity, (VoicePrint.threshold(this@MainActivity) - 0.02f).coerceAtLeast(0.5f)); showThr() } })
            addView(Button(this@MainActivity).apply { text = "+ Чангатгах"; isAllCaps = false; setOnClickListener {
                VoicePrint.setThreshold(this@MainActivity, (VoicePrint.threshold(this@MainActivity) + 0.02f).coerceAtMost(0.99f)); showThr() } })
        })

        startBtn = button("▶ Сонсож эхлэх") {
            if (VoiceService.running) stopService(Intent(this, VoiceService::class.java)) else startListening(false)
            col.postDelayed({ refresh() }, 300)
        }.apply { textSize = 20f; setBackgroundColor(Color.parseColor("#1E5BD8")); setTextColor(Color.WHITE) }

        button("🎙 Одоо хэлэх (\"Туслах\" гэхгүйгээр)") { startListening(true) }

        col.addView(TextView(this).apply {
            textSize = 14f; setPadding(0, pad, 0, pad)
            text = """
                Жишээ командууд:
                • Туслах, Болд руу залга
                • Туслах, Болдод сайн уу гэж мессеж бич
                • Туслах, Messenger-ээр Сараад маргааш уулзъя гэж бич
                • Туслах, YouTube дээр Хурд хамтлагийн дуу тавь
                • Туслах, Facebook нээ
                • Туслах, сэрүүлэг 7 цаг 30
                • Туслах, гэрэл асаа / гэрэл унтраа
                • Туслах, дуу чангал / дуу багасга
                • Туслах, хэдэн цаг болж байна / өнөөдөр хэдэн бэ
                • Туслах, сайн байна уу / баярлалаа / чи юу хийж чадах вэ
                • Туслах, утсаа ав / утсаа тасла
                • Туслах, буцах / гэр / доош гүйлгэ
                • Туслах, "Like" дар   (дэлгэц дээрх товчийг нэрээр нь дарна)
                • Туслах, бич сайн байна уу   (идэвхтэй талбарт бичнэ)
                • Туслах, Google-ээс Улаанбаатарын цаг агаар хай
                • Туслах, сонсохоо боль
            """.trimIndent()
        })

        logView = TextView(this).apply { textSize = 13f; setTextColor(Color.DKGRAY); typeface = Typeface.MONOSPACE }
        col.addView(logView)

        setContentView(ScrollView(this).apply { addView(col) })

        if (intent?.action == Intent.ACTION_ASSIST) startListening(true)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.action == Intent.ACTION_ASSIST) startListening(true)
    }

    private fun downloadVoice() {
        if (MongolVoice.isDownloaded(this) || MongolVoice.downloading) return
        voiceProgress = 0; refresh()
        Thread {
            val ok = MongolVoice.download(this) { p -> runOnUiThread { voiceProgress = p; refresh() } }
            runOnUiThread {
                voiceProgress = -1; refresh()
                android.widget.Toast.makeText(this,
                    if (ok) "Монгол хоолой бэлэн боллоо. Сонсохыг дахин эхлүүлнэ үү." else "Татаж чадсангүй. Интернэтээ шалгаад дахин оролдоно уу.",
                    android.widget.Toast.LENGTH_LONG).show()
                if (ok && VoiceService.running) { stopService(Intent(this, VoiceService::class.java)); startListening(false) }
            }
        }.start()
    }

    private fun startListening(once: Boolean) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(perms, 1); return
        }
        VoiceService.start(this, once)
        window.decorView.postDelayed({ refresh() }, 300)
    }

    override fun onResume() {
        super.onResume()
        VoiceService.log = { line ->
            logLines.addFirst(line); while (logLines.size > 30) logLines.removeLast()
            logView.text = logLines.joinToString("\n")
            refresh()
        }
        refresh()
    }

    override fun onPause() { VoiceService.log = null; super.onPause() }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) = refresh()

    private fun refresh() {
        fun mark(ok: Boolean) = if (ok) "✅" else "❌"
        val permsOk = perms.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        val battOk = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        checks.text = """
            ${mark(permsOk)} Зөвшөөрлүүд (микрофон, дуудлага, SMS, харилцагчид)
            ${mark(AutomationService.isEnabled(this))} Хүртээмжийн эрх (Messenger, YouTube, товч дарах)
            ${mark(VoicePrint.isEnrolled(this))} Эзний дуу хоолой бүртгэсэн
            ${mark(battOk)} Батарейн хязгаарлалтгүй (арын дэвсгэрт унтрахгүй)
            ${mark(MongolVoice.isDownloaded(this))} Монгол хоолой${if (voiceProgress >= 0) " — татаж байна $voiceProgress%" else ""}
            ${if (VoiceService.running) "🟢 Сонсож байна" else "⚪ Унтраатай"}
        """.trimIndent()
        startBtn.text = if (VoiceService.running) "⏹ Зогсоох" else "▶ Сонсож эхлэх"
        startBtn.visibility = View.VISIBLE
        voiceBtn.visibility = if (MongolVoice.isDownloaded(this)) View.GONE else View.VISIBLE
        voiceBtn.isEnabled = voiceProgress < 0
        checks.gravity = Gravity.START
    }
}
