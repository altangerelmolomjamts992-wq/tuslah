package mn.tuslah

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Микрофоноос нэг "өгүүлбэр"-ийг барьж авна: яриа эхлэхийг хүлээж,
 * ~0.9 секунд чимээгүй болоход зогсоно (энгийн энергийн VAD).
 */
class AudioCapture {
    @Volatile private var running = false
    private var record: AudioRecord? = null

    fun stop() {
        running = false
        try { record?.stop() } catch (_: Exception) {}
    }

    /**
     * @param maxWaitMs яриа эхлэхийг хамгийн ихдээ хэр удаан хүлээх (0 = хязгааргүй)
     * @return бичлэг (PCM 16 кГц моно) эсвэл null (зогсоосон / яриа болоогүй)
     */
    @SuppressLint("MissingPermission")
    fun captureUtterance(maxWaitMs: Long = 0, maxLenMs: Long = 9000): ShortArray? {
        val rate = VoicePrint.SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minBuf, rate)
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return null }
        record = rec
        running = true
        val chunk = ShortArray(rate / 50)            // 20 мс
        val pre = ArrayDeque<ShortArray>()            // яриа эхлэхээс өмнөх 300 мс
        val out = ArrayList<ShortArray>()
        var noise = 300.0                             // орчны чимээний түвшин (дасан зохицно)
        var speaking = false
        var silentMs = 0
        var speechMs = 0
        var totalMs = 0
        val started = System.currentTimeMillis()
        try {
            rec.startRecording()
            while (running) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n <= 0) continue
                val c = chunk.copyOf(n)
                var sum = 0.0
                for (s in c) sum += s.toDouble() * s
                val rms = sqrt(sum / n)
                if (!speaking) {
                    pre.addLast(c); if (pre.size > 15) pre.removeFirst()
                    if (rms > max(noise * 3.0, 700.0)) {
                        speaking = true
                        out.addAll(pre); pre.clear()
                    } else {
                        noise = noise * 0.95 + rms * 0.05
                        if (maxWaitMs > 0 && System.currentTimeMillis() - started > maxWaitMs) return null
                    }
                } else {
                    out.add(c)
                    totalMs += 20
                    if (rms > max(noise * 2.0, 500.0)) { silentMs = 0; speechMs += 20 } else silentMs += 20
                    if (silentMs >= 900 || totalMs >= maxLenMs) {
                        if (speechMs < 250) {            // хэт богино чимээ — алгасна
                            speaking = false; out.clear(); silentMs = 0; speechMs = 0; totalMs = 0
                            continue
                        }
                        break
                    }
                }
            }
        } finally {
            try { rec.stop() } catch (_: Exception) {}
            rec.release()
            record = null
        }
        if (!running || out.isEmpty()) return null
        running = false
        val size = out.sumOf { it.size }
        val pcm = ShortArray(size)
        var pos = 0
        for (c in out) { System.arraycopy(c, 0, pcm, pos, c.size); pos += c.size }
        return pcm
    }
}
