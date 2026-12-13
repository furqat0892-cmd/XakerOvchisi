package uz.xakerovchisi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.drawable.Icon
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import java.util.concurrent.atomic.AtomicInteger

/**
 * Josuslik qalqoni — telefondagi haqiqiy hujumlarni (josus/bank troyani/masofadan boshqarish
 * dasturlari) real vaqtda payqaydi:
 *  1) Yangi "Maxsus imkoniyatlar" (Accessibility) xizmati yoqilsa.
 *  2) Yangi ilovaga "Bildirishnomalarni o'qish" ruxsati berilsa (SMS/OTP o'g'irlash belgisi).
 *  3) Ekran O'CHIQ paytda kamera ishga tushsa.
 *  4) Ekran O'CHIQ paytda mikrofon faollashsa (tajribaviy).
 *
 * Bezovta qilmaslik uchun darajalar:
 *  - ishonchli deb belgilangan ilova: jim (faqat jurnal);
 *  - tizim yoki rasmiy do'kondan o'rnatilgan ilova: oddiy bildirishnoma;
 *  - noma'lum manbadan o'rnatilgan ilova: BALAND ALARM.
 */
object SpyWatch {
    private const val PREFS = "spy_watch"
    private const val ACC = "enabled_accessibility_services"
    private const val NL = "enabled_notification_listeners"
    private const val QUIET_MS = 10 * 60_000L
    private const val ACTION_TRUST = "uz.xakerovchisi.TRUST_APP"
    private val STORES = setOf(
        "com.android.vending", "com.sec.android.app.samsungapps",
        "com.xiaomi.mipicks", "com.huawei.appmarket"
    )
    private val nid = AtomicInteger(9500)

    private var started = false
    private var app: Context? = null
    private val handler = Handler(Looper.getMainLooper())
    private var obs: ContentObserver? = null
    private var audioCb: AudioManager.AudioRecordingCallback? = null
    private var camCb: CameraManager.AvailabilityCallback? = null
    private var trustRx: BroadcastReceiver? = null
    private var startedAt = 0L
    private var lastMic = 0L
    private var lastCam = 0L

    @Synchronized
    fun start(ctx: Context) {
        if (started) return
        started = true
        val a = ctx.applicationContext
        app = a
        startedAt = System.currentTimeMillis()
        checkSettings(a)
        try {
            val o = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    checkSettings(a)
                }
            }
            a.contentResolver.registerContentObserver(Settings.Secure.getUriFor(ACC), false, o)
            a.contentResolver.registerContentObserver(Settings.Secure.getUriFor(NL), false, o)
            obs = o
        } catch (e: Exception) {
        }
        try {
            val am = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val cb = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                    val n = configs?.size ?: 0
                    if (n > 0) onMicActive(a, n)
                }
            }
            am.registerAudioRecordingCallback(cb, handler)
            audioCb = cb
        } catch (e: Exception) {
        }
        try {
            val cm = a.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cb = object : CameraManager.AvailabilityCallback() {
                override fun onCameraUnavailable(cameraId: String) {
                    onCameraBusy(a, cameraId)
                }
            }
            cm.registerAvailabilityCallback(cb, handler)
            camCb = cb
        } catch (e: Exception) {
        }
        try {
            val rx = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val pkg = intent.getStringExtra("pkg") ?: return
                    trust(context, pkg)
                    try {
                        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                            .cancel(intent.getIntExtra("nid", 0))
                    } catch (e: Exception) {
                    }
                    EventLog.add(context, "Josuslik", 1, "$pkg ishonchli ilova deb belgilandi")
                }
            }
            val f = IntentFilter(ACTION_TRUST)
            if (Build.VERSION.SDK_INT >= 33) {
                a.registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED)
            } else {
                a.registerReceiver(rx, f)
            }
            trustRx = rx
        } catch (e: Exception) {
        }
    }

    @Synchronized
    fun stop() {
        val a = app
        if (a != null) {
            try {
                obs?.let { a.contentResolver.unregisterContentObserver(it) }
            } catch (e: Exception) {
            }
            try {
                audioCb?.let {
                    (a.getSystemService(Context.AUDIO_SERVICE) as AudioManager).unregisterAudioRecordingCallback(it)
                }
            } catch (e: Exception) {
            }
            try {
                camCb?.let {
                    (a.getSystemService(Context.CAMERA_SERVICE) as CameraManager).unregisterAvailabilityCallback(it)
                }
            } catch (e: Exception) {
            }
            try {
                trustRx?.let { a.unregisterReceiver(it) }
            } catch (e: Exception) {
            }
        }
        obs = null
        audioCb = null
        camCb = null
        trustRx = null
        started = false
    }

    // ------------------------------------------------------------ ishonchli ilovalar

    private fun prefs(a: Context) = a.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun trust(a: Context, pkg: String) {
        val sp = prefs(a)
        val s = HashSet<String>(sp.getStringSet("trusted", null) ?: emptySet())
        s.add(pkg)
        sp.edit().putStringSet("trusted", s).apply()
    }

    fun trusted(a: Context): Set<String> =
        HashSet<String>(prefs(a).getStringSet("trusted", null) ?: emptySet())

    @Suppress("DEPRECATION")
    private fun installer(pm: PackageManager, pkg: String): String? {
        return if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(pkg).installingPackageName
        } else {
            pm.getInstallerPackageName(pkg)
        }
    }

    /** Tizim ilovasi yoki rasmiy do'kondan o'rnatilgan bo'lsa true. */
    private fun known(a: Context, pkg: String): Boolean {
        return try {
            val pm = a.packageManager
            val ai = pm.getApplicationInfo(pkg, 0)
            val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val inst = installer(pm, pkg)
            system || (inst != null && inst in STORES)
        } catch (e: Exception) {
            false
        }
    }

    private fun screenOn(a: Context): Boolean {
        return try {
            (a.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
        } catch (e: Exception) {
            true
        }
    }

    // ------------------------------------------------------------ sozlamalar o'zgarishi

    private fun checkSettings(a: Context) {
        try {
            diff(a, ACC, "acc", "Maxsus imkoniyatlar (Accessibility) xizmati YOQILDI", true)
            diff(a, NL, "nl", "Bildirishnomalarni o'qish ruxsati BERILDI", false)
        } catch (e: Exception) {
        }
    }

    private fun diff(a: Context, key: String, pref: String, title: String, screenControl: Boolean) {
        val raw: String = (try {
            Settings.Secure.getString(a.contentResolver, key)
        } catch (e: Exception) {
            null
        }) ?: ""
        val now = raw.split(":")
            .mapNotNull { ComponentName.unflattenFromString(it)?.packageName }
            .filter { it != a.packageName }
            .toSet()
        val sp = prefs(a)
        val old = sp.getStringSet(pref, null)
        sp.edit().putStringSet(pref, HashSet<String>(now)).apply()
        if (old == null) return // birinchi marta: faqat boshlang'ich holat yoziladi
        val trustedSet = trusted(a)
        for (pkg in now) {
            if (old.contains(pkg)) continue
            val label = try {
                a.packageManager.getApplicationLabel(a.packageManager.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) {
                pkg
            }
            if (trustedSet.contains(pkg)) {
                EventLog.add(a, "Josuslik", 1, "$label ($pkg): $title (ishonchli ilova)")
                continue
            }
            val loud = !known(a, pkg)
            val why = if (screenControl) {
                "Bu ruxsat ilovaga ekraningizni o'qish va sizning nomingizdan bosish imkonini beradi."
            } else {
                "Bu ruxsat ilovaga barcha bildirishnomalarni, shu jumladan SMS va bank kodlarini o'qish imkonini beradi."
            }
            val tail = if (loud) {
                "Bu ilova rasmiy do'kondan o'rnatilmagan! Agar buni o'zingiz qilmagan bo'lsangiz — " +
                    "ilovani darhol o'chiring va ruxsatni qaytarib oling. O'zingizniki bo'lsa — " +
                    "\"Ishonchli ilova\" tugmasini bosing."
            } else {
                "Bu tizim yoki rasmiy do'kondagi ilova. O'zingiz yoqqan bo'lsangiz, e'tibor bermang."
            }
            notify(a, title, "$label ($pkg)\n$why\n$tail", pkg, loud)
        }
    }

    private fun ensureUrgentChannel(nm: NotificationManager) {
        if (nm.getNotificationChannel(ThreatWatch.CH_URGENT) != null) return
        val ch = NotificationChannel(
            ThreatWatch.CH_URGENT, "Zudlik bilan xavf (baland signal)", NotificationManager.IMPORTANCE_HIGH
        )
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        ch.setSound(uri, attrs)
        ch.enableVibration(true)
        ch.vibrationPattern = longArrayOf(0, 600, 300, 600, 300, 600)
        nm.createNotificationChannel(ch)
    }

    private fun notify(a: Context, title: String, text: String, pkg: String, loud: Boolean) {
        val prefix = if (loud) "🚨 " else ""
        EventLog.add(a, "Josuslik", if (loud) 3 else 2, "$prefix$title\n$text")
        try {
            val nm = a.getSystemService(NotificationManager::class.java)
            Alerts.ensureChannels(a)
            if (loud) ensureUrgentChannel(nm)
            val id = nid.incrementAndGet()
            val open = PendingIntent.getActivity(
                a, 0, Intent(a, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            val ti = Intent(ACTION_TRUST).setPackage(a.packageName).putExtra("pkg", pkg).putExtra("nid", id)
            val tpi = PendingIntent.getBroadcast(
                a, id, ti, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val act = Notification.Action.Builder(
                Icon.createWithResource(a, android.R.drawable.ic_menu_add), "Ishonchli ilova", tpi
            ).build()
            val b = Notification.Builder(a, if (loud) ThreatWatch.CH_URGENT else Alerts.CH_ALERT)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("$prefix$title")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .addAction(act)
                .setAutoCancel(true)
            if (loud) b.setCategory(Notification.CATEGORY_ALARM)
            nm.notify(id, b.build())
        } catch (e: Exception) {
        }
        Alerts.sendTelegram(a, (if (loud) "🚨 " else "⚠️ ") + title + "\n" + text, null)
    }

    // ------------------------------------------------------------ kamera va mikrofon

    private fun onCameraBusy(a: Context, id: String) {
        val now = System.currentTimeMillis()
        if (now - startedAt < 3000) return // ro'yxatdan o'tish paytidagi boshlang'ich holat
        if (screenOn(a)) return
        if (now - lastCam < QUIET_MS) return
        lastCam = now
        Alerts.raise(
            a, "Josuslik", 3,
            "Telefon ekrani o'chiq paytda kamera (ID $id) ishga tushdi. Agar bu o'zingizning dasturingiz " +
                "(video yozish va h.k.) bo'lmasa — shubhali. Ilovalar bo'limini tekshiring."
        )
    }

    private fun onMicActive(a: Context, n: Int) {
        val now = System.currentTimeMillis()
        if (now - startedAt < 3000) return
        if (screenOn(a)) return
        if (now - lastMic < QUIET_MS) return
        lastMic = now
        Alerts.raise(
            a, "Josuslik", 2,
            "Ekran o'chiq paytda mikrofon faollashdi ($n ta yozuv). Agar qo'ng'iroq, ovozli yordamchi " +
                "yoki diktofon bo'lmagan bo'lsa — bu shubhali."
        )
    }
}
