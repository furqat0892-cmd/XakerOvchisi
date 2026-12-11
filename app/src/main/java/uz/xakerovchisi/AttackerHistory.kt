package uz.xakerovchisi

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Har bir IP uchun: birinchi/oxirgi ko'rilgan vaqt va ulangan portlar ro'yxati. */
object AttackerHistory {
    private const val PREFS = "attacker_history"
    private const val KEY = "entries"
    private const val MAX_PER_IP = 20

    @Synchronized
    fun record(ctx: Context, ip: String, port: Int) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val obj = try {
            JSONObject(p.getString(KEY, "{}") ?: "{}")
        } catch (e: Exception) {
            JSONObject()
        }
        val entry = obj.optJSONObject(ip) ?: JSONObject().also { obj.put(ip, it) }
        val now = System.currentTimeMillis()
        if (!entry.has("first")) entry.put("first", now)
        entry.put("last", now)
        val ports = entry.optJSONArray("ports") ?: JSONArray().also { entry.put("ports", it) }
        var found = false
        for (i in 0 until ports.length()) {
            if (ports.optInt(i) == port) { found = true; break }
        }
        if (!found) {
            ports.put(port)
            while (ports.length() > MAX_PER_IP) ports.remove(0)
        }
        p.edit().putString(KEY, obj.toString()).apply()
    }

    data class Entry(val ip: String, val first: Long, val last: Long, val ports: List<Int>)

    @Synchronized
    fun get(ctx: Context, ip: String): Entry? {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val obj = try {
            JSONObject(p.getString(KEY, "{}") ?: "{}")
        } catch (e: Exception) {
            JSONObject()
        }
        val entry = obj.optJSONObject(ip) ?: return null
        val arr = entry.optJSONArray("ports") ?: JSONArray()
        val ports = (0 until arr.length()).map { arr.optInt(it) }
        return Entry(ip, entry.optLong("first", 0L), entry.optLong("last", 0L), ports)
    }

    @Synchronized
    fun all(ctx: Context): List<Entry> {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val obj = try {
            JSONObject(p.getString(KEY, "{}") ?: "{}")
        } catch (e: Exception) {
            JSONObject()
        }
        val keys = obj.keys()
        val list = ArrayList<Entry>()
        while (keys.hasNext()) {
            val ip = keys.next()
            get(ctx, ip)?.let { list.add(it) }
        }
        return list.sortedByDescending { it.last }
    }

    @Synchronized
    fun clear(ctx: Context) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
