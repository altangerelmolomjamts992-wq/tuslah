package mn.tuslah

import android.content.Context
import android.provider.ContactsContract
import kotlin.math.max
import kotlin.math.min

data class Contact(val name: String, val number: String)

/** Утасны жагсаалтаас нэрээр хайх (кирилл/латин, үйл явдлын нөхцөл зэргийг тэвчинэ). */
object Contacts {

    fun all(ctx: Context): List<Contact> {
        val out = ArrayList<Contact>()
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ), null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0) ?: continue
                    val num = c.getString(1) ?: continue
                    out.add(Contact(n, num))
                }
            }
        } catch (_: SecurityException) {}
        return out.distinctBy { it.name.lowercase() }
    }

    /** Хамгийн сайн тохирох хүн ба оноо (0..1). */
    fun find(ctx: Context, spoken: String): Pair<Contact, Float>? {
        val list = all(ctx)
        if (list.isEmpty() || spoken.isBlank()) return null
        val variants = Text.nameVariants(spoken)
        var best: Contact? = null
        var bestScore = 0f
        for (c in list) {
            val cn = Text.latin(c.name)
            val first = cn.split(" ").first()
            for (v in variants) {
                val lv = Text.latin(v)
                val s = max(Text.similarity(lv, cn), Text.similarity(lv, first) * 0.97f)
                if (s > bestScore) { bestScore = s; best = c }
            }
        }
        return if (best != null && bestScore >= 0.6f) best to bestScore else null
    }
}

object Text {
    private val cyr2lat = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "yo",
        'ж' to "j", 'з' to "z", 'и' to "i", 'й' to "i", 'к' to "k", 'л' to "l", 'м' to "m",
        'н' to "n", 'о' to "o", 'ө' to "u", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
        'у' to "u", 'ү' to "u", 'ф' to "f", 'х' to "h", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh",
        'щ' to "sh", 'ъ' to "", 'ы' to "i", 'ь' to "i", 'э' to "e", 'ю' to "yu", 'я' to "ya"
    )

    /** Харьцуулахад зориулж латин үсэг рүү хөрвүүлэх (Bold ≈ Болд, Tsetseg ≈ Цэцэг). */
    fun latin(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase()) sb.append(cyr2lat[ch] ?: ch.toString())
        return sb.toString()
            .replace("ö", "u").replace("ü", "u")
            .replace(Regex("[^a-z0-9 ]"), "")
            .replace("kh", "h").replace("w", "v").replace("y", "i").replace("ii", "i")
            .replace(Regex("\\s+"), " ").trim()
    }

    fun norm(s: String) = s.lowercase()
        .replace(Regex("[.,!?;:\"'«»]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    /** "Болдод", "Болд руу", "Болдтой" → "Болд" гэх мэт хувилбарууд. */
    fun nameVariants(spoken: String): List<String> {
        val base = spoken.trim().replace(Regex("\\s+(руу|рүү|луу|лүү|ruu)$"), "")
        val out = linkedSetOf(base)
        val suffixes = listOf("тай", "тэй", "той", "ад", "эд", "од", "өд", "ид", "д", "т", "аас", "ээс", "оос", "өөс", "ыг", "ийг", "г")
        for (suf in suffixes) if (base.length > suf.length + 2 && base.endsWith(suf)) out.add(base.dropLast(suf.length))
        out.add(base.split(" ").first())
        return out.toList()
    }

    fun similarity(a: String, b: String): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        if (a == b) return 1f
        val d = levenshtein(a, b)
        return 1f - d.toFloat() / max(a.length, b.length)
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[b.length]
    }
}
