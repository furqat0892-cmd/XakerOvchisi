package uz.xakerovchisi

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.telecom.Call
import android.telecom.CallScreeningService
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Qo'ng'iroq to'sig'i: belgilangan raqam boshlanishi (masalan 78) yoki aniq raqamlardan
 * kelgan qo'ng'iroqlarni telefon jiringlamasdan avtomatik rad etadi.
 * Ishlashi uchun ilova "Qo'ng'iroq filtri" roliga ega bo'lishi kerak (Android 10+).
 */
object CallBlock {
    private const val PREFS = "call_block"
    const val REQ_ROLE = 4711

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = sp(ctx).getBoolean("enabled", true)
    fun setEnabled(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("enabled", v).apply()
    fun count(ctx: Context) = sp(ctx).getInt("count", 0)

    private fun getList(ctx: Context, key: String, def: List<String>): MutableList<String> {
        val s = sp(ctx).getString(key, null) ?: return def.toMutableList()
        return s.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
    }

    private fun putList(ctx: Context, key: String, l: List<String>) {
        sp(ctx).edit().putString(key, l.joinToString(",")).apply()
    }

    fun prefixes(ctx: Context) = getList(ctx, "prefixes", listOf("78"))
    fun numbers(ctx: Context) = getList(ctx, "numbers", emptyList())
    fun allow(ctx: Context) = getList(ctx, "allow", emptyList())

    private fun digits(s: String) = s.filter { it.isDigit() }

    /** O'zbekiston milliy raqami (9 raqam) yoki null (boshqa davlat). */
    private fun national(d: String): String? = when {
        d.length == 12 && d.startsWith("998") -> d.substring(3)
        d.length == 9 -> d
        else -> null
    }

    private fun key(raw: String): String {
        val d = digits(raw)
        return national(d) ?: d
    }

    fun shouldBlock(ctx: Context, raw: String): Boolean {
        val d = digits(raw)
        if (d.isEmpty()) return false
        val k = key(raw)
        if (allow(ctx).any { key(it) == k }) return false
        if (numbers(ctx).any { key(it) == k }) return true
        val nat = national(d) ?: return false
        return prefixes(ctx).any { p ->
            val pd = digits(p).let { if (it.length > 3 && it.startsWith("998")) it.substring(3) else it }
            pd.isNotEmpty() && nat.startsWith(pd)
        }
    }

    fun noteBlocked(ctx: Context, num: String) {
        val s = sp(ctx)
        s.edit().putInt("count", s.getInt("count", 0) + 1).apply()
        try {
            EventLog.add(ctx, "Qo'ng'iroq to'sig'i", 2, "Bloklandi: $num")
        } catch (e: Exception) {
        }
    }

    fun roleHeld(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 29) {
            val rm = ctx.getSystemService(Context.ROLE_SERVICE) as RoleManager
            rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
        } else false
    }

    fun requestRole(act: Activity) {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = act.getSystemService(Context.ROLE_SERVICE) as RoleManager
            if (rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                act.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING), REQ_ROLE)
                return
            }
        }
        try {
            act.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        } catch (e: Exception) {
            Toast.makeText(act, "Sozlamalar → Ilovalar → Standart ilovalar → Qo'ng'iroq filtri", Toast.LENGTH_LONG).show()
        }
    }

    private val MOBILE = setOf("90", "91", "93", "94", "95", "97", "98", "99", "33", "88", "77", "50", "20")

    /** Raqam turi haqida qisqa tahlil (internetsiz). */
    fun describe(raw: String): String {
        val d = digits(raw)
        if (d.isEmpty()) return "Raqam kiriting."
        val nat = national(d)
        val sb = StringBuilder()
        if (nat != null) {
            val code = nat.substring(0, 2)
            sb.append("🇺🇿 O'zbekiston raqami: ")
            sb.append(
                when {
                    code == "78" -> "78 — Toshkent korporativ/IP-telefoniya liniyasi (call-markaz, bank, kompaniya, ba'zan firibgarlar ham)."
                    code == "71" -> "71 — Toshkent shahar stasionar raqami."
                    code in MOBILE -> "$code — mobil raqam."
                    else -> "$code — stasionar yoki xizmat raqami."
                }
            )
            sb.append("\n⚠️ Raqam O'zbekistonniki ko'rinsa ham soxta (podmena) bo'lishi mumkin — ekranga ishonmang.")
        } else if (d.length in 3..6) {
            sb.append("Qisqa xizmat raqami (SMS/xizmat). Javob bermang va kod yubormang.")
        } else {
            val cc = when {
                d.startsWith("7") -> "Rossiya/Qozog'iston (+7)"
                d.startsWith("1") -> "AQSh/Kanada (+1)"
                d.startsWith("44") -> "Buyuk Britaniya (+44)"
                d.startsWith("90") -> "Turkiya (+90)"
                d.startsWith("82") -> "Janubiy Koreya (+82)"
                d.startsWith("81") -> "Yaponiya (+81)"
                d.startsWith("971") -> "BAA (+971)"
                else -> "chet el"
            }
            sb.append("🌍 Chet el raqami: $cc. Bank va davlat idoralari chet eldan qo'ng'iroq qilmaydi.")
        }
        sb.append("\n💡 Bank/davlat xodimi telefonda hech qachon SMS kod, karta ma'lumoti yoki ilova o'rnatishni so'ramaydi.")
        return sb.toString()
    }

    private fun open(ctx: Context, url: String) {
        try {
            val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(ctx, "Brauzer topilmadi", Toast.LENGTH_SHORT).show()
        }
    }

    private fun checker(ctx: Context, onChange: () -> Unit): View {
        val density = ctx.resources.displayMetrics.density
        val text = Color.parseColor("#E6EDF3")
        val muted = Color.parseColor("#8B949E")
        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(0, (12 * density).toInt(), 0, 0)
        val h = TextView(ctx)
        h.text = "🔍 Raqamni tekshirish"
        h.textSize = 14f
        h.setTextColor(text)
        h.setTypeface(h.typeface, android.graphics.Typeface.BOLD)
        col.addView(h)
        val et = EditText(ctx)
        et.hint = "+998 78 333 21 21"
        et.setHintTextColor(muted)
        et.setTextColor(text)
        et.inputType = InputType.TYPE_CLASS_PHONE
        col.addView(et)
        val out = TextView(ctx)
        out.textSize = 12f
        out.setTextColor(text)
        col.addView(out)
        val acts = LinearLayout(ctx)
        acts.orientation = LinearLayout.VERTICAL
        col.addView(acts)
        val go = Button(ctx)
        go.text = "Tekshirish"
        go.setOnClickListener {
            val raw = et.text.toString().trim()
            if (digits(raw).isEmpty()) return@setOnClickListener
            out.text = describe(raw) + if (shouldBlock(ctx, raw)) "\n🚫 Bu raqam hozir bloklanadi." else ""
            acts.removeAllViews()
            val q = android.net.Uri.encode(raw)
            fun b(label: String, f: () -> Unit) {
                val x = Button(ctx)
                x.text = label
                x.setOnClickListener { f() }
                acts.addView(x)
            }
            b("Google'da qidirish (boshqalar shikoyat qilganmi)") { open(ctx, "https://www.google.com/search?q=$q") }
            b("Google Maps'da qidirish") { open(ctx, "https://www.google.com/maps/search/?api=1&query=$q") }
            b("Bloklash") {
                val l = numbers(ctx)
                if (!l.contains(raw)) l.add(raw)
                putList(ctx, "numbers", l)
                Toast.makeText(ctx, "Bloklash ro'yxatiga qo'shildi", Toast.LENGTH_SHORT).show()
                onChange()
            }
            b("Ruxsat etish (hech qachon bloklama)") {
                val l = allow(ctx)
                if (!l.contains(raw)) l.add(raw)
                putList(ctx, "allow", l)
                Toast.makeText(ctx, "Ruxsat etilganlarga qo'shildi", Toast.LENGTH_SHORT).show()
                onChange()
            }
        }
        col.addView(go)
        return col
    }

    fun view(ctx: Context): View {
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val text = Color.parseColor("#E6EDF3")
        val muted = Color.parseColor("#8B949E")
        val red = Color.parseColor("#F85149")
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

        addTo(box, "📵 Qo'ng'iroq to'sig'i", 17f, accent, true)
        addTo(
            box,
            "Belgilangan raqamlardan (masalan 78 bilan boshlanadigan) kelgan qo'ng'iroqlar telefon jiringlamasdan avtomatik rad etiladi.",
            12f, muted, false, 6
        )

        val status = addTo(box, "", 13f, text, true, 10)
        val counter = addTo(box, "", 12f, muted, false, 4)

        val roleBtn = Button(ctx)
        roleBtn.text = "Ruxsat berish (Qo'ng'iroq filtri)"
        val rl = LinearLayout.LayoutParams(-1, -2)
        rl.setMargins(0, dp(8), 0, 0)
        roleBtn.layoutParams = rl
        box.addView(roleBtn)

        // Kontaktdagi raqamlar filtrga faqat shu ruxsat berilsa keladi
        val contactsBtn = Button(ctx)
        contactsBtn.text = "Kontaktdagi raqamlarni ham bloklash (ruxsat)"
        contactsBtn.setOnClickListener {
            (ctx as? Activity)?.requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), 4712)
        }
        box.addView(contactsBtn)

        val sw = Switch(ctx)
        sw.text = "To'siq yoqilgan"
        sw.setTextColor(text)
        sw.isChecked = enabled(ctx)
        sw.setOnCheckedChangeListener { _, v -> setEnabled(ctx, v) }
        val sl = LinearLayout.LayoutParams(-1, -2)
        sl.setMargins(0, dp(8), 0, 0)
        sw.layoutParams = sl
        box.addView(sw)

        val refresh = Button(ctx)
        refresh.text = "Holatni tekshirish"
        box.addView(refresh)

        val lists = LinearLayout(ctx)
        lists.orientation = LinearLayout.VERTICAL
        box.addView(checker(ctx) { rebuildHook?.invoke() })
        box.addView(lists)

        fun updateStatus() {
            val held = roleHeld(ctx)
            if (held) {
                status.text = "✅ Faol: to'siq ishlayapti"
                status.setTextColor(green)
                roleBtn.visibility = View.GONE
            } else {
                status.text = if (Build.VERSION.SDK_INT >= 29)
                    "⚠️ Ruxsat berilmagan — hozircha bloklamaydi"
                else "⚠️ Android 10 dan past: Sozlamalardan filtr ilovasini tanlang"
                status.setTextColor(red)
                roleBtn.visibility = View.VISIBLE
            }
            contactsBtn.visibility =
                if (ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED) View.GONE else View.VISIBLE
            counter.text = "Bloklangan qo'ng'iroqlar: ${count(ctx)}"
        }

        fun section(title: String, hint: String, key: String, get: () -> MutableList<String>, def: List<String>) {
            addTo(lists, title, 14f, text, true, 14)
            for (item in get()) {
                val row = LinearLayout(ctx)
                row.orientation = LinearLayout.HORIZONTAL
                val t = TextView(ctx)
                t.text = item
                t.textSize = 14f
                t.setTextColor(text)
                t.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                row.addView(t)
                val x = Button(ctx)
                x.text = "✕"
                x.setOnClickListener {
                    val l = get()
                    l.remove(item)
                    putList(ctx, key, l)
                    if (key == "prefixes") sp(ctx).edit().putBoolean("prefixes_set", true).apply()
                    rebuild(ctx, lists, ::updateStatus)
                }
                row.addView(x)
                lists.addView(row)
            }
            val row = LinearLayout(ctx)
            row.orientation = LinearLayout.HORIZONTAL
            val et = EditText(ctx)
            et.hint = hint
            et.setHintTextColor(muted)
            et.setTextColor(text)
            et.inputType = InputType.TYPE_CLASS_PHONE
            et.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            row.addView(et)
            val add = Button(ctx)
            add.text = "Qo'shish"
            add.setOnClickListener {
                val v = et.text.toString().trim()
                if (digits(v).isNotEmpty()) {
                    val l = get()
                    if (!l.contains(v)) l.add(v)
                    putList(ctx, key, l)
                    rebuild(ctx, lists, ::updateStatus)
                }
            }
            row.addView(add)
            lists.addView(row)
        }

        fun build() {
            lists.removeAllViews()
            section("Raqam boshlanishi (to'siqlanadi)", "masalan 78", "prefixes", { prefixes(ctx) }, listOf("78"))
            section("Aniq raqamlar (to'siqlanadi)", "+998783332121", "numbers", { numbers(ctx) }, emptyList())
            section("Ruxsat etilganlar (hech qachon bloklanmaydi)", "bank / tanish raqam", "allow", { allow(ctx) }, emptyList())
            addTo(
                lists,
                "Eslatma: 78 — Toshkent korporativ liniyalari. Haqiqiy bank call-markazlari ham shu raqamdan " +
                    "qo'ng'iroq qiladi, ularni \"Ruxsat etilganlar\"ga qo'shing. Soxta (podmena) raqamlar " +
                    "boshqa raqam bilan kelsa, bu to'siq ularni ushlay olmaydi.",
                11f, muted, false, 12
            )
            updateStatus()
        }
        rebuildHook = { build() }

        roleBtn.setOnClickListener {
            val a = ctx as? Activity
            if (a != null) requestRole(a)
        }
        refresh.setOnClickListener { build() }
        build()
        // Ruxsat oynasidan qaytganda holat o'zi yangilanadi
        val focus = android.view.ViewTreeObserver.OnWindowFocusChangeListener { has -> if (has) updateStatus() }
        box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { v.viewTreeObserver.addOnWindowFocusChangeListener(focus) }
            override fun onViewDetachedFromWindow(v: View) { v.viewTreeObserver.removeOnWindowFocusChangeListener(focus) }
        })
        return box
    }

    private var rebuildHook: (() -> Unit)? = null

    @Suppress("UNUSED_PARAMETER")
    private fun rebuild(ctx: Context, lists: LinearLayout, upd: () -> Unit) {
        rebuildHook?.invoke()
    }
}

class CallBlockService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        val incoming = if (Build.VERSION.SDK_INT >= 29)
            details.callDirection == Call.Details.DIRECTION_INCOMING else true
        val num = details.handle?.schemeSpecificPart ?: ""
        if (incoming && CallBlock.enabled(this) && CallBlock.shouldBlock(this, num)) {
            val resp = CallScreeningService.CallResponse.Builder()
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSkipNotification(true)
                .build()
            respondToCall(details, resp)
            CallBlock.noteBlocked(this, num)
        } else {
            respondToCall(details, CallScreeningService.CallResponse.Builder().build())
        }
    }
}
