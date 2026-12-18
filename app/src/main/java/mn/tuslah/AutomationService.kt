package mn.tuslah

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.Executors

/**
 * Accessibility үйлчилгээ — хүний оронд дэлгэц дээр товч дарж, текст бичих.
 * Messenger, YouTube мэтийн апп дотор ажиллахын тулд энэ эрхийг
 * Тохиргоо → Хүртээмж (Accessibility) → Туслах дээр асаах шаардлагатай.
 *
 * Анхаар: Messenger/YouTube-ийн дэлгэцийн бүтэц шинэчлэлтээр өөрчлөгдөж
 * болох тул товч хайхдаа текст/тайлбарын олон хувилбар ашиглана.
 */
class AutomationService : AccessibilityService() {

    companion object {
        @Volatile var instance: AutomationService? = null
        fun isEnabled(ctx: Context): Boolean {
            val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return s.contains(ctx.packageName + "/")
        }
        const val MESSENGER = "com.facebook.orca"
        const val YOUTUBE = "com.google.android.youtube"
    }

    private val worker = Executors.newSingleThreadExecutor()

    override fun onServiceConnected() { instance = this }
    override fun onDestroy() { instance = null; worker.shutdownNow(); super.onDestroy() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    // ---------------- Ерөнхий үйлдлүүд ----------------

    fun global(action: Int) = performGlobalAction(action)

    fun currentPackage(): String? = rootInActiveWindow?.packageName?.toString()

    /** Дэлгэц дээрх "текст"-тэй товчийг олж дарах. */
    fun clickText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = Text.latin(text)
        var best: AccessibilityNodeInfo? = null
        var bestScore = 0f
        walk(root) { n ->
            val label = (n.text ?: n.contentDescription)?.toString() ?: return@walk
            val l = Text.latin(label)
            if (l.isEmpty()) return@walk
            val s = if (l.contains(target) && target.length >= 3) 0.9f + 0.1f * target.length / l.length
                    else Text.similarity(target, l)
            if (s > bestScore) { bestScore = s; best = n }
        }
        val n = best ?: return false
        if (bestScore < 0.65f) return false
        return click(n)
    }

    /** Идэвхтэй (эсвэл эхний) бичих талбарт текст оруулах. */
    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: findFirst(root) { it.isEditable } ?: return false
        return setText(field, text)
    }

    fun scroll(down: Boolean) {
        val m = resources.displayMetrics
        val x = m.widthPixels / 2f
        val (y1, y2) = if (down) m.heightPixels * 0.75f to m.heightPixels * 0.25f
                       else m.heightPixels * 0.25f to m.heightPixels * 0.75f
        swipe(x, y1, x, y2)
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        val p = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 300)).build(), null, null)
    }

    fun tap(x: Float, y: Float) {
        val p = Path().apply { moveTo(x, y) }
        dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null)
    }

    // ---------------- Messenger ----------------

    /** Messenger нээгээд [name]-д [body] мессеж илгээнэ. cb(амжилттай эсэх, тайлбар) */
    fun messengerSend(name: String, body: String, progress: (String) -> Unit = {}, cb: (Boolean, String) -> Unit) = worker.execute {
        try {
            val launch = packageManager.getLaunchIntentForPackage(MESSENGER)
                ?: return@execute cb(false, "Messenger апп суугаагүй байна")
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            progress("Мессенжер нээж байна.")
            startActivity(launch)
            if (waitFor(8000) { currentPackage() == MESSENGER } == null) return@execute cb(false, "Мессенжер нээгдсэнгүй.")
            Thread.sleep(1500)

            // 1. Хайлтын талбар
            val search = waitFor(5000) { r ->
                findFirst(r) { it.isEditable } ?: findFirst(r) { n -> labelMatches(n, "search", "хайх", "хайлт", "ask meta ai") }
            } ?: return@execute cb(false, "Messenger дээр хайлтын товч олдсонгүй")
            if (!search.isEditable) { click(search); Thread.sleep(1200) }
            val field = waitFor(4000) { r -> r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable } ?: findFirst(r) { it.isEditable } }
                ?: return@execute cb(false, "Хайлтын талбар олдсонгүй")
            // "Болдод" → "Болд" гэх мэт; хамгийн богино хувилбараар хайвал Messenger угтвараар олно
            val variants = Text.nameVariants(name).filter { it.length >= 3 }.ifEmpty { listOf(name) }
            progress("$name-г хайж байна.")
            setText(field, variants.minByOrNull { it.length }!!)
            Thread.sleep(2500)

            // 2. Хайлтын үр дүнгээс хамгийн тохирох нэрийг дарах
            val targets = variants.map { Text.latin(it) }
            val result = waitFor(5000) { r ->
                var best: AccessibilityNodeInfo? = null; var bs = 0f
                walk(r) { n ->
                    if (n.isEditable) return@walk
                    val t = (n.text ?: n.contentDescription)?.toString() ?: return@walk
                    val l = Text.latin(t)
                    val first = l.split(" ").firstOrNull() ?: ""
                    val s = targets.maxOf { target -> maxOf(Text.similarity(target, l), Text.similarity(target, first), if (l.startsWith(target)) 0.85f else 0f) }
                    if (s > bs) { bs = s; best = n }
                }
                if (bs >= 0.7f) best else null
            } ?: return@execute cb(false, "Messenger дээр \"$name\" олдсонгүй")
            click(result)
            Thread.sleep(2500)

            // 3. Мессеж бичих талбар
            val composer = waitFor(6000) { r ->
                findFirst(r) { n -> n.isEditable && labelMatches(n, "message", "мессеж", "aa", "зурвас") }
                    ?: findFirst(r) { it.isEditable }
            } ?: return@execute cb(false, "Мессеж бичих талбар олдсонгүй")
            progress("Мессеж бичиж байна.")
            click(composer)
            Thread.sleep(400)
            setText(composer, body)
            Thread.sleep(800)

            // 4. Илгээх товч
            val send = waitFor(4000) { r -> findFirst(r) { n -> labelMatches(n, "send", "илгээх", "илгээ") } }
                ?: return@execute cb(false, "Илгээх товч олдсонгүй — текст бичигдсэн, та өөрөө илгээнэ үү")
            click(send)
            cb(true, "Илгээлээ. $name руу мессенжерээр мессеж явууллаа.")
        } catch (e: Exception) {
            cb(false, "Алдаа: ${e.message}")
        }
    }

    // ---------------- YouTube ----------------

    /** YouTube хайлтын үр дүнгийн эхний видеог дарна. */
    fun youtubePlayFirst(cb: (Boolean) -> Unit) = worker.execute {
        try {
            if (waitFor(8000) { currentPackage() == YOUTUBE } == null) return@execute cb(false)
            Thread.sleep(2500)
            val h = resources.displayMetrics.heightPixels
            val video = waitFor(6000) { r ->
                // Видеоны тайлбарт ихэвчлэн үргэлжлэх хугацаа бичигдсэн байдаг
                findFirst(r) { n ->
                    val d = n.contentDescription?.toString()?.lowercase() ?: return@findFirst false
                    val b = Rect(); n.getBoundsInScreen(b)
                    b.top > h * 0.1 && Regex("(\\d+\\s*(minute|second|hour|минут|секунд|цаг))|(\\d+:\\d{2})|play video|тоглуулах").containsMatchIn(d)
                } ?: run {
                    // Нөөц: дээд хэсгээс доош байгаа эхний том дарагдах элемент
                    var cand: AccessibilityNodeInfo? = null
                    walk(r) { n ->
                        if (cand != null || !n.isClickable) return@walk
                        val b = Rect(); n.getBoundsInScreen(b)
                        if (b.top > h * 0.12 && b.height() > h * 0.18) cand = n
                    }
                    cand
                }
            } ?: return@execute cb(false)
            click(video)
            cb(true)
        } catch (_: Exception) { cb(false) }
    }

    // ---------------- Туслах функцууд ----------------

    private fun labelMatches(n: AccessibilityNodeInfo, vararg words: String): Boolean {
        val s = listOfNotNull(n.text, n.contentDescription, n.hintText, n.viewIdResourceName)
            .joinToString(" ").lowercase()
        return words.any { s.contains(it) }
    }

    private fun <T> waitFor(timeoutMs: Long, f: (AccessibilityNodeInfo) -> T?): T? {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            rootInActiveWindow?.let { r -> f(r)?.let { return it } }
            Thread.sleep(300)
        }
        return null
    }

    private fun walk(n: AccessibilityNodeInfo?, depth: Int = 0, f: (AccessibilityNodeInfo) -> Unit) {
        if (n == null || depth > 40) return
        f(n)
        for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1, f)
    }

    private fun findFirst(root: AccessibilityNodeInfo, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null
        walk(root) { if (found == null && it.isVisibleToUser && pred(it)) found = it }
        return found
    }

    private fun click(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = n
        while (cur != null) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent
        }
        // Дарагдах эцэг олдохгүй бол дэлгэцийн байрлалаар дарна
        val b = Rect(); n.getBoundsInScreen(b)
        tap(b.exactCenterX(), b.exactCenterY())
        return true
    }

    private fun setText(n: AccessibilityNodeInfo, text: String): Boolean {
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }
}
