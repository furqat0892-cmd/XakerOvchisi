package uz.xakerovchisi

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread

/**
 * Har bir ulanish urinishini alohida yozadi (vaqt UTC, IP, port, yuborilgan boshlang'ich matn)
 * va CSV fayl sifatida beradi — provayder yoki huquqni muhofaza qilish organlariga dalil uchun.
 * Fayl faqat telefoningizda turadi; Telegram'ga yuborish siz sozlagan bot orqali bo'ladi.
 */
object AttemptLog {
    private const val FILE = "attempts.csv"
    private const val MAX_BYTES = 2L * 1024 * 1024
    private const val HEADER = "utc_time,epoch_ms,ip,port,first_bytes\n"
    private const val PREFS = "attempt_log"

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, FILE)

    private fun csv(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""

    @Synchronized
    fun record(ctx: Context, ip: String, port: Int, payload: String) {
        try {
            val f = file(ctx)
            if (f.exists() && f.length() > MAX_BYTES) {
                val old = File(f.parentFile, "attempts_old.csv")
                old.delete()
                f.renameTo(old)
            }
            val fresh = !f.exists() || f.length() == 0L
            val now = System.currentTimeMillis()
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            val line = "${sdf.format(Date(now))},$now,$ip,$port,${csv(payload)}\n"
            f.appendText((if (fresh) HEADER else "") + line)
        } catch (e: Exception) {
        }
    }

    @Synchronized
    fun count(ctx: Context): Int {
        val f = file(ctx)
        if (!f.exists()) return 0
        return try {
            f.useLines { it.count() } - 1
        } catch (e: Exception) {
            0
        }.coerceAtLeast(0)
    }

    @Synchronized
    fun clear(ctx: Context) {
        file(ctx).delete()
        File(ctx.applicationContext.filesDir, "attempts_old.csv").delete()
    }

    /** Ulashish uchun nusxa (FileProvider faqat reports/ papkasini ko'radi). */
    @Synchronized
    private fun exportCopy(ctx: Context): File? {
        val f = file(ctx)
        if (!f.exists() || f.length() == 0L) return null
        val dir = File(ctx.getExternalFilesDir(null), "reports")
        dir.mkdirs()
        val out = File(dir, "hujumlar_jurnali.csv")
        f.copyTo(out, overwrite = true)
        return out
    }

    fun share(ctx: Context) {
        val out = exportCopy(ctx)
        if (out == null) {
            Toast.makeText(ctx, "Jurnal hali bo'sh", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", out)
        val i = Intent(Intent.ACTION_SEND)
        i.type = "text/csv"
        i.putExtra(Intent.EXTRA_STREAM, uri)
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val ch = Intent.createChooser(i, "Jurnalni ulashish")
        ch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(ch)
    }

    /** Telegram'ga fayl sifatida yuboradi (sozlangan bot orqali). Fon oqimida chaqiring. */
    fun sendToTelegram(ctx: Context): Boolean {
        val app = ctx.applicationContext
        val p = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val token = (p.getString("tg_token", "") ?: "").trim()
        val chat = (p.getString("tg_chat", "") ?: "").trim()
        val f = file(app)
        if (token.isEmpty() || chat.isEmpty() || !f.exists() || f.length() == 0L) return false
        return try {
            val boundary = "----cg" + System.currentTimeMillis()
            val c = URL("https://api.telegram.org/bot$token/sendDocument").openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 10000
            c.readTimeout = 20000
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            c.outputStream.use { os ->
                fun w(s: String) = os.write(s.toByteArray(Charsets.UTF_8))
                w("--$boundary\r\nContent-Disposition: form-data; name=\"chat_id\"\r\n\r\n$chat\r\n")
                w("--$boundary\r\nContent-Disposition: form-data; name=\"caption\"\r\n\r\nCyberGuard: hujumlar jurnali (zaxira)\r\n")
                w("--$boundary\r\nContent-Disposition: form-data; name=\"document\"; filename=\"hujumlar_jurnali.csv\"\r\n")
                w("Content-Type: text/csv\r\n\r\n")
                f.inputStream().use { it.copyTo(os) }
                w("\r\n--$boundary--\r\n")
            }
            val ok = c.responseCode == 200
            c.disconnect()
            ok
        } catch (e: Exception) {
            false
        }
    }

    /** Kundalik zaxira: jurnal oxirgi yuborishdan beri o'zgargan bo'lsa Telegram'ga yuboradi. */
    fun dailyBackup(ctx: Context) {
        try {
            val app = ctx.applicationContext
            val f = file(app)
            if (!f.exists()) return
            val sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val stamp = f.length().toString() + ":" + f.lastModified()
            if (sp.getString("last_backup", "") == stamp) return
            if (sendToTelegram(app)) sp.edit().putString("last_backup", stamp).apply()
        } catch (e: Exception) {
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

        addTo("🗂 Hujumlar jurnali (dalil)", 17f, accent, true)
        addTo(
            "Har bir urinish alohida yoziladi: aniq vaqt (UTC), IP, port va yuborilgan boshlang'ich matn. " +
                "CSV ko'rinishida politsiya yoki provayderga berish mumkin. Kuniga bir marta o'zgargan jurnal " +
                "Telegram'ga zaxira sifatida yuboriladi (bot sozlangan bo'lsa).",
            12f, muted, false, 6
        )
        val info = addTo("", 13f, text, true, 8)
        fun refresh() {
            info.text = "Yozilgan urinishlar: ${count(ctx)}"
        }
        refresh()

        fun btn(label: String, f: () -> Unit) {
            val b = Button(ctx)
            b.text = label
            b.setOnClickListener { f() }
            box.addView(b)
        }
        btn("CSV faylni ulashish") { share(ctx) }
        btn("Telegram'ga hozir yuborish") {
            Toast.makeText(ctx, "Yuborilmoqda...", Toast.LENGTH_SHORT).show()
            thread {
                val ok = sendToTelegram(ctx)
                info.post {
                    Toast.makeText(
                        ctx,
                        if (ok) "Yuborildi" else "Yuborilmadi (bot sozlanmagan yoki jurnal bo'sh)",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        btn("Yangilash") { refresh() }
        btn("Jurnalni tozalash") {
            clear(ctx)
            refresh()
        }
        return box
    }
}
