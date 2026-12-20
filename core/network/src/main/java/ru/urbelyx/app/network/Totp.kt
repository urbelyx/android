package ru.urbelyx.app.network

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Код для входа в панель из секрета доверенного телефона (RFC 6238: 6 цифр, 30 секунд, HMAC-SHA1) —
 * то же, что делает приложение-аутентификатор, только внутри Urbelyx, без сторонних приложений.
 */
object Totp {
    const val PERIOD_SECONDS = 30L

    fun code(secretBase32: String, epochSeconds: Long): String {
        val key = base32(secretBase32)
        var counter = epochSeconds / PERIOD_SECONDS
        val msg = ByteArray(8)
        for (i in 7 downTo 0) { msg[i] = (counter and 0xff).toByte(); counter = counter shr 8 }
        val hash = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key, "HmacSHA1")) }.doFinal(msg)
        val offset = hash[hash.size - 1].toInt() and 0x0f
        val binary = ((hash[offset].toInt() and 0x7f) shl 24) or ((hash[offset + 1].toInt() and 0xff) shl 16) or
            ((hash[offset + 2].toInt() and 0xff) shl 8) or (hash[offset + 3].toInt() and 0xff)
        return (binary % 1_000_000).toString().padStart(6, '0')
    }

    /** Сколько секунд код ещё действует. */
    fun secondsLeft(epochSeconds: Long): Int = (PERIOD_SECONDS - epochSeconds % PERIOD_SECONDS).toInt()

    private fun base32(text: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val clean = text.uppercase().filter { it != '=' && !it.isWhitespace() }
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0; var bits = 0
        for (c in clean) {
            val v = alphabet.indexOf(c)
            require(v >= 0) { "секрет не в base32" }
            buffer = (buffer shl 5) or v; bits += 5
            if (bits >= 8) { out.write((buffer shr (bits - 8)) and 0xff); bits -= 8 }
        }
        return out.toByteArray()
    }
}
