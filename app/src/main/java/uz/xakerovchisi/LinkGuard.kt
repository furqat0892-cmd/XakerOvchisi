package uz.xakerovchisi

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Havola qo'riqchisi: nusxa olingan (clipboard) yoki qo'lda kiritilgan havolani
 * internetsiz, mahalliy qoidalar bilan tekshiradi (soxta domen, qisqartirilgan havola,
 * IP manzil, "@" hiylasi va h.k.). Aniq javob uchun "Havola" bo'limidagi VirusTotal
 * tekshiruvidan foydalaning.
 */
object LinkGuard {
    private val URL_RE = Regex("""(?i)\b((?:https?://|www\.)[^\s<>"']+)""")
    private val IP_RE = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    private val SHORT = setOf(
        "bit.ly", "tinyurl.com", "t.co", "cutt.ly", "is.gd", "goo.gl", "rebrand.ly",
        "shorturl.at", "clck.ru", "t.ly", "ow.ly", "tg.pe"
    )
    private val MONEY_WORDS = listOf("payme", "click", "uzcard", "humo", "soliq", "bonus", "yutuq", "kredit", "kredit", "sovg")

    private var lastChecked: String? = null

    data class Result(val url: String, val host: String, val score: Int, val reasons: List<String>) {
        val label: String
            get() = when {
                score >= 3 -> "🔴 XAVFLI ko'rinadi"
                score >= 1 -> "🟠 Shubhali"
                else -> "🟢 Aniq belgi topilmadi"
            }
    }

    fun extract(text: String): List<String> = URL_RE.findAll(text).map { it.value.trimEnd('.', ',', ')', ';') }.toList()

    fun analyze(urlRaw: String): Result {
        val url = urlRaw.trim()
        var rest = url.substringAfter("://", url)
        var path = ""
        val cut = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        if (cut >= 0) {
            path = rest.substring(cut)
            rest = rest.substring(0, cut)
        }
        val reasons = ArrayList<String>()
        var score = 0
        if (rest.contains("@")) {
            reasons.add("Manzilda \"@\" bor — haqiqiy sayt @ dan KEYIN turadi, oldingi qism aldov uchun")
            score += 3
            rest = rest.substringAfterLast("@")
        }
        val host = rest.substringBefore(":").lowercase().trimEnd('.')
        if (IP_RE.matches(host)) {
            reasons.add("Sayt nomi o'rniga IP raqam ishlatilgan")
            score += 2
        }
        if (DomainHeuristic.isSuspicious(host)) {
            reasons.add("Domen soxta/shubhali naqshga o'xshaydi (xavfli zona, brend taqlidi yoki xn-- belgisi)")
            score += 3
        }
        if (SHORT.contains(host)) {
            reasons.add("Qisqartirilgan havola — qayerga olib borishi noma'lum")
            score += 1
        }
        if (url.lowercase().startsWith("http://")) {
            reasons.add("Shifrlanmagan (http) ulanish")
            score += 1
        }
        if (host.count { it == '.' } >= 4) {
            reasons.add("Juda ko'p ichki domen (subdomen)")
            score += 1
        }
        if (url.length > 90) {
            reasons.add("Havola g'ayritabiiy uzun")
            score += 1
        }
        val hl = host
        if (MONEY_WORDS.any { hl.contains(it) } && score > 0) {
            reasons.add("Pul/bank so'zi bor — firibgarlar shunday nom tanlaydi")
            score += 1
        }
        if (path.contains("login", true) || path.contains("verify", true) || path.contains("otp", true)) {
            if (score > 0) {
                reasons.add("Manzilda login/tasdiqlash so'zi bor")
                score += 1
            }
        }
        return Result(url, host, score, reasons)
    }

    /** ClipboardWatch chaqiradi: havola nusxalansa va shubhali bo'lsa ogohlantiradi. */
    fun onClip(ctx: Context, text: String?) {
        if (text.isNullOrBlank()) return
        val urls = extract(text)
        if (urls.isEmpty()) return
        val u = urls.first()
        if (u == lastChecked) return
        lastChecked = u
        val r = analyze(u)
        if (r.score >= 2) {
            Alerts.raise(
                ctx, "Havola", 2,
                "🔗 Nusxalangan havola ${r.label}: ${r.host}\n" + r.reasons.joinToString("\n") { "• $it" } +
                    "\nOchishdan oldin \"Havola\" bo'limida VirusTotal bilan tekshiring. " +
                    "(Bu faqat CyberGuard ochiq turganda ishlaydi.)"
            )
        }
    }

    fun view(ctx: Context): View {
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val text = Color.parseColor("#E6EDF3")
        val muted = Color.parseColor("#8B949E")
        val accent = Color.parseColor("#58A6FF")

        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(14), dp(14), dp(14), dp(14))
        val bg = GradientDrawable()
        bg.setColor(Color.parseColor("#161B22"))
        bg.cornerRadius = dp(12).toFloat()
        bg.setStroke(dp(1), Color.parseColor("#30363D"))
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

        addTo("🔗 Havola qo'riqchisi (avtomatik)", 17f, accent, true)
        addTo(
            "Nusxa olingan har qanday havola avtomatik tekshiriladi va shubhali bo'lsa bildirishnoma keladi " +
                "(CyberGuard ochiq turganda). Quyida havolani qo'lda ham tekshirishingiz mumkin.",
            12f, muted, false, 6
        )
        val et = EditText(ctx)
        et.hint = "https://... havola"
        et.setHintTextColor(muted)
        et.setTextColor(text)
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        box.addView(et)
        val out = addTo("", 13f, text, false, 6)
        val b = Button(ctx)
        b.text = "Tezkor tekshirish"
        b.setOnClickListener {
            val s = et.text.toString().trim()
            if (s.isEmpty()) return@setOnClickListener
            val r = analyze(s)
            out.text = r.label + " (" + r.host + ")\n" +
                (if (r.reasons.isEmpty()) "Mahalliy qoidalar bo'yicha shubhali belgi yo'q. Baribir VirusTotal bilan tekshirish ishonchliroq."
                else r.reasons.joinToString("\n") { "• $it" })
        }
        box.addView(b)
        return box
    }
}
