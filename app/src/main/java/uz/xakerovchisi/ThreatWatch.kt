package uz.xakerovchisi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import java.util.concurrent.atomic.AtomicInteger

/**
 * Zudlik bilan xavfni payqaydi va oddiy ogohlantirishdan KUCHLIROQ (baland ovozli, tebranishli)
 * signal beradi:
 *  1) bitta IP 5 daqiqada 10 va undan ko'p marta urinsa (bot/avtomatik hujum);
 *  2) hujum avval ko'rilmagan YANGI mamlakatdan kelsa.
 */
object ThreatWatch {
    const val CH_URGENT = "urgent"
    private const val BURST_COUNT = 10
    private const val BURST_WINDOW = 5 * 60_000L
    private const val REALERT_MS = 60 * 60_000L
    private val hits = HashMap<String, ArrayList<Long>>()
    private val alerted = HashMap<String, Long>()
    private val nid = AtomicInteger(9000)

    /** Har bir urinishda chaqiriladi. */
    fun burst(ctx: Context, ip: String, total: Int) {
        val now = System.currentTimeMillis()
        var fire = false
        var n = 0
        synchronized(hits) {
            if (hits.size > 500) hits.clear()
            val l = hits.getOrPut(ip) { ArrayList() }
            l.add(now)
            l.removeAll { now - it > BURST_WINDOW }
            n = l.size
            val last = alerted[ip] ?: 0L
            if (n >= BURST_COUNT && now - last > REALERT_MS) {
                alerted[ip] = now
                fire = true
            }
        }
        if (fire) {
            urgent(
                ctx, "Hujum: tez-tez urinish",
                "$ip so'nggi 5 daqiqada $n marta tuzoqqa urindi (jami $total). Bu avtomatik hujum (bot) belgisi."
            )
        }
    }

    /** IpGeo.lookup dan keyin chaqiriladi: yangi mamlakatni aniqlaydi. */
    fun country(ctx: Context, ip: String) {
        val c = synchronized(IpGeo.countries) { IpGeo.countries[ip] } ?: return
        if (c.isBlank()) return
        val p = ctx.applicationContext.getSharedPreferences("threat_watch", Context.MODE_PRIVATE)
        val seen = HashSet<String>(p.getStringSet("countries", null) ?: emptySet())
        if (seen.contains(c)) return
        val first = seen.isEmpty()
        seen.add(c)
        p.edit().putStringSet("countries", seen).apply()
        if (!first) {
            urgent(ctx, "Yangi mamlakatdan hujum", "$ip ($c) — bu mamlakatdan avval hujum ko'rilmagan edi.")
        }
    }

    fun urgent(ctx: Context, title: String, text: String) {
        val app = ctx.applicationContext
        EventLog.add(app, "Tuzoq", 3, "🚨 $title\n$text")
        try {
            val nm = app.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CH_URGENT) == null) {
                val ch = NotificationChannel(
                    CH_URGENT, "Zudlik bilan xavf (baland signal)", NotificationManager.IMPORTANCE_HIGH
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
            val pi = PendingIntent.getActivity(
                app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(app, CH_URGENT)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("🚨 $title")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_ALARM)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(nid.incrementAndGet(), n)
        } catch (e: Exception) {
        }
        Alerts.sendTelegram(app, "🚨 $title\n$text", null)
    }
}
