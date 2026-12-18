package mn.tuslah

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Эзний дуу хоолойг бүртгэх: 5 өгүүлбэр уншуулж, загвар үүсгэнэ. */
class EnrollActivity : Activity() {

    private val phrases = listOf(
        "Туслах, Болд руу залга",
        "Туслах, YouTube дээр дуу тавь",
        "Өнөөдөр цаг агаар ямар байна вэ",
        "Туслах, ээж рүү сайн уу гэж мессеж бич",
        "Миний нэрийг санаж аваарай, би энэ утасны эзэн"
    )
    private val samples = ArrayList<FloatArray>()
    private val capture = AudioCapture()
    private lateinit var title: TextView
    private lateinit var phrase: TextView
    private lateinit var status: TextView
    private lateinit var btn: Button
    @Volatile private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        stopService(android.content.Intent(this, VoiceService::class.java)) // микрофоныг чөлөөлөх
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad * 2, pad, pad); gravity = Gravity.CENTER_HORIZONTAL }
        title = TextView(this).apply { textSize = 20f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER }
        phrase = TextView(this).apply { textSize = 26f; gravity = Gravity.CENTER; setPadding(0, pad * 2, 0, pad * 2) }
        status = TextView(this).apply { textSize = 16f; gravity = Gravity.CENTER }
        btn = Button(this).apply { textSize = 18f; setOnClickListener { record() } }
        root.addView(title); root.addView(phrase); root.addView(btn); root.addView(status)
        setContentView(root)
        update()
    }

    private fun update() {
        if (samples.size >= phrases.size) {
            VoicePrint.enroll(this, samples)
            title.text = "✅ Бүртгэл дууслаа"
            phrase.text = "Одоо зөвхөн таны дуунд хариулна"
            status.text = "Таних босго: %.2f".format(VoicePrint.threshold(this))
            btn.text = "Буцах"
            btn.setOnClickListener { finish() }
            return
        }
        title.text = "Дуу хоолой бүртгэх (${samples.size + 1}/${phrases.size})"
        phrase.text = "«${phrases[samples.size]}»"
        btn.text = "🎙 Дараад уншина уу"
        btn.isEnabled = true
    }

    private fun record() {
        if (busy) return
        busy = true
        btn.isEnabled = false
        status.text = "Сонсож байна… чимээгүй орчинд, ердийн хоолойгоор уншина уу"
        Thread {
            val pcm = capture.captureUtterance(maxWaitMs = 8000)
            val f = pcm?.let { VoicePrint.features(it) }
            runOnUiThread {
                busy = false
                if (f == null) {
                    status.text = "Сонсогдсонгүй, дахин оролдоно уу"
                    btn.isEnabled = true
                } else {
                    samples.add(f)
                    status.text = "Сайн байна 👍"
                    update()
                }
            }
        }.start()
    }

    override fun onDestroy() { capture.stop(); super.onDestroy() }
}
