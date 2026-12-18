package uz.xakerovchisi

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.FileObserver
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.concurrent.thread

/**
 * Telegram orqali kelgan APK ovchisi. Telegram (va yuklamalar) papkalariga yangi APK tushsa,
 * uni O'RNATMASDAN tahlil qiladi:
 *  - ruxsatlar va xavfli xizmatlar (SMS, Accessibility, Device Admin, bildirishnoma o'qish);
 *  - mashhur ilovaga o'xshatilganmi (soxta Telegram/WhatsApp...) yoki o'rnatilgan ilovani
 *    boshqa imzo bilan almashtirmoqchimi;
 *  - ichiga yashirilgan Telegram bot tokeni va tashqi manzillar (ma'lumot o'g'irlash izlari);
 *  - VirusTotal (faqat hash bo'yicha, fayl yuklanmaydi).
 * Fayl KIM yuborganini ilova bila olmaydi (Telegram buni faylga yozmaydi). Shuning uchun
 * hujumchiga qarshi DALIL yig'adi: SHA-256, token, manzillar — Telegram'ga shikoyat uchun.
 */
object ApkHunter {

    data class Iocs(val tokens: List<String>, val urls: List<String>, val telegramApi: Boolean)

    data class Report(
        val name: String,
        val size: Long,
        val sha256: String,
        val pkg: String?,
        val label: String?,
        val version: String?,
        val signer: String?,
        val signerName: String?,
        val reasons: List<String>,
        val perms: List<String>,
        val iocs: Iocs,
        var score: Int,
        var vt: String?
    ) {
        val level: Int get() = if (score >= 8) 3 else if (score >= 4) 2 else 1
    }

    private const val PREFS = "apk_hunter"
    private val observers = ArrayList<FileObserver>()
    private var started = false
    private val recent = HashMap<String, Long>()

    private val TOKEN = Regex("\\b\\d{8,10}:[A-Za-z0-9_-]{35}\\b")
    private val URL = Regex("https?://[A-Za-z0-9._~:/?#@!&=%+,;-]{4,150}")
    private val URL_SKIP = listOf(
        "schemas.android.com", "w3.org", "xmlpull.org", "apache.org", "ns.adobe.com",
        "developer.android.com", "android.com", "google.com", "googleapis.com", "gstatic.com",
        "mozilla.org", "github.com", "example.com", "json.org", "sun.com", "oracle.com"
    )

    private val BRANDS = mapOf(
        "telegram" to setOf(
            "org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.plus",
            "org.thunderdog.challegram"
        ),
        "whatsapp" to setOf("com.whatsapp", "com.whatsapp.w4b"),
        "instagram" to setOf("com.instagram.android"),
        "facebook" to setOf("com.facebook.katana", "com.facebook.lite"),
        "youtube" to setOf("com.google.android.youtube"),
        "google" to emptySet<String>()
    )

    // ------------------------------------------------------------ yordamchilar

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val buf = ByteArray(65536)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun sigBytes(pi: PackageInfo): ByteArray? {
        return try {
            if (Build.VERSION.SDK_INT >= 28) {
                pi.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                pi.signatures?.firstOrNull()?.toByteArray()
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun sha256Bytes(b: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Suppress("DEPRECATION")
    private fun sigFlags(): Int =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    private fun iocs(f: File): Iocs {
        val tokens = LinkedHashSet<String>()
        val urls = LinkedHashSet<String>()
        var tgApi = false
        try {
            ZipFile(f).use { z ->
                val en = z.entries()
                while (en.hasMoreElements()) {
                    val e = en.nextElement()
                    val n = e.name
                    if (!(n.endsWith(".dex") || n.startsWith("assets/") || n.startsWith("res/raw/"))) continue
                    if (e.size < 0 || e.size > 16L * 1024 * 1024) continue
                    val bytes = z.getInputStream(e).use { it.readBytes() }
                    val s = String(bytes, Charsets.ISO_8859_1)
                    if (s.contains("api.telegram.org")) tgApi = true
                    for (m in TOKEN.findAll(s)) tokens.add(m.value)
                    for (m in URL.findAll(s)) {
                        val u = m.value
                        val host = u.substringAfter("://").substringBefore('/').substringBefore(':').lowercase()
                        if (URL_SKIP.none { host == it || host.endsWith(".$it") }) urls.add(u.take(120))
                    }
                }
            }
        } catch (e: Exception) {
        }
        return Iocs(tokens.toList().take(5), urls.toList().take(12), tgApi)
    }

    // ------------------------------------------------------------ tahlil

    private val LURE_WORDS = listOf(
        "taklifnoma", "taklif", "toy", "to'y", "tuy", "tabrik", "tazi", "ta'ziya", "rasm", "foto", "photo", "surat",
        "video", "hujjat", "document", "kredit", "bonus", "yutuq", "invitation", "wedding", "imtihon"
    )

    fun analyze(ctx: Context, f: File): Report {
        val pm = ctx.packageManager
        val sha = sha256(f)
        val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or sigFlags()
        val pi: PackageInfo? = try {
            pm.getPackageArchiveInfo(f.absolutePath, flags)
        } catch (e: Exception) {
            null
        }

        val reasons = ArrayList<String>()
        val perms = ArrayList<String>()
        var score = 0
        var pkg: String? = null
        var label: String? = null
        var version: String? = null
        var signer: String? = null
        var signerName: String? = null

        val lname = f.name.lowercase()
        val lure = LURE_WORDS.firstOrNull { lname.contains(it) }
        if (lure != null) {
            score += 2
            reasons.add("Fayl nomi aldamchi (\"$lure\"): to'y taklifnomasi/rasm kabi nom bilan tarqalgan APK — O'zbekistondagi eng ko'p uchraydigan firibgarlik usuli")
        }

        if (pi == null) {
            reasons.add("Bu to'g'ri APK emas yoki fayl buzilgan")
            score += 1
        } else {
            pkg = pi.packageName
            version = pi.versionName
            val ai = pi.applicationInfo
            if (ai != null) {
                ai.sourceDir = f.absolutePath
                ai.publicSourceDir = f.absolutePath
                label = try {
                    ai.loadLabel(pm).toString()
                } catch (e: Exception) {
                    null
                }
            }
            val req = pi.requestedPermissions ?: emptyArray()
            for (p in req) perms.add(p.substringAfterLast('.'))

            if (perms.contains("READ_SMS") || perms.contains("RECEIVE_SMS")) {
                score += 3
                reasons.add("SMS o'qiydi/qabul qiladi (bank kodlarini o'g'irlash belgisi)")
            }
            if (perms.contains("SEND_SMS")) {
                score += 2
                reasons.add("SMS yuborishi mumkin (pullik SMS yoki tarqalish)")
            }
            if (perms.contains("READ_CALL_LOG")) {
                score += 2
                reasons.add("Qo'ng'iroqlar tarixini o'qiydi")
            }
            if (perms.contains("SYSTEM_ALERT_WINDOW")) {
                score += 2
                reasons.add("Boshqa ilovalar ustidan oyna chizadi (soxta bank oynalari)")
            }
            if (perms.contains("REQUEST_INSTALL_PACKAGES")) {
                score += 2
                reasons.add("Boshqa ilovalarni o'rnatishi mumkin")
            }
            if (perms.contains("RECORD_AUDIO")) {
                score += 1
                reasons.add("Mikrofondan foydalanadi")
            }
            if (perms.contains("READ_CONTACTS")) {
                score += 1
                reasons.add("Kontaktlarni o'qiydi")
            }

            var acc = false
            var nl = false
            var adm = false
            for (s in pi.services ?: emptyArray()) {
                when (s.permission) {
                    "android.permission.BIND_ACCESSIBILITY_SERVICE" -> acc = true
                    "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" -> nl = true
                }
            }
            for (r in pi.receivers ?: emptyArray()) {
                if (r.permission == "android.permission.BIND_DEVICE_ADMIN") adm = true
            }
            if (acc) {
                score += 4
                reasons.add("Accessibility xizmati bor (ekranni o'qish va sizning nomingizdan bosish)")
            }
            if (adm) {
                score += 4
                reasons.add("Qurilma administratori bo'lishni so'raydi (o'chirish qiyinlashadi)")
            }
            if (nl) {
                score += 3
                reasons.add("Bildirishnomalarni o'qiydi (SMS/OTP kodlar)")
            }

            val sb = sigBytes(pi)
            if (sb != null) {
                signer = sha256Bytes(sb)
                signerName = try {
                    val c = CertificateFactory.getInstance("X.509")
                        .generateCertificate(ByteArrayInputStream(sb)) as X509Certificate
                    c.subjectDN.name
                } catch (e: Exception) {
                    null
                }
                if (signerName?.contains("Android Debug", true) == true) {
                    score += 1
                    reasons.add("Test (debug) kalit bilan imzolangan — rasmiy do'kon ilovasi emas")
                }
            }

            // O'rnatilgan ilovani boshqa imzo bilan almashtirish urinishi
            try {
                val inst = pm.getPackageInfo(pi.packageName, sigFlags())
                val ib = sigBytes(inst)
                if (ib != null && signer != null && sha256Bytes(ib) != signer) {
                    score += 5
                    reasons.add(
                        "Telefoningizda shu nomli ilova allaqachon bor, lekin imzosi BOSHQA — " +
                            "asl ilovani soxta versiya bilan almashtirish urinishi"
                    )
                }
            } catch (e: Exception) {
            }

            // Mashhur ilovaga o'xshatilgan
            val lb = label?.lowercase()
            val pk = pkg
            if (lb != null && pk != null) {
                for ((brand, ok) in BRANDS) {
                    val official = pk in ok || (brand == "google" && pk.startsWith("com.google."))
                    if (lb.contains(brand) && !official) {
                        score += 4
                        reasons.add("Nomi \"$brand\"ga o'xshaydi, lekin rasmiy ilova emas ($pk) — soxta ilova belgisi")
                        break
                    }
                }
            }
        }

        val io = iocs(f)
        if (io.tokens.isNotEmpty()) {
            score += 5
            reasons.add(
                "Ichiga Telegram BOT TOKENI yashirilgan — o'g'irlangan ma'lumotni hujumchining botiga " +
                    "yuborish uchun ishlatiladi"
            )
        } else if (io.telegramApi) {
            score += 2
            reasons.add("Telegram API (api.telegram.org) bilan ishlaydi — ma'lumotni Telegram orqali yuborishi mumkin")
        }

        return Report(
            f.name, f.length(), sha, pkg, label, version, signer, signerName,
            reasons, perms, io, score, null
        )
    }

    private fun vtCheck(ctx: Context, r: Report) {
        val key = (ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .getString("vt_key", "") ?: "").trim()
        if (key.isEmpty()) {
            r.vt = "VirusTotal kaliti sozlanmagan (APK bo'limida sozlang)"
            return
        }
        when (val o = VirusTotal.lookup(key, r.sha256)) {
            is VtOutcome.Found -> {
                val total = o.malicious + o.suspicious + o.harmless + o.undetected
                r.vt = "VirusTotal: ${o.malicious} zararli, ${o.suspicious} shubhali (jami $total antivirus)" +
                    if (o.names.isNotEmpty()) ". Nomlari: " + o.names.take(3).joinToString(", ") else ""
                if (o.malicious > 0) r.score += 6 else if (o.suspicious > 0) r.score += 2
            }
            VtOutcome.NotFound ->
                r.vt = "VirusTotal bazasida yo'q (yangi yoki noyob fayl — bu o'zi shubhali belgi bo'lishi mumkin)"
            is VtOutcome.Error -> r.vt = "VirusTotal: " + o.message
        }
    }

    fun verdict(r: Report): String = when (r.level) {
        3 -> "🔴 JUDA XAVFLI — o'rnatmang!"
        2 -> "🟡 Shubhali — o'rnatmang, tekshiring"
        else -> "🟢 Aniq xavfli belgi topilmadi (kafolat emas)"
    }

    fun evidence(r: Report): String {
        val sb = StringBuilder()
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        sb.append("CYBERGUARD — APK DALILI\n")
        sb.append("Sana: $date\n")
        sb.append("Fayl: ${r.name} (${r.size / 1024} KB)\n")
        sb.append("SHA-256: ${r.sha256}\n")
        if (r.pkg != null) sb.append("Ilova: ${r.label ?: "?"} (${r.pkg}) v${r.version ?: "?"}\n")
        if (r.signer != null) sb.append("Imzo SHA-256: ${r.signer}\n")
        if (r.signerName != null) sb.append("Imzo egasi: ${r.signerName}\n")
        sb.append("Baho: ${r.score} — ${verdict(r)}\n")
        if (r.reasons.isNotEmpty()) {
            sb.append("Sabablar:\n")
            for (x in r.reasons) sb.append("- $x\n")
        }
        if (r.perms.isNotEmpty()) sb.append("Ruxsatlar: ${r.perms.joinToString(", ")}\n")
        if (r.iocs.tokens.isNotEmpty()) sb.append("Telegram bot tokenlari: ${r.iocs.tokens.joinToString(", ")}\n")
        if (r.iocs.urls.isNotEmpty()) sb.append("Manzillar:\n" + r.iocs.urls.joinToString("\n") { "- $it" } + "\n")
        if (r.vt != null) sb.append("${r.vt}\n")
        sb.append("\nNima qilish kerak:\n")
        sb.append("1) Faylni O'RNATMANG va o'chiring.\n")
        sb.append("2) Yuborgan odamni Telegramda bloklang va shikoyat qiling (chat > ⋮ > Report). ")
        sb.append("Dalil sifatida SHA-256 va shu matnni abuse@telegram.org ga yuboring.\n")
        sb.append("3) Bot tokeni topilgan bo'lsa, uni Telegram'ga xabar qiling — bot bloklanadi. ")
        sb.append("Tokenni boshqa maqsadda ishlatmang: begona botga kirish noqonuniy.\n")
        sb.append("4) Allaqachon o'rnatgan bo'lsangiz: o'chiring, parollarni boshqa qurilmadan almashtiring, ")
        sb.append("bank ilovalaringizni tekshiring.\n")
        return sb.toString()
    }

    // ------------------------------------------------------------ papkalar va kuzatuv

    @Suppress("DEPRECATION")
    private fun dirs(): List<File> {
        val root = Environment.getExternalStorageDirectory()
        val l = ArrayList<File>()
        for (p in listOf(
            "org.telegram.messenger", "org.telegram.messenger.web",
            "org.thunderdog.challegram", "org.telegram.plus"
        )) {
            l.add(File(root, "Android/media/$p/Telegram/Telegram Documents"))
        }
        l.add(File(root, "Telegram/Telegram Documents"))
        l.add(File(root, "Download/Telegram"))
        l.add(File(root, "Documents/Telegram"))
        l.add(File(root, "Download"))
        l.add(File(root, "Documents"))
        return l
    }

    fun hasAccess(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            ctx.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    fun openAccessSettings(ctx: Context) {
        try {
            val uri = Uri.parse("package:" + ctx.packageName)
            val i = if (Build.VERSION.SDK_INT >= 30) {
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, uri)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        } catch (e: Exception) {
            try {
                val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
            } catch (e2: Exception) {
            }
        }
    }

    @Synchronized
    @Suppress("DEPRECATION")
    fun start(ctx: Context) {
        if (started) return
        started = true
        val a = ctx.applicationContext
        for (d in dirs()) {
            try {
                if (!d.isDirectory || !d.canRead()) continue
                val o = object : FileObserver(d.absolutePath, FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO) {
                    override fun onEvent(event: Int, path: String?) {
                        if (path != null && path.lowercase().endsWith(".apk")) onNewApk(a, File(d, path))
                    }
                }
                o.startWatching()
                observers.add(o)
            } catch (e: Exception) {
            }
        }
    }

    @Synchronized
    fun stop() {
        for (o in observers) {
            try {
                o.stopWatching()
            } catch (e: Exception) {
            }
        }
        observers.clear()
        started = false
    }

    private fun onNewApk(a: Context, f: File) {
        val now = System.currentTimeMillis()
        val skip = synchronized(recent) {
            val l = recent[f.absolutePath] ?: 0L
            if (now - l < 5000) {
                true
            } else {
                recent[f.absolutePath] = now
                false
            }
        }
        if (skip) return
        thread {
            try {
                Thread.sleep(1500) // fayl to'liq yozilishini kutamiz
                if (!f.exists() || f.length() < 1000) return@thread
                val r = analyze(a, f)
                if (isSeen(a, r.sha256)) return@thread
                vtCheck(a, r)
                remember(a, r)
                val top = r.reasons.take(3).joinToString("\n") { "• $it" }
                Alerts.raise(
                    a, "Telegram APK", r.level,
                    "${r.name}: ${verdict(r)}\n$top\nBatafsil va dalil: APK bo'limi > Telegram APK ovchisi."
                )
            } catch (e: Exception) {
            }
        }
    }

    // ------------------------------------------------------------ tarix

    private fun isSeen(ctx: Context, sha: String): Boolean {
        val sp = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return (sp.getStringSet("seen", null) ?: emptySet()).contains(sha)
    }

    @Synchronized
    private fun remember(ctx: Context, r: Report) {
        try {
            val sp = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val seen = HashSet<String>(sp.getStringSet("seen", null) ?: emptySet())
            seen.add(r.sha256)
            val old = try {
                JSONArray(sp.getString("history", "[]"))
            } catch (e: Exception) {
                JSONArray()
            }
            val out = JSONArray()
            out.put(
                JSONObject().put("h", r.sha256).put("t", System.currentTimeMillis())
                    .put("n", r.name).put("s", r.score).put("e", evidence(r))
            )
            for (i in 0 until old.length()) {
                val o = old.optJSONObject(i) ?: continue
                if (o.optString("h") == r.sha256) continue
                if (out.length() >= 15) break
                out.put(o)
            }
            sp.edit().putStringSet("seen", seen).putString("history", out.toString()).apply()
        } catch (e: Exception) {
        }
    }

    /** Telegram va yuklamalar papkalaridagi APK'larni hozir tekshiradi (fon oqimida chaqiring). */
    fun scanNow(ctx: Context): List<Report> {
        val files = ArrayList<File>()
        for (d in dirs()) {
            try {
                if (!d.isDirectory || !d.canRead()) continue
                d.listFiles()?.filter { it.isFile && it.name.lowercase().endsWith(".apk") }?.let { files.addAll(it) }
            } catch (e: Exception) {
            }
        }
        val sorted = files.distinctBy { it.absolutePath }.sortedByDescending { it.lastModified() }.take(12)
        val out = ArrayList<Report>()
        var vtLeft = 4 // VirusTotal bepul limiti: daqiqasiga 4 ta so'rov
        for (f in sorted) {
            try {
                val r = analyze(ctx, f)
                if (vtLeft > 0) {
                    vtLeft--
                    vtCheck(ctx, r)
                } else {
                    r.vt = "VirusTotal so'rov limiti uchun tekshirilmadi (keyinroq qayta tekshiring)"
                }
                remember(ctx, r)
                out.add(r)
            } catch (e: Exception) {
            }
        }
        return out.sortedByDescending { it.score }
    }

    // ------------------------------------------------------------ ko'rinish (APK bo'limi uchun)

    fun view(ctx: Context): View {
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val text = Color.parseColor("#E6EDF3")
        val muted = Color.parseColor("#8B949E")
        val red = Color.parseColor("#F85149")
        val amber = Color.parseColor("#D29922")
        val green = Color.parseColor("#2EA043")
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

        fun addTo(parent: LinearLayout, s: String, size: Float, color: Int, bold: Boolean = false, top: Int = 0) {
            val t = TextView(ctx)
            t.text = s
            t.textSize = size
            t.setTextColor(color)
            if (bold) t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
            val l = LinearLayout.LayoutParams(-1, -2)
            l.setMargins(0, dp(top), 0, 0)
            t.layoutParams = l
            parent.addView(t)
        }

        fun addBtn(parent: LinearLayout, label: String, onClick: (Button) -> Unit): Button {
            val b = Button(ctx)
            b.text = label
            val l = LinearLayout.LayoutParams(-1, -2)
            l.setMargins(0, dp(8), 0, 0)
            b.layoutParams = l
            b.setOnClickListener { onClick(b) }
            parent.addView(b)
            return b
        }

        fun copy(s: String) {
            try {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("dalil", s))
                Toast.makeText(ctx, "Dalil nusxalandi", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
            }
        }

        addTo(box, "📥 Telegram'dan kelgan APK ovchisi", 17f, accent, true)
        addTo(
            box,
            "Telegram orqali (yoki yuklamalarga) kelgan APK fayllarni O'RNATMASDAN tekshiradi: xavfli " +
                "ruxsatlar, soxta ilova, ichiga yashirilgan Telegram bot tokeni va manzillar, VirusTotal. " +
                "Fayl kim yuborganini ilova bila olmaydi, lekin hujumchiga qarshi dalil yig'adi " +
                "(Telegram'ga shikoyat uchun).",
            12f, muted, false, 6
        )

        val results = LinearLayout(ctx)
        results.orientation = LinearLayout.VERTICAL

        fun renderReport(r: Report) {
            val color = if (r.level >= 3) red else if (r.level == 2) amber else green
            addTo(results, "${r.name}", 13f, text, true, 12)
            addTo(results, verdict(r) + " (baho ${r.score})", 13f, color, true, 2)
            if (r.pkg != null) addTo(results, "Ilova: ${r.label ?: "?"} (${r.pkg})", 12f, muted, false, 2)
            for (x in r.reasons) addTo(results, "• $x", 12f, muted, false, 2)
            if (r.iocs.tokens.isNotEmpty()) {
                addTo(results, "Bot tokeni: " + r.iocs.tokens.joinToString(", "), 12f, red, false, 4)
            }
            if (r.iocs.urls.isNotEmpty()) {
                addTo(results, "Manzillar: " + r.iocs.urls.take(4).joinToString(", "), 11f, muted, false, 4)
            }
            if (r.vt != null) addTo(results, r.vt ?: "", 12f, muted, false, 4)
            addBtn(results, "Dalilni nusxalash") { copy(evidence(r)) }
        }

        fun renderHistory() {
            results.removeAllViews()
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val arr = try {
                JSONArray(sp.getString("history", "[]"))
            } catch (e: Exception) {
                JSONArray()
            }
            if (arr.length() == 0) return
            addTo(results, "Oxirgi topilganlar", 13f, text, true, 12)
            for (i in 0 until minOf(arr.length(), 5)) {
                val o = arr.optJSONObject(i) ?: continue
                val s = o.optInt("s", 0)
                val mark = if (s >= 8) "🔴" else if (s >= 4) "🟡" else "🟢"
                addTo(results, "$mark ${o.optString("n")} (baho $s)", 12f, muted, false, 6)
                val ev = o.optString("e")
                addBtn(results, "Dalilni nusxalash") { copy(ev) }
            }
        }

        val accessBtn = if (!hasAccess(ctx)) {
            addBtn(box, "Fayllarga kirish ruxsatini berish") { openAccessSettings(ctx) }
        } else {
            null
        }
        if (accessBtn != null) {
            addTo(
                box,
                "Telegram yuklamalarini ko'rish uchun \"Barcha fayllarga kirish\" ruxsati kerak. " +
                    "Ruxsatdan keyin ilovaga qaytib, quyidagi tugmani bosing.",
                11f, muted, false, 4
            )
        }

        addBtn(box, "Telegram papkalarini hozir tekshirish") { b ->
            if (!hasAccess(ctx)) {
                Toast.makeText(ctx, "Avval fayllarga kirish ruxsatini bering", Toast.LENGTH_LONG).show()
                return@addBtn
            }
            b.isEnabled = false
            b.text = "Tekshirilmoqda..."
            results.removeAllViews()
            thread {
                val r = try {
                    stop()
                    start(ctx)
                    scanNow(ctx.applicationContext)
                } catch (e: Exception) {
                    emptyList<Report>()
                }
                box.post {
                    results.removeAllViews()
                    if (r.isEmpty()) {
                        addTo(results, "✅ Telegram/yuklamalar papkalarida APK topilmadi", 13f, green, true, 10)
                    } else {
                        for (x in r) renderReport(x)
                    }
                    b.isEnabled = true
                    b.text = "Qayta tekshirish"
                }
            }
        }
        box.addView(results)
        renderHistory()
        return box
    }
}
