package uz.xakerovchisi

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Hujumchi profili: tuzoqqa ulangan IP haqida ochiq (qonuniy) ma'lumot yig'adi:
 * joylashuv/provayder, teskari DNS, Tor chiqish tuguni, hosting/VPN belgisi va
 * IP egasining rasmiy abuse email manzili (RDAP). Faqat o'zingizga ulangan IP'lar uchun.
 */
object HunterProfile {

    data class Profile(
        val ip: String,
        val geo: String?,
        val rdns: String?,
        val tor: Boolean,
        val hosting: Boolean,
        val netName: String?,
        val netRange: String?,
        val netCountry: String?,
        val abuseEmail: String?,
        val verdict: String,
        val abuseScore: Int? = null,
        val abuseReports: Int? = null
    )

    private val hostingWords = listOf(
        "hosting", "cloud", "vps", "server", "datacenter", "data center", "digitalocean", "ovh",
        "hetzner", "amazon", "aws", "google", "microsoft", "azure", "linode", "vultr", "contabo",
        "m247", "choopa", "leaseweb", "alibaba", "tencent", "vpn", "proxy", "colo", "dedic"
    )

    private var torCache: Set<String> = emptySet()
    private var torTime = 0L

    private fun httpGet(url: String, timeout: Int = 6000): String? {
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = timeout
            c.readTimeout = timeout
            c.setRequestProperty("Accept", "application/json")
            c.instanceFollowRedirects = true
            val body = if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null
            c.disconnect()
            body
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    private fun isTor(ip: String): Boolean {
        val now = System.currentTimeMillis()
        if (torCache.isEmpty() || now - torTime > 6 * 3_600_000L) {
            val body = httpGet("https://check.torproject.org/torbulkexitlist", 8000)
            if (body != null) {
                torCache = body.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()
                torTime = now
            }
        }
        return torCache.contains(ip)
    }

    private fun findEmail(ent: JSONArray?, onlyAbuse: Boolean): String? {
        if (ent == null) return null
        for (i in 0 until ent.length()) {
            val e = ent.optJSONObject(i) ?: continue
            val roles = e.optJSONArray("roles")
            var isAbuse = false
            if (roles != null) for (j in 0 until roles.length()) if (roles.optString(j) == "abuse") isAbuse = true
            if (!onlyAbuse || isAbuse) {
                val vc = e.optJSONArray("vcardArray")?.optJSONArray(1)
                if (vc != null) for (k in 0 until vc.length()) {
                    val row = vc.optJSONArray(k) ?: continue
                    if (row.optString(0) == "email") {
                        val v = row.optString(3)
                        if (v.contains("@")) return v
                    }
                }
            }
            findEmail(e.optJSONArray("entities"), onlyAbuse)?.let { return it }
        }
        return null
    }

    private fun keyOf(ctx: Context?): String =
        ctx?.applicationContext?.getSharedPreferences("settings", Context.MODE_PRIVATE)
            ?.getString("abuseipdb_key", "")?.trim() ?: ""

    /** AbuseIPDB: IP uchun jamoatchilik shikoyatlari bo'yicha xavf bahosi (0-100). */
    private fun abuseIpdb(key: String, ip: String): Pair<Int, Int>? {
        if (key.isEmpty()) return null
        return try {
            val c = URL("https://api.abuseipdb.com/api/v2/check?maxAgeInDays=90&ipAddress=$ip")
                .openConnection() as HttpURLConnection
            c.connectTimeout = 6000
            c.readTimeout = 6000
            c.setRequestProperty("Key", key)
            c.setRequestProperty("Accept", "application/json")
            val body = if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null
            c.disconnect()
            if (body == null) null else {
                val d = JSONObject(body).getJSONObject("data")
                Pair(d.optInt("abuseConfidenceScore", 0), d.optInt("totalReports", 0))
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Tarmoq so'rovlari qiladi — faqat fon oqimida chaqiring. */
    fun build(ip: String, ctx: Context? = null): Profile {
        val geo = try { IpGeo.lookup(ip) } catch (e: Exception) { null }
        val rdns = try {
            val h = InetAddress.getByName(ip).canonicalHostName
            if (h != ip) h else null
        } catch (e: Exception) { null }
        val tor = isTor(ip)

        var name: String? = null
        var range: String? = null
        var cc: String? = null
        var abuse: String? = null
        val r = httpGet("https://rdap.org/ip/$ip", 8000)
        if (r != null) {
            try {
                val o = JSONObject(r)
                name = o.optString("name").ifBlank { null }
                val s = o.optString("startAddress")
                val e = o.optString("endAddress")
                if (s.isNotBlank()) range = "$s - $e"
                cc = o.optString("country").ifBlank { null }
                abuse = findEmail(o.optJSONArray("entities"), true) ?: findEmail(o.optJSONArray("entities"), false)
            } catch (e: Exception) {
            }
        }

        val hay = ((geo ?: "") + " " + (name ?: "") + " " + (rdns ?: "")).lowercase()
        val hosting = hostingWords.any { hay.contains(it) }
        val verdict = when {
            tor -> "🧅 Tor tarmog'i orqali — haqiqiy egasini aniqlab bo'lmaydi"
            hosting -> "🖥 Hosting/VPN/server — odatda avtomatik skaner yoki yashiringan hujumchi; abuse'ga shikoyat eng samarali"
            else -> "🏠 Oddiy provayder (uy/ofis tarmog'i bo'lishi mumkin) — provayderga shikoyat qiling"
        }
        val ab = abuseIpdb(keyOf(ctx), ip)
        val verdict2 = if (ab != null && ab.first >= 50)
            "🚨 AbuseIPDB: xavf ${ab.first}% (${ab.second} ta shikoyat) — taniqli zararli IP\n$verdict" else verdict
        return Profile(ip, geo, rdns, tor, hosting, name, range, cc, abuse, verdict2, ab?.first, ab?.second)
    }

    fun evidence(p: Profile, h: AttackerHistory.Entry?, attempts: Int): String {
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US)
        f.timeZone = java.util.TimeZone.getTimeZone("UTC")
        val base = if (h != null)
            AbuseReport.build(p.ip, h.ports, attempts, h.first, h.last)
        else "Subject: Abuse report - unauthorized connection attempts from ${p.ip}\n\nSource IP: ${p.ip}\n"
        return buildString {
            append(base)
            append("\n--- Technical details ---\n")
            p.geo?.let { append("Geo/ISP: $it\n") }
            p.rdns?.let { append("Reverse DNS: $it\n") }
            p.netName?.let { append("Network: $it\n") }
            p.netRange?.let { append("Range: $it\n") }
            p.netCountry?.let { append("Country: $it\n") }
            if (p.tor) append("Note: Tor exit node\n")
            if (p.abuseScore != null) append("AbuseIPDB confidence: ${p.abuseScore}% (${p.abuseReports} reports in 90 days)\n")
            append("Report generated: ${f.format(Date())}\n")
        }
    }

    private fun copy(ctx: Context, label: String, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(ctx, "Nusxalandi", Toast.LENGTH_SHORT).show()
    }

    private fun mail(ctx: Context, to: String, text: String) {
        try {
            val lines = text.lines()
            val subject = lines.firstOrNull { it.startsWith("Subject:") }?.removePrefix("Subject:")?.trim() ?: "Abuse report"
            val body = text.lines().filterNot { it.startsWith("Subject:") }.joinToString("\n").trim()
            val i = Intent(Intent.ACTION_SENDTO)
            i.data = Uri.parse("mailto:")
            i.putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            i.putExtra(Intent.EXTRA_SUBJECT, subject)
            i.putExtra(Intent.EXTRA_TEXT, body)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(ctx, "Email ilovasi topilmadi — matn nusxalandi", Toast.LENGTH_LONG).show()
            copy(ctx, "abuse", text)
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

        addTo(box, "🕵️ Hujumchi profili", 17f, accent, true)
        addTo(
            box,
            "Tuzoqqa ulangan IP'lar: egasi (provayder), Tor/hosting belgisi va rasmiy abuse email. " +
                "Faqat ochiq ma'lumot ishlatiladi — hujumchiga qarshi hech qanday hujum qilinmaydi.",
            12f, muted, false, 6
        )

        val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val keyEt = android.widget.EditText(ctx)
        keyEt.hint = "AbuseIPDB API kaliti (ixtiyoriy, abuseipdb.com bepul)"
        keyEt.setHintTextColor(muted)
        keyEt.setTextColor(text)
        keyEt.setSingleLine()
        keyEt.setText(sp.getString("abuseipdb_key", "") ?: "")
        box.addView(keyEt)
        val keyBtn = Button(ctx)
        keyBtn.text = "Kalitni saqlash"
        keyBtn.setOnClickListener {
            sp.edit().putString("abuseipdb_key", keyEt.text.toString().trim()).apply()
            Toast.makeText(ctx, "Saqlandi", Toast.LENGTH_SHORT).show()
        }
        box.addView(keyBtn)

        val list = LinearLayout(ctx)
        list.orientation = LinearLayout.VERTICAL
        box.addView(list)

        fun fill() {
            list.removeAllViews()
            val items = AttackerHistory.all(ctx).take(8)
            if (items.isEmpty()) {
                addTo(list, "Hozircha tuzoqqa ulangan IP yo'q.", 13f, muted, false, 10)
                return
            }
            for (h in items) {
                val row = LinearLayout(ctx)
                row.orientation = LinearLayout.VERTICAL
                row.setPadding(0, dp(10), 0, 0)
                val f = SimpleDateFormat("dd.MM HH:mm", Locale.US)
                val attempts = AttackerStats.all(ctx).firstOrNull { it.first == h.ip }?.second ?: 0
                addTo(row, h.ip + (if (AutoBan.isBanned(ctx, h.ip)) "  🚫" else ""), 15f, text, true)
                addTo(
                    row,
                    "Urinish: $attempts · portlar: ${h.ports.sorted().joinToString(",")} · oxirgi: ${f.format(Date(h.last))}",
                    11f, muted
                )
                val out = addTo(row, "", 12f, text, false, 4)
                val b = Button(ctx)
                b.text = "Profilni aniqlash"
                row.addView(b)
                val acts = LinearLayout(ctx)
                acts.orientation = LinearLayout.VERTICAL
                row.addView(acts)
                b.setOnClickListener {
                    b.isEnabled = false
                    b.text = "Aniqlanmoqda..."
                    thread {
                        val p = try { build(h.ip, ctx.applicationContext) } catch (e: Exception) { null }
                        out.post {
                            b.isEnabled = true
                            b.text = "Qayta aniqlash"
                            acts.removeAllViews()
                            if (p == null) {
                                out.text = "Xato: tarmoq yo'q yoki limitga tegdi."
                                return@post
                            }
                            out.text = buildString {
                                append(p.verdict).append("\n")
                                p.geo?.let { append("📍 $it\n") }
                                p.rdns?.let { append("🔁 $it\n") }
                                p.netName?.let { append("🌐 $it") ; p.netCountry?.let { c -> append(" ($c)") }; append("\n") }
                                p.netRange?.let { append("📶 $it\n") }
                                if (p.abuseScore != null) append("🛡 AbuseIPDB: ${p.abuseScore}% (${p.abuseReports} shikoyat)\n")
                                append("✉️ Abuse: ${p.abuseEmail ?: "topilmadi"}")
                            }
                            val ev = evidence(p, h, attempts)
                            val c1 = Button(ctx)
                            c1.text = "Dalil matnini nusxalash"
                            c1.setOnClickListener { copy(ctx, "evidence", ev) }
                            acts.addView(c1)
                            if (p.abuseEmail != null) {
                                val c2 = Button(ctx)
                                c2.text = "Abuse'ga email yuborish"
                                c2.setOnClickListener { mail(ctx, p.abuseEmail, ev) }
                                acts.addView(c2)
                            }
                            val c3 = Button(ctx)
                            c3.text = "7 kunga bloklash"
                            c3.setOnClickListener {
                                AutoBan.ban(ctx, h.ip, 24 * 7)
                                Toast.makeText(ctx, "${h.ip} 7 kunga bloklandi", Toast.LENGTH_SHORT).show()
                            }
                            acts.addView(c3)
                        }
                    }
                }
                list.addView(row)
            }
        }

        val refresh = Button(ctx)
        refresh.text = "Ro'yxatni yangilash"
        refresh.setOnClickListener { fill() }
        box.addView(refresh)
        fill()
        return box
    }
}
