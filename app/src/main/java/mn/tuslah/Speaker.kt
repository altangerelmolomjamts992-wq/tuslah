package mn.tuslah

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Хариуг дуугаар хэлнэ. Монгол хоолой (MongolVoice) татагдсан бол түүгээр,
 * үгүй бол утасны үндсэн TTS-ээр. Бичгээр нь дэлгэц дээр бас харуулна.
 */
class Speaker(private val ctx: Context) : TextToSpeech.OnInitListener {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val mongol = MongolVoice(ctx)
    private val tts = TextToSpeech(ctx, this)
    private var ttsReady = false
    private val tone = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) } catch (_: Exception) { null }
    private val waiters = HashMap<String, () -> Unit>()
    private val busy = AtomicInteger(0)
    @Volatile private var generation = 0

    /** Хэлсэн зүйлийг апп дээр харуулах */
    var onSay: ((String) -> Unit)? = null

    init { worker.execute { mongol.load() } }   // загварыг урьдчилан ачаална

    val usingMongolVoice get() = mongol.ready

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        ttsReady = true
        val mn = Locale.forLanguageTag("mn-MN")
        tts.language = if (tts.isLanguageAvailable(mn) >= TextToSpeech.LANG_AVAILABLE) mn else Locale.forLanguageTag("ru-RU")
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { busy.decrementAndGet(); id?.let { k -> waiters.remove(k)?.let { main.post(it) } } }
            @Deprecated("") override fun onError(id: String?) { onDone(id) }
        })
    }

    /** Хэлээд дуусмагц [then]-г дуудна. Хэд хэдэн say() дараалан хэлэгдэнэ. */
    fun say(text: String, then: (() -> Unit)? = null) {
        val gen = generation
        main.post { onSay?.invoke(text); Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show() }
        busy.incrementAndGet()
        worker.execute {
            try {
                if (gen != generation) return@execute
                if (mongol.load()) {
                    val spoken = MnSpeech.prepare(text)
                    // Өгүүлбэр бүрээр нь үүсгэж тоглуулна (урт текст хурдан эхэлнэ)
                    for (sentence in spoken.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }) {
                        if (gen != generation) break
                        mongol.synthesize(sentence)?.let { mongol.play(it) }
                    }
                    then?.let { main.post(it) }
                } else if (ttsReady) {
                    busy.incrementAndGet()
                    val id = System.nanoTime().toString()
                    if (then != null) waiters[id] = then
                    tts.speak(MnSpeech.prepare(text), TextToSpeech.QUEUE_FLUSH, null, id)
                } else then?.let { main.post(it) }
            } catch (_: Exception) {
                then?.let { main.post(it) }
            } finally { busy.decrementAndGet() }
        }
    }

    val isSpeaking get() = busy.get() > 0 || (ttsReady && tts.isSpeaking)

    /** Одоо хэлж буй болон дараалалд байгааг цуцлах */
    fun stop() { generation++; if (ttsReady) tts.stop() }

    fun beep() { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120) }

    fun shutdown() { tts.shutdown(); tone?.release(); worker.shutdown(); mongol.close() }
}
