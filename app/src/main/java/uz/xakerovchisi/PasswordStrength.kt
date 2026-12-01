package uz.xakerovchisi

import kotlin.math.ln

/**
 * Faqat qurilmaning o'zida, hech qayerga yubormasdan parol mustahkamligini baholaydi
 * (entropiya hisob-kitobi orqali) va taxminiy "qancha vaqtda buzilishi mumkin"ligini ko'rsatadi.
 * Bu haqiqiy parolni hech qachon saqlamaydi yoki uzatmaydi — faqat ushbu ekranda, vaqtincha
 * ko'rsatiladi.
 */
object PasswordStrength {

    data class Result(
        val score: Int, // 1 (juda zaif) .. 5 (juda kuchli)
        val label: String,
        val color: Int,
        val crackTimeOffline: String,
        val crackTimeOnline: String,
        val tips: List<String>
    )

    // Eng ko'p tarqalgan, "hamma biladigan" parollar — bular bitlar hisobidan qat'i nazar
    // har doim DARHOL buzilgan hisoblanadi.
    private val commonPasswords = setOf(
        "123456", "password", "123456789", "12345678", "12345", "qwerty", "abc123", "111111",
        "123123", "admin", "letmein", "welcome", "monkey", "dragon", "iloveyou", "1q2w3e4r",
        "sunshine", "princess", "football", "password1", "qazwsx", "000000", "parol", "parol123",
        "uzbekistan", "tashkent", "123321", "qwertyuiop", "1234567890", "passw0rd"
    )

    fun evaluate(pwd: String): Result {
        if (pwd.isEmpty()) {
            return Result(0, "Parol kiritilmagan", 0xFF8B949E.toInt(), "-", "-", listOf("Parol kiriting"))
        }
        val lower = pwd.lowercase()
        if (lower in commonPasswords) {
            return Result(
                1, "JUDA ZAIF — eng ko'p ishlatiladigan parollar ro'yxatida bor",
                0xFFF85149.toInt(), "soniyalar ichida", "soniyalar ichida",
                listOf("Bu parol eng mashhur parollar ro'yxatida — DARHOL almashtiring")
            )
        }

        var charsetSize = 0
        if (pwd.any { it.isLowerCase() }) charsetSize += 26
        if (pwd.any { it.isUpperCase() }) charsetSize += 26
        if (pwd.any { it.isDigit() }) charsetSize += 10
        if (pwd.any { !it.isLetterOrDigit() }) charsetSize += 32
        if (charsetSize == 0) charsetSize = 10

        val bits = pwd.length * (ln(charsetSize.toDouble()) / ln(2.0))
        val guesses = Math.pow(2.0, bits)

        // Taxminiy tezliklar: offline (hash bazasini kuchli GPU bilan buzish) ~ 10 mlrd/soniya;
        // online (saytga to'g'ridan-to'g'ri urinish) ~ 10/soniya (ko'p tizim cheklov qo'yadi).
        // Bular — aniq o'lchov emas, taxminiy mo'ljal, xolos.
        val offlineSeconds = guesses / 10_000_000_000.0
        val onlineSeconds = guesses / 10.0

        val tips = ArrayList<String>()
        if (pwd.length < 12) tips.add("Uzunroq qiling (kamida 12-14 belgi)")
        if (!pwd.any { it.isUpperCase() }) tips.add("Kamida bitta katta harf qo'shing")
        if (!pwd.any { it.isDigit() }) tips.add("Kamida bitta raqam qo'shing")
        if (!pwd.any { !it.isLetterOrDigit() }) tips.add("Maxsus belgi qo'shing (!@#\$% kabi)")
        if (isSequentialOrRepeated(lower)) {
            tips.add("Ketma-ket yoki takrorlanuvchi belgilardan saqlaning (masalan 1234, aaaa)")
        }

        val (label, color) = when {
            bits < 28 -> "JUDA ZAIF" to 0xFFF85149.toInt()
            bits < 36 -> "ZAIF" to 0xFFD29922.toInt()
            bits < 60 -> "O'RTACHA" to 0xFFF2CC60.toInt()
            bits < 80 -> "KUCHLI" to 0xFF3FB950.toInt()
            else -> "JUDA KUCHLI" to 0xFF2EA043.toInt()
        }
        val score = when {
            bits < 28 -> 1
            bits < 36 -> 2
            bits < 60 -> 3
            bits < 80 -> 4
            else -> 5
        }
        if (tips.isEmpty()) tips.add("Yaxshi parol! Uni boshqa hech bir saytda qayta ishlatmang.")

        return Result(score, label, color, humanTime(offlineSeconds), humanTime(onlineSeconds), tips)
    }

    private fun isSequentialOrRepeated(s: String): Boolean {
        if (s.length < 3) return false
        var repeated = true
        var sequential = true
        for (i in 1 until s.length) {
            if (s[i] != s[i - 1]) repeated = false
            if (s[i].code != s[i - 1].code + 1) sequential = false
        }
        return repeated || sequential
    }

    private fun humanTime(seconds: Double): String {
        if (seconds.isNaN() || seconds.isInfinite()) return "amalda cheksiz vaqt"
        if (seconds < 1) return "soniyalar ichida"
        val minute = 60.0
        val hour = minute * 60
        val day = hour * 24
        val year = day * 365.25
        return when {
            seconds < minute -> "${seconds.toInt()} soniya"
            seconds < hour -> "${(seconds / minute).toInt()} daqiqa"
            seconds < day -> "${(seconds / hour).toInt()} soat"
            seconds < year -> "${(seconds / day).toInt()} kun"
            seconds < year * 1000 -> "${(seconds / year).toInt()} yil"
            else -> "millionlab yil"
        }
    }
}
