package uz.xakerovchisi

import android.content.ClipboardManager
import android.content.Context

/**
 * CyberGuard ekranda ochiq turgan vaqtda nusxa olish buferini (clipboard) kuzatib
 * boradi. Android xavfsizlik siyosati tufayli fondagi ilovalar boshqa ilovaning
 * nusxa buferini o'qiy olmaydi — shuning uchun bu faqat CyberGuard ochiq va faol
 * (foreground) bo'lganda ishlaydi, bu — Android platformasining o'zi qo'ygan chegara,
 * aylanib o'tib bo'lmaydi.
 *
 * Agar nusxa olingan matn JUDA QISQA vaqt ichida (foydalanuvchi qo'lda qayta nusxa
 * olishga ulgurmaydigan tezlikda) ikkinchi marta, BOSHQA matnga o'zgarsa — bu fondagi
 * zararli dastur nusxa buferini sizga bildirmasdan almashtirganining (masalan,
 * nusxalangan kripto hamyon manzilini yoki karta raqamini o'ziniki bilan
 * almashtirib qo'yishning — "clipboard hijacking") belgisi bo'lishi mumkin.
 */
object ClipboardWatch {
    private const val FAST_MS = 1200L
    private var lastText: String? = null
    private var lastAt = 0L
    private var listener: ClipboardManager.OnPrimaryClipChangedListener? = null

    fun register(ctx: Context) {
        if (listener != null) return
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val app = ctx.applicationContext
        val l = ClipboardManager.OnPrimaryClipChangedListener {
            try {
                onChanged(app, cm)
            } catch (e: Exception) {
            }
        }
        listener = l
        cm.addPrimaryClipChangedListener(l)
    }

    fun unregister(ctx: Context) {
        val l = listener ?: return
        try {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.removePrimaryClipChangedListener(l)
        } catch (e: Exception) {
        }
        listener = null
    }

    private fun onChanged(ctx: Context, cm: ClipboardManager) {
        val clip = cm.primaryClip
        val text = if (clip != null && clip.itemCount > 0) {
            try {
                clip.getItemAt(0).coerceToText(ctx)?.toString()
            } catch (e: Exception) {
                null
            }
        } else {
            null
        }
        val now = System.currentTimeMillis()
        val prevText = lastText
        val prevAt = lastAt
        lastText = text
        lastAt = now
        LinkGuard.onClip(ctx, text)
        val gap = now - prevAt
        if (prevText != null && text != null && prevText != text && prevAt != 0L && gap in 1..FAST_MS) {
            Alerts.raise(
                ctx, "Ilovalar", 2,
                "📋 Nusxa olish buferi (clipboard) juda qisqa vaqt ichida ikki marta, boshqa-boshqa " +
                    "matnga o'zgardi. Agar buni o'zingiz qilmagan bo'lsangiz — fondagi biror dastur " +
                    "nusxangizni (masalan, karta raqami yoki kripto hamyon manzilini) sizga bildirmasdan " +
                    "almashtirgan bo'lishi mumkin — nusxalagan narsangizni yuborishdan oldin qayta " +
                    "tekshiring. Eslatma: bu faqat CyberGuard ekranda ochiq turgan vaqtda ishlaydi."
            )
        }
    }
}
