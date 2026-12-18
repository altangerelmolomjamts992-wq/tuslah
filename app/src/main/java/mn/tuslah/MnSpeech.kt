package mn.tuslah

import java.util.Calendar

/**
 * Монгол хоолойгоор уншуулахын өмнө текстийг бэлдэнэ:
 * тоог үгээр бичих, латин үгийг кирилл болгох, цаг/огноог ярианы хэлбэрт оруулах.
 */
object MnSpeech {

    private val ones = arrayOf("", "нэг", "хоёр", "гурав", "дөрөв", "тав", "зургаа", "долоо", "найм", "ес")
    private val onesAttr = arrayOf("", "нэг", "хоёр", "гурван", "дөрвөн", "таван", "зургаан", "долоон", "найман", "есөн")
    private val tens = arrayOf("", "арав", "хорь", "гуч", "дөч", "тавь", "жар", "дал", "ная", "ер")
    private val tensAttr = arrayOf("", "арван", "хорин", "гучин", "дөчин", "тавин", "жаран", "далан", "наян", "ерэн")

    /**
     * Тоог үгээр. [attributive] = нэр үгийн өмнөх хэлбэр ("таван цаг"),
     * эсрэг тохиолдолд ганцаар хэлэх хэлбэр ("тав").
     * Дотор талын хэсгүүд үргэлж "арван", "хорин" хэлбэртэй байна.
     */
    fun number(n: Long, attributive: Boolean = false): String {
        if (n == 0L) return "тэг"
        if (n < 0) return "хасах " + number(-n, attributive)
        val parts = ArrayList<String>()
        var rest = n
        val units = listOf(1_000_000_000L to "тэрбум", 1_000_000L to "сая", 1000L to "мянга")
        for ((v, name) in units) {
            if (rest >= v) {
                val q = rest / v
                rest %= v
                parts.add((if (q == 1L) "нэг" else under1000(q, true)) + " " +
                    if (rest == 0L && !attributive) name else when (name) { "мянга" -> "мянган"; else -> name })
            }
        }
        if (rest > 0) parts.add(under1000(rest, attributive))
        return parts.joinToString(" ")
    }

    private fun under1000(n: Long, attributive: Boolean): String {
        val h = (n / 100).toInt(); val t = ((n % 100) / 10).toInt(); val o = (n % 10).toInt()
        val p = ArrayList<String>()
        if (h > 0) {
            val last = t == 0 && o == 0
            p.add((if (h == 1) "" else onesAttr[h] + " ") + if (last && !attributive) "зуу" else "зуун")
        }
        if (t > 0) p.add(if (o == 0 && !attributive) tens[t] else tensAttr[t])
        if (o > 0) p.add(if (attributive) onesAttr[o] else ones[o])
        return p.joinToString(" ").trim()
    }

    /** "арван хоёр" → "арван хоёрдугаар" (эгшиг зохицох ёсоор дугаар/дүгээр). */
    fun ordinal(n: Int): String {
        val w = number(n.toLong())
        val last = w.split(" ").last()
        val back = last.lastOrNull { it in "аоуөүэеи" }?.let { it in "аоу" } ?: true
        return w + if (back) "дугаар" else "дүгээр"
    }

    private val weekdays = arrayOf("", "Ням", "Даваа", "Мягмар", "Лхагва", "Пүрэв", "Баасан", "Бямба")

    /** "Одоо оройн таван цаг гучин минут болж байна." */
    fun timeNow(c: Calendar = Calendar.getInstance()): String {
        val h = c.get(Calendar.HOUR_OF_DAY); val m = c.get(Calendar.MINUTE)
        val part = when (h) { in 5..11 -> "өглөөний"; in 12..16 -> "өдрийн"; in 17..22 -> "оройн"; else -> "шөнийн" }
        val h12 = if (h % 12 == 0) 12 else h % 12
        val min = if (m == 0) "" else " " + number(m.toLong(), true) + " минут"
        return "Одоо $part ${number(h12.toLong(), true)} цаг$min болж байна."
    }

    /** "Өнөөдөр арван хоёрдугаар сарын арван найман, Баасан гараг." */
    fun dateToday(c: Calendar = Calendar.getInstance()): String {
        val month = ordinal(c.get(Calendar.MONTH) + 1)
        val day = number(c.get(Calendar.DAY_OF_MONTH).toLong(), true)
        return "Өнөөдөр $month сарын $day, ${weekdays[c.get(Calendar.DAY_OF_WEEK)]} гараг."
    }

    // ---------------- Латин → кирилл ----------------

    private val known = mapOf(
        "youtube" to "ютүб", "messenger" to "мессенжер", "facebook" to "фэйсбүүк", "google" to "гүүгл",
        "instagram" to "инстаграм", "tiktok" to "тикток", "viber" to "вайбер", "telegram" to "телеграм",
        "wifi" to "вайфай", "wi-fi" to "вайфай", "bluetooth" to "блютүүз", "sms" to "эс эм эс",
        "chrome" to "хром", "gmail" to "жимэйл", "whatsapp" to "ватсап", "like" to "лайк", "ok" to "окей"
    )
    private val digraphs = listOf("sh" to "ш", "ch" to "ч", "ts" to "ц", "kh" to "х", "ya" to "я", "yo" to "ё", "yu" to "ю", "ye" to "е", "ai" to "ай", "ii" to "ий")
    private val single = mapOf(
        'a' to "а", 'b' to "б", 'c' to "к", 'd' to "д", 'e' to "э", 'f' to "ф", 'g' to "г", 'h' to "х",
        'i' to "и", 'j' to "ж", 'k' to "к", 'l' to "л", 'm' to "м", 'n' to "н", 'o' to "о", 'p' to "п",
        'q' to "к", 'r' to "р", 's' to "с", 't' to "т", 'u' to "у", 'v' to "в", 'w' to "в", 'x' to "кс",
        'y' to "ы", 'z' to "з", 'ö' to "ө", 'ü' to "ү"
    )

    /** Латинаар бичсэн нэрийг ("Mishee", "Bold") уншиж болох кирилл болгох. */
    fun latinToCyrillic(word: String): String {
        val lw = word.lowercase()
        known[lw]?.let { return it }
        val sb = StringBuilder()
        var i = 0
        while (i < lw.length) {
            val d = digraphs.firstOrNull { lw.startsWith(it.first, i) }
            if (d != null) { sb.append(d.second); i += 2; continue }
            sb.append(single[lw[i]] ?: lw[i].toString()); i++
        }
        return sb.toString()
    }

    /** Уншихад бэлэн текст: тоо → үг, латин → кирилл. */
    fun prepare(text: String): String {
        var s = text
        // Утасны дугаар: цифр бүрийг тусад нь
        s = Regex("\\+?\\d[\\d\\s-]{6,}\\d").replace(s) { m ->
            m.value.filter { it.isDigit() }.map { ones.getOrElse(it - '0') { "" }.ifEmpty { "тэг" } }.joinToString(" ") + ","
        }
        // 50% → тавин хувь
        s = Regex("(\\d+)\\s*%").replace(s) { number(it.groupValues[1].toLong(), true) + " хувь" }
        // 7:30 → долоон цаг гучин минут
        s = Regex("(\\d{1,2}):(\\d{2})").replace(s) {
            val h = it.groupValues[1].toLong(); val m = it.groupValues[2].toLong()
            number(h, true) + " цаг" + if (m > 0) " " + number(m, true) + " минут" else ""
        }
        // Бусад тоо: араас нь үг байвал нэр үгийн өмнөх хэлбэр
        val src = s
        s = Regex("\\d+").replace(src) { m ->
            val v = m.value.toLongOrNull() ?: return@replace m.value
            val next = src.substring(m.range.last + 1).trimStart().firstOrNull()
            val isWord = next != null && (next.lowercaseChar() in 'а'..'я' || next.lowercaseChar() in "өүё")
            number(v, attributive = isWord)
        }
        s = Regex("[A-Za-zÖÜöü][A-Za-zÖÜöü'-]*").replace(s) { latinToCyrillic(it.value) }
        return s.replace("\"", "").replace("«", "").replace("»", "")
    }
}
