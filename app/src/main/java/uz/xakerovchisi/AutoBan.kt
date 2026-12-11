package uz.xakerovchisi

import android.content.Context

/** Xavfli IP'larni vaqtincha bloklaydi (SharedPreferences'da saqlanadi). */
object AutoBan {
    private const val PREFS = "autoban"

    fun isBanned(ctx: Context, ip: String): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(ip, 0L) > System.currentTimeMillis()

    fun ban(ctx: Context, ip: String, hours: Int = 24) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(ip, System.currentTimeMillis() + hours * 3_600_000L)
            .apply()
    }

    fun unban(ctx: Context, ip: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(ip).apply()
    }

    fun activeBans(ctx: Context): List<String> {
        val now = System.currentTimeMillis()
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
            .filter { (it.value as? Long ?: 0L) > now }
            .keys.toList()
    }
}
