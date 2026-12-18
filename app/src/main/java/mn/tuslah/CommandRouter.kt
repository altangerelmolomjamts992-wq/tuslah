package mn.tuslah

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.SmsManager
import java.util.Calendar

/**
 * Танигдсан текстийг тайлбарлаж, үйлдэл болгон хөрвүүлнэ.
 * Мессеж илгээх зэрэг эргэлт буцалтгүй үйлдлийг "Тийм" гэж батлуулсны дараа хийнэ.
 */
class CommandRouter(private val ctx: Context, private val speaker: Speaker) {

    /** Баталгаажуулалт хүлээж буй үйлдэл */
    private var pending: (() -> Unit)? = null
    /** Асуулт асуугаад хариуг хүлээж буй үед (жишээ: "Хэн рүү залгах вэ?") */
    private var pendingSlot: ((String) -> Unit)? = null
    val awaitingConfirmation get() = pending != null || pendingSlot != null

    private fun ask(question: String, onAnswer: (String) -> Unit) {
        pendingSlot = onAnswer
        speaker.say(question)
    }

    /** Сонсохоо зогсоох хүсэлт ирэхэд */
    var onStopRequested: (() -> Unit)? = null

    private val yes = listOf("тийм", "за", "зөв", "илгээ", "явуул", "залга", "yes", "ok", "окей", "болно", "тиймээ")
    private val no = listOf("үгүй", "болих", "боль", "цуцал", "хэрэггүй", "no", "битгий")

    fun handle(rawAlternatives: List<String>) {
        val raw = rawAlternatives.firstOrNull() ?: return
        val t = Text.norm(raw)
        val words = t.split(" ")

        // ---- Баталгаажуулалт ----
        pending?.let { action ->
            pending = null
            when {
                words.any { w -> no.any { w.startsWith(it) } } -> speaker.say("За, цуцаллаа")
                words.any { w -> yes.any { w.startsWith(it) } } -> action()
                else -> speaker.say("Тийм эсвэл үгүй гэж хэлээгүй тул цуцаллаа")
            }
            return
        }
        pendingSlot?.let { slot ->
            pendingSlot = null
            if (words.size <= 2 && words.any { w -> no.any { w.startsWith(it) } }) speaker.say("За, болилоо")
            else slot(t)
            return
        }

        fun has(vararg k: String) = k.any { t.contains(it) }
        // Энгийн ярианы хариуг зөвхөн үйлдлийн түлхүүр үг байхгүй үед өгнө
        val chat = !has("мессеж", "мэссэж", "бич", "залга", "мессенжер", "messenger", "явуул", "илгээ", "смс", "sms")

        when {
            has("сонсохоо боль", "унтраарай туслах", "туслах унт", "stop listening") -> {
                speaker.say("За, би одоо амарлаа. Дахиад хэрэгтэй бол намайг асаагаарай") { onStopRequested?.invoke() }
            }
            // ---- Энгийн яриа ----
            chat && words.size <= 4 && has("сайн байна уу", "сайн уу", "мэнд", "hello", "hi ") ->
                speaker.say(listOf("Сайн, сайн байна уу! Танд юугаар туслах вэ?", "Сайн байна уу! Би сонсож байна, юу хийх вэ?").random())
            chat && has("сонин юу байна", "юу байна", "яаж байна", "сайн байна уу чи") ->
                speaker.say("Сайн байна, баярлалаа. Таны тушаалыг хүлээж байна. Та сайн байна уу?")
            chat && has("баярлалаа", "гайгүй", "thanks", "thank you") && words.size <= 4 ->
                speaker.say(listOf("Зүгээр ээ, үргэлж туслахад бэлэн.", "Зүгээр, зүгээр. Өөр юу хийх вэ?").random())
            has("чи хэн", "та хэн", "нэр чинь", "чиний нэр") ->
                speaker.say("Би таны Туслах. Залгах, мессеж бичих, Мессенжер, Ютүб, апп нээх зэргийг таны дуугаар хийж өгнө.")
            has("юу хийж чадах", "юу чаддаг", "тусламж", "help") ->
                speaker.say("Би залгаж, мессеж бичиж, Мессенжерээр захидал илгээж, Ютүбээс дуу тавьж, апп нээж, цаг, огноо хэлж чадна. Жишээ нь: Болд руу залга гэж хэлээрэй.")
            // ---- Ирсэн дуудлага ----
            has("утсаа ав", "утас ав", "дуудлага ав", "хариул", "answer") -> answerCall()
            has("утсаа тасла", "тасла", "дуудлага дуусга", "салга", "hang up") -> endCall()

            // ---- Messenger ----
            has("мессенжер", "messenger", "фэйсбүүк", "фейсбүүк", "facebook", "мэссэнжэр", "месенжер") -> messenger(t)

            // ---- SMS ----
            has("мессеж", "мэссэж", "месеж", "смс", "sms", "зурвас", "message") -> sms(t)

            // ---- Дуудлага ----
            has("залга", "call ", "дуудлага хий", "ярих") -> call(t)

            // ---- Дууны түвшин (YouTube-ээс өмнө шалгана) ----
            has("чангал", "дууг нэм", "дуу нэм", "volume up") -> volume(true)
            has("багасга", "намсга", "дуу бага", "volume down") -> volume(false)
            has("дууг хаа", "дуугүй", "mute") -> volume(null)

            // ---- YouTube ----
            has("ютүб", "ютуб", "youtube", "you tube") ||
                (has("дуу", "клип", "видео", "song", "music") && has("тавь", "тоглуул", "асаа", "play", "сонсо")) -> youtube(t)

            // ---- Цаг, сэрүүлэг, батарей ----
            has("сэрүүлэг", "alarm") -> alarm(t)
            has("хэдэн цаг", "цаг хэд", "what time", "цаг хэлээч", "цаг болж") -> speaker.say(MnSpeech.timeNow())
            has("хэдэн сар", "хэдний өдөр", "хэдэн өдөр", "огноо", "ямар гараг", "хэдэн гараг", "өнөөдөр хэд") ->
                speaker.say(MnSpeech.dateToday())
            has("цэнэг", "батарей", "battery") -> {
                val bm = ctx.getSystemService(BatteryManager::class.java)
                speaker.say("Утасны цэнэг ${bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)} хувьтай байна.")
            }

            // ---- Гэрэл ----
            has("гэрэл", "фонар", "flashlight") -> torch(!has("унтраа", "off"))

            // ---- Wi-Fi / Bluetooth ----
            has("wifi", "вайфай", "wi-fi", "интернет") -> launch(
                if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                else Intent(Settings.ACTION_WIFI_SETTINGS))
            has("bluetooth", "блютүүз", "блютуз") -> launch(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

            // ---- Дэлгэцийн удирдлага (Accessibility) ----
            has("буцах", "буцаад", "буц", "back") && words.size <= 3 -> global(AccessibilityService.GLOBAL_ACTION_BACK)
            has("нүүр хуудас", "гэр", "home", "үндсэн дэлгэц") && words.size <= 3 -> global(AccessibilityService.GLOBAL_ACTION_HOME)
            has("сүүлийн апп", "recent") -> global(AccessibilityService.GLOBAL_ACTION_RECENTS)
            has("мэдэгдэл", "notification") -> global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            has("дэлгэцийн зураг", "скриншот", "screenshot") && Build.VERSION.SDK_INT >= 28 ->
                global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            has("доош", "down") && has("гүйлгэ", "scroll", "доош") && words.size <= 3 -> automation { it.scroll(true) }
            has("дээш", "up") && has("гүйлгэ", "scroll", "дээш") && words.size <= 3 -> automation { it.scroll(false) }
            words.last() in listOf("дар", "дараарай", "click", "tap") && words.size >= 2 -> {
                val label = words.dropLast(1).joinToString(" ").removeSuffix(" товч").removeSuffix(" товчийг")
                automation { a -> if (!a.clickText(label)) speaker.say("\"$label\" дэлгэц дээр олдсонгүй") }
            }
            words.first() in listOf("бич", "бичээрэй", "type") && words.size >= 2 -> {
                val text = raw.trim().split(Regex("\\s+"), 2)[1]
                automation { a -> if (!a.typeText(text)) speaker.say("Бичих талбар олдсонгүй") }
            }

            // ---- Апп нээх ----
            has("нээ", "нээгээрэй", "open", "асаа", "ороорой") -> openApp(t)

            // ---- Хайлт ----
            has("хайгаад", "хай", "search", "google") -> {
                val q = strip(t, "google", "гүүгл", "хайгаад", "хайж", "хай", "өгөөч", "search", "өг")
                launch(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q))
            }

            else -> speaker.say(listOf(
                "Уучлаарай, сайн ойлгосонгүй. Дахиад нэг хэлээч.",
                "Уучлаарай, үүнийг хийж сураагүй байна. Өөрөөр хэлж үзээч."
            ).random())
        }
    }

    // =================== Үйлдлүүд ===================

    @SuppressLint("MissingPermission")
    private fun call(t: String) {
        val name = strip(t, "залгаарай", "залгаад", "залга", "дуудлага", "хий", "call", "руу", "рүү", "луу", "лүү", "утсаар", "ярих", "өгөөч", "өг")
        if (name.isBlank()) { ask("Хэн рүү залгах вэ?") { call("$it руу залга") }; return }
        val digits = name.replace(Regex("[^0-9+]"), "")
        val (who, number) = if (digits.length >= 4) digits to digits else {
            val c = Contacts.find(ctx, name)?.first ?: run {
                ask("$name гэдэг хүн утсанд олдсонгүй. Өөр нэрээр хэлж үзэх үү?") { call("$it руу залга") }; return
            }
            c.name to c.number
        }
        if (!granted(Manifest.permission.CALL_PHONE)) { speaker.say("Залгах зөвшөөрөл өгөөгүй байна"); return }
        speaker.say("За, $who руу залгаж байна.") {
            launch(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number))))
        }
    }

    private val msgKeywords = listOf(
        "мессенжер", "messenger", "мэссэнжэр", "месенжер", "фэйсбүүк", "фейсбүүк", "facebook",
        "мессеж", "мэссэж", "месеж", "смс", "sms", "зурвас", "message",
        "бич", "явуул", "илгээ", "send", "гэж", "-ээр", "ээр", "аар", "оор"
    )

    /** "Болдод сайн уу гэж мессеж бич" / "Болд руу мессеж бич сайн уу" → (Болдод, сайн уу) */
    private fun parseMessage(t: String): Pair<String, String>? {
        val r = t.split(" ").filter { w -> w.isNotBlank() && msgKeywords.none { k -> w == k || (k.length > 3 && w.startsWith(k)) } }
            .toMutableList()
        if (r.isEmpty()) return null
        val i = r.indexOfFirst { it in listOf("руу", "рүү", "луу", "лүү") }
        val name: String
        if (i > 0) { name = r[i - 1]; r.removeAt(i); r.removeAt(i - 1) }
        else { name = r.removeAt(0) }
        return name to r.joinToString(" ")
    }

    private fun sms(t: String) {
        val (name, body) = parseMessage(t) ?: run { ask("Хэнд мессеж бичих вэ?") { sms("$it руу мессеж бич") }; return }
        if (body.isBlank()) { ask("$name руу юу гэж бичих вэ?") { sms("$name руу мессеж бич $it") }; return }
        val c = Contacts.find(ctx, name)?.first ?: run { speaker.say("$name гэдэг хүн утсанд олдсонгүй."); return }
        if (!granted(Manifest.permission.SEND_SMS)) { speaker.say("SMS илгээх зөвшөөрөл өгөөгүй байна"); return }
        pending = {
            try {
                val sm = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
                sm.sendMultipartTextMessage(c.number, null, sm.divideMessage(body), null, null)
                speaker.say("Илгээлээ. ${c.name} руу мессеж явууллаа.")
            } catch (e: Exception) { speaker.say("Уучлаарай, мессеж илгээж чадсангүй.") }
        }
        speaker.say("${c.name} руу: $body. Гэж илгээх үү? Тийм эсвэл үгүй гэж хэлээрэй.")
    }

    private fun messenger(t: String) {
        val (name, body) = parseMessage(t) ?: run { ask("Мессенжерээр хэнд бичих вэ?") { messenger("мессенжерээр $it руу") }; return }
        if (body.isBlank()) { ask("$name руу юу гэж бичих вэ?") { messenger("мессенжерээр $name руу $it") }; return }
        if (AutomationService.instance == null) { needAccessibility(); return }
        pending = {
            AutomationService.instance?.messengerSend(name, body,
                progress = { step -> speaker.say(step) }) { _, msg -> speaker.say(msg) }
                ?: needAccessibility()
        }
        speaker.say("Мессенжерээр $name руу: $body. Гэж илгээх үү?")
    }

    private fun youtube(t: String) {
        val q = strip(t, "ютүб", "ютуб", "youtube", "you tube", "дээрээс", "дээр", "-ээс", "ороод", "орж",
            "тавиад", "тавьж", "тавь", "тоглуулаад", "тоглуулж", "тоглуул", "асаагаад", "асаа", "сонсгоод", "өгөөч", "өг", "play",
            "дууг", "дуу", "клипийг", "клип", "видеог", "видео", "нээгээд", "нээ")
        val yt = ctx.packageManager.getLaunchIntentForPackage(AutomationService.YOUTUBE) != null
        if (q.isBlank()) {
            if (yt) launch(ctx.packageManager.getLaunchIntentForPackage(AutomationService.YOUTUBE)!!) else launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://youtube.com")))
            return
        }
        speaker.say("За, Ютүбээс $q хайж байна.")
        if (yt) {
            launch(Intent(Intent.ACTION_SEARCH).setPackage(AutomationService.YOUTUBE).putExtra(SearchManager.QUERY, q))
            AutomationService.instance?.youtubePlayFirst { ok ->
                if (ok) speaker.say("Тоглуулж байна. Сайхан сонсоорой!")
                else speaker.say("Видеог өөрөө эхлүүлж чадсангүй, жагсаалтаас сонгоорой.")
            }
        } else {
            launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))))
        }
    }

    private fun openApp(t: String) {
        val name = strip(t, "нээгээрэй", "нээгээд", "нээ", "open", "асаагаарай", "асаа", "ороорой", "апп", "аппыг", "програм", "програмыг", "өгөөч", "өг")
        if (name.isBlank()) { ask("Ямар апп нээх вэ?") { openApp("$it нээ") }; return }
        val pm = ctx.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val target = Text.latin(name)
        val best = apps.maxByOrNull { ri ->
            val l = Text.latin(ri.loadLabel(pm).toString())
            maxOf(Text.similarity(target, l), if (l.contains(target) || target.contains(l)) 0.8f else 0f)
        }
        val score = best?.let { val l = Text.latin(it.loadLabel(pm).toString()); maxOf(Text.similarity(target, l), if (l.contains(target) || target.contains(l)) 0.8f else 0f) } ?: 0f
        if (best == null || score < 0.55f) { speaker.say("$name гэдэг апп утсанд олдсонгүй."); return }
        speaker.say("${best.loadLabel(pm)} нээж байна.")
        launch(pm.getLaunchIntentForPackage(best.activityInfo.packageName) ?: return)
    }

    private fun alarm(t: String) {
        val nums = Regex("\\d+").findAll(t).map { it.value.toInt() }.toList()
        if (nums.isEmpty()) { ask("Хэдэн цагт сэрүүлэг тавих вэ?") { alarm("сэрүүлэг $it") }; return }
        var h = nums[0]; val m = nums.getOrElse(1) { 0 }
        if (has(t, "орой", "үдээс хойш", "pm") && h < 12) h += 12
        launch(Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
        speaker.say("За, " + MnSpeech.number(h.toLong(), true) + " цаг" + (if (m > 0) " " + MnSpeech.number(m.toLong(), true) + " минут" else "") + "т сэрүүлэг тавилаа.")
    }

    private fun torch(on: Boolean) {
        try {
            val cm = ctx.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.first { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            cm.setTorchMode(id, on)
            speaker.say(if (on) "Гэрлийг асаалаа." else "Гэрлийг унтраалаа.")
        } catch (e: Exception) { speaker.say("Гэрэл удирдаж чадсангүй") }
    }

    private fun volume(up: Boolean?) {
        val am = ctx.getSystemService(AudioManager::class.java)
        when (up) {
            true -> { repeat(3) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI) }; speaker.say("Дууг чангаллаа.") }
            false -> { repeat(3) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI) }; speaker.say("Дууг багасгалаа.") }
            null -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
        }
    }

    @SuppressLint("MissingPermission")
    private fun answerCall() {
        if (!granted(Manifest.permission.ANSWER_PHONE_CALLS)) { speaker.say("Дуудлага авах зөвшөөрөл алга"); return }
        ctx.getSystemService(TelecomManager::class.java).acceptRingingCall()
    }

    @SuppressLint("MissingPermission")
    private fun endCall() {
        if (Build.VERSION.SDK_INT >= 28 && granted(Manifest.permission.ANSWER_PHONE_CALLS)) {
            ctx.getSystemService(TelecomManager::class.java).endCall()
        } else speaker.say("Дуудлага таслах боломжгүй")
    }

    // =================== Туслах ===================

    private fun has(t: String, vararg k: String) = k.any { t.contains(it) }

    /** Түлхүүр үгсийг хасаад үлдсэн хэсгийг буцаана. */
    private fun strip(t: String, vararg words: String): String {
        var s = " $t "
        for (w in words.sortedByDescending { it.length }) s = s.replace(" $w ", " ")
        return s.replace(Regex("\\s+"), " ").trim()
    }

    private fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun global(action: Int) {
        val a = AutomationService.instance ?: return needAccessibility()
        a.global(action)
    }

    private fun automation(f: (AutomationService) -> Unit) {
        val a = AutomationService.instance ?: return needAccessibility()
        f(a)
    }

    private fun needAccessibility() =
        speaker.say("Энэ үйлдэлд хүртээмжийн эрх хэрэгтэй. Туслах аппыг нээж эрхийг асаагаарай.")

    /**
     * Activity нээх. Android 10+ нь арын үйлчилгээнээс апп нээхийг хязгаарладаг тул
     * идэвхтэй Accessibility үйлчилгээгээр дамжуулан нээнэ (системийн зөвшөөрөгдсөн зам).
     */
    fun launch(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val c: Context = AutomationService.instance ?: ctx
        try { c.startActivity(intent) } catch (e: Exception) { speaker.say("Нээж чадсангүй") }
    }
}
