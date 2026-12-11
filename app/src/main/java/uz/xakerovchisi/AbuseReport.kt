package uz.xakerovchisi

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Provayderga yuborish uchun tayyor shikoyat matni. */
object AbuseReport {
    fun build(ip: String, ports: Collection<Int>, attempts: Int, firstSeen: Long, lastSeen: Long): String {
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        val portList = ports.sorted().joinToString(", ")
        return buildString {
            append("Subject: Abuse report - unauthorized connection attempts from $ip\n\n")
            append("Hello,\n\n")
            append("My honeypot service recorded repeated unauthorized connection attempts from your IP address.\n\n")
            append("Source IP: $ip\n")
            append("Targeted ports: $portList\n")
            append("Number of attempts: $attempts\n")
            append("First seen: ${f.format(Date(firstSeen))}\n")
            append("Last seen: ${f.format(Date(lastSeen))}\n\n")
            append("Please investigate this host; it may be compromised or misused.\n\n")
            append("Regards\n")
        }
    }
}
