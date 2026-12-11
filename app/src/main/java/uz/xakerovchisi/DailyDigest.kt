package uz.xakerovchisi

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Kunlik xulosa: har kuni ertalab (HOUR dan keyin, kuniga bir marta) oxirgi 24 soat ichidagi
 * hodisalarning qisqa hisobotini Telegram'ga va bildirishnomaga yuboradi. Tuzoq yoqilgan
 * paytda ishlaydi. Agar tuzoq soat HOUR dan keyin yoqilsa, shu kunlik xulosa darhol yuboriladi.
 */
object DailyDigest {
    private const val HOUR = 8 // xulosa yuboriladigan soat (0-23)
    private const val PREFS = "digest"
    private const val KEY_LAST = "last_day"

    @Volatile
    private var running = false

    @Volatile
    private var worker: Thread? = null

    fun start(ctx: Context) {
        if (running) return
        running = true
        val app = ctx.applicationContext
        worker = thread(isDaemon = true) {
            while (running) {
                try {
                    tick(app)
                } catch (e: Exception) {
                }
                try {
                    Thread.sleep(60_000)
                } catch (e: InterruptedException) {
                    break
                }
            }
        }
    }

    fun stop() {
        running = false
        worker?.interrupt()
        worker = null
    }

    private fun tick(app: Context) {
        if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < HOUR) return
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getString(KEY_LAST, "") == day) return
        p.edit().putString(KEY_LAST, day).apply() // avval belgilaymiz — ikki marta yuborilmasin
        send(app, build(app))
    }

    fun build(app: Context): String {
        val since = System.currentTimeMillis() - 24L * 3600 * 1000
        val events = EventLog.all(app).filter { it.time >= since }
        val trap = events.filter { it.type == "Tuzoq" && it.severity >= 3 && it.text.contains("ulanish urinishi") }
        val urgent = events.count { it.text.startsWith("🚨") }
        val others = events.filter { it !in trap && !it.text.startsWith("🚨") && it.severity >= 2 }

        val ipRe = Regex("ga ulanish urinishi: (\\S+)")
        val portRe = Regex("Port (\\d+) \\(([^)]*)\\)")
        val ips = HashMap<String, Int>()
        val ports = HashMap<String, Int>()
        for (e in trap) {
            ipRe.find(e.text)?.let {
                val k = it.groupValues[1]
                ips[k] = (ips[k] ?: 0) + 1
            }
            portRe.find(e.text)?.let {
                val k = it.groupValues[1] + " (" + it.groupValues[2] + ")"
                ports[k] = (ports[k] ?: 0) + 1
            }
        }

        val sb = StringBuilder("📊 CyberGuard kunlik xulosa\n")
        if (trap.isEmpty() && others.isEmpty() && urgent == 0) {
            sb.append("✅ Oxirgi 24 soatda xavfli hodisa bo'lmadi.")
        } else {
            sb.append("Oxirgi 24 soat:\n")
            sb.append("• Tuzoq urinishlari: ${trap.size} (${ips.size} ta alohida IP)\n")
            ips.maxByOrNull { it.value }?.let { sb.append("• Eng faol IP: ${it.key} (${it.value} marta)\n") }
            ports.maxByOrNull { it.value }?.let { sb.append("• Eng ko'p nishonga olingan port: ${it.key} — ${it.value} marta\n") }
            if (urgent > 0) sb.append("• 🚨 Zudlik bilan ogohlantirishlar: $urgent ta\n")
            if (others.isNotEmpty()) {
                val by = others.groupBy { it.type }.map { "${it.key} ${it.value.size}" }
                sb.append("• Boshqa ogohlantirishlar: ${by.joinToString(", ")}\n")
            }
        }

        val danger = AttackerStats.all(app).count { it.second >= AttackerStats.DANGER_THRESHOLD }
        if (danger > 0) sb.append("\nXAVFLI IP'lar (jami): $danger ta")
        val creds = Trap.topCreds(app, 3)
        if (creds.isNotEmpty()) {
            sb.append("\nEng ko'p urinilgan login/parol (jami): ")
            sb.append(creds.joinToString(", ") { "${it.first} (${it.second})" })
        }
        return sb.toString().trim()
    }

    private fun send(app: Context, text: String) {
        Alerts.sendTelegram(app, text, null)
        EventLog.add(app, "Xulosa", 1, "Kunlik xulosa tayyorlandi")
        try {
            Alerts.ensureChannels(app)
            val pi = PendingIntent.getActivity(
                app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(app, Alerts.CH_ALERT)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("CyberGuard: kunlik xulosa")
                .setContentText(text.lineSequence().drop(1).firstOrNull() ?: "")
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            app.getSystemService(NotificationManager::class.java).notify(7001, n)
        } catch (e: Exception) {
        }
    }
}
