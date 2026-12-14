package uz.xakerovchisi

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import kotlin.concurrent.thread
import kotlin.math.sqrt

/**
 * Hujum izlash (Threat Hunting): kiberxavfsizlik mutaxassislari buzilgan qurilmani qanday
 * tekshirsa, shunday izlaydi. Hech narsa "ushlab olmaydi" va hech kimga hujum qilmaydi —
 * faqat telefondagi XAKER IZLARINI (compromise indicators) topadi:
 *  1) qo'lda o'rnatilgan sertifikatlar (MITM — trafikni o'qish belgisi);
 *  2) tizimda o'rnatilgan proksi (trafikni boshqa serverga yo'naltirish);
 *  3) ADB (kompyuterdan masofadan boshqarish) ochiqligi;
 *  4) Qurilma administratori huquqi olgan notanish ilovalar;
 *  5) rasmiy do'kondan tashqari ilovalar Accessibility / bildirishnoma o'qish ruxsatida;
 *  6) muntazam aloqa (beaconing) — ilova bir xil domenga bir xil oraliqda murojaat qilishi
 *     (zararli dasturlarning boshqaruv serveri bilan aloqasi uchun xos). DNS kuzatuvi yoqilgan
 *     bo'lsa ishlaydi.
 */
object HuntScanner {

    data class Finding(val key: String, val level: Int, val title: String, val detail: String)

    private val STORES = setOf(
        "com.android.vending", "com.sec.android.app.samsungapps",
        "com.xiaomi.mipicks", "com.huawei.appmarket"
    )

    // ------------------------------------------------------------ beacon (muntazam aloqa) kuzatuvi

    private val times = HashMap<String, ArrayList<Long>>()

    private val SKIP = listOf(
        "google.com", "googleapis.com", "gstatic.com", "gvt1.com", "gvt2.com", "android.com",
        "googleusercontent.com", "whatsapp.net", "whatsapp.com", "telegram.org", "t.me",
        "facebook.com", "fbcdn.net", "instagram.com", "apple.com", "icloud.com",
        "microsoft.com", "live.com", "cloudflare.com", "akamaiedge.net", "akamai.net",
        "githubusercontent.com", "github.com"
    )

    /** DomainLog.record ichidan har bir DNS so'rovida chaqiriladi. */
    fun noteDns(domain: String, app: String?) {
        try {
            val d = domain.lowercase().trimEnd('.')
            if (d.isEmpty()) return
            if (SKIP.any { d == it || d.endsWith(".$it") }) return
            val k = (app ?: "?") + "|" + d
            val now = System.currentTimeMillis()
            synchronized(times) {
                if (times.size > 400) times.clear()
                val l = times.getOrPut(k) { ArrayList() }
                if (l.isEmpty() || now - l[l.size - 1] >= 5000) {
                    l.add(now)
                    if (l.size > 40) l.removeAt(0)
                }
            }
        } catch (e: Exception) {
        }
    }

    private fun beacons(): List<Finding> {
        val res = ArrayList<Finding>()
        synchronized(times) {
            for ((k, l) in times) {
                if (l.size < 8) continue
                val iv = ArrayList<Double>()
                for (i in 1 until l.size) iv.add((l[i] - l[i - 1]) / 1000.0)
                val mean = iv.average()
                if (mean < 20.0 || mean > 7200.0) continue
                val sd = sqrt(iv.map { (it - mean) * (it - mean) }.average())
                val span = (l[l.size - 1] - l[0]) / 60000
                if (sd / mean < 0.2 && span >= 10) {
                    val app = k.substringBefore("|")
                    val dom = k.substringAfter("|")
                    val susp = DomainHeuristic.isSuspicious(dom)
                    res.add(
                        Finding(
                            "beacon:$k", if (susp) 3 else 2,
                            "Muntazam aloqa: $dom",
                            "Ilova: $app. Taxminan har ${mean.toInt()} soniyada bir xil domenga murojaat " +
                                "(${l.size} marta, ${span} daqiqa davomida). Zararli dasturlar boshqaruv " +
                                "serveri bilan shunday bog'lanadi, lekin ko'p oddiy ilovalar ham shunday " +
                                "qiladi (yangilanish, reklama). Ilova sizga tanish bo'lmasa, tekshiring." +
                                if (susp) " Domen nomi ham shubhali ko'rinadi!" else ""
                        )
                    )
                }
            }
        }
        return res
    }

    // ------------------------------------------------------------ yordamchilar

    @Suppress("DEPRECATION")
    private fun installer(pm: PackageManager, pkg: String): String? {
        return if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(pkg).installingPackageName
        } else {
            pm.getInstallerPackageName(pkg)
        }
    }

    /** Tizim ilovasi yoki rasmiy do'kondan o'rnatilgan bo'lsa true. */
    private fun known(ctx: Context, pkg: String): Boolean {
        return try {
            val pm = ctx.packageManager
            val ai = pm.getApplicationInfo(pkg, 0)
            val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val inst = installer(pm, pkg)
            system || (inst != null && inst in STORES)
        } catch (e: Exception) {
            false
        }
    }

    private fun label(ctx: Context, pkg: String): String {
        return try {
            ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }
    }

    private fun probe(host: String, port: Int): Boolean {
        return try {
            Socket().use {
                it.connect(InetSocketAddress(host, port), 300)
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun enabledPkgs(ctx: Context, key: String): List<String> {
        val raw: String = (try {
            Settings.Secure.getString(ctx.contentResolver, key)
        } catch (e: Exception) {
            null
        }) ?: ""
        return raw.split(":")
            .mapNotNull { ComponentName.unflattenFromString(it)?.packageName }
            .filter { it != ctx.packageName }
            .distinct()
    }

    // ------------------------------------------------------------ asosiy tekshiruv

    /** Tarmoq so'rovi qilishi mumkin (local port tekshiruvi) — fon oqimida chaqiring. */
    fun scan(ctx: Context): List<Finding> {
        val out = ArrayList<Finding>()

        // 1) Qo'lda o'rnatilgan sertifikatlar
        try {
            val ks = KeyStore.getInstance("AndroidCAStore")
            ks.load(null, null)
            val names = ArrayList<String>()
            val en = ks.aliases()
            while (en.hasMoreElements()) {
                val al = en.nextElement()
                if (al.startsWith("user:")) {
                    val c = ks.getCertificate(al) as? X509Certificate
                    names.add(c?.subjectDN?.name?.take(60) ?: al)
                }
            }
            if (names.isNotEmpty()) {
                out.add(
                    Finding(
                        "ca", 3, "Qo'lda o'rnatilgan sertifikatlar: ${names.size} ta",
                        "Bunday sertifikat orqali hujumchi shifrlangan trafikingizni o'qiy olishi mumkin " +
                            "(MITM). Agar buni siz yoki ish joyingiz o'rnatmagan bo'lsa — Sozlamalar > " +
                            "Xavfsizlik > Sertifikatlar bo'limidan o'chiring.\n" + names.joinToString("\n") { "• $it" }
                    )
                )
            }
        } catch (e: Exception) {
        }

        // 2) Tizim proksisi
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val p = cm.defaultProxy
            val host = p?.host
            if (p != null && !host.isNullOrEmpty()) {
                out.add(
                    Finding(
                        "proxy", 3, "Tizimda proksi o'rnatilgan: $host:${p.port}",
                        "Barcha internet trafigingiz shu server orqali o'tmoqda. Siz o'rnatmagan bo'lsangiz — " +
                            "Wi-Fi sozlamalaridan proksini o'chiring."
                    )
                )
            }
        } catch (e: Exception) {
        }

        // 3) ADB (kompyuterdan masofadan boshqarish)
        try {
            val cr = ctx.contentResolver
            val adb = Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1
            val wifi = Settings.Global.getInt(cr, "adb_wifi_enabled", 0) == 1
            val tcp = !HoneypotService.running && probe("127.0.0.1", 5555)
            if (wifi || tcp) {
                out.add(
                    Finding(
                        "adb_net", 3, "ADB tarmoq orqali ochiq",
                        "Bir tarmoqdagi kompyuter telefoningizni ADB orqali boshqarishi mumkin. " +
                            "Dasturchi sozlamalarida \"Wi-Fi orqali debugging\" va \"USB debugging\"ni o'chiring."
                    )
                )
            } else if (adb) {
                out.add(
                    Finding(
                        "adb_usb", 1, "USB debugging yoqilgan",
                        "Kabel orqali ulangan kompyuter telefonga kira oladi. Kerak bo'lmasa o'chiring."
                    )
                )
            }
        } catch (e: Exception) {
        }

        // 4) Qurilma administratori notanish ilovalar
        try {
            val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admins = dpm.activeAdmins
            if (admins != null) {
                for (a in admins) {
                    val pkg = a.packageName
                    if (pkg == ctx.packageName || known(ctx, pkg)) continue
                    out.add(
                        Finding(
                            "admin:$pkg", 3, "Qurilma administratori: ${label(ctx, pkg)}",
                            "$pkg ilovasi qurilma administratori huquqiga ega va uni o'chirish qiyin. " +
                                "Josuslik va blokirovka dasturlari shunday himoyalanadi. O'zingiz bermagan " +
                                "bo'lsangiz: Sozlamalar > Xavfsizlik > Qurilma administratorlari."
                        )
                    )
                }
            }
        } catch (e: Exception) {
        }

        // 5) Rasmiy do'kondan tashqari ilovalar Accessibility / bildirishnoma o'qishda
        try {
            val trusted = SpyWatch.trusted(ctx)
            val groups = listOf(
                Triple("enabled_accessibility_services", "acc", "Accessibility (ekranni o'qish/bosish)"),
                Triple("enabled_notification_listeners", "nl", "bildirishnomalarni o'qish")
            )
            for ((key, tag, what) in groups) {
                for (pkg in enabledPkgs(ctx, key)) {
                    if (pkg in trusted || known(ctx, pkg)) continue
                    out.add(
                        Finding(
                            "$tag:$pkg", 3, "${label(ctx, pkg)}: $what ruxsati",
                            "$pkg rasmiy do'kondan o'rnatilmagan, lekin $what ruxsatiga ega. Bank " +
                                "troyanlari va josuslik dasturlari shunday ishlaydi. O'zingizniki bo'lsa — " +
                                "e'tibor bermang, bo'lmasa o'chiring."
                        )
                    )
                }
            }
        } catch (e: Exception) {
        }

        // 6) Muntazam aloqa (beacon)
        out.addAll(beacons())

        return out.sortedByDescending { it.level }
    }

    /** Har kuni (kunlik xulosa bilan birga) tekshiradi, yangi XAVFLI izlar topilsa ogohlantiradi. */
    fun dailyCheck(ctx: Context) {
        try {
            val app = ctx.applicationContext
            val found = scan(app).filter { it.level >= 3 }
            val sp = app.getSharedPreferences("hunt", Context.MODE_PRIVATE)
            val seen = HashSet<String>(sp.getStringSet("seen", null) ?: emptySet())
            val fresh = found.filter { it.key !in seen }
            sp.edit().putStringSet("seen", HashSet<String>(found.map { it.key })).apply()
            if (fresh.isNotEmpty()) {
                Alerts.raise(
                    app, "Hujum izlari", 3,
                    "Qurilmada yangi xavfli izlar topildi:\n" + fresh.joinToString("\n") { "• " + it.title } +
                        "\nBatafsil: Hisob bo'limi > Hujum izlash."
                )
            }
        } catch (e: Exception) {
        }
    }

    // ------------------------------------------------------------ ko'rinish (Hisob bo'limi uchun)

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

        addTo(box, "🔎 Hujum izlash (xaker izlari)", 17f, accent, true)
        addTo(
            box,
            "Kiberxavfsizlik mutaxassislari buzilgan telefonni shunday tekshiradi: begona sertifikat, " +
                "proksi, ochiq ADB, yashirin administrator, shubhali ilovalar va muntazam (beacon) aloqa.",
            12f, muted, false, 6
        )

        val btn = Button(ctx)
        btn.text = "Hozir tekshirish"
        val blp = LinearLayout.LayoutParams(-1, -2)
        blp.setMargins(0, dp(10), 0, dp(6))
        btn.layoutParams = blp
        box.addView(btn)

        val results = LinearLayout(ctx)
        results.orientation = LinearLayout.VERTICAL
        box.addView(results)

        btn.setOnClickListener {
            btn.isEnabled = false
            btn.text = "Tekshirilmoqda..."
            results.removeAllViews()
            thread {
                val r = try {
                    scan(ctx.applicationContext)
                } catch (e: Exception) {
                    emptyList<Finding>()
                }
                box.post {
                    results.removeAllViews()
                    if (r.isEmpty()) {
                        addTo(results, "✅ Hujum izlari topilmadi", 14f, green, true, 4)
                    } else {
                        val high = r.count { it.level >= 3 }
                        val head = if (high > 0) "$high ta xavfli, ${r.size - high} ta boshqa belgi topildi"
                        else "${r.size} ta belgi topildi (xavfli emas)"
                        addTo(results, head, 14f, if (high > 0) red else amber, true, 4)
                        for (f in r) {
                            val mark = when {
                                f.level >= 3 -> "🔴"
                                f.level == 2 -> "🟡"
                                else -> "ℹ️"
                            }
                            addTo(results, "$mark ${f.title}", 13f, text, true, 10)
                            addTo(results, f.detail, 12f, muted, false, 2)
                        }
                    }
                    addTo(
                        results,
                        "Eslatma: muntazam aloqa (beacon) tekshiruvi faqat Tuzoq bo'limida DNS kuzatuvi " +
                            "yoqilgan va ma'lum vaqt ishlagan bo'lsa ma'lumot yig'adi.",
                        11f, muted, false, 10
                    )
                    btn.isEnabled = true
                    btn.text = "Qayta tekshirish"
                }
            }
        }
        return box
    }
}
