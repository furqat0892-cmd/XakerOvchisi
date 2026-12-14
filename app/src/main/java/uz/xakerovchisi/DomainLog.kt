package uz.xakerovchisi

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Qaysi domenga, necha marta, qachon so'rov yuborilgani (va imkon bo'lsa — qaysi ilova
 * tomonidan) haqida kengaytirilgan jurnal. Faqat bloklangan domenlar emas, BARCHA so'ralgan
 * domenlar shu yerda ko'rinadi — tarmoq faoliyatini "Wireshark"ga o'xshab, soddalashtirilgan
 * holda kuzatish uchun.
 */
data class DomainEntry(
    val domain: String,
    val count: Int,
    val lastTime: Long,
    val blocked: Boolean,
    val appLabel: String?
)

object DomainLog {
    private const val PREFS = "domain_log"
    private const val KEY = "list"
    private const val MAX = 150

    @Synchronized
    fun record(ctx: Context, domain: String, blocked: Boolean, appLabel: String?) {
        HuntScanner.noteDns(domain, appLabel)
        try {
            val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val arr = try {
                JSONArray(p.getString(KEY, "[]"))
            } catch (e: Exception) {
                JSONArray()
            }
            val map = LinkedHashMap<String, JSONObject>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val d = o.optString("d")
                if (d.isNotEmpty()) map[d] = o
            }
            val existing = map[domain]
            val count = (existing?.optInt("c", 0) ?: 0) + 1
            val label = appLabel ?: existing?.optString("a")?.ifEmpty { null }
            val obj = JSONObject()
                .put("d", domain)
                .put("c", count)
                .put("t", System.currentTimeMillis())
                .put("b", blocked)
                .put("a", label ?: "")
            map[domain] = obj
            val sorted = map.values.sortedByDescending { it.optLong("t") }.take(MAX)
            val out = JSONArray()
            for (o in sorted) out.put(o)
            p.edit().putString(KEY, out.toString()).apply()
        } catch (e: Exception) {
        }
    }

    @Synchronized
    fun all(ctx: Context): List<DomainEntry> {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = try {
            JSONArray(p.getString(KEY, "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
        val list = ArrayList<DomainEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val a = o.optString("a")
            list.add(
                DomainEntry(
                    o.optString("d"), o.optInt("c", 1), o.optLong("t"),
                    o.optBoolean("b", false), if (a.isNullOrEmpty()) null else a
                )
            )
        }
        return list.sortedByDescending { it.lastTime }
    }

    @Synchronized
    fun clear(ctx: Context) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
