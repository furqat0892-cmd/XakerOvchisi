package uz.xakerovchisi

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

data class AppRisk(
    val label: String,
    val pkg: String,
    val score: Int,
    val reasons: List<String>,
    /** Mikrofon/qo'ng'iroq/SMS orqali odamni "josuslab" kuzatish xavfi borligini bildiradi. */
    val spyWarning: Boolean = false
)

/** Telefon "Qurilma egasi" (Device Owner) rejimida, ya'ni tashkilot tomonidan to'liq boshqarilayotganini bildiradi. */
data class DeviceControl(val isDeviceOwner: Boolean, val ownerLabel: String?, val ownerPkg: String?)

/** O'rnatilgan ilovalarni xavfli sozlamalar va ruxsatlar bo'yicha tekshiradi. */
object AppAuditor {

    private val trustedStores = setOf(
        "com.android.vending",
        "com.xiaomi.mipicks",
        "com.sec.android.app.samsungapps",
        "com.huawei.appmarket",
        "com.heytap.market",
        "com.amazon.venezia"
    )

    // Keng tanilgan xabar almashish/qo'ng'iroq ilovalari — bularda mikrofon, qo'ng'iroq holati
    // kabi ruxsatlar ILOVANING ASOSIY VAZIFASI (ovozli xabar, VoIP qo'ng'iroq va h.k.), josuslik
    // belgisi emas. Ko'p foydalanuvchi bunday ilovalarni rasmiy do'kondan tashqari (masalan,
    // ishlab chiqaruvchining o'z saytidan) ham o'rnatadi — bu holat ularni "shubhali" qilib
    // ko'rsatmasligi kerak.
    private val knownCommsApps = setOf(
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.telegram.plus",
        "org.thunderdog.challegram",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.viber.voip",
        "org.thoughtcrime.securesms", // Signal
        "com.facebook.orca", // Messenger
        "com.google.android.apps.tachyon", // Google Duo
        "com.google.android.apps.meetings",
        "us.zoom.videomeetings",
        "com.discord",
        "com.skype.raider",
        "com.microsoft.teams",
        "com.imo.android.imoim"
    )

    private fun enabledPkgs(ctx: Context, key: String): Set<String> {
        val s: String? = try {
            Settings.Secure.getString(ctx.contentResolver, key)
        } catch (e: Exception) {
            null
        }
        if (s == null) return emptySet()
        return s.split(':').filter { it.contains('/') }.map { it.substringBefore('/') }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun installer(pm: PackageManager, pkg: String): String? = try {
        if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(pkg).installingPackageName
        } else {
            pm.getInstallerPackageName(pkg)
        }
    } catch (e: Exception) {
        null
    }

    /**
     * Telefon biror ilova tomonidan "Qurilma egasi" (Device Owner) sifatida boshqarilayotganini
     * tekshiradi — bu oddiy "qurilma administratori"dan FARQLI, ancha kuchliroq rejim: odatda
     * korporativ/tashkilot tomonidan boshqariladigan telefonlarda ishlatiladi va ilovalarni
     * o'rnatish/o'chirish, tarmoq sozlamalari, ba'zan joylashuv kabi narsalarni markazdan
     * boshqarish imkonini beradi. Buning borligi — telefon tashkilot nazoratida ekanining eng
     * ishonchli belgisi (lekin BU ham suhbat tinglash yoki SMS o'qishni to'g'ridan-to'g'ri
     * isbotlamaydi — faqat "telefon kimningdir markaziy boshqaruvida" degan haqiqatni ko'rsatadi).
     */
    @Suppress("DEPRECATION")
    fun deviceControl(ctx: Context): DeviceControl {
        return try {
            val pm = ctx.packageManager
            val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admins = dpm.activeAdmins?.map { it.packageName } ?: emptyList()
            for (pkg in admins) {
                if (dpm.isDeviceOwnerApp(pkg)) {
                    val label = try {
                        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                    } catch (e: Exception) {
                        pkg
                    }
                    return DeviceControl(true, label, pkg)
                }
            }
            DeviceControl(false, null, null)
        } catch (e: Exception) {
            DeviceControl(false, null, null)
        }
    }

    @Suppress("DEPRECATION")
    fun scan(ctx: Context): List<AppRisk> {
        val pm = ctx.packageManager
        val a11y = enabledPkgs(ctx, "enabled_accessibility_services")
        val listeners = enabledPkgs(ctx, "enabled_notification_listeners")
        val dpm = try {
            ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        } catch (e: Exception) {
            null
        }
        val admins: Set<String> = try {
            dpm?.activeAdmins?.map { it.packageName }?.toSet() ?: emptySet()
        } catch (e: Exception) {
            emptySet()
        }

        val out = ArrayList<AppRisk>()
        for (pi in pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)) {
            val ai = pi.applicationInfo ?: continue
            if ((ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) continue
            val pkg = pi.packageName
            if (pkg == ctx.packageName) continue

            val asked = HashSet<String>()
            val granted = HashSet<String>()
            val perms = pi.requestedPermissions
            val flags = pi.requestedPermissionsFlags
            if (perms != null) {
                for (i in perms.indices) {
                    asked.add(perms[i])
                    val f = if (flags != null && i < flags.size) flags[i] else 0
                    if ((f and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) granted.add(perms[i])
                }
            }

            val reasons = ArrayList<String>()
            var score = 0
            if (pkg in a11y) {
                score += 4
                reasons.add("Maxsus imkoniyatlar xizmati yoqilgan (ekranni o'qiy va boshqara oladi)")
            }
            if (pkg in listeners) {
                score += 3
                reasons.add("Bildirishnomalarni o'qiy oladi (SMS kodlarini ko'rishi mumkin)")
            }
            if (pkg in admins) {
                val isOwner = try { dpm?.isDeviceOwnerApp(pkg) == true } catch (e: Exception) { false }
                if (isOwner) {
                    score += 6
                    reasons.add("⛔ QURILMA EGASI (Device Owner) — telefon to'liq markazdan boshqariladi")
                } else {
                    score += 3
                    reasons.add("Qurilma administratori (o'chirish qiyin bo'ladi)")
                }
            }
            val smsAccess = "android.permission.READ_SMS" in granted || "android.permission.RECEIVE_SMS" in granted
            if (smsAccess) {
                score += 3
                reasons.add("SMS o'qish ruxsati berilgan")
            }
            val micAccess = "android.permission.RECORD_AUDIO" in granted
            if (micAccess) {
                score += 2
                reasons.add("Mikrofondan foydalanish ruxsati bor (suhbatlarni yozib olishi mumkin)")
            }
            val callAccess = "android.permission.READ_CALL_LOG" in granted ||
                "android.permission.PROCESS_OUTGOING_CALLS" in granted ||
                "android.permission.READ_PHONE_STATE" in granted
            if (callAccess) {
                score += 2
                reasons.add("Qo'ng'iroqlar tarixi yoki holatini kuzata oladi")
            }
            if ("android.permission.SYSTEM_ALERT_WINDOW" in asked) {
                score += 1
                reasons.add("Boshqa ilovalar ustidan oyna chizish ruxsatini so'raydi")
            }
            if ("android.permission.REQUEST_INSTALL_PACKAGES" in asked) {
                score += 1
                reasons.add("Boshqa APK'larni o'rnata oladi")
            }
            if ("android.permission.CAMERA" in granted &&
                "android.permission.RECORD_AUDIO" in granted &&
                "android.permission.ACCESS_FINE_LOCATION" in granted
            ) {
                score += 1
                reasons.add("Kamera, mikrofon va aniq joylashuv ruxsatlari berilgan")
            }
            val hiddenIcon = pm.getLaunchIntentForPackage(pkg) == null
            if (hiddenIcon) {
                score += 2
                reasons.add("Ekranda ikonkasi yo'q (yashirin ilova)")
            }
            val knownComms = pkg in knownCommsApps
            var untrustedSource = false
            if (score > 0) {
                val inst = installer(pm, pkg)
                if ((inst == null || inst !in trustedStores) && !knownComms) {
                    untrustedSource = true
                    score += 1
                    reasons.add("Rasmiy do'kondan tashqari o'rnatilgan")
                }
            }
            // Mikrofon/qo'ng'iroq/SMS'ga kirish o'zi bilan hali josuslik emas (ko'p qonuniy ilova
            // shu ruxsatlarni so'raydi) — lekin shu bilan birga yashirin yoki ishonchsiz manbadan
            // o'rnatilgan, yoki maxsus imkoniyat/qurilma admin huquqiga ega bo'lsa, odamni haqiqatan
            // "josuslab" kuzatish xavfi real bo'ladi. Shuning uchun ogohlantirish faqat shunday
            // birikma topilganda beriladi — yolg'iz ruxsat uchun EMAS. Telegram/WhatsApp kabi keng
            // tanilgan xabar/qo'ng'iroq ilovalari uchun esa bu ogohlantirish umuman berilmaydi —
            // ularda mikrofon/qo'ng'iroq ruxsati ilovaning o'zi uchun tabiiy.
            val suspiciousContext = hiddenIcon || untrustedSource || pkg in a11y || pkg in admins || pkg in listeners
            val spyWarning = !knownComms && (micAccess || callAccess || smsAccess) && suspiciousContext
            if (score >= 2) {
                out.add(AppRisk(pm.getApplicationLabel(ai).toString(), pkg, score, reasons, spyWarning))
            }
        }
        return out.sortedByDescending { it.score }
    }
}
