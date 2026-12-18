package uz.xakerovchisi

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Telegram himoyasi: O'zbekistonda akkauntni egallash (tasdiqlash kodini so'rash) va
 * zararli APK tarqatish asosan Telegram orqali bo'lmoqda. Bu karta xavfsizlik sozlamalari
 * ro'yxati: belgilab borasiz, nima qolganini ko'rasiz. Ilova Telegram sozlamalarini
 * o'zi ko'ra olmaydi — shuning uchun belgilarni o'zingiz qo'yasiz.
 */
object TelegramGuard {
    private const val PREFS = "tg_guard"

    private val ITEMS = listOf(
        "2fa" to "Ikki bosqichli tekshiruv (parol) yoqilgan: Sozlamalar › Maxfiylik › Ikki bosqichli tekshiruv",
        "sessions" to "Faol seanslarni ko'rdim, notanish qurilmalarni o'chirdim: Sozlamalar › Qurilmalar",
        "code" to "Telegram tasdiqlash kodini HECH KIMGA aytmayman va hech qanday bot/saytga kiritmayman",
        "apk" to "Telegramdan kelgan .apk fayllarni (taklifnoma, rasm, ta'ziya) ochmayman, tanishdan kelsa ham",
        "auto" to "Fayllarni avtomatik yuklashni o'chirdim: Sozlamalar › Ma'lumotlar va xotira",
        "phone" to "Telefon raqamim ko'rinishini \"Hech kim\"ga o'zgartirdim: Sozlamalar › Maxfiylik",
        "friend" to "Do'stim Telegramda qarz/pul so'rasa, avval qo'ng'iroq qilib tasdiqlayman"
    )

    private fun open(ctx: Context) {
        try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("tg://settings"))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        } catch (e: Exception) {
            val l = ctx.packageManager.getLaunchIntentForPackage("org.telegram.messenger")
            if (l != null) {
                l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(l)
            } else {
                Toast.makeText(ctx, "Telegram topilmadi", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun view(ctx: Context): View {
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val text = Color.parseColor("#E6EDF3")
        val muted = Color.parseColor("#8B949E")
        val red = Color.parseColor("#F85149")
        val green = Color.parseColor("#2EA043")
        val accent = Color.parseColor("#58A6FF")
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(14), dp(16), dp(14))
        val bg = GradientDrawable()
        bg.setColor(Color.parseColor("#161B22"))
        bg.cornerRadius = dp(16).toFloat()
        bg.setStroke(dp(1), Color.parseColor("#2B3540"))
        box.background = bg
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(0, 0, 0, dp(12))
        box.layoutParams = lp

        fun addTo(s: String, size: Float, color: Int, bold: Boolean = false, top: Int = 0): TextView {
            val t = TextView(ctx)
            t.text = s
            t.textSize = size
            t.setTextColor(color)
            if (bold) t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
            val l = LinearLayout.LayoutParams(-1, -2)
            l.setMargins(0, dp(top), 0, 0)
            t.layoutParams = l
            box.addView(t)
            return t
        }

        addTo("✈️ Telegram himoyasi", 17f, accent, true)
        addTo(
            "Akkauntni egallab olish (kod so'rash) va zararli APK tarqatish O'zbekistonda asosan Telegram orqali bo'lmoqda. " +
                "Quyidagilarni bajarib, belgilab boring.",
            12f, muted, false, 6
        )
        val progress = addTo("", 14f, text, true, 10)

        fun refresh() {
            val done = ITEMS.count { sp.getBoolean(it.first, false) }
            progress.text = "Himoya darajasi: $done / ${ITEMS.size}"
            progress.setTextColor(if (done == ITEMS.size) green else if (done >= 4) text else red)
        }

        for ((key, label) in ITEMS) {
            val cb = CheckBox(ctx)
            cb.text = label
            cb.textSize = 13f
            cb.setTextColor(text)
            cb.isChecked = sp.getBoolean(key, false)
            cb.setOnCheckedChangeListener { _, v ->
                sp.edit().putBoolean(key, v).apply()
                refresh()
            }
            box.addView(cb)
        }
        refresh()

        val openBtn = Button(ctx)
        openBtn.text = "Telegram sozlamalarini ochish"
        openBtn.setOnClickListener { open(ctx) }
        box.addView(openBtn)

        addTo("Kodni aytib yuborgan bo'lsangiz:", 13f, red, true, 12)
        addTo(
            "1) Darhol Telegram › Sozlamalar › Qurilmalar › \"Boshqa barcha seanslarni tugatish\".\n" +
                "2) Ikki bosqichli tekshiruvni yoqing.\n" +
                "3) Kontaktlaringizga \"akkauntim buzildi, pul so'rasam bermang\" deb yozing.\n" +
                "4) Bank ilovasi/kartaga bog'langan bo'lsa, kartani bloklang. Murojaat: 102.",
            12f, text, false, 4
        )
        return box
    }
}
