package uz.xakerovchisi

import android.util.Base64
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Parol asosida matnni AES-256-GCM bilan shifrlaydi/deshifrlaydi — bu operator/uchinchi shaxs
 * o'qiy olmaydigan qilish uchun (masalan SMS yoki Telegram orqali yuborishdan oldin). Parol
 * to'g'ridan-to'g'ri kalit sifatida ishlatilmaydi — PBKDF2 orqali 120 000 marta aralashtirib,
 * 256-bitli kalitga aylantiriladi, va har safar tasodifiy "tuz" (salt) hamda IV ishlatiladi
 * (xuddi shu matnni xuddi shu parol bilan ikki marta shifrlasa ham, natija har safar boshqacha
 * chiqadi — bu kriptografik jihatdan to'g'ri va kutilgan xatti-harakat). GCM rejimi natijaning
 * yaxlitligini ham tekshiradi: parol noto'g'ri bo'lsa yoki matn yo'lda o'zgartirilgan bo'lsa,
 * deshifrlash "noto'g'ri" deb aniq xato qaytaradi — hech qachon noto'g'ri/buzilgan matnni
 * "muvaffaqiyatli" deb ko'rsatib qo'ymaydi.
 */
object Crypto {
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val ITER = 120000
    private const val KEY_LEN = 256
    private const val MAGIC = "XO1:"

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, ITER, KEY_LEN)
        val bytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }

    fun encrypt(plainText: String, passphrase: String): String {
        val random = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = salt + iv + cipherText
        return MAGIC + Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    sealed class DecryptResult {
        data class Ok(val text: String) : DecryptResult()
        object WrongPasswordOrCorrupted : DecryptResult()
        object InvalidFormat : DecryptResult()
    }

    fun decrypt(encoded: String, passphrase: String): DecryptResult {
        val trimmed = encoded.trim()
        if (!trimmed.startsWith(MAGIC)) return DecryptResult.InvalidFormat
        val data = try {
            Base64.decode(trimmed.removePrefix(MAGIC), Base64.NO_WRAP)
        } catch (e: Exception) {
            return DecryptResult.InvalidFormat
        }
        if (data.size < SALT_LEN + IV_LEN + 16) return DecryptResult.InvalidFormat
        val salt = data.copyOfRange(0, SALT_LEN)
        val iv = data.copyOfRange(SALT_LEN, SALT_LEN + IV_LEN)
        val cipherText = data.copyOfRange(SALT_LEN + IV_LEN, data.size)
        return try {
            val key = deriveKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(cipherText)
            DecryptResult.Ok(String(plain, Charsets.UTF_8))
        } catch (e: Exception) {
            DecryptResult.WrongPasswordOrCorrupted
        }
    }

    // ---- Fayllar uchun (xom baytlar, Base64/matn qatlamisiz) ----

    private val FILE_MAGIC = byteArrayOf('X'.code.toByte(), 'O'.code.toByte(), 'F'.code.toByte(), '1'.code.toByte())

    fun encryptBytes(plain: ByteArray, passphrase: String): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val cipherText = cipher.doFinal(plain)
        return FILE_MAGIC + salt + iv + cipherText
    }

    sealed class DecryptBytesResult {
        data class Ok(val bytes: ByteArray) : DecryptBytesResult()
        object WrongPasswordOrCorrupted : DecryptBytesResult()
        object InvalidFormat : DecryptBytesResult()
    }

    fun decryptBytes(data: ByteArray, passphrase: String): DecryptBytesResult {
        if (data.size < FILE_MAGIC.size + SALT_LEN + IV_LEN + 16) return DecryptBytesResult.InvalidFormat
        for (i in FILE_MAGIC.indices) {
            if (data[i] != FILE_MAGIC[i]) return DecryptBytesResult.InvalidFormat
        }
        val off = FILE_MAGIC.size
        val salt = data.copyOfRange(off, off + SALT_LEN)
        val iv = data.copyOfRange(off + SALT_LEN, off + SALT_LEN + IV_LEN)
        val cipherText = data.copyOfRange(off + SALT_LEN + IV_LEN, data.size)
        return try {
            val key = deriveKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(cipherText)
            DecryptBytesResult.Ok(plain)
        } catch (e: Exception) {
            DecryptBytesResult.WrongPasswordOrCorrupted
        }
    }
}
