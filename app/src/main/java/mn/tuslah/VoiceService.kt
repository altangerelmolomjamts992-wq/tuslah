package mn.tuslah

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Арын дэвсгэрт тасралтгүй сонсох үйлчилгээ.
 *
 * Урсгал:
 *  1. Микрофоноос нэг өгүүлбэр барина (AudioCapture).
 *  2. Эзний дуу мөн эсэхийг шалгана (VoicePrint). Биш бол үл тооно.
 *  3. Текст болгоно (Recognizer). "Туслах ..." гэж эхэлсэн бол командад тооцно.
 *  4. CommandRouter гүйцэтгэнэ.
 */
class VoiceService : Service() {

    companion object {
        const val ACTION_LISTEN_ONCE = "mn.tuslah.LISTEN_ONCE"
        const val ACTION_STOP = "mn.tuslah.STOP"
        private const val CHANNEL = "tuslah"
        @Volatile var running = false
        /** Апп-ын дэлгэц рүү мэдээлэл дамжуулах */
        @Volatile var log: ((String) -> Unit)? = null
        val WAKE_WORDS = listOf("туслах", "туслаа", "тусла", "туслагч", "tuslah", "hey туслах")

        fun start(ctx: Context, listenOnce: Boolean = false) {
            val i = Intent(ctx, VoiceService::class.java)
            if (listenOnce) i.action = ACTION_LISTEN_ONCE
            ctx.startForegroundService(i)
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var speaker: Speaker
    private lateinit var recognizer: Recognizer
    private lateinit var router: CommandRouter
    private val capture = AudioCapture()
    private var thread: Thread? = null
    @Volatile private var armedUntil = 0L      // энэ хугацаа хүртэл "Туслах" гэж хэлэх шаардлагагүй
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        speaker = Speaker(this)
        speaker.onSay = { post("🤖 $it") }
        recognizer = Recognizer(this)
        router = CommandRouter(this, speaker)
        router.onStopRequested = { stopSelf() }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Туслах сонсож байна", NotificationManager.IMPORTANCE_LOW))
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tuslah:listen").apply { setReferenceCounted(false) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val n = notification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)
        if (intent?.action == ACTION_LISTEN_ONCE) {
            if (thread != null) speaker.say("Юу хийх вэ?") { armedUntil = System.currentTimeMillis() + 8000 }
            else armedUntil = System.currentTimeMillis() + 15000
        }
        if (thread == null) {
            running = true
            wakeLock?.acquire()
            thread = Thread(::loop, "tuslah-listen").also { it.start() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        capture.stop()
        thread?.interrupt()
        thread = null
        recognizer.destroy()
        speaker.shutdown()
        wakeLock?.release()
        post("⏹ Сонсохоо зогслоо")
        super.onDestroy()
    }

    private fun prefs() = getSharedPreferences("settings", 0)
    private val requireWake get() = prefs().getBoolean("wake", true)

    private fun loop() {
        post("👂 Сонсож байна… \"Туслах, …\" гэж эхлүүлнэ үү")
        speaker.say(if (requireWake) "Сайн байна уу! Би сонсож байна. Туслах гэж дуудаад хэлээрэй." else "Сайн байна уу! Би сонсож байна.")
        while (running) {
            try {
                // Өөрийнхөө ярианы дууг сонсохгүйн тулд TTS дуустал хүлээнэ
                while (running && speaker.isSpeaking) Thread.sleep(150)
                val pcm = capture.captureUtterance() ?: continue
                if (!running) break

                // ---- Дуу хоолойгоор таних ----
                val (owner, score) = VoicePrint.verify(this, pcm)
                if (!owner) {
                    post("🚫 Танихгүй дуу (оноо %.2f < %.2f)".format(score, VoicePrint.threshold(this)))
                    continue
                }

                // ---- Текст болгох ----
                var results: List<String>? = null
                if (recognizer.canInjectAudio) results = recognizeBlocking { cb -> recognizer.transcribe(pcm, cb) }

                if (results == null) {
                    // Android 12 ба түүнээс доош: эзний дууг танисны дараа "дохио" өгөөд командыг шууд сонсоно
                    speaker.beep()
                    post("🎙 Командаа хэлнэ үү…")
                    results = recognizeBlocking { cb -> recognizer.listenLive(cb) }
                    if (results.isNullOrEmpty()) continue
                    dispatch(results, alreadyArmed = true)
                } else {
                    dispatch(results, alreadyArmed = false)
                }
            } catch (_: InterruptedException) {
                break
            } catch (e: Exception) {
                post("⚠️ ${e.message}")
                Thread.sleep(500)
            }
        }
    }

    private fun dispatch(results: List<String>, alreadyArmed: Boolean) {
        if (results.isEmpty()) return
        val text = results[0].trim()
        post("🗣 $text")
        val lower = Text.norm(text)
        val wake = WAKE_WORDS.firstOrNull { lower.startsWith(it) }
        val armed = alreadyArmed || System.currentTimeMillis() < armedUntil || router.awaitingConfirmation || !requireWake

        val command: List<String> = when {
            wake != null -> results.map { r -> Text.norm(r).removePrefix(wake).trim() }
            armed -> results
            else -> return     // "Туслах" гэж хэлээгүй энгийн яриа — үл тооно
        }
        if (command[0].isBlank()) {          // Зөвхөн "Туслах" гэсэн → асуугаад дараагийн өгүүлбэрийг сонсоно
            speaker.say(listOf("Юу хийх вэ?", "Би сонсож байна.", "Тийм ээ, хэлээрэй.").random()) {
                armedUntil = System.currentTimeMillis() + 8000
            }
            return
        }
        armedUntil = 0
        main.post { router.handle(command) }
        Thread.sleep(400)
    }

    private fun recognizeBlocking(start: ((List<String>?) -> Unit) -> Unit): List<String>? {
        val latch = CountDownLatch(1)
        var out: List<String>? = null
        start { r -> out = r; latch.countDown() }
        latch.await(20, TimeUnit.SECONDS)
        return out
    }

    private fun post(s: String) = main.post { log?.invoke(s) }

    private fun notification(): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val listen = PendingIntent.getService(this, 1,
            Intent(this, VoiceService::class.java).setAction(ACTION_LISTEN_ONCE), flags)
        val stop = PendingIntent.getService(this, 2,
            Intent(this, VoiceService::class.java).setAction(ACTION_STOP), flags)
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("Туслах сонсож байна")
            .setContentText("\"Туслах, ...\" гэж хэлж командаа өгнө үү")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "🎙 Сонсох", listen).build())
            .addAction(Notification.Action.Builder(null, "Зогсоох", stop).build())
            .build()
    }
}
