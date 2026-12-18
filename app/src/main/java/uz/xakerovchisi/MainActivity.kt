package uz.xakerovchisi

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.integration.android.IntentIntegrator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

data class NetDevice(val ip: String, val mac: String?, val vendor: String?)

class MainActivity : Activity() {

    private val BG = Color.parseColor("#0D1117")
    private val CARD = Color.parseColor("#161B22")
    private val GRAY = Color.parseColor("#30363D")
    private val GREEN = Color.parseColor("#2EA043")
    private val RED = Color.parseColor("#F85149")
    private val AMBER = Color.parseColor("#D29922")
    private val TEXT = Color.parseColor("#E6EDF3")
    private val MUTED = Color.parseColor("#8B949E")

    // Har bir bo'lim o'z nomiga mos alohida rangga ega — bu faqat umumiy ko'rinish (tab, sarlavha)
    // uchun, xavf darajasini bildiruvchi RED/AMBER/GREEN ma'nosini o'zgartirmaydi.
    private val ACC_TUZOQ = Color.parseColor("#F78166") // to'r/tuzoq — issiq to'q sariq
    private val ACC_TARMOQ = Color.parseColor("#58A6FF") // tarmoq — ko'k
    private val ACC_ILOVALAR = Color.parseColor("#BC8CFF") // ilovalar — binafsha
    private val ACC_APK = Color.parseColor("#3FB950") // qalqon/fayl tekshiruvi — zumrad yashil
    private val ACC_HAVOLA = Color.parseColor("#39C5CF") // havola — moviy-yashil (cyan)
    private val ACC_LOG = Color.parseColor("#F2CC60") // log/terminal — sariq
    private val ACC_HISOB = Color.parseColor("#D29922") // hisob — oltin
    private val ACC_JURNAL = Color.parseColor("#56D4A0") // jurnal — tiniq yashil
    private val ACC_SHIFR = Color.parseColor("#DB61A2") // shifr/qulf — pushti-binafsha
    private val pageAccents by lazy {
        listOf(Color.parseColor("#3FB950"), Color.parseColor("#58A6FF"), Color.parseColor("#BC8CFF"), ACC_TUZOQ, ACC_LOG)
    }
    private val tabAccents by lazy {
        listOf(ACC_TUZOQ, ACC_TARMOQ, ACC_ILOVALAR, ACC_APK, ACC_HAVOLA, ACC_LOG, ACC_HISOB, ACC_JURNAL, ACC_SHIFR)
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var content: android.widget.FrameLayout
    private lateinit var statusLine: TextView
    private lateinit var tabButtons: List<Button>
    private var current = 0
    private var currentPage = 0
    private val groupState = HashMap<String, Boolean>()

    // so'nggi natijalar (bo'limlar almashganda yo'qolmasligi uchun)
    private var scanning = false
    private var lastScan: List<NetDevice>? = null
    private var lastMe: String? = null
    private var auditing = false
    private var lastApps: List<AppRisk>? = null
    private var analyzing = false
    private var checkingAccount = false
    private var lastBreachEmail: String? = null
    private var lastBreachResult: String? = null
    private var cryptoPass: String? = null
    private var cryptoText: String? = null
    private var cryptoResult: String? = null
    private var cryptoResultIsError = false
    private var pwCheckInput: String? = null
    private var pwCheckResult: PasswordStrength.Result? = null
    private var pendingFileBytes: ByteArray? = null
    private var pendingFileIsEncrypt = false
    private var pendingFileName: String? = null
    private var journalMinSeverity = 0 // 0=hammasi, 2=ogohlantirish+, 3=faqat xavfli
    private val VPN_REQUEST_CODE = 99
    private var lastLog: List<Finding>? = null
    private var vtBusy = false
    private var vtStage = ""
    private var vtFileName: String? = null
    private var vtResult: VtOutcome.Found? = null
    private var vtHash: String? = null
    private var vtError: String? = null
    private var vtNotFound = false
    private var vtTooLarge = false
    private var vtPendingUri: Uri? = null
    private var lkBusy = false
    private var lkStage = ""
    private var lkTarget: String? = null
    private var lkResult: VtOutcome.Found? = null
    private var lkError: String? = null

    private var lastTrapRefreshCount = -1
    private var lastTrapRefreshOn = false
    private lateinit var refresher: Runnable

    private fun buildRefresher(): Runnable = Runnable {
        if (currentPage == 3) {
            // Har 3 soniyada tekshiradi, lekin FAQAT haqiqatan biror narsa o'zgargan bo'lsa
            // (yangi hodisa qo'shilgan yoki tuzoq yoqilgan/o'chirilgan) butun ekranni qayta quradi.
            // Hech narsa o'zgarmagan bo'lsa qayta qurmaydi — aks holda foydalanuvchi aylantirib
            // turganda ekran muttasil "lip-pillab" (qayta chizilib) ko'rinardi.
            val count = EventLog.count(this)
            val on = HoneypotService.running
            if (count != lastTrapRefreshCount || on != lastTrapRefreshOn) {
                lastTrapRefreshCount = count
                lastTrapRefreshOn = on
                val oldScroll = content.getChildAt(0) as? ScrollView
                val y = oldScroll?.scrollY ?: 0
                showPage(3)
                val newScroll = content.getChildAt(0) as? ScrollView
                newScroll?.post { newScroll.scrollTo(0, y) }
            }
            handler.removeCallbacks(refresher)
            handler.postDelayed(refresher, 3000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refresher = buildRefresher()
        window.statusBarColor = BG
        window.navigationBarColor = CARD

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)

        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = android.view.Gravity.CENTER_VERTICAL
        header.setPadding(dp(16), dp(14), dp(16), dp(8))
        val logo = tv("🛡", 22f, TEXT)
        logo.setPadding(dp(10), dp(6), dp(10), dp(6))
        logo.background = boxStroke(Color.parseColor("#12301E"), 14, Color.parseColor("#1F5E34"))
        header.addView(logo)
        val titleCol = LinearLayout(this)
        titleCol.orientation = LinearLayout.VERTICAL
        titleCol.setPadding(dp(12), 0, 0, 0)
        val title = tv("CyberGuard", 19f, TEXT, true)
        title.letterSpacing = 0.04f
        titleCol.addView(title)
        statusLine = tv("", 12f, MUTED)
        titleCol.addView(statusLine)
        header.addView(titleCol)
        root.addView(header)

        content = android.widget.FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        content.viewTreeObserver.addOnGlobalLayoutListener { Ui.restyle(content) }

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.setBackgroundColor(CARD)
        bar.setPadding(dp(6), dp(6), dp(6), dp(6))
        val names = listOf("🏠\nBosh", "🛡\nHimoya", "🧰\nQurilma", "🕸\nTuzoq", "📋\nJurnal")
        tabButtons = names.mapIndexed { i, n ->
            val b = Button(this)
            b.text = n
            b.isAllCaps = false
            b.textSize = 11f
            b.tag = "ui"
            b.setBackgroundColor(Color.TRANSPARENT)
            b.setTextColor(MUTED)
            b.setPadding(0, dp(4), 0, dp(4))
            b.minWidth = 0
            b.minimumWidth = 0
            b.minHeight = 0
            b.minimumHeight = 0
            b.setOnClickListener { showPage(i) }
            b
        }
        tabButtons.forEach { bar.addView(it, LinearLayout.LayoutParams(0, dp(58), 1f)) }
        root.addView(bar)

        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 3)
        } else if (HoneypotService.running) {
            CellWatch.start(this)
        }
        Alerts.ensureChannels(this)
        showPage(0)
        handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        ClipboardWatch.register(this)
        if (currentPage == 3 || currentPage == 4) showPage(currentPage)
    }

    override fun onPause() {
        handler.removeCallbacks(refresher)
        ClipboardWatch.unregister(this)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun handleShareIntent(intent: Intent?) {
        if (intent == null || intent.action != Intent.ACTION_SEND) return
        val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (uri == null) return
        current = 3
        processApk(uri)
    }

    // ---------------------------------------------------------------- yordamchilar

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun tv(s: String, size: Float = 14f, color: Int = TEXT, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.setTypeface(null, Typeface.BOLD)
        return t
    }

    private fun box(color: Int, radius: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(radius).toFloat()
        return g
    }

    private fun boxStroke(color: Int, radius: Int, strokeColor: Int, strokeDp: Int = 1): GradientDrawable {
        val g = box(color, radius)
        g.setStroke(dp(strokeDp), strokeColor)
        return g
    }

    /** Kartaning tepasiga ingichka rang chizig'i (bo'lim rangiga mos) qo'yish mumkin. */
    private fun card(vararg views: View): LinearLayout = card(null, *views)

    private fun card(accent: Int?, vararg views: View): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = boxStroke(CARD, 16, Color.parseColor("#2B3540"))
        c.elevation = dp(2).toFloat()
        c.setPadding(dp(16), dp(14), dp(16), dp(14))
        if (accent != null) {
            val stripe = View(this)
            stripe.setBackgroundColor(accent)
            val slp = LinearLayout.LayoutParams(-1, dp(3))
            slp.setMargins(0, 0, 0, dp(10))
            stripe.layoutParams = slp
            c.addView(stripe)
        }
        for (v in views) c.addView(v)
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(0, 0, 0, dp(12))
        c.layoutParams = lp
        return c
    }

    private fun btn(label: String, color: Int = GREEN, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.setTextColor(Color.WHITE)
        b.setTypeface(null, Typeface.BOLD)
        b.background = box(color, 12)
        b.elevation = dp(1).toFloat()
        b.tag = "ui"
        b.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(-1, dp(50))
        lp.setMargins(0, 0, 0, dp(10))
        b.layoutParams = lp
        return b
    }

    /** O'xshash kartalarni bitta yig'iladigan bo'limga birlashtiradi (sarlavhani bossangiz ochiladi). */
    private fun group(title: String, subtitle: String, open: Boolean, vararg views: View): View {
        val isOpen = groupState[title] ?: open
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        for (v in views) body.addView(v)
        body.visibility = if (isOpen) View.VISIBLE else View.GONE
        val head = tv((if (isOpen) "▾  " else "▸  ") + title, 16f, TEXT, true)
        val sub = tv(subtitle, 12f, MUTED)
        sub.setPadding(0, dp(2), 0, 0)
        val hc = card(head, sub)
        hc.setOnClickListener {
            val nowOpen = body.visibility != View.VISIBLE
            groupState[title] = nowOpen
            body.visibility = if (nowOpen) View.VISIBLE else View.GONE
            head.text = (if (nowOpen) "▾  " else "▸  ") + title
        }
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(hc)
        col.addView(body)
        return col
    }

    /** page() qaytargan ScrollView'dan ichki ustunni (sarlavhasiz) ajratib oladi — boshqa sahifa ichiga joylash uchun. */
    private fun unwrap(v: View): View {
        val sv = v as? ScrollView ?: return v
        val col = sv.getChildAt(0) as? LinearLayout ?: return v
        sv.removeView(col)
        col.setPadding(0, 0, 0, 0)
        if (col.childCount > 0 && col.getChildAt(0) is TextView) col.removeViewAt(0)
        return col
    }

    private fun page(views: List<View>): ScrollView {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(14), dp(8), dp(14), dp(14))
        for (v in views) col.addView(v)
        val sv = ScrollView(this)
        sv.addView(col)
        return sv
    }

    private fun fmt(t: Long): String = SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(Date(t))

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun copy(s: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("hisobot", s))
        toast("Nusxalandi")
    }

    private fun eventRow(e: Event): View {
        val c = when (e.severity) {
            3 -> RED
            2 -> AMBER
            else -> MUTED
        }
        val stripe = View(this)
        stripe.setBackgroundColor(c)
        val textView = tv(e.text, 13f, TEXT)
        val longText = e.text.length > 140 || e.text.contains("\n")
        if (longText) {
            textView.maxLines = 3
            textView.ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val body = card(tv("${fmt(e.time)} · ${e.type}", 12f, c, true), textView)
        if (longText) {
            body.addView(tv("(to'liq ko'rish uchun bosing)", 11f, MUTED))
            body.setOnClickListener {
                textView.maxLines = if (textView.maxLines == 3) Integer.MAX_VALUE else 3
            }
        }
        body.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val rowLp = LinearLayout.LayoutParams(-1, -2)
        rowLp.setMargins(0, 0, 0, dp(10))
        row.layoutParams = rowLp
        row.addView(stripe, LinearLayout.LayoutParams(dp(4), -1))
        row.addView(body)
        return row
    }

    /** Eski bo'lim raqami → yangi asosiy sahifa (0 Bosh, 1 Himoya, 2 Qurilma, 3 Tuzoq, 4 Jurnal). */
    private fun pageOf(section: Int): Int = when (section) {
        0 -> 3
        1 -> 2
        2 -> 1
        3 -> 1
        4 -> 1
        5 -> 3
        6 -> 2
        7 -> 4
        else -> 2
    }

    private fun isOn(section: Int): Boolean = currentPage == pageOf(section)

    private fun show(section: Int) = showPage(pageOf(section))

    private fun showPage(p: Int) {
        val oldY = if (p == currentPage) (content.getChildAt(0) as? ScrollView)?.scrollY ?: 0 else 0
        currentPage = p
        current = p
        handler.removeCallbacks(refresher)
        tabButtons.forEachIndexed { k, b ->
            val a = pageAccents[k]
            b.setTextColor(if (k == p) a else MUTED)
            b.background = if (k == p) box(Color.argb(40, Color.red(a), Color.green(a), Color.blue(a)), 12) else null
        }
        content.removeAllViews()
        val view: View = when (p) {
            0 -> pageHome()
            1 -> pageProtect()
            2 -> pageDevice()
            3 -> pageTrap()
            else -> pageJournal()
        }
        content.addView(view)
        Ui.restyle(content)
        val sv = view as? ScrollView
        if (sv != null && oldY > 0) sv.post { sv.scrollTo(0, oldY) }
        updateStatusLine()
        if (p == 3) {
            handler.removeCallbacks(refresher)
            handler.postDelayed(refresher, 3000)
        }
    }

    private fun updateStatusLine() {
        val on = HoneypotService.running
        val events = EventLog.all(this)
        val last = events.firstOrNull()
        val lastText = if (last != null) "oxirgi hodisa: ${fmt(last.time)}" else "hodisalar yo'q"
        statusLine.text = (if (on) "🟢 Tuzoq yoqilgan" else "⚪ Tuzoq o'chiq") +
            "  ·  $lastText  ·  jami ${events.size}"
    }

    // ---------------------------------------------------------------- yangi sahifalar

    private val G_APK = "📦 Zararli APK (eng ko'p tarqalgan)"
    private val G_TG = "✈️ Telegram himoyasi"
    private val G_LINK = "🔗 Havola, QR va xabar"
    private val G_CALL = "📞 Qo'ng'iroq va raqam"
    private val G_APPS = "📱 Josus ilovalar va SMS ruxsati"

    private fun go(page: Int, groupTitle: String?) {
        if (groupTitle != null) groupState[groupTitle] = true
        showPage(page)
    }

    private fun pageTitle(text: String, color: Int): View {
        val t = tv(text, 22f, color, true)
        t.setPadding(0, dp(4), 0, dp(10))
        return t
    }

    private fun threat(color: Int, title: String, desc: String, defence: String, page: Int, grp: String): View {
        val d = tv(defence, 12f, color, true)
        d.setPadding(0, dp(6), 0, 0)
        val c = card(color, tv(title, 14f, TEXT, true), tv(desc, 12f, MUTED), d)
        c.setOnClickListener { go(page, grp) }
        return c
    }

    private fun pageHome(): View {
        val items = ArrayList<View>()
        items.add(DeviceScore.view(this))

        val trapOn = HoneypotService.running
        val callOn = CallBlock.roleHeld(this)
        val apkOn = ApkHunter.hasAccess(this)
        fun line(ok: Boolean, t: String): TextView {
            val v = tv((if (ok) "✅  " else "⚠️  ") + t, 13f, if (ok) TEXT else AMBER)
            v.setPadding(0, dp(5), 0, 0)
            return v
        }
        items.add(
            card(
                ACC_APK,
                tv("Himoya holati", 15f, TEXT, true),
                line(apkOn, if (apkOn) "APK kuzatuvi: Telegram va Yuklamalar papkasi" else "APK kuzatuvi: fayllarga ruxsat kerak (Himoya › APK)"),
                line(callOn, if (callOn) "Qo'ng'iroq to'sig'i faol" else "Qo'ng'iroq to'sig'i: ruxsat berilmagan (Himoya › Qo'ng'iroq)"),
                line(trapOn, if (trapOn) "Tuzoq yoqilgan" else "Tuzoq o'chiq (Tuzoq bo'limida yoqing)"),
                tv(
                    "Bloklangan qo'ng'iroqlar: ${CallBlock.count(this)}  ·  Yozilgan hujum urinishlari: ${AttemptLog.count(this)}",
                    12f, MUTED
                ).also { it.setPadding(0, dp(8), 0, 0) }
            )
        )

        items.add(tv("🇺🇿 Hozir O'zbekistonda eng ko'p uchrayotgan hujumlar", 16f, TEXT, true).also { it.setPadding(0, dp(6), 0, dp(8)) })
        items.add(
            threat(
                RED, "1. Zararli APK (Telegram orqali)",
                "Kiberjinoyatlarning qariyb yarmi shu usulda. \"To'y taklifnomasi\", \"rasmingiz\", \"ta'ziya\" nomli fayl kelib, SMS kodlarni o'qiydi va kartadan pul yechadi. Markaziy bank: 18 830 holat, 79,3 mlrd so'm.",
                "➜ APK qo'riqchi: faylni ochishdan oldin tekshiradi", 1, G_APK
            )
        )
        items.add(
            threat(
                AMBER, "2. Soxta havolalar",
                "Bank, Payme/Click yoki davlat xizmati nomidan soxta sayt: login, karta va kod so'raydi.",
                "➜ Havola qo'riqchi: nusxa olingan havolani avtomatik tekshiradi", 1, G_LINK
            )
        )
        items.add(
            threat(
                ACC_ILOVALAR, "3. Telegram akkauntni egallash",
                "Tasdiqlash kodini so'rab akkauntni olishadi, so'ng kontaktlardan qarz so'rashadi. 2 808 holat, 21,9 mlrd so'm.",
                "➜ Telegram himoyasi: 2FA va seanslar ro'yxati", 1, G_TG
            )
        )
        items.add(
            threat(
                ACC_HAVOLA, "4. Telefon orqali aldash",
                "Bank, prokuratura yoki ichki ishlar nomidan qo'ng'iroq: kod aytdirish, \"xavfsiz hisob\"ga pul o'tkazdirish. 611 holat, 27,7 mlrd so'm.",
                "➜ Qo'ng'iroq to'sig'i va raqamni tekshirish", 1, G_CALL
            )
        )
        items.add(
            threat(
                ACC_LOG, "5. Soxta investitsiya va piramida",
                "\"Pulingizni tez ikki baravar qilamiz\", soxta treyderlar, mashhur odam bilan reklama (dipfeyk). 1 044 + 1 086 holat.",
                "➜ Xabar tekshiruvi: va'dali xabarni tahlil qiladi", 1, G_LINK
            )
        )
        items.add(tv("Manba: O'zbekiston Markaziy banki (Cardblock tahlili) va IIV, 2026-yil yanvar–oktabr.", 11f, MUTED))
        return page(items)
    }

    private fun pageProtect(): View {
        val items = ArrayList<View>()
        items.add(pageTitle("🛡 Himoya", ACC_APK))
        items.add(group(G_APK, "Taklifnoma/rasm nomli fayl, Telegram va Yuklamalar APK tekshiruvi", true, unwrap(tabApk())))
        items.add(group(G_TG, "Akkauntni o'g'irlashdan saqlanish ro'yxati", false, TelegramGuard.view(this)))
        items.add(group(G_LINK, "Havola, QR va shubhali xabar tekshiruvi", false, LinkGuard.view(this), unwrap(tabHavola())))
        items.add(group(G_CALL, "78 kabi raqamlarni bloklash va raqamni tekshirish", false, CallBlock.view(this)))
        items.add(group(G_APPS, "SMS o'qiydigan, ekranni kuzatadigan ilovalar", false, unwrap(tabApps())))
        return page(items)
    }

    private fun pageDevice(): View {
        val items = ArrayList<View>()
        items.add(pageTitle("🧰 Qurilma", ACC_ILOVALAR))
        items.add(group("🔎 Hujum izlari va hisob xavfsizligi", "Qurilmada xaker izlari, ekran qulfi, parol sizib chiqishi", true, unwrap(tabAccount())))
        items.add(group("📶 Tarmoq va Wi-Fi", "Soxta Wi-Fi, tarmoqdagi qurilmalar, DNS himoyasi", false, WifiGuard.view(this), unwrap(tabNet())))
        items.add(group("🔒 Shifrlash va parol", "Xabar/faylni shifrlash, parol kuchini tekshirish", false, unwrap(tabCrypto())))
        return page(items)
    }

    private fun pageTrap(): View {
        val items = ArrayList<View>()
        items.add(pageTitle("🕸 Tuzoq", ACC_TUZOQ))
        items.add(unwrap(tabTrap()))
        items.add(group("🕵️ Hujumchilarni kuzatish", "IP profili, kampaniya aniqlash, hujumlar jurnali (dalil)", false, HunterProfile.view(this), CampaignWatch.view(this), AttemptLog.view(this)))
        items.add(group("📄 Log tahlili", "Server/tizim logidan hujum izlarini topish", false, unwrap(tabLog())))
        return page(items)
    }

    private fun pageJournal(): View {
        val items = ArrayList<View>()
        items.add(pageTitle("📋 Jurnal", ACC_JURNAL))
        items.add(unwrap(tabJournal()))
        return page(items)
    }

    // ---------------------------------------------------------------- 1. Tuzoq

    private fun tabTrap(): View {
        val on = HoneypotService.running
        val items = ArrayList<View>()
        items.add(tv("🕸 Tuzoq", 20f, ACC_TUZOQ, true))
        items.add(
            card(
                tv(if (on) "YOQILGAN" else "O'chiq", 15f, if (on) GREEN else MUTED, true),
                tv(
                    "Telefon Wi-Fi tarmog'ida soxta xizmatlarni ko'rsatadi: SSH (2222, 8022), Telnet (2323), " +
                        "HTTP (8080, 8888), ADB (5555). Kimdir ularga ulanishga urinsa, IP manzili, taxminiy " +
                        "joylashuvi va necha marta urinishi qayd etiladi. Shu bilan birga telefon xotirasida " +
                        "\"o'lja\" fayllar turadi — ularga tegilsa ham ogohlantirish keladi.",
                    13f, MUTED
                )
            )
        )
        items.add(btn(if (on) "Tuzoqni o'chirish" else "Tuzoqni yoqish", if (on) RED else GREEN) { toggleTrap() })
        items.add(
            card(
                tv(
                    "Eslatma: mobil internetda tashqaridan ulanib bo'lmaydi. Tuzoq faqat bitta Wi-Fi " +
                        "tarmog'idagi qurilmalarni ushlaydi.",
                    12f, MUTED
                )
            )
        )
        if (!isIgnoringBatteryOptimizations()) {
            items.add(
                card(
                    tv(
                        "Ba'zi telefonlarda (ayniqsa Xiaomi/Redmi) tizim fon xizmatlarini o'chirib qo'yadi va " +
                            "tuzoq to'xtab qoladi. Bunga yo'l qo'ymaslik uchun batareya cheklovidan chiqaring.",
                        13f, AMBER
                    )
                )
            )
            items.add(btn("Batareya cheklovidan chiqarish", AMBER) { requestIgnoreBattery() })
        }
        val dnsOn = DnsVpnService.running
        items.add(
            card(
                tv("Chiquvchi tarmoq kuzatuvi (tajriba)", 15f, TEXT, true),
                tv(
                    "Mobil internetda ham ishlaydi — telefon ichidagi biror dastur shubhali/bloklangan " +
                        "manzilga ulanishga urinsa, aniqlaydi va rad etadi. Bu funksiya tajriba (eksperimental) " +
                        "bosqichida: agar yoqqandan keyin internet ishlamay qolsa, shunchaki o'chiring.",
                    12f, MUTED
                )
            )
        )
        items.add(btn(if (dnsOn) "DNS kuzatuvini o'chirish" else "DNS kuzatuvini yoqish (tajriba)", if (dnsOn) RED else GRAY) {
            toggleDnsMonitor()
        })
        val stats = AttackerStats.all(this).take(5)
        if (stats.isNotEmpty()) {
            items.add(tv("Eng ko'p urinishlar (takroriy hujumchilar)", 16f, TEXT, true))
            for ((ip, count) in stats) {
                val dangerous = count >= AttackerStats.DANGER_THRESHOLD
                items.add(
                    card(
                        tv(ip, 15f, if (dangerous) RED else TEXT, true),
                        tv(
                            (if (dangerous) "⚠️ XAVFLI · " else "") + "$count marta urindi",
                            12f, if (dangerous) RED else MUTED
                        )
                    )
                )
            }
        }
        items.add(tv("Oxirgi urinishlar", 16f, TEXT, true))
        val ev = EventLog.all(this).filter { it.type == "Tuzoq" && it.severity >= 2 }.take(8)
        if (ev.isEmpty()) items.add(tv("Hozircha urinish yo'q.", 13f, MUTED))
        for (e in ev) items.add(eventRow(e))
        return page(items)
    }

    private fun toggleTrap() {
        val i = Intent(this, HoneypotService::class.java)
        val turningOn = !HoneypotService.running
        if (turningOn) startForegroundService(i) else stopService(i)
        getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("trap_enabled", turningOn).apply()
        handler.postDelayed({ if (isOn(0)) show(0) }, 700)
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun requestIgnoreBattery() {
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            toast("Sozlamalarni ochib bo'lmadi")
        }
    }

    // ---------------------------------------------------------------- 2. Tarmoq

    private fun trusted(): Set<String> =
        getSharedPreferences("settings", MODE_PRIVATE).getStringSet("trusted", emptySet()) ?: emptySet()

    private fun otherVpnActive(): Boolean {
        if (DnsVpnService.running) return false // bu — o'zimizning DNS kuzatuvimiz, begona emas
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true
        } catch (e: Exception) {
            false
        }
    }

    private fun tabNet(): View {
        val items = ArrayList<View>()
        items.add(tv("📶 Tarmoq", 20f, ACC_TARMOQ, true))
        if (otherVpnActive()) {
            items.add(
                card(
                    tv("🔌 Hozir VPN orqali ulangansiz", 14f, AMBER, true),
                    tv(
                        "Telefoningiz hozir VPN orqali internetga ulangan (bizning DNS kuzatuvimiz emas, " +
                            "boshqa bir VPN). Agar buni o'zingiz sozlamagan bo'lsangiz — bu orqali tarmoq " +
                            "trafigingiz boshqa bir server (masalan, tashkilot serveri) orqali o'tishi mumkin. " +
                            "Agar shaxsiy VPN ilovangiz (masalan, xavfsizlik uchun) bo'lsa — bu oddiy holat.",
                        12f, MUTED
                    )
                )
            )
        }
        items.add(
            card(
                tv("📡 Soxta baza stansiya (IMSI-catcher) kuzatuvi", 14f, TEXT, true),
                tv(
                    if (!CellWatch.hasPermission(this)) {
                        "Telefon holati ruxsati berilmagan — shuning uchun bu kuzatuv hozircha o'chiq."
                    } else if (!HoneypotService.running) {
                        "\"Tuzoq\" bo'limida tuzoqni yoqsangiz, bu kuzatuv ham fonda ishga tushadi."
                    } else {
                        "Faol: mobil tarmoq kutilmaganda tezkordan (4G/3G) eski 2G rejimga tushib qolsa " +
                            "— bu SMS/qo'ng'iroqni ushlab qolish uchun ishlatiladigan soxta baza stansiyasi " +
                            "hujumining mumkin bo'lgan belgisi — ogohlantiriladi (100% kafolat emas, yomon " +
                            "qamrovda ham shunday ko'rinishi mumkin)."
                    },
                    12f, MUTED
                )
            )
        )
        val cellEvents = EventLog.all(this).filter { it.type == "Tarmoq" && it.text.contains("baza stansiya") }
        if (cellEvents.isNotEmpty()) {
            items.add(tv("Shubhali tarmoq pasayishlari", 14f, RED, true))
            for (e in cellEvents.take(5)) items.add(eventRow(e))
        }
        val tiCount = ThreatIntelBlocklist.domains(this).size
        val tiUpdated = ThreatIntelBlocklist.lastUpdated(this)
        items.add(
            card(
                tv("🛡️ Global tahdid bazasi (Threat Intelligence)", 14f, TEXT, true),
                tv(
                    if (tiCount == 0) {
                        "Hali yuklanmagan. \"Tuzoq\"da DNS kuzatuvini yoqsangiz avtomatik yuklanadi, yoki " +
                            "pastdagi tugma orqali hoziroq yuklab oling."
                    } else {
                        "$tiCount ta zararli dastur domeni ro'yxatda (abuse.ch URLhaus — real " +
                            "xavfsizlik tadqiqotchilari tasdiqlagan manba). Oxirgi yangilanish: ${fmt(tiUpdated)}. " +
                            "Shu ro'yxatdagi domenga ulanish urinishi — heuristika yoki VirusTotal kutilmasdan — " +
                            "DARHOL bloklanadi (faqat DNS kuzatuvi yoqilganda ishlaydi)."
                    },
                    12f, MUTED
                )
            )
        )
        items.add(btn("Tahdid bazasini hoziroq yangilash", GRAY) {
            ThreatIntelBlocklist.forceRefresh(this)
            toast("Yangilanmoqda, bir ozdan keyin qayta oching...")
            handler.postDelayed({ if (isOn(1)) show(1) }, 6000)
        })
        items.add(btn(if (scanning) "Skanerlanmoqda..." else "Tarmoqni skanerlash") { startScan() })
        val found = lastScan
        if (found == null) {
            items.add(
                card(
                    tv(
                        "Wi-Fi'ga ulangan holda skanerlang. Dastur tarmoqdagi barcha faol qurilmalarni topadi. " +
                            "Keyin hozirgi qurilmalarni ishonchli deb belgilang: keyingi skanerlashda yangi " +
                            "qurilma chiqsa, ogohlantirish keladi.",
                        13f, MUTED
                    )
                )
            )
        } else {
            val base = trusted()
            items.add(tv("Topilgan qurilmalar: ${found.size}", 16f, ACC_TARMOQ, true))
            for (dev in found) {
                val ip = dev.ip
                val tag = when {
                    ip == lastMe -> "Siz (bu telefon)"
                    base.isNotEmpty() && ip !in base -> "YANGI qurilma"
                    ip.endsWith(".1") || ip.endsWith(".254") -> "Router (ehtimol)"
                    else -> ""
                }
                val isNew = tag == "YANGI qurilma"
                val sub = buildString {
                    append(if (tag.isEmpty()) "Faol qurilma" else tag)
                    if (dev.mac != null) append(" · ${dev.mac}")
                    if (dev.vendor != null) append(" · ${dev.vendor}")
                }
                items.add(
                    card(
                        tv(ip, 15f, if (isNew) RED else TEXT, true),
                        tv(sub, 12f, if (isNew) RED else MUTED)
                    )
                )
            }
            val dupMacs = try { NetScanner.suspiciousDuplicateMacs() } catch (e: Exception) { emptyMap() }
            if (dupMacs.isNotEmpty()) {
                items.add(
                    card(
                        tv("⚠️ Ehtimoliy ARP spoofing (MITM) belgisi", 14f, RED, true),
                        tv(
                            "Bitta qurilma (MAC) bir nechta IP manzil uchun javob bermoqda — birov " +
                                "o'zini router sifatida ko'rsatib trafikni tinglashga (MITM) urinayotgan " +
                                "bo'lishi mumkin. Taxminiy belgi.",
                            12f, MUTED
                        ),
                        tv(
                            dupMacs.entries.joinToString("\n") { (mac, ips) -> "$mac → ${ips.joinToString(", ")}" },
                            11f, RED
                        )
                    )
                )
            }
            items.add(btn("Hozirgilarni ishonchli deb belgilash", GRAY) {
                getSharedPreferences("settings", MODE_PRIVATE).edit()
                    .putStringSet("trusted", found.map { it.ip }.toSet()).apply()
                toast("Saqlandi: ${found.size} ta qurilma")
                show(1)
            })
            items.add(
                card(
                    tv(
                        "Izoh: router IP manzillarni vaqti-vaqti bilan o'zgartirishi mumkin. Shuning uchun " +
                            "\"yangi qurilma\" ogohlantirishini tekshirib ko'ring, har biri xavf emas.",
                        12f, MUTED
                    )
                )
            )
        }

        val dupMacs = try { NetScanner.suspiciousDuplicateMacs() } catch (e: Exception) { emptyMap() }
        if (dupMacs.isNotEmpty()) {
            for ((mac, ips) in dupMacs) {
                items.add(
                    card(
                        tv("⚠️ Shubhali: bitta MAC, bir nechta IP", 14f, RED, true),
                        tv(
                            "MAC $mac quyidagi IP manzillar uchun javob bermoqda: ${ips.joinToString(", ")}. " +
                                "Bu — tarmog'ingizda birov o'zini boshqa qurilma (masalan, router) sifatida " +
                                "ko'rsatishga (ARP spoofing / MITM) urinayotganining belgisi bo'lishi mumkin " +
                                "(lekin ba'zan oddiy virtual interfeyslar ham shunday ko'rinadi — 100% " +
                                "kafolat emas). Shubha kuchli bo'lsa, Wi-Fi parolini almashtiring.",
                            12f, MUTED
                        )
                    )
                )
            }
        }

        val domains = try { DomainLog.all(this) } catch (e: Exception) { emptyList() }
        items.add(tv("So'nggi so'ralgan domenlar (DNS kuzatuvi orqali)", 16f, ACC_TARMOQ, true))
        if (domains.isEmpty()) {
            items.add(
                card(
                    tv(
                        "Hali ma'lumot yo'q — \"Tuzoq\" bo'limida DNS kuzatuvini yoqing, shunda telefon " +
                            "qaysi domenlarga ulanayotgani (bloklangan yoki yo'q, qaysi ilova tomonidan) shu " +
                            "yerda ko'rinadi.",
                        12f, MUTED
                    )
                )
            )
        } else {
            for (d in domains.take(20)) {
                val sub = buildString {
                    append(if (d.blocked) "⛔ bloklangan" else "ruxsat berildi")
                    append(" · ${d.count} marta")
                    d.appLabel?.let { append(" · $it") }
                    append(" · ${fmt(d.lastTime)}")
                }
                items.add(
                    card(
                        tv(d.domain, 14f, if (d.blocked) RED else TEXT, true),
                        tv(sub, 11f, MUTED)
                    )
                )
            }
        }
        return page(items)
    }

    private fun startScan() {
        if (scanning) return
        val me = NetScanner.localIpv4()
        if (me == null) {
            toast("Avval Wi-Fi'ga ulaning")
            return
        }
        scanning = true
        show(1)
        thread {
            val ips = NetScanner.scan(me)
            val found = ips.map { ip ->
                val mac = NetScanner.macFor(ip)
                val vendor = MacVendor.lookup(mac)
                NetDevice(ip, mac, vendor)
            }
            val base = trusted()
            if (base.isNotEmpty()) {
                for (dev in found) {
                    if (dev.ip != me && dev.ip !in base) {
                        val extra = dev.vendor?.let { " ($it)" } ?: ""
                        Alerts.raise(this, "Tarmoq", 2, "Tarmoqda yangi qurilma: ${dev.ip}$extra")
                    }
                }
            }
            runOnUiThread {
                lastScan = found
                lastMe = me
                scanning = false
                if (isOn(1)) show(1)
            }
        }
    }

    // ---------------------------------------------------------------- 3. Ilovalar

    private fun tabApps(): View {
        val items = ArrayList<View>()
        items.add(tv("📱 Ilovalar", 20f, ACC_ILOVALAR, true))
        val autoScan = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("auto_scan_new_apps", true)
        items.add(
            card(
                tv("Yangi o'rnatilgan ilovani avtomatik tekshirish", 14f, TEXT, true),
                tv(
                    "Telefonga yangi ilova o'rnatilgan zahoti, uni darhol tekshirib, shubhali bo'lsa " +
                        "ogohlantiradi (antivirusga o'xshab) — qo'lda \"Ilovalarni tekshirish\"ni bosishni " +
                        "kutmasdan.",
                    12f, MUTED
                )
            )
        )
        items.add(btn(if (autoScan) "Avtomatik tekshiruvni o'chirish" else "Avtomatik tekshiruvni yoqish", if (autoScan) RED else GREEN) {
            getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("auto_scan_new_apps", !autoScan).apply()
            show(2)
        })
        items.add(
            card(
                tv("📋 Nusxa olish buferi (clipboard) o'g'irlashdan himoya", 14f, TEXT, true),
                tv(
                    "CyberGuard shu ekran ochiq turgan vaqtda nusxa olingan matningiz (masalan, karta " +
                        "raqami yoki kripto hamyon manzili) fondagi zararli dastur tomonidan sizga " +
                        "bildirmasdan tez orada almashtirib qo'yilsa, shuni darhol aniqlab ogohlantiradi. " +
                        "Android cheklovi tufayli bu faqat ilova ochiq turganda ishlaydi — fondagi doimiy " +
                        "kuzatuv texnik jihatdan imkonsiz.",
                    12f, MUTED
                )
            )
        )
        val clipEvents = EventLog.all(this).filter { it.type == "Ilovalar" && it.text.contains("Nusxa olish buferi") }
        if (clipEvents.isNotEmpty()) {
            items.add(tv("Shubhali clipboard o'zgarishlari", 14f, RED, true))
            for (e in clipEvents.take(5)) items.add(eventRow(e))
        }
        val dc = try { AppAuditor.deviceControl(this) } catch (e: Exception) { null }
        if (dc?.isDeviceOwner == true) {
            items.add(
                card(
                    tv("⛔ Telefon to'liq markazdan boshqarilmoqda", 15f, RED, true),
                    tv(
                        "\"${dc.ownerLabel}\" ilovasi bu telefonda \"Qurilma egasi\" (Device Owner) huquqiga ega " +
                            "— bu oddiy ilova ruxsatidan kuchliroq: telefonni tashkilot markazdan boshqarishi " +
                            "mumkinligini bildiradi (masalan, ilovalarni majburan o'rnatish/o'chirish, ba'zi " +
                            "sozlamalarni cheklash). Diqqat: bu yolg'iz o'zi suhbat tinglash yoki SMS o'qishni " +
                            "ISBOTLAMAYDI — faqat telefon kimningdir markaziy nazoratida ekanini ko'rsatadi. " +
                            "Agar bu kutilmagan bo'lsa (masalan, shaxsiy telefon, tashkilot bermagan bo'lsa), " +
                            "\"${dc.ownerPkg}\" nima ekanini tekshiring.",
                        12f, MUTED
                    )
                )
            )
        }
        if (dc?.isProfileOwner == true && dc.isDeviceOwner != true) {
            items.add(
                card(
                    tv("🏢 Ish profili boshqaruvi topildi", 15f, AMBER, true),
                    tv(
                        "\"${dc.profileOwnerLabel}\" ilovasi \"Profil egasi\" (Profile Owner) huquqiga ega — " +
                            "bu odatda alohida \"ish profili\" (BYOD) orqali tashkilot faqat ish uchun ajratilgan " +
                            "qism ustidan nazoratga ega bo'lishini bildiradi (butun telefon emas). Diqqat: bu " +
                            "ham suhbat tinglashni isbotlamaydi.",
                        12f, MUTED
                    )
                )
            )
        }
        if (dc != null && dc.restrictions.isNotEmpty()) {
            items.add(
                card(
                    tv("📋 Telefonga qo'yilgan aniq cheklovlar", 14f, AMBER, true),
                    tv(dc.restrictions.joinToString("\n• ", "• "), 12f, TEXT),
                    tv(
                        "Bu cheklovlar Android tizimining o'zidan olingan — kim o'rnatgani (siz, tashkilot " +
                            "yoki boshqa ilova) ko'rinmasligi mumkin, lekin ular haqiqatan faol.",
                        11f, MUTED
                    )
                )
            )
        }
        val trustedApps = try { AppExclusions.all(this) } catch (e: Exception) { emptySet() }
        if (trustedApps.isNotEmpty()) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.VERTICAL
            row.addView(tv("✅ Ishonchli deb belgilangan ilovalar (${trustedApps.size})", 13f, MUTED, true))
            for (pkg in trustedApps) {
                val label = try {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
                } catch (e: Exception) {
                    pkg
                }
                val entry = LinearLayout(this)
                entry.orientation = LinearLayout.HORIZONTAL
                val entryLp = LinearLayout.LayoutParams(-1, -2)
                entryLp.setMargins(0, dp(4), 0, 0)
                entry.layoutParams = entryLp
                val lbl = tv(label, 12f, TEXT)
                lbl.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                entry.addView(lbl)
                val removeBtn = btn("Qaytarish", GRAY) {
                    AppExclusions.untrust(this, pkg)
                    startAudit()
                }
                removeBtn.textSize = 11f
                removeBtn.layoutParams = LinearLayout.LayoutParams(-2, dp(34))
                entry.addView(removeBtn)
                row.addView(entry)
            }
            items.add(card(row))
        }
        items.add(btn(if (auditing) "Tekshirilmoqda..." else "Ilovalarni tekshirish") { startAudit() })
        val r = lastApps
        if (r == null) {
            items.add(
                card(
                    tv(
                        "O'rnatilgan ilovalar ruxsatlari, o'rnatilgan manbasi va xavfli sozlamalari bo'yicha " +
                            "tekshiriladi. Eng shubhali ilovalar yuqorida chiqadi. Ilovani bosib, uning " +
                            "sozlamalariga o'tasiz.",
                        13f, MUTED
                    )
                )
            )
        } else if (r.isEmpty()) {
            items.add(card(tv("Shubhali ilova topilmadi.", 15f, GREEN, true)))
        } else {
            val spySuspects = r.filter { it.spyWarning }
            if (spySuspects.isNotEmpty()) {
                items.add(
                    card(
                        tv("⚠️ Suhbat/SMS kuzatuvi xavfi", 15f, RED, true),
                        tv(
                            "${spySuspects.size} ta ilova mikrofon/qo'ng'iroq/SMS'ga kira oladi va yashirin yoki " +
                                "ishonchsiz tarzda o'rnatilgan. Faqat ruxsatlar asosidagi taxmin — kimnidir " +
                                "tingladi deb isbotlamaydi. Tanimasangiz, pastdagi ro'yxatdan o'chirishni ko'rib chiqing.",
                            12f, MUTED
                        )
                    )
                )
            }
            items.add(tv("Shubhali ilovalar: ${r.size}", 16f, ACC_ILOVALAR, true))
            for (a in r) items.add(appRow(a))
        }
        return page(items)
    }

    private fun appRow(a: AppRisk): View {
        val col = when {
            a.score >= 6 -> RED
            a.score >= 3 -> AMBER
            else -> MUTED
        }
        val title = if (a.spyWarning) "🎙 ${a.label}  (xavf: ${a.score})" else "${a.label}  (xavf: ${a.score})"
        val c = card(
            tv(title, 15f, if (a.spyWarning) RED else col, true),
            tv(a.reasons.joinToString("\n• ", "• "), 13f, TEXT),
            tv(a.pkg, 11f, MUTED)
        )
        c.setOnClickListener {
            try {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.pkg}"))
                )
            } catch (e: Exception) {
                toast("Sozlamalarni ochib bo'lmadi")
            }
        }
        val trustBtn = btn("✅ Bu ilovani bilaman, ishonchli deb belgilash", GRAY) {
            AppExclusions.trust(this, a.pkg)
            toast("\"${a.label}\" endi tekshiruvda chiqmaydi")
            startAudit()
        }
        val tbLp = LinearLayout.LayoutParams(-1, dp(40))
        tbLp.setMargins(0, dp(8), 0, 0)
        trustBtn.layoutParams = tbLp
        trustBtn.textSize = 12f
        c.addView(trustBtn)

        val blocked = AppFirewall.isBlocked(this, a.pkg)
        val fwBtn = btn(
            if (blocked) "✅ DNS blokdan chiqarish" else "🚫 Bu ilovaning internet (DNS) so'rovlarini blokla",
            if (blocked) GRAY else RED
        ) {
            if (blocked) {
                AppFirewall.unblock(this, a.pkg)
                toast("\"${a.label}\" uchun DNS blok olib tashlandi")
            } else {
                AppFirewall.block(this, a.pkg)
                toast("\"${a.label}\" uchun DNS so'rovlari bloklandi")
            }
            if (isOn(2)) show(2)
        }
        val fwLp = LinearLayout.LayoutParams(-1, dp(40))
        fwLp.setMargins(0, dp(6), 0, 0)
        fwBtn.layoutParams = fwLp
        fwBtn.textSize = 12f
        c.addView(fwBtn)
        c.addView(
            tv(
                "Faqat \"Tuzoq\" bo'limidagi DNS kuzatuvi yoqilganda ishlaydi; ilova domen so'ramasdan, " +
                    "to'g'ridan-to'g'ri IP orqali ulansa — bu bilan to'xtatib bo'lmaydi.",
                10f, MUTED
            )
        )
        return c
    }

    private fun startAudit() {
        if (auditing) return
        auditing = true
        show(2)
        thread {
            val res = try {
                AppAuditor.scan(this)
            } catch (e: Exception) {
                emptyList()
            }
            val high = res.count { it.score >= 6 }
            if (high > 0) {
                Alerts.raise(this, "Ilova auditi", 2, "$high ta yuqori xavfli ilova topildi")
            } else {
                EventLog.add(this, "Ilova auditi", 1, "${res.size} ta shubhali ilova")
            }
            notifyNewSpySuspects(res.filter { it.spyWarning })
            try {
                val dc = AppAuditor.deviceControl(this)
                if (dc.isDeviceOwner) notifyDeviceOwner(dc)
            } catch (e: Exception) {
            }
            runOnUiThread {
                lastApps = res
                auditing = false
                if (isOn(2)) show(2)
            }
        }
    }

    /**
     * Mikrofon/qo'ng'iroq/SMS ma'lumotlariga kira oladigan va shubhali (yashirin/ishonchsiz) ilova
     * topilsa, haqiqiy ogohlantirish yuboradi (Jurnal + sozlangan bo'lsa Telegram). Bir xil ilova
     * uchun faqat BIR MARTA yuboriladi (keyingi tekshiruvlarda qayta-qayta xabar bermaslik uchun) —
     * lekin ilova hali ham "Ilovalar" ro'yxatida qizil rang bilan ko'rinib turadi.
     */
    private fun notifyNewSpySuspects(suspects: List<AppRisk>) {
        if (suspects.isEmpty()) return
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        val already = HashSet(prefs.getStringSet("spy_alerted_pkgs", emptySet()) ?: emptySet())
        val fresh = suspects.filter { it.pkg !in already }
        if (fresh.isEmpty()) return
        for (a in fresh) {
            Alerts.raise(
                this, "Josuslik xavfi", 3,
                "⚠️ \"${a.label}\" ilovasi mikrofon, qo'ng'iroq yoki SMS ma'lumotlariga kira oladi va " +
                    "yashiringan/ishonchsiz manbadan o'rnatilgan — suhbatlaringiz yoki xabarlaringiz " +
                    "kuzatilayotgan bo'lishi mumkin. \"Ilovalar\" bo'limidan tekshiring."
            )
            already.add(a.pkg)
        }
        prefs.edit().putStringSet("spy_alerted_pkgs", already).apply()
    }

    /** Telefon "Qurilma egasi" rejimida ekanini bir marta (har o'rnatilgan boshqaruvchi ilova uchun) ogohlantiradi. */
    private fun notifyDeviceOwner(dc: uz.xakerovchisi.DeviceControl) {
        val pkg = dc.ownerPkg ?: return
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        val already = HashSet(prefs.getStringSet("owner_alerted_pkgs", emptySet()) ?: emptySet())
        if (pkg in already) return
        Alerts.raise(
            this, "Qurilma nazorati", 3,
            "⛔ Telefoningiz \"${dc.ownerLabel}\" ilovasi orqali \"Qurilma egasi\" (Device Owner) rejimida " +
                "markazdan boshqarilmoqda. Agar bu kutilmagan bo'lsa, \"Ilovalar\" bo'limini tekshiring."
        )
        already.add(pkg)
        prefs.edit().putStringSet("owner_alerted_pkgs", already).apply()
    }

    // ---------------------------------------------------------------- APK tekshirish (VirusTotal)

    private fun apiKey(): String =
        (getSharedPreferences("settings", MODE_PRIVATE).getString("vt_key", "") ?: "").trim()

    private fun tabApk(): View {
        val items = ArrayList<View>()
        items.add(tv("🛡 Fayl tekshiruvi", 20f, ACC_APK, true))
        items.add(ApkHunter.view(this))
        val key = apiKey()
        items.add(
            btn(
                if (key.isEmpty()) "VirusTotal API kalitini sozlash" else "API kalit sozlangan (o'zgartirish)",
                GRAY
            ) { vtKeyDialog() }
        )
        if (key.isEmpty()) {
            items.add(
                card(
                    tv(
                        "APK yoki boshqa shubhali faylni zararli dasturlar bazasi (VirusTotal) orqali " +
                            "tekshirish uchun avval bepul API kalit kerak. Yuqoridagi tugmani bosing.",
                        13f, MUTED
                    )
                )
            )
            return page(items)
        }
        items.add(
            card(
                tv(
                    "Telefoningizga kelgan APK yoki boshqa shubhali faylni tanlang, yoki boshqa ilovadan " +
                        "(Telegram, fayl menejeri) to'g'ridan-to'g'ri \"Ulashish\" orqali shu ilovaga yuboring.",
                    13f, MUTED
                )
            )
        )
        items.add(btn(if (vtBusy) "Kuting..." else "Faylni tanlash", GREEN) { pickApk() })
        if (vtBusy) items.add(card(tv(vtStage, 14f, AMBER, true)))
        val name = vtFileName
        if (name != null && !vtBusy) {
            val r = vtResult
            val err = vtError
            when {
                r != null -> items.add(vtResultCard(name, r, vtHash))
                err != null -> items.add(card(tv(name, 14f, TEXT, true), tv(err, 13f, RED)))
                vtNotFound -> {
                    items.add(
                        card(
                            tv(name, 14f, TEXT, true),
                            tv(
                                "VirusTotal bazasida hali yo'q — bu fayl hali tekshirilmagan bo'lishi mumkin.",
                                13f, AMBER
                            )
                        )
                    )
                    if (vtTooLarge) {
                        items.add(
                            card(tv("Fayl 32 MB dan katta, to'g'ridan-to'g'ri yuklab tekshirib bo'lmaydi.", 12f, MUTED))
                        )
                    } else {
                        items.add(btn("Yuklab tekshirish (1-2 daqiqa)", AMBER) { uploadAndPoll() })
                    }
                }
            }
        }
        items.add(
            card(
                tv(
                    "Eslatma: bu ilovaga ishonmagan fayllarni O'RNATMANG, faqat tekshirish uchun tanlang. " +
                        "Zararli deb topilgan faylni darhol o'chiring.",
                    12f, MUTED
                )
            )
        )
        return page(items)
    }

    private fun vtResultCard(name: String, r: VtOutcome.Found, hash: String?): View {
        val total = r.malicious + r.suspicious + r.harmless + r.undetected
        val danger = r.malicious > 0
        val warn = !danger && r.suspicious > 0
        val color = if (danger) RED else if (warn) AMBER else GREEN
        val verdict = when {
            danger -> "XAVFLI: ${r.malicious}/$total dastur zararli deb topdi"
            warn -> "Shubhali: ${r.suspicious}/$total dastur shubhali deb topdi"
            else -> "Zararli topilmadi ($total tekshiruvdan)"
        }
        val breakdown = "Zararli: ${r.malicious}  ·  Shubhali: ${r.suspicious}  ·  " +
            "Toza: ${r.harmless}  ·  Aniqlanmagan: ${r.undetected}"
        val views = ArrayList<View>()
        views.add(tv(name, 14f, TEXT, true))
        views.add(tv(verdict, 15f, color, true))
        views.add(tv(breakdown, 11f, MUTED))
        if (r.names.isNotEmpty()) views.add(tv("Ma'lum nomlari: " + r.names.joinToString(", "), 12f, MUTED))
        if (!hash.isNullOrEmpty()) views.add(tv("SHA-256: $hash", 10f, MUTED))
        val c = card(*views.toTypedArray())
        if (!hash.isNullOrEmpty()) {
            val linkBtn = btn("To'liq hisobotni VirusTotal saytida ko'rish", GRAY) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.virustotal.com/gui/file/$hash")))
                } catch (e: Exception) {
                    toast("Havolani ochib bo'lmadi")
                }
            }
            val lp = LinearLayout.LayoutParams(-1, dp(40))
            lp.setMargins(0, dp(8), 0, 0)
            linkBtn.layoutParams = lp
            linkBtn.textSize = 12f
            c.addView(linkBtn)
        }
        return c
    }

    private fun vtKeyDialog() {
        val p = getSharedPreferences("settings", MODE_PRIVATE)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(10), dp(20), 0)
        val hint = TextView(this)
        hint.text = "virustotal.com saytida bepul ro'yxatdan o'ting, so'ng Profil > API Key bo'limidan " +
            "kalitni nusxalab shu yerga joylashtiring."
        hint.textSize = 12f
        val key = EditText(this)
        key.hint = "VirusTotal API kalit"
        key.setSingleLine()
        key.setText(p.getString("vt_key", ""))
        col.addView(hint)
        col.addView(key)
        AlertDialog.Builder(this)
            .setTitle("VirusTotal API kalit")
            .setView(col)
            .setPositiveButton("Saqlash") { _, _ ->
                p.edit().putString("vt_key", key.text.toString().trim()).apply()
                show(3)
            }
            .setNegativeButton("Bekor", null)
            .show()
    }

    private fun pickApk() {
        if (vtBusy) return
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        startActivityForResult(i, 78)
    }

    private fun processApk(uri: Uri) {
        vtBusy = true
        vtStage = "Fayl o'qilmoqda..."
        vtResult = null
        vtError = null
        vtNotFound = false
        vtTooLarge = false
        vtFileName = VirusTotal.fileName(contentResolver, uri)
        vtPendingUri = uri
        show(3)
        val key = apiKey()
        if (key.isEmpty()) {
            vtBusy = false
            vtError = "Avval API kalitni sozlang"
            show(3)
            return
        }
        thread {
            val size = VirusTotal.fileSize(contentResolver, uri)
            val hash = VirusTotal.sha256(contentResolver, uri)
            if (hash == null) {
                runOnUiThread {
                    vtBusy = false
                    vtError = "Faylni o'qib bo'lmadi"
                    if (isOn(3)) show(3)
                }
                return@thread
            }
            vtHash = hash
            runOnUiThread {
                vtStage = "VirusTotal'dan so'ralmoqda..."
                if (isOn(3)) show(3)
            }
            val outcome = VirusTotal.lookup(key, hash)
            runOnUiThread {
                vtBusy = false
                when (outcome) {
                    is VtOutcome.Found -> {
                        vtResult = outcome
                        val danger = outcome.malicious > 0
                        EventLog.add(
                            this, "APK tekshiruvi", if (danger) 3 else 1,
                            "$vtFileName: ${outcome.malicious} zararli deb topdi"
                        )
                        if (danger) {
                            Alerts.raise(
                                this, "APK tekshiruvi", 3,
                                "$vtFileName ZARARLI deb topildi (${outcome.malicious} antivirus)"
                            )
                        }
                    }
                    VtOutcome.NotFound -> {
                        vtNotFound = true
                        vtTooLarge = size > 32L * 1024 * 1024
                    }
                    is VtOutcome.Error -> vtError = outcome.message
                }
                if (isOn(3)) show(3)
            }
        }
    }

    private fun uploadAndPoll() {
        val uri = vtPendingUri ?: return
        val key = apiKey()
        val name = vtFileName ?: "fayl"
        vtBusy = true
        vtNotFound = false
        vtStage = "Yuklanmoqda..."
        show(3)
        thread {
            val id = VirusTotal.upload(key, contentResolver, uri, name)
            if (id == null) {
                runOnUiThread {
                    vtBusy = false
                    vtError = "Yuklab bo'lmadi"
                    if (isOn(3)) show(3)
                }
                return@thread
            }
            val outcome = VirusTotal.pollAnalysis(key, id) { sec ->
                runOnUiThread {
                    vtStage = "Tekshirilmoqda... (${sec}s)"
                    if (isOn(3)) show(3)
                }
            }
            runOnUiThread {
                vtBusy = false
                when (outcome) {
                    is VtOutcome.Found -> {
                        vtResult = outcome
                        val danger = outcome.malicious > 0
                        EventLog.add(
                            this, "APK tekshiruvi", if (danger) 3 else 1,
                            "$name: ${outcome.malicious} zararli deb topdi"
                        )
                        if (danger) {
                            Alerts.raise(
                                this, "APK tekshiruvi", 3,
                                "$name ZARARLI deb topildi (${outcome.malicious} antivirus)"
                            )
                        }
                    }
                    is VtOutcome.Error -> vtError = outcome.message
                    VtOutcome.NotFound -> vtNotFound = true
                }
                if (isOn(3)) show(3)
            }
        }
    }

    // ---------------------------------------------------------------- Havola/QR tekshiruvi

    private fun tabHavola(): View {
        val items = ArrayList<View>()
        items.add(tv("🔗 Havola tekshiruvi", 20f, ACC_HAVOLA, true))
        val key = apiKey()
        items.add(
            card(
                tv(
                    "SMS, Telegram yoki email orqali kelgan shubhali havolani tekshiring — fishing (soxta " +
                        "login sahifasi) yoki zararli sayt ekanini aniqlaydi. QR kod orqali kelgan havolani ham " +
                        "ochmasdan oldin shu yerda tekshirishingiz mumkin.",
                    13f, MUTED
                )
            )
        )
        if (key.isEmpty()) {
            items.add(card(tv("Avval APK bo'limida VirusTotal API kalitini sozlang.", 13f, AMBER)))
            return page(items)
        }
        val input = EditText(this)
        input.hint = "https://... havolani shu yerga joylang"
        input.setSingleLine()
        input.setTextColor(TEXT)
        input.setHintTextColor(MUTED)
        items.add(input)
        items.add(btn(if (lkBusy) "Kuting..." else "Havolani tekshirish", GREEN) {
            checkUrl(input.text.toString())
        })
        items.add(btn("QR kodni skanerlash", AMBER) { pickQr() })
        if (lkBusy) items.add(card(tv(lkStage, 14f, AMBER, true)))
        val target = lkTarget
        if (target != null && !lkBusy) {
            val r = lkResult
            val err = lkError
            when {
                r != null -> items.add(linkResultCard(target, r))
                err != null -> items.add(card(tv(target, 13f, TEXT, true), tv(err, 13f, RED)))
            }
        }
        items.add(
            card(
                tv(
                    "Eslatma: natija 100% kafolat emas, lekin ko'pchilik fishing va firibgar saytlarni " +
                        "aniqlaydi. Shubhali havolaga hech qachon parol, karta yoki kod kiritmang.",
                    12f, MUTED
                )
            )
        )
        return page(items)
    }

    private fun linkResultCard(url: String, r: VtOutcome.Found): View {
        val total = r.malicious + r.suspicious + r.harmless + r.undetected
        val danger = r.malicious > 0
        val warn = !danger && r.suspicious > 0
        val color = if (danger) RED else if (warn) AMBER else GREEN
        val verdict = when {
            danger -> "XAVFLI HAVOLA: ${r.malicious}/$total antivirus zararli deb topdi"
            warn -> "Shubhali: ${r.suspicious}/$total dastur shubhali deb topdi"
            else -> "Xavfsiz ko'rinadi ($total tekshiruvdan)"
        }
        val breakdown = "Zararli: ${r.malicious}  ·  Shubhali: ${r.suspicious}  ·  Toza: ${r.harmless}"
        val c = card(tv(url, 13f, TEXT, true), tv(verdict, 15f, color, true), tv(breakdown, 11f, MUTED))
        val linkBtn = btn("VirusTotal saytida qidirish", GRAY) {
            try {
                val q = java.net.URLEncoder.encode(url, "UTF-8")
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.virustotal.com/gui/search/$q")))
            } catch (e: Exception) {
                toast("Havolani ochib bo'lmadi")
            }
        }
        val lp = LinearLayout.LayoutParams(-1, dp(40))
        lp.setMargins(0, dp(8), 0, 0)
        linkBtn.layoutParams = lp
        linkBtn.textSize = 12f
        c.addView(linkBtn)
        return c
    }

    private fun pickQr() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 2)
            return
        }
        IntentIntegrator(this)
            .setOrientationLocked(false)
            .setBeepEnabled(true)
            .setPrompt("QR kodni kameraga tuting")
            .initiateScan()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            pickQr()
        }
        if (requestCode == 3 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED &&
            HoneypotService.running
        ) {
            CellWatch.start(this)
        }
    }

    private fun finishLinkCheck(outcome: VtOutcome, url: String) {
        lkBusy = false
        when (outcome) {
            is VtOutcome.Found -> {
                lkResult = outcome
                val danger = outcome.malicious > 0
                EventLog.add(
                    this, "Havola tekshiruvi", if (danger) 3 else 1,
                    "$url: ${outcome.malicious} xavfli deb topdi"
                )
                if (danger) {
                    Alerts.raise(this, "Havola tekshiruvi", 3, "XAVFLI HAVOLA: $url (${outcome.malicious} antivirus)")
                }
            }
            is VtOutcome.Error -> lkError = outcome.message
            VtOutcome.NotFound -> lkError = "Natija topilmadi"
        }
        if (isOn(4)) show(4)
    }

    private fun checkUrl(urlRaw: String) {
        var url = urlRaw.trim()
        if (url.isEmpty()) return
        if (!url.contains("://")) url = "http://$url"
        lkBusy = true
        lkStage = "VirusTotal'dan so'ralmoqda..."
        lkTarget = url
        lkResult = null
        lkError = null
        show(4)
        val key = apiKey()
        if (key.isEmpty()) {
            lkBusy = false
            lkError = "Avval VirusTotal API kalitni sozlang (APK bo'limida)"
            show(4)
            return
        }
        thread {
            val first = VirusTotal.lookupUrl(key, url)
            if (first is VtOutcome.NotFound) {
                runOnUiThread {
                    lkStage = "Yuborilmoqda..."
                    if (isOn(4)) show(4)
                }
                val id = VirusTotal.submitUrl(key, url)
                if (id == null) {
                    runOnUiThread { finishLinkCheck(VtOutcome.Error("Yuborib bo'lmadi"), url) }
                    return@thread
                }
                val second = VirusTotal.pollAnalysis(key, id) { sec ->
                    runOnUiThread {
                        lkStage = "Tekshirilmoqda... (${sec}s)"
                        if (isOn(4)) show(4)
                    }
                }
                runOnUiThread { finishLinkCheck(second, url) }
            } else {
                runOnUiThread { finishLinkCheck(first, url) }
            }
        }
    }

    // ---------------------------------------------------------------- 5. Log tahlili

    private fun tabLog(): View {
        val items = ArrayList<View>()
        items.add(tv("📄 Log tahlili", 20f, ACC_LOG, true))
        items.add(
            card(
                tv(
                    "Server yoki sayt log faylini (auth.log, access.log, error.log) tanlang. Dastur parol " +
                        "topishga urinishlar, SQL injection, katalog bo'ylab kirish va skanerlash izlarini " +
                        "qidiradi va har bir IP uchun xulosa beradi.",
                    13f, MUTED
                )
            )
        )
        items.add(btn(if (analyzing) "Tahlil qilinmoqda..." else "Log faylni tanlash") { pickLog() })
        val r = lastLog
        if (r != null) {
            if (r.isEmpty()) {
                items.add(card(tv("Shubhali IP topilmadi.", 15f, GREEN, true)))
            } else {
                items.add(tv("Shubhali IP manzillar: ${r.size}", 16f, TEXT, true))
                items.add(btn("Hisobotni nusxalash", GRAY) { copy(report(r)) })
                for (f in r.take(40)) {
                    items.add(
                        card(
                            tv("${f.ip}  (xavf: ${f.score})", 15f, if (f.score >= 20) RED else AMBER, true),
                            tv(f.reasons.joinToString("\n• ", "• "), 13f, TEXT)
                        )
                    )
                }
                items.add(
                    card(
                        tv(
                            "Tavsiya: tasdiqlangan hujumchi IP'larni server firewall'ida (masalan, fail2ban yoki " +
                                "ufw) bloklang.",
                            12f, MUTED
                        )
                    )
                )
            }
        }
        return page(items)
    }

    private fun report(r: List<Finding>): String {
        val sb = StringBuilder("CyberGuard: log tahlili\n\n")
        for (f in r) {
            sb.append(f.ip).append("  (xavf: ").append(f.score).append(")\n")
            for (x in f.reasons) sb.append(" - ").append(x).append('\n')
            sb.append('\n')
        }
        return sb.toString()
    }

    private fun pickLog() {
        if (analyzing) return
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        startActivityForResult(i, 77)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VPN_REQUEST_CODE) {
            if (resultCode == RESULT_OK) {
                startDnsMonitor()
            } else {
                toast("Ruxsat berilmadi — DNS kuzatuvi yoqilmadi")
            }
            return
        }
        val qr = IntentIntegrator.parseActivityResult(requestCode, resultCode, data)
        if (qr != null) {
            qr.contents?.let { checkUrl(it) }
            return
        }
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            77 -> processLog(uri)
            78 -> processApk(uri)
            79 -> pickFileSource(uri, true)
            80 -> pickFileSource(uri, false)
            81 -> writeEncryptedFile(uri)
            82 -> writeDecryptedFile(uri)
        }
    }

    private fun toggleDnsMonitor() {
        if (DnsVpnService.running) {
            stopService(Intent(this, DnsVpnService::class.java))
            toast("DNS kuzatuvi o'chirildi")
            if (isOn(0)) show(0)
            return
        }
        val prepareIntent = android.net.VpnService.prepare(this)
        if (prepareIntent != null) {
            startActivityForResult(prepareIntent, VPN_REQUEST_CODE)
        } else {
            startDnsMonitor()
        }
    }

    private fun startDnsMonitor() {
        startService(Intent(this, DnsVpnService::class.java))
        toast("DNS kuzatuvi yoqildi (tajriba)")
        if (isOn(0)) show(0)
    }

    private fun processLog(uri: Uri) {
        analyzing = true
        show(5)
        thread {
            var res: List<Finding>? = null
            try {
                val stream = contentResolver.openInputStream(uri)
                if (stream != null) {
                    res = stream.bufferedReader().use { LogAnalyzer.analyze(it.lineSequence()) }
                }
            } catch (e: Exception) {
                res = null
            }
            val result = res
            runOnUiThread {
                analyzing = false
                if (result == null) {
                    toast("Faylni o'qib bo'lmadi")
                } else {
                    lastLog = result
                    EventLog.add(this, "Log tahlili", 1, "${result.size} ta shubhali IP topildi")
                }
                if (isOn(5)) show(5)
            }
        }
    }

    // ---------------------------------------------------------------- 6. Hisob

    private fun tabAccount(): View {
        val items = ArrayList<View>()
        items.add(tv("🧠 Hisob xavfsizligi", 20f, ACC_HISOB, true))
        items.add(HuntScanner.view(this))

        val keyguard = try {
            (getSystemService(KEYGUARD_SERVICE) as? android.app.KeyguardManager)?.isDeviceSecure
        } catch (e: Exception) {
            null
        }
        if (keyguard == false) {
            items.add(
                card(
                    tv("⚠️ Telefon ekrani qulfsiz (PIN/parol/barmoq izi yo'q)", 14f, RED, true),
                    tv(
                        "Agar telefoningiz qo'ldan ketsa yoki birov qo'liga olib qolsa, hech qanday " +
                            "to'siqsiz hamma narsaga kira oladi. Sozlamalar > Ekran qulfi orqali PIN, " +
                            "parol yoki barmoq izi qo'yishni tavsiya qilamiz.",
                        12f, MUTED
                    )
                )
            )
        }

        val root = try { RootCheck.check(this) } catch (e: Exception) { null }
        if (root != null) {
            if (root.rooted) {
                items.add(
                    card(
                        tv("⚠️ Qurilma \"root\" qilingan bo'lishi mumkin", 14f, RED, true),
                        tv(
                            "Bu — telefon tizim ustidan to'liq nazoratga ega qilingan degani. Bunda " +
                                "yetarlicha huquqga ega boshqa dastur nazariy jihatdan boshqa ilovalarning " +
                                "ma'lumotlariga (shu jumladan, bu ilovaning \"Shifr\" bo'limidagi parolga) " +
                                "kirishi mumkin. Agar buni o'zingiz qilmagan bo'lsangiz, buni kim va qachon " +
                                "qilgani aniqlanmaguncha ehtiyot bo'ling.",
                            12f, MUTED
                        ),
                        tv(root.reasons.joinToString("\n• ", "• "), 11f, MUTED)
                    )
                )
            } else {
                items.add(
                    card(
                        tv("✅ Qurilma root qilinmagan ko'rinadi", 14f, GREEN, true),
                        tv(
                            "Bu — telefon ishlab chiqaruvchi tomonidan belgilangan oddiy xavfsizlik " +
                                "chegaralarida ekani haqida yaxshi signal (100% kafolat emas).",
                            11f, MUTED
                        )
                    )
                )
            }
        }

        items.add(
            card(
                tv(
                    "Email manzilingiz avvalgi ma'lumot sizishlarida (data breach) chiqqan-chiqmaganini " +
                        "tekshiring. Email faqat tekshiruv uchun yuboriladi, saqlanmaydi.",
                    13f, MUTED
                )
            )
        )
        val input = EditText(this)
        input.hint = "email@misol.com"
        input.setTextColor(TEXT)
        input.setHintTextColor(MUTED)
        input.background = box(GRAY, 10)
        input.setPadding(dp(14), dp(12), dp(14), dp(12))
        lastBreachEmail?.let { input.setText(it) }
        val inputLp = LinearLayout.LayoutParams(-1, -2)
        inputLp.setMargins(0, 0, 0, dp(10))
        input.layoutParams = inputLp
        items.add(input)
        items.add(btn(if (checkingAccount) "Tekshirilmoqda..." else "Tekshirish") {
            val email = input.text.toString().trim()
            if (email.isEmpty() || !email.contains("@")) {
                toast("To'g'ri email kiriting")
                return@btn
            }
            checkingAccount = true
            lastBreachEmail = email
            show(6)
            thread {
                val result = BreachCheck.check(email)
                runOnUiThread {
                    checkingAccount = false
                    lastBreachResult = result
                    if (isOn(6)) show(6)
                }
            }
        })
        lastBreachResult?.let { res ->
            val danger = res.startsWith("TOPILDI")
            items.add(
                card(
                    tv(if (danger) "⚠️ Xavfli!" else "✅ Natija", 15f, if (danger) RED else GREEN, true),
                    tv(res, 13f, TEXT)
                )
            )
        }
        items.add(tv("Xavfsizlik maslahatlari", 16f, TEXT, true))
        val tips = listOf(
            "SMS yoki qo'ng'iroq orqali kelgan tasdiqlash kodini hech kimga aytmang — bank yoki hech bir " +
                "xizmat buni so'ramaydi.",
            "Noma'lum \"ish taklifi\" yoki \"g'alaba qozondingiz\" xabarlaridagi havola/faylni ochmang.",
            "Har bir muhim hisobda (email, bank, ijtimoiy tarmoq) ikki bosqichli tasdiqlash (2FA)ni albatta " +
                "yoqing — iloji boricha SMS emas, Authenticator ilovasi orqali.",
            "Har xil saytlarda bir xil parol ishlatmang.",
            "Shubhali havolani bosishdan oldin \"Havola\" bo'limida tekshirib ko'ring.",
            "Noma'lum manbadan (Play Market'dan tashqari) APK fayl o'rnatmang — avval \"APK\" bo'limida " +
                "tekshiring.",
            "Telefoningizni begonaga bermang — hatto \"bir qo'ng'iroq qilsam\" desa ham."
        )
        for (t in tips) items.add(card(tv(t, 13f, TEXT)))

        items.add(tv("🔑 Parol mustahkamligini tekshirish", 16f, ACC_HISOB, true))
        items.add(
            card(
                tv(
                    "Parolingiz telefon ichida, hech qayerga yubormasdan tekshiriladi — na saqlanadi, na " +
                        "internetga chiqadi. Faqat qancha \"kuchli\"ligini va taxminan qancha vaqtda " +
                        "buzilishi mumkinligini ko'rsatadi.",
                    12f, MUTED
                )
            )
        )
        val pwInput = EditText(this)
        pwInput.hint = "Tekshirmoqchi bo'lgan parol"
        pwInput.setTextColor(TEXT)
        pwInput.setHintTextColor(MUTED)
        pwInput.background = box(GRAY, 10)
        pwInput.setPadding(dp(14), dp(12), dp(14), dp(12))
        pwInput.inputType = android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        pwCheckInput?.let { pwInput.setText(it) }
        val pwInputLp = LinearLayout.LayoutParams(-1, -2)
        pwInputLp.setMargins(0, 0, 0, dp(10))
        pwInput.layoutParams = pwInputLp
        items.add(pwInput)
        items.add(btn("Tekshirish") {
            val pw = pwInput.text.toString()
            pwCheckInput = pw
            pwCheckResult = PasswordStrength.evaluate(pw)
            show(6)
        })
        pwCheckResult?.let { res ->
            items.add(
                card(
                    tv(res.label, 15f, res.color, true),
                    tv("Offline (hash buzish): ${res.crackTimeOffline}", 12f, TEXT),
                    tv("Online (saytga urinish): ${res.crackTimeOnline}", 12f, TEXT),
                    tv(res.tips.joinToString("\n• ", "• "), 12f, MUTED)
                )
            )
        }

        items.add(tv("DNS kuzatuvi uchun bloklash ro'yxati", 16f, TEXT, true))
        items.add(
            card(
                tv(
                    "\"Tuzoq\" bo'limidagi \"DNS kuzatuvi\" yoqilgan bo'lsa, shu ro'yxatdagi domenlarga " +
                        "ulanish avtomatik rad etiladi (mobil internetda ham).",
                    12f, MUTED
                )
            )
        )
        val autoBlock = DnsBlocklist.autoBlockEnabled(this)
        items.add(
            card(
                tv("VirusTotal tasdiqlagan xavfni avtomatik bloklash", 14f, TEXT, true),
                tv(
                    "G'alati ko'rinadigan domen uchrasa, dastur uni darhol bloklamaydi — avval \"APK\" " +
                        "bo'limida sozlangan VirusTotal kaliti orqali tekshiradi (fon rejimida, internetga " +
                        "xalaqit bermasdan). Faqat VirusTotal xavfli deb tasdiqlasa (kamida 2 ta antivirus), " +
                        "shu yerda yoqilgan bo'lsa, avtomatik bloklanadi. Shunchaki g'alati nom uchun " +
                        "bloklanmaydi — bu o'zingiz qurgan loyihalaringizning oddiy domenlarini xato " +
                        "bloklab qo'ymaslik uchun.",
                    12f, MUTED
                )
            )
        )
        items.add(btn(if (autoBlock) "Avtomatik bloklashni o'chirish" else "Avtomatik bloklashni yoqish", if (autoBlock) RED else GREEN) {
            DnsBlocklist.setAutoBlock(this, !autoBlock)
            show(6)
        })
        val domainInput = EditText(this)
        domainInput.hint = "masalan: shubhali-sayt.com"
        domainInput.setTextColor(TEXT)
        domainInput.setHintTextColor(MUTED)
        domainInput.background = box(GRAY, 10)
        domainInput.setPadding(dp(14), dp(12), dp(14), dp(12))
        val domainInputLp = LinearLayout.LayoutParams(-1, -2)
        domainInputLp.setMargins(0, 0, 0, dp(10))
        domainInput.layoutParams = domainInputLp
        items.add(domainInput)
        items.add(btn("Ro'yxatga qo'shish", GRAY) {
            val d = domainInput.text.toString().trim()
            if (d.isEmpty()) {
                toast("Domen kiriting")
            } else {
                DnsBlocklist.add(this, d)
                toast("Qo'shildi: $d")
                show(6)
            }
        })
        val blocked = DnsBlocklist.all(this).sorted()
        if (blocked.isEmpty()) {
            items.add(tv("Ro'yxat bo'sh.", 13f, MUTED))
        } else {
            for (d in blocked) {
                val row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                val label = tv(d, 13f, TEXT)
                label.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                row.addView(label)
                row.addView(btn("O'chirish", RED) {
                    DnsBlocklist.remove(this, d)
                    show(6)
                }.apply { layoutParams = LinearLayout.LayoutParams(dp(110), dp(40)) })
                row.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
                items.add(row)
            }
        }
        return page(items)
    }

    // ---------------------------------------------------------------- 7. Jurnal

    private fun tabJournal(): View {
        val items = ArrayList<View>()
        items.add(tv("📋 Jurnal", 20f, ACC_JURNAL, true))
        val tg = (getSharedPreferences("settings", MODE_PRIVATE).getString("tg_token", "") ?: "").isNotBlank()
        items.add(btn(if (tg) "Telegram ulangan (o'zgartirish)" else "Telegram ogohlantirishni sozlash", GRAY) {
            telegramDialog()
        })
        items.add(btn("Hisobotni PDF qilib saqlash/ulashish", GRAY) { exportReport() })
        items.add(btn("Jurnalni tozalash", GRAY) {
            EventLog.clear(this)
            show(7)
        })

        val filterRow = LinearLayout(this)
        filterRow.orientation = LinearLayout.HORIZONTAL
        val filterOptions = listOf(0 to "Hammasi", 2 to "Ogohlantirish+", 3 to "Faqat xavfli")
        for ((value, label) in filterOptions) {
            val fb = btn(label, if (journalMinSeverity == value) ACC_JURNAL else GRAY) {
                journalMinSeverity = value
                show(7)
            }
            val lp = LinearLayout.LayoutParams(0, dp(40), 1f)
            lp.setMargins(if (value == 0) 0 else dp(4), 0, if (value == 3) 0 else dp(4), dp(10))
            fb.layoutParams = lp
            fb.textSize = 11f
            filterRow.addView(fb)
        }
        items.add(filterRow)

        val ev = EventLog.all(this).filter { it.severity >= journalMinSeverity }
        if (ev.isEmpty()) items.add(tv("Jurnal bo'sh.", 13f, MUTED))
        for (e in ev.take(100)) items.add(eventRow(e))
        return page(items)
    }

    // ---------------------------------------------------------------- 9. Shifrlash

    private fun tabCrypto(): View {
        val items = ArrayList<View>()
        items.add(tv("🔒 Xabarni shifrlash", 20f, ACC_SHIFR, true))
        items.add(
            card(
                tv(
                    "Oldindan ikkovlashib kelishilgan parol asosida matnni shifrlaydi (AES-256). Faqat " +
                        "shu parolni biladigan odam deshifrlay oladi — SMS, Telegram yoki boshqa joy orqali " +
                        "yuborsangiz ham, yo'lda ko'rgan hech kim mazmunni o'qiy olmaydi. Diqqat: bu faqat " +
                        "xabar MAZMUNINI yashiradi — kim kimga yozgani (agar oddiy SMS orqali yuborilsa) " +
                        "operatorga baribir ko'rinishi mumkin.",
                    12f, MUTED
                )
            )
        )

        val passInput = EditText(this)
        passInput.hint = "Maxfiy parol (ikkovlashib kelishilgan)"
        passInput.setTextColor(TEXT)
        passInput.setHintTextColor(MUTED)
        passInput.background = box(GRAY, 10)
        passInput.setPadding(dp(14), dp(12), dp(14), dp(12))
        passInput.inputType = android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        cryptoPass?.let { passInput.setText(it) }
        val passLp = LinearLayout.LayoutParams(-1, -2)
        passLp.setMargins(0, 0, 0, dp(10))
        passInput.layoutParams = passLp
        items.add(passInput)
        items.add(btn("🎲 Kuchli parol yaratish", GRAY) {
            val generated = generateStrongPassword()
            passInput.setText(generated)
            cryptoPass = generated
            toast("Yaratildi — buni suhbatdoshingizga xavfsiz yo'l bilan (shaxsan, yoki boshqa kanal orqali) ayting, shu suhbat orqali emas")
        })

        val msgInput = EditText(this)
        msgInput.hint = "Xabar matni (shifrlash uchun) yoki shifrlangan matn (deshifrlash uchun)"
        msgInput.setTextColor(TEXT)
        msgInput.setHintTextColor(MUTED)
        msgInput.background = box(GRAY, 10)
        msgInput.setPadding(dp(14), dp(12), dp(14), dp(12))
        msgInput.minLines = 3
        msgInput.gravity = android.view.Gravity.TOP
        cryptoText?.let { msgInput.setText(it) }
        val msgLp = LinearLayout.LayoutParams(-1, -2)
        msgLp.setMargins(0, 0, 0, dp(10))
        msgInput.layoutParams = msgLp
        items.add(msgInput)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val encBtn = btn("🔒 Shifrlash", GREEN) {
            val pass = passInput.text.toString()
            val text = msgInput.text.toString()
            if (pass.isBlank() || text.isBlank()) {
                toast("Parol va matnni kiriting")
                return@btn
            }
            cryptoPass = pass
            try {
                cryptoResult = Crypto.encrypt(text, pass)
                cryptoText = text
                cryptoResultIsError = false
            } catch (e: Exception) {
                cryptoResult = "Xatolik: ${e.message}"
                cryptoResultIsError = true
            }
            show(8)
        }
        encBtn.layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).also { it.setMargins(0, 0, dp(6), dp(10)) }
        val decBtn = btn("🔓 Deshifrlash", GRAY) {
            val pass = passInput.text.toString()
            val text = msgInput.text.toString()
            if (pass.isBlank() || text.isBlank()) {
                toast("Parol va matnni kiriting")
                return@btn
            }
            cryptoPass = pass
            cryptoText = text
            when (val res = Crypto.decrypt(text, pass)) {
                is Crypto.DecryptResult.Ok -> {
                    cryptoResult = res.text
                    cryptoResultIsError = false
                }
                Crypto.DecryptResult.WrongPasswordOrCorrupted -> {
                    cryptoResult = "Deshifrlab bo'lmadi — parol noto'g'ri yoki matn o'zgartirilgan/buzilgan."
                    cryptoResultIsError = true
                }
                Crypto.DecryptResult.InvalidFormat -> {
                    cryptoResult = "Bu \"CyberGuard\" formatidagi shifrlangan matn emasga o'xshaydi."
                    cryptoResultIsError = true
                }
            }
            show(8)
        }
        decBtn.layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).also { it.setMargins(dp(6), 0, 0, dp(10)) }
        row.addView(encBtn)
        row.addView(decBtn)
        items.add(row)

        cryptoResult?.let { res ->
            items.add(
                card(
                    tv(if (cryptoResultIsError) "⚠️ Natija" else "✅ Natija", 15f, if (cryptoResultIsError) RED else GREEN, true),
                    tv(res, 13f, TEXT)
                )
            )
            if (!cryptoResultIsError) {
                items.add(btn("Nusxalash", GRAY) { copy(res) })
                items.add(btn("Ulashish (Telegram va h.k.)", GRAY) {
                    try {
                        val send = Intent(Intent.ACTION_SEND)
                        send.type = "text/plain"
                        send.putExtra(Intent.EXTRA_TEXT, res)
                        startActivity(Intent.createChooser(send, "Ulashish"))
                    } catch (e: Exception) {
                        toast("Ulashib bo'lmadi")
                    }
                })
            }
        }

        items.add(tv("Faylni shifrlash", 16f, ACC_SHIFR, true))
        items.add(
            card(
                tv(
                    "Yuqoridagi parol bilan BUTUN FAYLNI (rasm, hujjat va h.k.) shifrlash mumkin. " +
                        "Avval parolni kiriting, so'ng faylni tanlang va shifrlangan natijani qayerga " +
                        "saqlashni ko'rsating. 15MB gacha fayllar uchun.",
                    12f, MUTED
                )
            )
        )
        val fileRow = LinearLayout(this)
        fileRow.orientation = LinearLayout.HORIZONTAL
        val encFileBtn = btn("🔒 Faylni shifrlash", GREEN) {
            val pass = passInput.text.toString()
            if (pass.isBlank()) {
                toast("Avval parolni kiriting")
                return@btn
            }
            cryptoPass = pass
            pendingFileIsEncrypt = true
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            startActivityForResult(i, 79)
        }
        encFileBtn.layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).also { it.setMargins(0, 0, dp(6), dp(10)) }
        val decFileBtn = btn("🔓 Faylni deshifrlash", GRAY) {
            val pass = passInput.text.toString()
            if (pass.isBlank()) {
                toast("Avval parolni kiriting")
                return@btn
            }
            cryptoPass = pass
            pendingFileIsEncrypt = false
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            startActivityForResult(i, 80)
        }
        decFileBtn.layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).also { it.setMargins(dp(6), 0, 0, dp(10)) }
        fileRow.addView(encFileBtn)
        fileRow.addView(decFileBtn)
        items.add(fileRow)

        return page(items)
    }

    private fun generateStrongPassword(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#%^&*"
        val random = java.security.SecureRandom()
        return (1..16).map { chars[random.nextInt(chars.length)] }.joinToString("")
    }

    private fun pickFileSource(uri: Uri, isEncrypt: Boolean) {
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes == null) {
                toast("Faylni o'qib bo'lmadi")
                return
            }
            if (bytes.size > 15 * 1024 * 1024) {
                toast("Fayl juda katta (hozircha 15MB gacha)")
                return
            }
            val name = VirusTotal.fileName(contentResolver, uri) ?: "fayl"
            pendingFileBytes = bytes
            pendingFileName = name
            val suggested = if (isEncrypt) "$name.xoenc" else name.removeSuffix(".xoenc").let {
                if (it == name) "$name.dec" else it
            }
            val create = Intent(Intent.ACTION_CREATE_DOCUMENT)
            create.addCategory(Intent.CATEGORY_OPENABLE)
            create.type = "application/octet-stream"
            create.putExtra(Intent.EXTRA_TITLE, suggested)
            startActivityForResult(create, if (isEncrypt) 81 else 82)
        } catch (e: Exception) {
            toast("Faylni o'qib bo'lmadi: ${e.message}")
        }
    }

    private fun writeEncryptedFile(uri: Uri) {
        val bytes = pendingFileBytes
        val pass = cryptoPass
        if (bytes == null || pass.isNullOrBlank()) {
            toast("Xatolik: ma'lumot topilmadi, qaytadan urinib ko'ring")
            return
        }
        try {
            val enc = Crypto.encryptBytes(bytes, pass)
            contentResolver.openOutputStream(uri)?.use { it.write(enc) }
            toast("Fayl shifrlab saqlandi")
        } catch (e: Exception) {
            toast("Shifrlashda xatolik: ${e.message}")
        } finally {
            pendingFileBytes = null
            pendingFileName = null
        }
    }

    private fun writeDecryptedFile(uri: Uri) {
        val bytes = pendingFileBytes
        val pass = cryptoPass
        if (bytes == null || pass.isNullOrBlank()) {
            toast("Xatolik: ma'lumot topilmadi, qaytadan urinib ko'ring")
            return
        }
        when (val res = Crypto.decryptBytes(bytes, pass)) {
            is Crypto.DecryptBytesResult.Ok -> {
                try {
                    contentResolver.openOutputStream(uri)?.use { it.write(res.bytes) }
                    toast("Fayl deshifrlab saqlandi")
                } catch (e: Exception) {
                    toast("Saqlashda xatolik: ${e.message}")
                }
            }
            Crypto.DecryptBytesResult.WrongPasswordOrCorrupted ->
                toast("Deshifrlab bo'lmadi — parol noto'g'ri yoki fayl buzilgan")
            Crypto.DecryptBytesResult.InvalidFormat ->
                toast("Bu \"CyberGuard\" bilan shifrlangan fayl emasga o'xshaydi")
        }
        pendingFileBytes = null
        pendingFileName = null
    }

    private fun exportReport() {
        toast("Hisobot tayyorlanmoqda...")
        thread {
            try {
                val events = EventLog.all(this)
                val file = ReportExporter.buildPdf(this, events)
                runOnUiThread { ReportExporter.shareFile(this, file) }
            } catch (e: Exception) {
                runOnUiThread { toast("Hisobot yaratib bo'lmadi: ${e.message}") }
            }
        }
    }

    private fun telegramDialog() {
        val p = getSharedPreferences("settings", MODE_PRIVATE)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(10), dp(20), 0)
        val hint = TextView(this)
        hint.text = "Bot tokenini @BotFather'dan, chat ID raqamingizni @userinfobot'dan oling. " +
            "Botga avval /start yuboring."
        hint.textSize = 12f
        val token = EditText(this)
        token.hint = "Bot token"
        token.setSingleLine()
        token.setText(p.getString("tg_token", ""))
        val chat = EditText(this)
        chat.hint = "Chat ID"
        chat.setSingleLine()
        chat.setText(p.getString("tg_chat", ""))
        col.addView(hint)
        col.addView(token)
        col.addView(chat)
        AlertDialog.Builder(this)
            .setTitle("Telegram ogohlantirish")
            .setView(col)
            .setPositiveButton("Saqlash va test") { _, _ ->
                p.edit()
                    .putString("tg_token", token.text.toString().trim())
                    .putString("tg_chat", chat.text.toString().trim())
                    .apply()
                Alerts.sendTelegram(this, "CyberGuard ulandi ✅") { ok ->
                    runOnUiThread {
                        toast(if (ok) "Telegram'ga yuborildi" else "Yuborib bo'lmadi, token va chat ID'ni tekshiring")
                    }
                }
                show(7)
            }
            .setNegativeButton("Bekor", null)
            .show()
    }
}
