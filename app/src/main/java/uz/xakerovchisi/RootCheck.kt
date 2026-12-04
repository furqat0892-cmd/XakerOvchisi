package uz.xakerovchisi

import android.content.Context
import android.os.Build
import java.io.File

/**
 * Qurilma "root" qilinganmi (ya'ni tizim ustidan to'liq nazorat olingan)ligini taxminiy
 * aniqlaydi — oddiy, keng tarqalgan belgilar orqali (100% kafolat emas, chunki yashirin root
 * ham bo'lishi mumkin). Root qilingan qurilmada bu ilovaning himoya kafolatlari (masalan,
 * "Shifr" bo'limidagi parolning xavfsizligi) zaiflashadi — chunki yetarlicha huquqga ega
 * boshqa dastur nazariy jihatdan xotiradagi ma'lumotlarni o'qiy olishi mumkin.
 */
object RootCheck {

    data class Result(val rooted: Boolean, val reasons: List<String>)

    private val SU_PATHS = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/sbin/su",
        "/vendor/bin/su", "/su/bin/su", "/system/bin/.ext/.su"
    )

    private val ROOT_APP_PKGS = listOf(
        "com.topjohnwu.magisk", "eu.chainfire.supersu", "com.noshufou.android.su",
        "com.koushikdutta.superuser", "com.kingroot.kinguser", "com.kingo.root"
    )

    fun check(ctx: Context): Result {
        val reasons = ArrayList<String>()

        for (p in SU_PATHS) {
            try {
                if (File(p).exists()) {
                    reasons.add("\"su\" fayli topildi: $p")
                    break
                }
            } catch (e: Exception) {
            }
        }

        try {
            val pm = ctx.packageManager
            for (pkg in ROOT_APP_PKGS) {
                try {
                    pm.getPackageInfo(pkg, 0)
                    reasons.add("Root boshqaruv ilovasi topildi: $pkg")
                } catch (e: Exception) {
                }
            }
        } catch (e: Exception) {
        }

        try {
            val tags = Build.TAGS
            if (tags != null && tags.contains("test-keys")) {
                reasons.add("Qurilma rasmiy bo'lmagan \"test-keys\" dasturiy ta'minot bilan yig'ilgan")
            }
        } catch (e: Exception) {
        }

        return Result(reasons.isNotEmpty(), reasons)
    }
}
