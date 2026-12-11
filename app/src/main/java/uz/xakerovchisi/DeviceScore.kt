package uz.xakerovchisi

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Qurilma xavfsizlik bali (0-100). Ekran qulfi, root, xavfsizlik yamog'i, USB debugging,
 * Android versiyasi va boshqa oddiy belgilar bo'yicha hisoblanadi va nima tuzatish
 * kerakligini ko'rsatadi.
 */
object DeviceScore {

    data class Item(val title: String, val points: Int, val max: Int, val fix: String) {
        val ok: Boolean get() = points >= max
    }

    data class Result(val score: Int, val items: List<Item>)

    fun check(ctx: Context): Result {
        val items = ArrayList<Item>()

        // 1. Ekran qulfi (25)
        val secure = try {
            (ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceSecure == true
        } catch (e: Exception) {
            false
        }
        items.add(
            Item(
                "Ekran qulfi (PIN/parol/barmoq izi)", if (secure) 25 else 0, 25,
                "Sozlamalar > Ekran qulfi orqali PIN yoki parol qo'ying."
            )
        )

        // 2. Root (20)
        val rooted = try { RootCheck.check(ctx).rooted } catch (e: Exception) { false }
        items.add(
            Item(
                "Qurilma root qilinmagan", if (rooted) 0 else 20, 20,
                "Root qilingan telefonda boshqa dastur ma'lumotlarga kira oladi. Buni o'zingiz qilmagan bo'lsangiz, ehtiyot bo'ling."
            )
        )

        // 3. Xavfsizlik yamog'i (20)
        var patchPoints = 0
        var patchFix = "Sozlamalar > Tizim yangilanishi orqali yangilang."
        try {
            val s = Build.VERSION.SECURITY_PATCH
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(s)
            if (d != null) {
                val days = (Date().time - d.time) / 86_400_000L
                patchPoints = when {
                    days <= 90 -> 20
                    days <= 180 -> 10
                    else -> 0
                }
                patchFix = "Xavfsizlik yamog'i $s (taxminan $days kun oldingi). " + patchFix
            }
        } catch (e: Exception) {
        }
        items.add(Item("Xavfsizlik yamog'i yangi", patchPoints, 20, patchFix))

        // 4. USB debugging (15)
        val adb = try {
            Settings.Global.getInt(ctx.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        } catch (e: Exception) {
            false
        }
        items.add(
            Item(
                "USB debugging o'chiq", if (adb) 0 else 15, 15,
                "Dasturchi sozlamalarida USB debugging ni o'chiring. Yoqiq bo'lsa, kompyuter orqali telefonga kirish osonlashadi."
            )
        )

        // 5. Android versiyasi (10)
        val verPoints = when {
            Build.VERSION.SDK_INT >= 33 -> 10
            Build.VERSION.SDK_INT >= 30 -> 5
            else -> 0
        }
        items.add(
            Item(
                "Android versiyasi yangi (13+)", verPoints, 10,
                "Hozirgi versiya: Android ${Build.VERSION.RELEASE}. Eski versiyalar yangi yamoq olmaydi."
            )
        )

        // 6. Dasturchi rejimi (5)
        val dev = try {
            Settings.Global.getInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        } catch (e: Exception) {
            false
        }
        items.add(
            Item(
                "Dasturchi rejimi o'chiq", if (dev) 0 else 5, 5,
                "Kerak bo'lmasa, Sozlamalar > Dasturchilar uchun bo'limidan o'chiring."
            )
        )

        // 7. Ekran o'chish vaqti (5)
        val timeout = try {
            Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 60_000)
        } catch (e: Exception) {
            60_000
        }
        items.add(
            Item(
                "Ekran tez o'chadi (2 daqiqagacha)", if (timeout <= 120_000) 5 else 0, 5,
                "Sozlamalar > Ekran > Ekran o'chish vaqtini 30 soniya yoki 1 daqiqa qiling."
            )
        )

        return Result(items.sumOf { it.points }, items)
    }

    /** Hisob bo'limiga qo'yiladigan tayyor ko'rinish. */
    fun view(ctx: Context): View {
        val r = try {
            check(ctx)
        } catch (e: Exception) {
            return TextView(ctx)
        }
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val scoreColor = when {
            r.score >= 80 -> Color.parseColor("#2EA043")
            r.score >= 50 -> Color.parseColor("#D29922")
            else -> Color.parseColor("#F85149")
        }

        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(14), dp(14), dp(14), dp(14))
        val bg = GradientDrawable()
        bg.setColor(Color.parseColor("#161B22"))
        bg.cornerRadius = dp(12).toFloat()
        bg.setStroke(dp(2), scoreColor)
        box.background = bg
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(0, 0, 0, dp(12))
        box.layoutParams = lp

        fun line(text: String, size: Float, color: Int, bold: Boolean = false, top: Int = 0) {
            val t = TextView(ctx)
            t.text = text
            t.textSize = size
            t.setTextColor(color)
            if (bold) t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
            val l = LinearLayout.LayoutParams(-1, -2)
            l.setMargins(0, dp(top), 0, 0)
            t.layoutParams = l
            box.addView(t)
        }

        val label = when {
            r.score >= 80 -> "yaxshi"
            r.score >= 50 -> "o'rtacha"
            else -> "xavfli"
        }
        line("🛡 Qurilma xavfsizlik bali: ${r.score}/100 ($label)", 17f, scoreColor, true)
        for (it in r.items) {
            if (it.ok) {
                line("✅ ${it.title}", 13f, Color.parseColor("#E6EDF3"), false, 8)
            } else {
                line("⚠️ ${it.title} (${it.points}/${it.max})", 13f, Color.parseColor("#E6EDF3"), true, 8)
                line(it.fix, 12f, Color.parseColor("#8B949E"), false, 2)
            }
        }
        return box
    }
}
