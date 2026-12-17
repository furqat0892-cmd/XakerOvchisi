package uz.xakerovchisi

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Kampaniya aniqlash: alohida zararsiz ko'ringan IP'larni o'xshashlik (bir tarmoq, bir provayder,
 * bir vaqt, bir xil portlar) bo'yicha guruhlab, taqsimlangan hujumni topadi.
 * Bu EHTIMOLIY xulosa: ko'pincha bitta avtomatik skaner, haqiqiy "guruh" bo'lmasligi mumkin.
 */
object CampaignWatch {
    private const val WINDOW_MS = 30 * 60 * 1000L
    private const val MIN_SIZE = 3

    data class Campaign(
        val ips: List<String>,
        val provider: String?,
        val country: String?,
        val first: Long,
        val last: Long,
        val ports: List<Int>
    )

    private fun prefix24(ip: String): String? {
        val p = ip.split(".")
        return if (p.size == 4) p.take(3).joinToString(".") else null
    }

    private fun provider(geo: String?): String? {
        if (geo.isNullOrBlank()) return null
        val last = geo.split(", ").lastOrNull()?.trim()
        return if (last.isNullOrBlank()) null else last
    }

    private fun jaccard(a: List<Int>, b: List<Int>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val sa = a.toSet()
        val sb = b.toSet()
        val inter = sa.intersect(sb).size.toDouble()
        val uni = sa.union(sb).size.toDouble()
        return inter / uni
    }

    /** Tarmoq so'rovi qiladi (IpGeo) — fon oqimida chaqiring. */
    fun scan(ctx: Context): List<Campaign> {
        val all = AttackerHistory.all(ctx).filter { !it.ip.startsWith("10.") && !it.ip.startsWith("192.168.") && !it.ip.startsWith("127.") }
        if (all.size < MIN_SIZE) return emptyList()
        val geo = HashMap<String, String?>()
        for (e in all.take(60)) geo[e.ip] = try { IpGeo.lookup(e.ip) } catch (x: Exception) { null }
        val list = all.take(60)
        val parent = IntArray(list.size) { it }
        fun find(x: Int): Int {
            var a = x
            while (parent[a] != a) {
                parent[a] = parent[parent[a]]
                a = parent[a]
            }
            return a
        }
        for (i in list.indices) for (j in i + 1 until list.size) {
            val a = list[i]
            val b = list[j]
            var score = 0
            val pa = prefix24(a.ip)
            if (pa != null && pa == prefix24(b.ip)) score += 2
            val ga = provider(geo[a.ip])
            if (ga != null && ga == provider(geo[b.ip])) score += 1
            if (kotlin.math.abs(a.first - b.first) <= WINDOW_MS) score += 1
            if (jaccard(a.ports, b.ports) >= 0.5) score += 1
            if (score >= 3) parent[find(i)] = find(j)
        }
        val groups = HashMap<Int, MutableList<AttackerHistory.Entry>>()
        for (i in list.indices) groups.getOrPut(find(i)) { ArrayList() }.add(list[i])
        return groups.values.filter { it.size >= MIN_SIZE }.map { g ->
            val provs = g.mapNotNull { provider(geo[it.ip]) }
            val cs = g.mapNotNull { IpGeo.countries[it.ip] }
            Campaign(
                ips = g.map { it.ip },
                provider = provs.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key,
                country = cs.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key,
                first = g.minOf { it.first },
                last = g.maxOf { it.last },
                ports = g.flatMap { it.ports }.toSet().sorted()
            )
        }.sortedByDescending { it.ips.size }
    }

    fun report(c: Campaign): String {
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US)
        f.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return buildString {
            append("Subject: Abuse report - coordinated unauthorized connection attempts\n\n")
            append("Hello,\n\nMy honeypot recorded a pattern of unauthorized connection attempts from several related addresses.\n\n")
            append("Addresses (${c.ips.size}): ${c.ips.joinToString(", ")}\n")
            c.provider?.let { append("Network/provider: $it\n") }
            append("Targeted ports: ${c.ports.joinToString(", ")}\n")
            append("First seen: ${f.format(Date(c.first))}\nLast seen: ${f.format(Date(c.last))}\n\n")
            append("Please investigate these hosts; they may be compromised or misused.\n\nRegards\n")
        }
    }

    /** Kundalik tekshiruv: yangi kampaniya topilsa signal beradi. Fon oqimida chaqiriladi. */
    fun dailyCheck(ctx: Context) {
        try {
            val app = ctx.applicationContext
            val found = scan(app)
            val sp = app.getSharedPreferences("campaign", Context.MODE_PRIVATE)
            val seen = HashSet<String>(sp.getStringSet("seen", null) ?: emptySet())
            val fresh = found.filter { it.ips.sorted().joinToString(",") !in seen && it.ips.size >= MIN_SIZE }
            sp.edit().putStringSet("seen", HashSet<String>(found.map { it.ips.sorted().joinToString(",") })).apply()
            if (fresh.isNotEmpty()) {
                val c = fresh.first()
                Alerts.raise(
                    app, "Kampaniya", 2,
                    "🎯 Bir xil naqshdagi hujum: ${c.ips.size} ta IP" + (c.provider?.let { ", $it" } ?: "") +
                        ", portlar: ${c.ports.joinToString(",")}. Batafsil: Hisob > Hujumchilarni kuzatish."
                )
            }
        } catch (e: Exception) {
        }
    }

    fun view(ctx: Context): View {
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val text = Color.parseColor("#E6EDF3")
        val muted = Color.parseColor("#8B949E")
        val amber = Color.parseColor("#D29922")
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

        fun addTo(parent: LinearLayout, s: String, size: Float, color: Int, bold: Boolean = false, top: Int = 0): TextView {
            val t = TextView(ctx)
            t.text = s
            t.textSize = size
            t.setTextColor(color)
            if (bold) t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
            val l = LinearLayout.LayoutParams(-1, -2)
            l.setMargins(0, dp(top), 0, 0)
            t.layoutParams = l
            parent.addView(t)
            return t
        }

        addTo(box, "🎯 Kampaniya aniqlash", 17f, accent, true)
        addTo(
            box,
            "Alohida zararsiz ko'ringan IP'larni bir tarmoq, bir provayder, bir vaqt va bir xil portlar bo'yicha " +
                "guruhlaydi. Natija — ehtimoliy xulosa (ko'pincha bitta avtomatik skaner).",
            12f, muted, false, 6
        )
        val b = Button(ctx)
        b.text = "Kampaniyalarni qidirish"
        box.addView(b)
        val res = LinearLayout(ctx)
        res.orientation = LinearLayout.VERTICAL
        box.addView(res)

        b.setOnClickListener {
            b.isEnabled = false
            b.text = "Tahlil qilinmoqda..."
            res.removeAllViews()
            thread {
                val found = try { scan(ctx.applicationContext) } catch (e: Exception) { null }
                b.post {
                    b.isEnabled = true
                    b.text = "Qayta qidirish"
                    if (found == null) {
                        addTo(res, "Xato: tarmoq yo'q yoki limitga tegdi.", 12f, amber, false, 8)
                        return@post
                    }
                    if (found.isEmpty()) {
                        addTo(res, "Hozircha bog'langan guruh topilmadi (kamida $MIN_SIZE ta o'xshash IP kerak). Tuzoq bir necha kun ishlasin.", 12f, muted, false, 8)
                        return@post
                    }
                    val f = SimpleDateFormat("dd.MM HH:mm", Locale.US)
                    found.forEachIndexed { i, c ->
                        addTo(res, "Kampaniya #${i + 1}: ${c.ips.size} ta IP", 14f, amber, true, 12)
                        addTo(
                            res,
                            (c.provider?.let { "🌐 $it\n" } ?: "") + (c.country?.let { "📍 $it\n" } ?: "") +
                                "🕒 ${f.format(Date(c.first))} — ${f.format(Date(c.last))}\n" +
                                "🔌 portlar: ${c.ports.joinToString(",")}\n" + c.ips.joinToString(", "),
                            12f, text, false, 2
                        )
                        val ban = Button(ctx)
                        ban.text = "Hammasini 7 kunga bloklash"
                        ban.setOnClickListener {
                            c.ips.forEach { ip -> AutoBan.ban(ctx, ip, 24 * 7) }
                            Toast.makeText(ctx, "${c.ips.size} ta IP bloklandi", Toast.LENGTH_SHORT).show()
                        }
                        res.addView(ban)
                        val cp = Button(ctx)
                        cp.text = "Umumiy shikoyat matnini nusxalash"
                        cp.setOnClickListener {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("campaign", report(c)))
                            Toast.makeText(ctx, "Nusxalandi", Toast.LENGTH_SHORT).show()
                        }
                        res.addView(cp)
                    }
                }
            }
        }
        return box
    }
}
