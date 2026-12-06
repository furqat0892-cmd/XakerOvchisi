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

/**
 * Telefon qay darajada tashkilot/boshqaruvchi tomonidan nazorat qilinayotganini bildiradi:
 * "Qurilma egasi" (Device Owner, eng kuchli — butun telefon), "Profil egasi" (Profile Owner,
 * odatda "ish profili"/BYOD holatlarida — faqat ishchi profil ichidagi narsalar), va qurilmaga
 * qo'yilgan aniq cheklovlar ro'yxati (masalan "USB orqali ma'lumot uzatish taqiqlangan").
 */
data class DeviceControl(
    val isDeviceOwner: Boolean,
    val ownerLabel: String?,
    val ownerPkg: String?,
    val isProfileOwner: Boolean = false,
    val profileOwnerLabel: String? = null,
    val profileOwnerPkg: String? = null,
    val restrictions: List<String> = emptyList()
)

/**
 * Foydalanuvchi o'zi "ishonchli" deb belgilagan ilovalar ro'yxati (masalan, Play Market'dan
 * o'rnatilgan tanish ilova yoki foydalanuvchi o'zi — shu jumladan "Xaker Ovchisi" bilan birga —
 * qurgan boshqa shaxsiy loyihalari). Bunday ilovalar tekshiruv natijasida umuman chiqmaydi —
 * chunki xavf endi ANIQLANGAN emas, foydalanuvchining o'zi tasdiqlagan xavfsiz holat.
 */
object AppExclusions {
    private const val PREFS = "app_audit"
    private const val KEY = "trusted_apps"

    fun all(ctx: Context): Set<String> {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getStringSet(KEY, emptySet()) ?: emptySet()
    }

    fun trust(ctx: Context, pkg: String) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val set = HashSet(p.getStringSet(KEY, emptySet()) ?: emptySet())
        set.add(pkg)
        p.edit().putStringSet(KEY, set).apply()
    }

    fun untrust(ctx: Context, pkg: String) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val set = HashSet(p.getStringSet(KEY, emptySet()) ?: emptySet())
        set.remove(pkg)
        p.edit().putStringSet(KEY, set).apply()
    }
}

/**
 * Har bir ilova oxirgi marta tekshirilganda qaysi "xavfli" ruxsatlarga ega bo'lgani
 * saqlanadi — shunda keyingi tekshiruvda yangi qo'shilgan xavfli ruxsat (masalan,
 * ilova yangilanishdan keyin birdan SMS yoki mikrofonga kirish huquqini olsa)
 * alohida ogohlantirish sifatida aniqlanadi.
 */
object PermissionHistory {
    private const val PREFS = "perm_history"

    fun previous(ctx: Context, pkg: String): Set<String> {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getStringSet(pkg, emptySet()) ?: emptySet()
    }

    fun update(ctx: Context, pkg: String, current: Set<String>) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putStringSet(pkg, HashSet(current)).apply()
    }
}

/** O'rnatilgan ilovalarni xavfli sozlamalar va ruxsatlar bo'yicha tekshiradi. */
object AppAuditor {

    private val watchedPerms = setOf(
        "android.permission.READ_SMS",
        "android.permission.RECEIVE_SMS",
        "android.permission.RECORD_AUDIO",
        "android.permission.READ_CALL_LOG",
        "android.permission.PROCESS_OUTGOING_CALLS",
        "android.permission.CAMERA",
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.SYSTEM_ALERT_WINDOW"
    )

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
    // UserManager'ning DISALLOW_* kalitlarini odam tushunadigan qilib tarjima qiladi.
    private val restrictionLabels = mapOf(
        "no_factory_reset" to "Zavod sozlamalariga qaytarish taqiqlangan",
        "no_uninstall_apps" to "Ilovalarni o'chirish taqiqlangan",
        "no_install_apps" to "Yangi ilova o'rnatish taqiqlangan",
        "no_install_unknown_sources" to "Noma'lum manbadan o'rnatish taqiqlangan",
        "no_debugging_features" to "Dasturchi/nosozliklarni tuzatish rejimi taqiqlangan",
        "no_config_vpn" to "VPN sozlamalarini o'zgartirish taqiqlangan",
        "no_config_wifi" to "Wi-Fi sozlamalarini o'zgartirish taqiqlangan",
        "no_config_bluetooth" to "Bluetooth sozlamalarini o'zgartirish taqiqlangan",
        "no_usb_file_transfer" to "USB orqali fayl uzatish taqiqlangan",
        "no_outgoing_calls" to "Chiquvchi qo'ng'iroqlar taqiqlangan",
        "no_sms" to "SMS yuborish/qabul qilish taqiqlangan",
        "no_remove_user" to "Foydalanuvchini o'chirish taqiqlangan",
        "no_network_reset" to "Tarmoq sozlamalarini tiklash taqiqlangan",
        "no_control_apps" to "Ilovalarni to'xtatish/boshqarish taqiqlangan",
        "no_safe_boot" to "Xavfsiz rejimda qayta yoqish taqiqlangan",
        "no_physical_media" to "Tashqi xotira ulashi taqiqlangan",
        "no_add_user" to "Yangi foydalanuvchi qo'shish taqiqlangan",
        "no_data_roaming" to "Rouming ma'lumotlari taqiqlangan",
        "no_config_private_dns" to "Shaxsiy DNS sozlamalarini o'zgartirish taqiqlangan"
    )

    @Suppress("DEPRECATION")
    fun deviceControl(ctx: Context): DeviceControl {
        return try {
            val pm = ctx.packageManager
            val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admins = dpm.activeAdmins?.map { it.packageName } ?: emptyList()
            var owner: Triple<Boolean, String?, String?> = Triple(false, null, null)
            var profileOwner: Triple<Boolean, String?, String?> = Triple(false, null, null)
            for (pkg in admins) {
                val label = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (e: Exception) {
                    pkg
                }
                if (dpm.isDeviceOwnerApp(pkg)) owner = Triple(true, label, pkg)
                if (dpm.isProfileOwnerApp(pkg)) profileOwner = Triple(true, label, pkg)
            }
            val restrictions = try {
                val um = ctx.getSystemService(Context.USER_SERVICE) as android.os.UserManager
                val bundle = um.userRestrictions
                restrictionLabels.filterKeys { key -> bundle.getBoolean(key, false) }.values.toList()
            } catch (e: Exception) {
                emptyList()
            }
            DeviceControl(
                owner.first, owner.second, owner.third,
                profileOwner.first, profileOwner.second, profileOwner.third,
                restrictions
            )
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

        val trustedApps = AppExclusions.all(ctx)
        val out = ArrayList<AppRisk>()
        for (pi in pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)) {
            val pkg = pi.packageName
            if (pkg in trustedApps) continue
            val risk = evaluateOne(ctx, pm, pi, a11y, listeners, dpm, admins) ?: continue
            if (risk.score >= 2) out.add(risk)
        }
        return out.sortedByDescending { it.score }
    }

    /**
     * Bitta paket nomi bo'yicha darhol tekshiruv — masalan, telefonga YANGI o'rnatilgan ilovani
     * (PackageMonitorReceiver orqali) zudlik bilan baholash uchun. `scan()`dagi kabi, faqat bitta
     * ilovaga nisbatan.
     */
    @Suppress("DEPRECATION")
    fun scanOne(ctx: Context, pkg: String): AppRisk? {
        return try {
            if (pkg in AppExclusions.all(ctx)) return null
            val pm = ctx.packageManager
            val pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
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
            evaluateOne(ctx, pm, pi, a11y, listeners, dpm, admins)
        } catch (e: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun evaluateOne(
        ctx: Context,
        pm: PackageManager,
        pi: PackageInfo,
        a11y: Set<String>,
        listeners: Set<String>,
        dpm: DevicePolicyManager?,
        admins: Set<String>
    ): AppRisk? {
        val ai = pi.applicationInfo ?: return null
        if ((ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) return null
        val pkg = pi.packageName
        if (pkg == ctx.packageName) return null

        return run {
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
            val watchedGranted = granted.filter { it in watchedPerms }.toSet()
            val prevWatched = PermissionHistory.previous(ctx, pkg)
            val newlyGranted = watchedGranted - prevWatched
            if (prevWatched.isNotEmpty() && newlyGranted.isNotEmpty()) {
                score += 2
                reasons.add(
                    "⚠️ Ilova oxirgi tekshiruvdan beri YANGI xavfli ruxsat(lar) oldi: " +
                        newlyGranted.joinToString(", ") { it.substringAfterLast('.') }
                )
            }
            PermissionHistory.update(ctx, pkg, watchedGranted)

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
            if (untrustedSource && "android.permission.SYSTEM_ALERT_WINDOW" in asked) {
                score += 3
                reasons.add(
                    "⚠️ Ishonchsiz manbadan o'rnatilgan VA boshqa ilovalar ustiga oyna chiqarish " +
                        "huquqini so'raydi — bu birikma ko'pincha SOXTA LOGIN OYNASI (fishing overlay) " +
                        "ko'rsatish uchun ishlatiladi"
                )
            }
            // Eski "targetSdkVersion" (masalan 22 va pastroq) ilova zamonaviy Android'ning
            // runtime ruxsat so'rash tizimini chetlab o'tishga (ruxsatlarni o'rnatishda avtomatik
            // olishga) urinib ko'rishi mumkin — bu ko'plab zararli dasturlarning keng tarqalgan
            // hiylasi. Yolg'iz o'zi xavf emas (ko'p eski, lekin halol ilovalar ham bor), lekin
            // ishonchsiz manba yoki boshqa shubhali ruxsatlar bilan birga bo'lsa, qo'shimcha signal.
            if (score > 0 && ai.targetSdkVersion in 1..22) {
                score += 2
                reasons.add(
                    "Juda eski Android versiyasiga mo'ljallangan (targetSdk ${ai.targetSdkVersion}) — " +
                        "bu zamonaviy ruxsat so'rash tizimini chetlab o'tish uchun ishlatilishi mumkin"
                )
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
            AppRisk(pm.getApplicationLabel(ai).toString(), pkg, score, reasons, spyWarning)
        }
    }
}
