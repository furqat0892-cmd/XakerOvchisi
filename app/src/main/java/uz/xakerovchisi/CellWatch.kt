package uz.xakerovchisi

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.TelephonyManager

/**
 * Mobil tarmoq turini fon rejimida kuzatib boradi. Agar tarmoq kutilmaganda tezkor
 * (4G/3G) rejimdan sekin va ESKI (2G — GSM/GPRS/EDGE) rejimga tushib qolsa, bu holat
 * soxta baza stansiyasi (IMSI-catcher / "Stingray") orqali SMS va qo'ng'iroqlarni
 * ushlab qolish hujumining mumkin bo'lgan belgisi — chunki ko'plab bunday qurilmalar
 * telefonni ataylab zaifroq, shifrlanishi oson bo'lgan 2G protokoliga "tushirib
 * qo'yadi". DIQQAT: bu 100% ISBOT EMAS — oddiy yomon qamrov hududida (metro, lift,
 * qishloq) ham xuddi shunday ko'rinishi mumkin. Shuning uchun faqat TEZKORDAN SEKINGA
 * keskin o'tish holatida ogohlantirish beriladi, doimiy 2G holatida emas — va bir
 * nechta marta takrorlansa, bu alohida ta'kidlanadi.
 */
object CellWatch {
    @Volatile
    private var running = false

    @Volatile
    private var lastWasFast = false

    @Volatile
    private var lastType = -1

    @Volatile
    private var downgrades = 0

    fun hasPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    fun start(ctx: Context) {
        if (running || !hasPermission(ctx)) return
        running = true
        val app = ctx.applicationContext
        Thread {
            val tm = try {
                app.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            } catch (e: Exception) {
                null
            }
            while (running && tm != null) {
                try {
                    @Suppress("DEPRECATION")
                    val type = tm.dataNetworkType
                    check(app, type)
                } catch (e: SecurityException) {
                } catch (e: Exception) {
                }
                try {
                    Thread.sleep(10000)
                } catch (e: InterruptedException) {
                    break
                }
            }
        }.apply { isDaemon = true }.start()
    }

    fun stop() {
        running = false
        lastWasFast = false
        lastType = -1
    }

    private fun isFast(type: Int): Boolean = when (type) {
        TelephonyManager.NETWORK_TYPE_LTE,
        TelephonyManager.NETWORK_TYPE_NR,
        TelephonyManager.NETWORK_TYPE_HSPAP,
        TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_UMTS -> true
        else -> false
    }

    private fun isOld2g(type: Int): Boolean = when (type) {
        TelephonyManager.NETWORK_TYPE_GPRS,
        TelephonyManager.NETWORK_TYPE_EDGE,
        TelephonyManager.NETWORK_TYPE_CDMA,
        TelephonyManager.NETWORK_TYPE_1xRTT,
        TelephonyManager.NETWORK_TYPE_IDEN -> true
        else -> false
    }

    private fun check(ctx: Context, type: Int) {
        if (type == TelephonyManager.NETWORK_TYPE_UNKNOWN) return
        if (lastWasFast && isOld2g(type) && type != lastType) {
            downgrades++
            val extra = if (downgrades >= 3) {
                "\n⚠️ Bu oxirgi vaqtda $downgrades marta takrorlandi — ehtiyot bo'ling, ayniqsa muhim " +
                    "SMS kod (bank, ijtimoiy tarmoq) kutayotgan bo'lsangiz."
            } else ""
            Alerts.raise(
                ctx, "Tarmoq", 2,
                "📡 Mobil tarmoq kutilmaganda tezkor (4G/3G) dan eski (2G) rejimga tushib qoldi. " +
                    "Bu — SMS/qo'ng'iroqni ushlab qolish uchun ishlatiladigan soxta baza stansiyasi " +
                    "(IMSI-catcher) hujumining mumkin bo'lgan belgisi (lekin yomon qamrov hududida ham " +
                    "xuddi shunday bo'lishi mumkin — 100% kafolat emas)." + extra
            )
        }
        lastWasFast = isFast(type)
        lastType = type
    }
}
