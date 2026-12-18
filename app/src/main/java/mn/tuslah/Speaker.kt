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

/** Хариуг дуугаар хэлж, дэлгэц дээр бас харуулна. */
class Speaker(private val ctx: Context) : TextToSpeech.OnInitListener {
    private val main = Handler(Looper.getMainLooper())
    private val tts = TextToSpeech(ctx, this)
    private var ready = false
    private var mongolian = false
    private val tone = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) } catch (_: Exception) { null }
    private val waiters = HashMap<String, () -> Unit>()

    /** Сүүлд хэлсэн зүйл (апп дээр харуулах) */
    var onSay: ((String) -> Unit)? = null

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        ready = true
        val mn = Locale("mn", "MN")
        mongolian = tts.isLanguageAvailable(mn) >= TextToSpeech.LANG_AVAILABLE
        tts.language = if (mongolian) mn else Locale("ru", "RU") // кирилл үсгийг уншиж чадах
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { id?.let { k -> waiters.remove(k)?.let { main.post(it) } } }
            @Deprecated("") override fun onError(id: String?) { onDone(id) }
        })
    }

    /** Хэлээд дуусмагц [then]-г дуудна (микрофон дахин асахад өөрийнхөө дууг сонсохгүйн тулд). */
    fun say(text: String, then: (() -> Unit)? = null) {
        main.post {
            onSay?.invoke(text)
            Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
            if (ready) {
                val id = System.nanoTime().toString()
                if (then != null) waiters[id] = then
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
            } else then?.invoke()
        }
    }

    val isSpeaking get() = ready && tts.isSpeaking

    fun beep() { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120) }

    fun shutdown() { tts.shutdown(); tone?.release() }
}
