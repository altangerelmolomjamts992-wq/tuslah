package mn.tuslah

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Яриаг текст болгох (Google-ийн яриа таних үйлчилгээ, монгол хэл mn-MN).
 *
 * Android 13+ дээр бидний аль хэдийн бичиж, эзний дуу мөн гэж шалгасан
 * бичлэгийг шууд таниулагч руу өгнө (нэг удаа ярихад хангалттай).
 * Хуучин хувилбар дээр микрофоноос шууд сонсоно.
 */
class Recognizer(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var sr: SpeechRecognizer? = null

    val language: String
        get() = ctx.getSharedPreferences("settings", 0).getString("lang", "mn-MN") ?: "mn-MN"

    val canInjectAudio: Boolean get() = Build.VERSION.SDK_INT >= 33

    private fun baseIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
    }

    /** Бичигдсэн PCM-ийг текст болгох (Android 13+). */
    fun transcribe(pcm: ShortArray, cb: (List<String>?) -> Unit) {
        main.post {
            if (Build.VERSION.SDK_INT < 33) { cb(null); return@post }
            val pipe = ParcelFileDescriptor.createPipe()
            val intent = baseIntent().apply {
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, VoicePrint.SAMPLE_RATE)
                putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, false)
            }
            start(intent, cb)
            Thread {
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { os ->
                        val bb = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                        bb.asShortBuffer().put(pcm)
                        os.write(bb.array())
                        // ярианы төгсгөлийг илрүүлэхэд туслах 1 секунд чимээгүй
                        os.write(ByteArray(VoicePrint.SAMPLE_RATE * 2))
                    }
                } catch (_: Exception) {}
                try { pipe[0].close() } catch (_: Exception) {}
            }.start()
        }
    }

    /** Микрофоноос шууд сонсож таних. */
    fun listenLive(cb: (List<String>?) -> Unit) {
        main.post { start(baseIntent(), cb) }
    }

    private fun start(intent: Intent, cb: (List<String>?) -> Unit) {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { cb(null); return }
        sr?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        sr = r
        var done = false
        fun finish(res: List<String>?) {
            if (done) return
            done = true
            main.post { r.destroy(); if (sr === r) sr = null }
            cb(res)
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(b: Bundle?) =
                finish(b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION))
            override fun onError(error: Int) = finish(null)
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(b: Bundle?) {}
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        r.startListening(intent)
        main.postDelayed({ if (!done) { r.cancel(); finish(null) } }, 15000)
    }

    fun destroy() = main.post { sr?.destroy(); sr = null }
}
