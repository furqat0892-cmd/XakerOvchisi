package uz.xakerovchisi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Telefonda YANGI ilova o'rnatilganda tizimdan avtomatik xabar oladi (PACKAGE_ADDED — bu tizimning
 * "himoyalangan" signali, boshqa ilova soxtalashtira olmaydi) va uni darhol AppAuditor orqali
 * tekshiradi. Faqat yangilanish emas, chindan YANGI o'rnatishda ishlaydi. Sozlamalarda
 * "auto_scan_new_apps" o'chirilgan bo'lsa, hech narsa qilmaydi.
 */
class PackageMonitorReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_PACKAGE_ADDED) return
        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return // yangilanish, yangi o'rnatish emas
        val pkg = intent.data?.schemeSpecificPart ?: return

        val enabled = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .getBoolean("auto_scan_new_apps", true)
        if (!enabled) return

        val risk = try {
            AppAuditor.scanOne(context, pkg)
        } catch (e: Exception) {
            null
        } ?: return

        when {
            risk.score >= 6 -> Alerts.raise(
                context, "Ilovalar", 3,
                "⛔ Yangi o'rnatilgan ilova YUQORI xavfli: \"${risk.label}\" (${risk.pkg}) — xavf: ${risk.score}. " +
                    "\"Ilovalar\" bo'limida batafsil ko'ring."
            )
            risk.score >= 2 -> Alerts.raise(
                context, "Ilovalar", 2,
                "⚠️ Yangi o'rnatilgan ilova shubhali ko'rinadi: \"${risk.label}\" (${risk.pkg}) — xavf: ${risk.score}."
            )
            else -> EventLog.add(
                context, "Ilovalar", 1,
                "Yangi ilova o'rnatildi: \"${risk.label}\" — xavf past (${risk.score})"
            )
        }
    }
}
