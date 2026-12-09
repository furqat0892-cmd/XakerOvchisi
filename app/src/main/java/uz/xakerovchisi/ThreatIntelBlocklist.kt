package uz.xakerovchisi

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Global zararli domenlar ro'yxati — xavfsizlik sohasida keng tan olingan, haqiqiy tahdid
 * razvedkasi manbasi: abuse.ch "URLhaus" loyihasi (zararli dastur tarqatish/boshqaruv uchun
 * ishlatilayotgani TASDIQLANGAN domenlar ro'yxati, minglab xavfsizlik tashkilotlari va
 * antivirus kompaniyalari tomonidan ishlatiladi, bepul, API kalit kerak emas).
 *
 * Bu — avvalgi "shubhali ko'rinish" evristikasidan (nom g'alati, TLD kamdan-kam ishlatiladi)
 * TUBDAN farq qiladi: bu yerda domen shunchaki "shubhali ko'rinadi" emas, balki haqiqatan ham
 * zararli dastur bilan bog'liqligi real xavfsizlik tadqiqotchilari tomonidan ANIQLAB,
 * TASDIQLANGAN. Shuning uchun mos kelgan domen heuristika/VirusTotal tekshiruvisiz, DARHOL
 * bloklanadi.
 *
 * Ro'yxat telefon tarmog'i orqali 12 soatda bir marta yangilanadi (DNS kuzatuvi yoqilganda).
 * Internet yo'q yoki manba ishlamasa — avvalgi (keshdagi) ro'yxat ishlatishda davom etadi,
 * hech narsa buzilmaydi.
 */
object ThreatIntelBlocklist {
    private const val PREFS = "threat_intel"
    private const val KEY_DOMAINS = "domains"
    private const val KEY_UPDATED = "updated_at"
    private const val FEED_URL = "https://urlhaus.abuse.ch/downloads/hostfile/"
    private const val MAX_AGE_MS = 12L * 60 * 60 * 1000

    @Volatile
    private var refreshing = false

    fun domains(ctx: Context): Set<String> {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getStringSet(KEY_DOMAINS, emptySet()) ?: emptySet()
    }

    fun lastUpdated(ctx: Context): Long {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getLong(KEY_UPDATED, 0L)
    }

    /** Domen (yoki uning istalgan yuqori darajasi) ro'yxatda bormi. */
    fun isKnownMalicious(ctx: Context, domain: String): Boolean {
        val set = domains(ctx)
        if (set.isEmpty()) return false
        var d = domain.trimEnd('.').lowercase()
        while (true) {
            if (d in set) return true
            val dot = d.indexOf('.')
            if (dot < 0) return false
            d = d.substring(dot + 1)
        }
    }

    /** Ro'yxat eskirgan bo'lsa (yoki hali hech qachon yuklanmagan bo'lsa), fonda yangilaydi. */
    fun refreshIfStale(ctx: Context) {
        if (System.currentTimeMillis() - lastUpdated(ctx) < MAX_AGE_MS) return
        forceRefresh(ctx)
    }

    /** Foydalanuvchi "Hoziroq yangilash" tugmasini bossa — eskirganini kutmasdan darhol. */
    fun forceRefresh(ctx: Context) {
        if (refreshing) return
        refreshing = true
        val app = ctx.applicationContext
        thread(isDaemon = true) {
            try {
                refresh(app)
            } catch (e: Exception) {
                EventLog.add(app, "Tarmoq", 1, "Global tahdid bazasini yangilab bo'lmadi: ${e.message}")
            } finally {
                refreshing = false
            }
        }
    }

    private fun refresh(app: Context) {
        val conn = URL(FEED_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.requestMethod = "GET"
        val set = HashSet<String>()
        conn.inputStream.bufferedReader().forEachLine { line ->
            val t = line.trim()
            if (t.isNotEmpty() && !t.startsWith("#")) {
                val parts = t.split(Regex("\\s+"))
                if (parts.size >= 2) {
                    val dom = parts[1].trim().lowercase()
                    if (dom.isNotEmpty() && dom != "localhost") set.add(dom)
                }
            }
        }
        conn.disconnect()
        if (set.isEmpty()) {
            EventLog.add(app, "Tarmoq", 1, "Global tahdid bazasidan bo'sh javob keldi, eskisi saqlanmoqda")
            return
        }
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putStringSet(KEY_DOMAINS, set).putLong(KEY_UPDATED, System.currentTimeMillis()).apply()
        EventLog.add(
            app, "Tarmoq", 1,
            "🛡️ Global tahdid bazasi (abuse.ch URLhaus) yangilandi: ${set.size} ta ma'lum zararli domen"
        )
    }
}
