package uz.xakerovchisi

import android.content.Context

/**
 * Foydalanuvchi "nazorat qilish" (DNS so'rovlarini bloklash) uchun belgilagan ilovalar ro'yxati.
 *
 * MUHIM CHEKLOV (foydalanuvchiga ham ko'rsatiladi): bu faqat shu ilovaning DOMEN (DNS) so'rovlarini
 * rad etadi, va faqat "Tuzoq" bo'limidagi DNS kuzatuvi YOQILGAN bo'lsa ishlaydi. Agar ilova
 * domenlarsiz, to'g'ridan-to'g'ri IP-manzilga ulansa (DNS so'ramasdan) — bu usul bilan to'xtatib
 * bo'lmaydi. Bu to'liq "firewall" emas, balki DNS darajasidagi cheklov — telefon ilovasi doirasida
 * xavfsiz va ishonchli tarzda qila oladigan narsa shu.
 */
object AppFirewall {
    private const val PREFS = "app_firewall"
    private const val KEY = "blocked_pkgs"

    fun blockedPkgs(ctx: Context): Set<String> {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getStringSet(KEY, emptySet()) ?: emptySet()
    }

    fun isBlocked(ctx: Context, pkg: String): Boolean = pkg in blockedPkgs(ctx)

    fun block(ctx: Context, pkg: String) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val s = HashSet(blockedPkgs(ctx))
        s.add(pkg)
        p.edit().putStringSet(KEY, s).apply()
    }

    fun unblock(ctx: Context, pkg: String) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val s = HashSet(blockedPkgs(ctx))
        s.remove(pkg)
        p.edit().putStringSet(KEY, s).apply()
    }
}
