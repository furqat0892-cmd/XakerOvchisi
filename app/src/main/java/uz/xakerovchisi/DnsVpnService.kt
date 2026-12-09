package uz.xakerovchisi

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.concurrent.thread

/** DNS so'rovi qaysi ilovadan kelayotganini bildiradi (Android 10+ da aniqlanadi). */
private data class DnsOwner(val pkg: String, val label: String)

/**
 * Faqat DNS so'rovlarini kuzatuvchi yengil "VPN". Telefonning BARCHA trafigini emas, faqat
 * DNS (domen) so'rovlarini ushlab turadi (bu uchun faqat soxta DNS-serverga yo'naltirilgan
 * yo'nalish qo'shiladi, umumiy 0.0.0.0/0 yo'nalish YO'Q — shuning uchun boshqa trafik
 * (veb-sahifalar, ilovalar) odatdagidek, to'g'ridan-to'g'ri ishlashda davom etadi).
 * Har bir so'ralgan domen bloklash ro'yxati bilan solishtiriladi; mos kelsa — rad etiladi
 * (NXDOMAIN) va ogohlantirish beriladi; aks holda haqiqiy DNS serverga (8.8.8.8) yuborilib,
 * javob qaytariladi — foydalanuvchi uchun hech narsa o'zgarmaydi.
 */
class DnsVpnService : VpnService() {

    companion object {
        @Volatile var running = false
        private const val VPN_ADDRESS = "10.111.222.1"
        private const val DNS_ADDRESS = "10.111.222.2"
        private const val UPSTREAM_DNS = "8.8.8.8"
    }

    private var vpnInterface: ParcelFileDescriptor? = null
    private val seenDomains = java.util.Collections.synchronizedSet(HashSet<String>())
    private val writeLock = Any()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return START_STICKY
        try {
            val builder = Builder()
            builder.setSession("CyberGuard DNS kuzatuvi")
            builder.addAddress(VPN_ADDRESS, 32)
            builder.addDnsServer(DNS_ADDRESS)
            builder.addRoute(DNS_ADDRESS, 32)
            val iface = builder.establish()
            if (iface == null) {
                EventLog.add(this, "Tarmoq", 1, "DNS kuzatuvini yoqib bo'lmadi (ruxsat berilmagan)")
                return START_NOT_STICKY
            }
            vpnInterface = iface
            running = true
            EventLog.add(this, "Tarmoq", 1, "DNS kuzatuvi yoqildi")
            ThreatIntelBlocklist.refreshIfStale(this)
            thread(isDaemon = true) { loop(iface) }
        } catch (e: Exception) {
            EventLog.add(this, "Tarmoq", 1, "DNS kuzatuvini yoqib bo'lmadi: ${e.message}")
            running = false
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        try {
            vpnInterface?.close()
        } catch (e: Exception) {
        }
        vpnInterface = null
        EventLog.add(this, "Tarmoq", 1, "DNS kuzatuvi o'chirildi")
        super.onDestroy()
    }

    private fun loop(iface: ParcelFileDescriptor) {
        val input = FileInputStream(iface.fileDescriptor)
        val output = FileOutputStream(iface.fileDescriptor)
        val buf = ByteArray(32767)
        while (running) {
            val len = try {
                input.read(buf)
            } catch (e: Exception) {
                -1
            }
            if (len <= 0) continue
            try {
                // MUHIM: `buf` keyingi aylanishda darhol qayta yoziladi, shuning uchun paketni
                // fon oqimiga yuborishdan oldin albatta NUSXASINI olamiz — aks holda fon oqimi
                // ishlayotganda asl ma'lumot ustidan yangi paket yozilib, buzilgan natija chiqadi.
                val packet = buf.copyOfRange(0, len)
                handlePacket(packet, output)
            } catch (e: Exception) {
            }
        }
    }

    private fun writeOutput(output: FileOutputStream, data: ByteArray) {
        synchronized(writeLock) {
            try {
                output.write(data)
            } catch (e: Exception) {
            }
        }
    }

    private fun handlePacket(buf: ByteArray, output: FileOutputStream) {
        val len = buf.size
        if (len < 20) return
        val verIhl = buf[0].toInt() and 0xFF
        if (verIhl shr 4 != 4) return // faqat IPv4
        val ihl = (verIhl and 0x0F) * 4
        if (len < ihl + 8) return
        val protocol = buf[9].toInt() and 0xFF
        if (protocol != 17) return // faqat UDP
        val udpOffset = ihl
        val dstPort = ((buf[udpOffset + 2].toInt() and 0xFF) shl 8) or (buf[udpOffset + 3].toInt() and 0xFF)
        if (dstPort != 53) return
        val dnsOffset = udpOffset + 8
        if (dnsOffset >= len) return
        val dnsBytes = buf.copyOfRange(dnsOffset, len)

        val domain = parseDnsQuestionName(dnsBytes)
        if (!domain.isNullOrEmpty()) {
            val owner = resolveOwner(buf, udpOffset)

            // Foydalanuvchi "Ilovalar" bo'limida ushbu ilovaning DNS so'rovlarini bloklashga
            // belgilagan bo'lsa — domen reputatsiyasidan qat'i nazar, darhol rad etiladi.
            if (owner != null && AppFirewall.isBlocked(applicationContext, owner.pkg)) {
                EventLog.add(
                    applicationContext, "Tarmoq", 2,
                    "🚫 Nazoratdagi ilovaning DNS so'rovi rad etildi: ${owner.label} → $domain"
                )
                DomainLog.record(applicationContext, domain, true, owner.label)
                val nx = buildDnsNxDomain(dnsBytes)
                writeOutput(output, buildIpUdpReply(buf, ihl, udpOffset, nx))
                return
            }

            if (!DnsBlocklist.isBlocked(applicationContext, domain) &&
                ThreatIntelBlocklist.isKnownMalicious(applicationContext, domain)
            ) {
                DnsBlocklist.add(applicationContext, domain)
                Alerts.raise(
                    applicationContext, "Tarmoq", 3,
                    "⛔ Global tahdid bazasida (abuse.ch URLhaus — zararli dastur domenlari) qayd etilgan " +
                        "domenga ulanish aniqlandi va darhol bloklandi: $domain"
                )
            }

            val isNew = seenDomains.add(domain)
            if (isNew) {
                val suspicious = DomainHeuristic.isSuspicious(domain)
                val alreadyBlocked = DnsBlocklist.isBlocked(applicationContext, domain)
                if (suspicious && !alreadyBlocked) {
                    EventLog.add(
                        applicationContext, "Tarmoq", 2,
                        "🔍 Shubhali ko'rinadigan domen, VirusTotal orqali tekshirilmoqda: $domain"
                    )
                    verifyAndMaybeBlock(domain)
                } else {
                    EventLog.add(applicationContext, "Tarmoq", 1, "Yangi domenga so'rov: $domain")
                }
            }

            val blockedNow = DnsBlocklist.isBlocked(applicationContext, domain)
            DomainLog.record(applicationContext, domain, blockedNow, owner?.label)

            if (blockedNow) {
                EventLog.add(applicationContext, "Tarmoq", 3, "⚠️ Bloklangan domenga urinish: $domain")
                val nx = buildDnsNxDomain(dnsBytes)
                writeOutput(output, buildIpUdpReply(buf, ihl, udpOffset, nx))
                return
            }
        }

        // Haqiqiy DNS serverga so'rovni YUBORISH va javobni KUTISH — bu internetga bog'liq,
        // bir necha soniya cho'zilishi mumkin bo'lgan ish. Buni asosiy o'qish oqimida (loop)
        // bajarsak, bitta so'rov javobini kutib turgan paytda BOSHQA barcha domen so'rovlari
        // (masalan, YouTube yoki Play Market bir vaqtda o'nlab domen so'rayotganda) navbatda
        // qotib qolib, internet butunlay ishlamay qolgandek tuyuladi. Shuning uchun har bir
        // so'rovni ALOHIDA, fon oqimida bajaramiz — shunda ko'plab so'rovlar bir vaqtda,
        // parallel ravishda ishlanadi.
        thread(isDaemon = true) {
            try {
                DatagramSocket().use { socket ->
                    protect(socket)
                    socket.soTimeout = 3000
                    socket.send(DatagramPacket(dnsBytes, dnsBytes.size, InetAddress.getByName(UPSTREAM_DNS), 53))
                    val respBuf = ByteArray(1500)
                    val respPacket = DatagramPacket(respBuf, respBuf.size)
                    socket.receive(respPacket)
                    val respBytes = respBuf.copyOfRange(0, respPacket.length)
                    writeOutput(output, buildIpUdpReply(buf, ihl, udpOffset, respBytes))
                }
            } catch (e: Exception) {
                // javob kelmasa, shunchaki o'tkazib yuboramiz (so'rovchi qayta urinadi)
            }
        }
    }

    /**
     * Heuristika "shubhali" deb aniqlagan domenni VirusTotal orqali tasdiqlaydi (fon oqimida —
     * joriy DNS so'rovini kutdirmaydi). Faqat VirusTotal haqiqatan xavfli deb topsa (kamida 2 ta
     * antivirus "malicious" deb belgilasa) va "avtomatik bloklash" yoqilgan bo'lsa, bloklash
     * ro'yxatiga qo'shiladi — shunchaki g'alati nom bo'lgani uchun EMAS.
     */
    private fun verifyAndMaybeBlock(domain: String) {
        val apiKey = (
            getSharedPreferences("settings", MODE_PRIVATE).getString("vt_key", "") ?: ""
            ).trim()
        if (apiKey.isEmpty()) {
            EventLog.add(
                applicationContext, "Tarmoq", 2,
                "Shubhali domen ($domain) — VirusTotal kaliti sozlanmagani uchun tasdiqlab bo'lmadi, " +
                    "avtomatik bloklanmadi. \"APK\" bo'limida VirusTotal kalitini sozlang."
            )
            return
        }
        thread(isDaemon = true) {
            try {
                val outcome = VirusTotal.lookupDomain(apiKey, domain)
                if (outcome is VtOutcome.Found && outcome.malicious >= 2) {
                    if (DnsBlocklist.autoBlockEnabled(applicationContext)) {
                        DnsBlocklist.add(applicationContext, domain)
                        // Avtomatik bloklanganda foydalanuvchiga alohida xabar (Telegram) YUBORILMAYDI —
                        // chunki hech qanday harakat talab qilinmaydi, dastur o'zi hal qildi. Jurnalda
                        // yozuv sifatida saqlanadi, xohlasa keyinroq ko'rib chiqishi mumkin.
                        EventLog.add(
                            applicationContext, "Tarmoq", 2,
                            "⛔ VirusTotal xavfni tasdiqladi (${outcome.malicious} antivirus belgiladi), " +
                                "avtomatik bloklandi: $domain"
                        )
                    } else {
                        EventLog.add(
                            applicationContext, "Tarmoq", 3,
                            "⚠️ VirusTotal xavfli deb topdi (${outcome.malicious} antivirus), lekin avtomatik " +
                                "bloklash o'chirilgan: $domain"
                        )
                        Alerts.raise(applicationContext, "Tarmoq", 3, "Xavfli domen aniqlandi (bloklanmadi): $domain")
                    }
                } else if (outcome is VtOutcome.Found) {
                    EventLog.add(applicationContext, "Tarmoq", 1, "VirusTotal tasdiqladi: $domain xavfsiz ko'rinadi")
                }
                // NotFound yoki Error — hech narsa qilmaymiz, hech qanday dalilsiz bloklamaymiz
            } catch (e: Exception) {
            }
        }
    }

    private fun parseDnsQuestionName(dns: ByteArray): String? {
        if (dns.size < 13) return null
        var pos = 12
        val sb = StringBuilder()
        while (pos < dns.size) {
            val lenByte = dns[pos].toInt() and 0xFF
            if (lenByte == 0) {
                pos++
                break
            }
            if (lenByte and 0xC0 == 0xC0) break // kompressiya ko'rsatkichi — e'tiborsiz qoldiramiz
            if (pos + 1 + lenByte > dns.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(dns, pos + 1, lenByte, Charsets.US_ASCII))
            pos += 1 + lenByte
        }
        return if (sb.isEmpty()) null else sb.toString()
    }

    private fun buildDnsNxDomain(query: ByteArray): ByteArray {
        val resp = query.copyOf()
        if (resp.size < 4) return resp
        resp[2] = (resp[2].toInt() or 0x80).toByte() // QR=1 (javob)
        resp[3] = ((resp[3].toInt() and 0xF0) or 0x03).toByte() // RCODE=3 (NXDOMAIN)
        return resp
    }

    /** Asl IP/UDP sarlavhasidan foydalanib, teskari yo'nalishda (javob) paket quradi. */
    private fun buildIpUdpReply(original: ByteArray, ihl: Int, udpOffset: Int, dnsPayload: ByteArray): ByteArray {
        val udpLen = 8 + dnsPayload.size
        val totalLen = ihl + udpLen
        val packet = ByteArray(totalLen)
        System.arraycopy(original, 0, packet, 0, ihl)
        for (i in 0 until 4) {
            val tmp = packet[12 + i]
            packet[12 + i] = packet[16 + i]
            packet[16 + i] = tmp
        }
        packet[2] = ((totalLen shr 8) and 0xFF).toByte()
        packet[3] = (totalLen and 0xFF).toByte()
        packet[10] = 0
        packet[11] = 0
        val ipChecksum = checksum(packet, 0, ihl)
        packet[10] = ((ipChecksum shr 8) and 0xFF).toByte()
        packet[11] = (ipChecksum and 0xFF).toByte()

        val clientPort = ((original[udpOffset].toInt() and 0xFF) shl 8) or
            (original[udpOffset + 1].toInt() and 0xFF)
        packet[ihl] = 0
        packet[ihl + 1] = 53
        packet[ihl + 2] = ((clientPort shr 8) and 0xFF).toByte()
        packet[ihl + 3] = (clientPort and 0xFF).toByte()
        packet[ihl + 4] = ((udpLen shr 8) and 0xFF).toByte()
        packet[ihl + 5] = (udpLen and 0xFF).toByte()
        packet[ihl + 6] = 0
        packet[ihl + 7] = 0
        System.arraycopy(dnsPayload, 0, packet, ihl + 8, dnsPayload.size)
        return packet
    }

    private fun checksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        while (i < offset + length - 1) {
            val word = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (length % 2 == 1) {
            sum += (data[offset + length - 1].toInt() and 0xFF) shl 8
        }
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return (sum.inv() and 0xFFFF).toInt()
    }

    /**
     * Ushbu DNS so'rovini qaysi ilova yuborganini aniqlashga urinadi (faqat Android 10+ da
     * ishlaydi, tizimning rasmiy `getConnectionOwnerUid` orqali — maxsus ruxsat kerak emas).
     * Topilmasa yoki eski Android bo'lsa — shunchaki `null` qaytaradi (xato emas).
     */
    private fun resolveOwner(buf: ByteArray, udpOffset: Int): DnsOwner? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val srcIp = InetAddress.getByAddress(buf.copyOfRange(12, 16))
            val dstIp = InetAddress.getByAddress(buf.copyOfRange(16, 20))
            val srcPort = ((buf[udpOffset].toInt() and 0xFF) shl 8) or (buf[udpOffset + 1].toInt() and 0xFF)
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val uid = cm.getConnectionOwnerUid(
                17, // IPPROTO_UDP
                InetSocketAddress(srcIp, srcPort),
                InetSocketAddress(dstIp, 53)
            )
            if (uid <= 0) return null
            val pkgs = packageManager.getPackagesForUid(uid) ?: return null
            val pkg = pkgs.firstOrNull() ?: return null
            val label = try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) {
                pkg
            }
            DnsOwner(pkg, label)
        } catch (e: Exception) {
            null
        }
    }
}
