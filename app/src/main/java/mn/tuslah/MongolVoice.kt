package mn.tuslah

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.LongBuffer

/**
 * Утсан дээр офлайн ажилладаг монгол хоолой (Meta MMS-TTS "mon", VITS → ONNX).
 * Загварыг (~140 MB) апп анх удаа GitHub Release-ээс татаж авна.
 * Лиценз: CC-BY-NC 4.0 — арилжааны бус хувийн хэрэглээнд.
 */
class MongolVoice(private val ctx: Context) {

    companion object {
        private val BASE = "https://github.com/${BuildConfig.REPO}/releases/latest/download/"
        fun dir(ctx: Context) = File(ctx.filesDir, "mn-voice")
        fun isDownloaded(ctx: Context) =
            File(dir(ctx), "mn-voice.onnx").length() > 1_000_000 && File(dir(ctx), "mn-voice.json").exists()

        @Volatile var downloading = false

        /** Загварыг татах. progress(0..100). Амжилттай бол true. Арын thread дээр дуудна. */
        fun download(ctx: Context, progress: (Int) -> Unit): Boolean {
            if (downloading) return false
            downloading = true
            try {
                val d = dir(ctx).apply { mkdirs() }
                fetch(BASE + "mn-voice.json", File(d, "mn-voice.json")) {}
                fetch(BASE + "mn-voice.onnx", File(d, "mn-voice.onnx"), progress)
                return isDownloaded(ctx)
            } catch (e: Exception) {
                return false
            } finally { downloading = false }
        }

        private fun fetch(url: String, dest: File, progress: (Int) -> Unit) {
            val tmp = File(dest.path + ".part")
            var u = URL(url)
            var conn: HttpURLConnection
            var redirects = 0
            while (true) {   // GitHub → release-assets руу дахин чиглүүлдэг
                conn = u.openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 20000; conn.readTimeout = 30000
                val code = conn.responseCode
                if (code in 300..399 && redirects++ < 5) { u = URL(u, conn.getHeaderField("Location")); conn.disconnect(); continue }
                if (code != 200) throw IllegalStateException("HTTP $code")
                break
            }
            val total = conn.contentLengthLong
            conn.inputStream.use { inp ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L; var last = -1
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        if (total > 0) { val p = (done * 100 / total).toInt(); if (p != last) { last = p; progress(p) } }
                    }
                }
            }
            if (!tmp.renameTo(dest)) throw IllegalStateException("rename")
        }
    }

    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var vocab: Map<Char, Long> = emptyMap()
    private var charMap: Map<Char, Char> = emptyMap()
    private var addBlank = true
    private var sampleRate = 16000

    val ready get() = session != null

    /** Загварыг санах ойд ачаална (~1-3 секунд). */
    fun load(): Boolean {
        if (session != null) return true
        if (!isDownloaded(ctx)) return false
        return try {
            val meta = JSONObject(File(dir(ctx), "mn-voice.json").readText())
            sampleRate = meta.getInt("sample_rate")
            addBlank = meta.getBoolean("add_blank")
            val v = meta.getJSONObject("vocab")
            vocab = v.keys().asSequence().filter { it.length == 1 }.associate { it[0] to v.getLong(it) }
            // Загварын толь "ө"-гийн оронд "ѳ" ашигладаг
            charMap = meta.optJSONObject("char_map")?.let { m ->
                m.keys().asSequence().filter { it.length == 1 && m.getString(it).length == 1 }
                    .associate { it[0] to m.getString(it)[0] }
            } ?: emptyMap()
            val e = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            }
            session = e.createSession(File(dir(ctx), "mn-voice.onnx").path, opts)
            env = e
            true
        } catch (e: Exception) { false }
    }

    /** tools/export_mn_voice.py доторх токенжуулагчтай ижил (CI дээр HF-тэй тулгаж шалгасан). */
    private fun tokenize(text: String): LongArray {
        val s = text.map { charMap[it] ?: it }.map { c -> if (vocab.containsKey(c)) c else c.lowercaseChar() }
            .filter { vocab.containsKey(it) }.joinToString("").trim()
        val ids = s.map { vocab.getValue(it) }
        if (!addBlank) return ids.toLongArray()
        val out = LongArray(ids.size * 2 + 1)
        ids.forEachIndexed { i, id -> out[2 * i + 1] = id }
        return out
    }

    /** Текстийг дуу болгох (float PCM). */
    fun synthesize(text: String): FloatArray? {
        val s = session ?: return null
        val e = env ?: return null
        val ids = tokenize(text)
        if (ids.size < 3) return null
        val shape = longArrayOf(1, ids.size.toLong())
        OnnxTensor.createTensor(e, LongBuffer.wrap(ids), shape).use { inp ->
            OnnxTensor.createTensor(e, LongBuffer.wrap(LongArray(ids.size) { 1 }), shape).use { mask ->
                s.run(mapOf("input_ids" to inp, "attention_mask" to mask)).use { r ->
                    @Suppress("UNCHECKED_CAST")
                    val v = r.get("waveform").get().value
                    return when (v) {
                        is Array<*> -> v[0] as FloatArray
                        is FloatArray -> v
                        else -> null
                    }
                }
            }
        }
    }

    /** Нэг өгүүлбэрийг тоглуулж дуустал хүлээнэ. */
    fun play(pcm: FloatArray) {
        val bytes = pcm.size * 4
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(bytes)
            .build()
        try {
            track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING)
            track.play()
            Thread.sleep(pcm.size * 1000L / sampleRate + 150)
        } finally {
            try { track.stop() } catch (_: Exception) {}
            track.release()
        }
    }

    fun close() { session?.close(); session = null }
}
