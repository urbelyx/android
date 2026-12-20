package ru.urbelyx.app.network

import android.content.Context
import android.util.Base64
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Где лежит ПИН. Отдельно — чтобы проверять правила ПИН без телефона. */
interface PinStore {
    var salt: ByteArray?
    var hash: ByteArray?
    var failures: Int
}

/** Результат ввода ПИН. */
sealed interface PinResult {
    data object Ok : PinResult
    data class Wrong(val attemptsLeft: Int) : PinResult
    /** Попытки кончились: ПИН стёрт, нужно войти по логину и паролю. */
    data object Reset : PinResult
}

/**
 * ПИН-код от посторонних (решение владельца 11.12): задаёт сам вошедший, хранится только в этом телефоне,
 * сервер его не знает. Хранится не сам ПИН, а его свёртка PBKDF2 с солью. 5 ошибок подряд — ПИН стирается
 * и приложение просит войти заново.
 */
class PinLock(private val store: PinStore) {
    val isSet: Boolean get() = store.hash != null

    fun set(pin: String) {
        require(valid(pin)) { "ПИН — 4 цифры" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        store.salt = salt
        store.hash = derive(pin, salt)
        store.failures = 0
    }

    fun check(pin: String): PinResult {
        val salt = store.salt
        val hash = store.hash
        if (salt == null || hash == null) return PinResult.Reset
        if (java.security.MessageDigest.isEqual(derive(pin, salt), hash)) {
            store.failures = 0
            return PinResult.Ok
        }
        val failures = store.failures + 1
        if (failures >= MAX_FAILURES) {
            clear()
            return PinResult.Reset
        }
        store.failures = failures
        return PinResult.Wrong(MAX_FAILURES - failures)
    }

    fun clear() {
        store.salt = null
        store.hash = null
        store.failures = 0
    }

    companion object {
        const val LENGTH = 4
        const val MAX_FAILURES = 5

        fun valid(pin: String): Boolean = pin.length == LENGTH && pin.all { it in '0'..'9' }

        private fun derive(pin: String, salt: ByteArray): ByteArray {
            val spec = PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        }
    }
}

/** ПИН в настройках приложения (вне облачной копии: резервное копирование выключено). */
class PreferencesPinStore(context: Context) : PinStore {
    private val prefs = context.getSharedPreferences("platform_pin", Context.MODE_PRIVATE)

    override var salt: ByteArray?
        get() = prefs.getString("salt", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        set(value) { put("salt", value) }

    override var hash: ByteArray?
        get() = prefs.getString("hash", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        set(value) { put("hash", value) }

    override var failures: Int
        get() = prefs.getInt("failures", 0)
        set(value) { prefs.edit().putInt("failures", value).commit() }

    private fun put(key: String, value: ByteArray?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, Base64.encodeToString(value, Base64.NO_WRAP)) }.commit()
    }
}
