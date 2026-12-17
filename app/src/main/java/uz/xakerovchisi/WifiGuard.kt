package uz.xakerovchisi

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Soxta Wi-Fi (Evil Twin) aniqlash: bir xil nomli, lekin boshqa qurilmadan tarqatilayotgan
 * yoki shifrsiz nusxa tarmoqni, ochiq/zaif shifrli tarmoqni va ilgari ko'rilmagan routerni topadi.
 * Eslatma: bir nechta router/repeater bor uy yoki ofisda "bir nom, ko'p qurilma" normal holat bo'lishi mumkin.
 */
object WifiGuard {
    private const val PREFS = "wifi_guard"
    const val REQ_LOC = 4712

    data class Finding(val level: Int, val text: String)

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasPerm(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun secClass(cap: String): String = when {
        cap.contains("WEP") -> "WEP"
        cap.contains("SAE") || cap.contains("WPA3") -> "WPA3"
        cap.contains("WPA") -> "WPA"
        cap.contains("OWE") -> "OWE"
        else -> "OCHIQ"
    }

    private fun trusted(ctx: Context, ssid: String): MutableSet<String> =
        (sp(ctx).getStringSet("t_$ssid", emptySet()) ?: emptySet()).toMutableSet()

    fun trust(ctx: Context, ssid: String, bssid: String) {
        val s = trusted(ctx, ssid)
        s.add(bssid)
        sp(ctx).edit().putStringSet("t_$ssid", s).apply()
    }

    data class Report(val ssid: String?, val bssid: String?, val findings: List<Finding>)

    @Suppress("DEPRECATION")
    fun scan(ctx: Context): Report {
        val out = ArrayList<Finding>()
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return Report(null, null, listOf(Finding(1, "Wi-Fi moduli topilmadi.")))
        if (!wm.isWifiEnabled) return Report(null, null, listOf(Finding(1, "Wi-Fi o'chiq.")))
        val info = try { wm.connectionInfo } catch (e: Exception) { null }
        val ssid = info?.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
        val bssid = info?.bssid?.lowercase()?.takeIf { it != "02:00:00:00:00:00" }
        val results: List<ScanResult> = try { wm.scanResults ?: emptyList() } catch (e: SecurityException) { emptyList() }

        if (ssid == null) {
            out.add(Finding(1, "Wi-Fi'ga ulanmagansiz (yoki joylashuv xizmati o'chiq — Android Wi-Fi nomini joylashuvsiz bermaydi)."))
        } else {
            val mine = results.firstOrNull { it.BSSID.equals(bssid, true) }
            val mySec = mine?.let { secClass(it.capabilities ?: "") }
            if (mySec == "OCHIQ") out.add(Finding(2, "«$ssid» ochiq tarmoq: trafikingiz shifrlanmagan, hamma ko'ra oladi. Bank/parol kiritmang, VPN ishlating."))
            if (mySec == "WEP") out.add(Finding(2, "«$ssid» eskirgan WEP shifrlashdan foydalanadi — bir necha daqiqada buziladi."))

            val twins = results.filter { it.SSID == ssid }
            val classes = twins.map { secClass(it.capabilities ?: "") }.toSet()
            if (twins.size > 1 && classes.size > 1 && classes.contains("OCHIQ")) {
                out.add(
                    Finding(
                        3,
                        "⚠️ EVIL TWIN belgisi: «$ssid» nomli tarmoq ham shifrli, ham SHIFRSIZ shaklda tarqatilyapti. " +
                            "Soxta nusxaga ulanib qolmagan ekaningizga ishonch hosil qiling — uzilib qayta ulaning."
                    )
                )
            } else if (twins.size > 1) {
                out.add(Finding(1, "«$ssid» nomi bilan ${twins.size} ta ulanish nuqtasi ko'rinyapti (repeater/mesh bo'lishi mumkin)."))
            }

            if (bssid != null) {
                val known = trusted(ctx, ssid)
                if (known.isEmpty()) {
                    trust(ctx, ssid, bssid)
                    out.add(Finding(1, "«$ssid» birinchi marta ko'rildi — router (MAC) eslab qolindi."))
                } else if (!known.contains(bssid)) {
                    out.add(
                        Finding(
                            2,
                            "«$ssid» nomi bilan ILGARI ko'rilmagan qurilma ($bssid) ga ulangansiz. Uyingiz/ofisingizdagi yangi " +
                                "repeater bo'lmasa — bu soxta router bo'lishi mumkin."
                        )
                    )
                }
            }
        }
        val openNear = results.filter { secClass(it.capabilities ?: "") == "OCHIQ" && !it.SSID.isNullOrBlank() }
            .map { it.SSID }.toSet()
        if (openNear.isNotEmpty() && out.none { it.level >= 3 }) {
            out.add(Finding(1, "Yaqinda ${openNear.size} ta ochiq (shifrsiz) tarmoq bor — ularga ulanmang."))
        }
        if (out.isEmpty()) out.add(Finding(0, "Shubhali belgi topilmadi."))
        return Report(ssid, bssid, out)
    }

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

        addTo(box, "📡 Soxta Wi-Fi (Evil Twin) tekshiruvi", 17f, accent, true)
        addTo(
            box,
            "Jamoat joyida (kafe, aeroport, mehmonxona) ulanishdan oldin bosing: bir xil nomli soxta nusxa, " +
                "ochiq tarmoq va notanish routerni topadi.",
            12f, muted, false, 6
        )
        val b = Button(ctx)
        b.text = "Wi-Fi'ni tekshirish"
        box.addView(b)
        val res = LinearLayout(ctx)
        res.orientation = LinearLayout.VERTICAL
        box.addView(res)

        b.setOnClickListener {
            res.removeAllViews()
            if (!hasPerm(ctx)) {
                val a = ctx as? Activity
                if (a != null) a.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), REQ_LOC)
                addTo(
                    res,
                    "Android Wi-Fi ro'yxatini faqat joylashuv ruxsati bilan beradi. Ruxsat berib, tugmani qayta bosing " +
                        "(joylashuv xizmati ham yoqilgan bo'lishi kerak). Joylashuv hech qayerga yuborilmaydi.",
                    12f, amber, false, 8
                )
                return@setOnClickListener
            }
            val r = scan(ctx)
            if (r.ssid != null) addTo(res, "Ulangan: ${r.ssid}  (${r.bssid ?: "?"})", 13f, text, true, 8)
            for (f in r.findings) {
                val c = when (f.level) { 3 -> red; 2 -> amber; 0 -> green; else -> muted }
                addTo(res, "• " + f.text, 12f, c, f.level >= 2, 6)
            }
            val ss = r.ssid
            val bs = r.bssid
            if (ss != null && bs != null) {
                val t = Button(ctx)
                t.text = "Bu routerga ishonaman"
                t.setOnClickListener {
                    trust(ctx, ss, bs)
                    t.text = "Eslab qolindi ✓"
                    t.isEnabled = false
                }
                res.addView(t)
            }
        }
        return box
    }
}
