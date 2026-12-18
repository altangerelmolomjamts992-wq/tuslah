package mn.tuslah

import android.content.Context
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Эзний дуу хоолойг таних энгийн "voiceprint".
 *
 * Бичлэг бүрээс MFCC (дууны өнгө, тембрийг илэрхийлэх) шинжүүдийг гаргаж,
 * тэдгээрийн дундаж ба хазайлтаар нэг вектор үүсгэнэ. Бүртгэлийн үед хэдэн
 * дээжийн дундаж векторыг хадгалж, дараа нь шинэ үгийг түүнтэй cosine
 * төстэйгээр харьцуулна.
 *
 * Анхаар: энэ нь танихгүй хүний санамсаргүй командыг шүүх зориулалттай.
 * Банкны түвшний хамгаалалт биш (бичлэг тоглуулж хуурч болно).
 */
object VoicePrint {
    const val SAMPLE_RATE = 16000
    private const val FRAME = 400       // 25 мс
    private const val HOP = 160         // 10 мс
    private const val NFFT = 512
    private const val NMEL = 26
    private const val NCEP = 20         // c1..c20 (c0 = чанга байдал, хасна)

    private const val PREFS = "voiceprint"

    private val melBank: Array<FloatArray> by lazy { buildMelBank() }
    private val window = FloatArray(FRAME) { (0.54 - 0.46 * cos(2 * PI * it / (FRAME - 1))).toFloat() }

    /** PCM 16 бит → шинжийн вектор (2*NCEP урт), хэт богино бол null. */
    fun features(pcm: ShortArray): FloatArray? {
        val n = (pcm.size - FRAME) / HOP
        if (n < 30) return null
        val frames = ArrayList<FloatArray>(n)
        val energies = FloatArray(n)
        val buf = FloatArray(FRAME)
        for (f in 0 until n) {
            var e = 0.0
            var prev = 0f
            for (i in 0 until FRAME) {
                val s = pcm[f * HOP + i] / 32768f
                buf[i] = (s - 0.97f * prev) * window[i]   // pre-emphasis + Hamming
                prev = s
                e += s * s
            }
            energies[f] = e.toFloat()
            frames.add(mfcc(buf))
        }
        // Зөвхөн дуутай (чанга) фреймүүдийг ашиглана
        val sorted = energies.sortedArray()
        val thr = max(sorted[(sorted.size * 0.4).toInt()], 1e-6f)
        val voiced = frames.filterIndexed { i, _ -> energies[i] >= thr }
        if (voiced.size < 20) return null

        val mean = FloatArray(NCEP)
        val std = FloatArray(NCEP)
        for (v in voiced) for (k in 0 until NCEP) mean[k] += v[k]
        for (k in 0 until NCEP) mean[k] = mean[k] / voiced.size
        for (v in voiced) for (k in 0 until NCEP) { val d = v[k] - mean[k]; std[k] += d * d }
        for (k in 0 until NCEP) std[k] = sqrt(std[k] / voiced.size)
        return mean + std
    }

    private fun mfcc(frame: FloatArray): FloatArray {
        val re = FloatArray(NFFT); val im = FloatArray(NFFT)
        System.arraycopy(frame, 0, re, 0, FRAME)
        fft(re, im)
        val power = FloatArray(NFFT / 2 + 1) { (re[it] * re[it] + im[it] * im[it]) / NFFT }
        val logMel = FloatArray(NMEL) { m ->
            var s = 0f
            val w = melBank[m]
            for (k in w.indices) s += w[k] * power[k]
            ln(max(s, 1e-10f))
        }
        // DCT-II, c1..cNCEP, sinusoidal lifter
        return FloatArray(NCEP) { idx ->
            val c = idx + 1
            var s = 0.0
            for (m in 0 until NMEL) s += logMel[m] * cos(PI * c * (m + 0.5) / NMEL)
            val lift = 1 + 11 * sin(PI * c / 22)
            (s * lift).toFloat()
        }
    }

    private fun buildMelBank(): Array<FloatArray> {
        fun hz2mel(h: Double) = 2595 * log10(1 + h / 700)
        fun mel2hz(m: Double) = 700 * (Math.pow(10.0, m / 2595) - 1)
        val lo = hz2mel(80.0); val hi = hz2mel(7600.0)
        val pts = DoubleArray(NMEL + 2) { mel2hz(lo + (hi - lo) * it / (NMEL + 1)) }
        val bins = IntArray(NMEL + 2) { ((NFFT + 1) * pts[it] / SAMPLE_RATE).toInt() }
        return Array(NMEL) { m ->
            FloatArray(NFFT / 2 + 1).also { w ->
                for (k in bins[m] until bins[m + 1]) w[k] = (k - bins[m]).toFloat() / max(1, bins[m + 1] - bins[m])
                for (k in bins[m + 1] until bins[m + 2]) w[k] = (bins[m + 2] - k).toFloat() / max(1, bins[m + 2] - bins[m + 1])
            }
        }
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f; var ci = 0f
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val ncr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }

    fun cosine(a: FloatArray, b: FloatArray): Float {
        var d = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { d += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        return (d / (sqrt(na) * sqrt(nb) + 1e-9)).toFloat()
    }

    // ---------------- Хадгалалт ----------------

    fun isEnrolled(ctx: Context) = ctx.getSharedPreferences(PREFS, 0).contains("centroid")

    /** Бүртгэлийн дээжүүдээс эзний загварыг үүсгэж хадгална. Босгыг автоматаар тооцно. */
    fun enroll(ctx: Context, samples: List<FloatArray>) {
        val dim = samples[0].size
        val c = FloatArray(dim)
        for (s in samples) for (i in 0 until dim) c[i] += s[i] / samples.size
        // Дээж бүрийн төвтэй төстэй байдлын хамгийн бага утгаас бага зэрэг доош босго тавина
        val minSim = samples.minOf { cosine(it, c) }
        val threshold = min(0.97f, max(0.70f, minSim - 0.05f))
        ctx.getSharedPreferences(PREFS, 0).edit()
            .putString("centroid", c.joinToString(","))
            .putFloat("threshold", threshold)
            .apply()
    }

    fun clear(ctx: Context) = ctx.getSharedPreferences(PREFS, 0).edit().clear().apply()

    fun threshold(ctx: Context) = ctx.getSharedPreferences(PREFS, 0).getFloat("threshold", 0.85f)

    fun setThreshold(ctx: Context, t: Float) =
        ctx.getSharedPreferences(PREFS, 0).edit().putFloat("threshold", t).apply()

    /** Эзний дуу мөн эсэх. Бүртгэлгүй бол үргэлж true. Буцаах: (тохирсон эсэх, оноо) */
    fun verify(ctx: Context, pcm: ShortArray): Pair<Boolean, Float> {
        val p = ctx.getSharedPreferences(PREFS, 0)
        val str = p.getString("centroid", null) ?: return true to 1f
        val c = str.split(",").map { it.toFloat() }.toFloatArray()
        val f = features(pcm) ?: return false to 0f
        val score = cosine(f, c)
        return (score >= p.getFloat("threshold", 0.85f)) to score
    }
}
