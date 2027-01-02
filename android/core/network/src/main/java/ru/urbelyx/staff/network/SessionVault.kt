package ru.urbelyx.staff.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores only an authenticated ciphertext; the AES key is non-exportable in Android Keystore. */
class SessionVault(context: Context) {
    private val preferences = context.getSharedPreferences("mobile_session", Context.MODE_PRIVATE)

    /** Есть ли сохранённый вход — без расшифровки, можно в первом кадре. */
    fun hasSaved(): Boolean = preferences.contains("token") && preferences.contains("iv")

    fun read(): String? = runCatching {
        val iv = preferences.getString("iv", null) ?: return null
        val encrypted = preferences.getString("token", null) ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    fun write(token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        preferences.edit()
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("token", Base64.encodeToString(cipher.doFinal(token.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP))
            .remove("profile_key")
            .apply()
    }

    /** Commits token and its local profile fence together, avoiding an account-switch crash window. */
    fun writeSession(token: String, baseUrl: String, profileKey: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        preferences.edit()
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("token", Base64.encodeToString(cipher.doFinal(token.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP))
            .putString("base_url", baseUrl.trim().trimEnd('/'))
            .putString("profile_key", profileKey)
            .putString("account_type", "worker")
            .commit()
    }

    fun writeMobileSession(token: String, baseUrl: String, accountType: String) {
        require(accountType in setOf("worker", "staff"))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        preferences.edit()
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("token", Base64.encodeToString(cipher.doFinal(token.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP))
            .putString("base_url", baseUrl.trim().trimEnd('/'))
            .remove("profile_key")
            .putString("account_type", accountType)
            .commit()
    }

    fun clear() {
        val localLockEnabled = isLocalLockEnabled()
        preferences.edit().clear().putBoolean(KEY_LOCAL_LOCK, localLockEnabled).apply()
    }

    fun isLocalLockEnabled(): Boolean = preferences.getBoolean(KEY_LOCAL_LOCK, false)

    fun setLocalLockEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_LOCAL_LOCK, enabled).commit()
    }

    fun readBaseUrl(): String = preferences.getString("base_url", "").orEmpty()

    fun writeBaseUrl(value: String) { preferences.edit().putString("base_url", value.trim().trimEnd('/')).apply() }

    fun readProfileKey(): String? = preferences.getString("profile_key", null)

    fun readAccountType(): String = preferences.getString("account_type", "worker") ?: "worker"

    /** Зашифровать тем же ключом то, что хранится отдельно от входа (выход, не дошедший до ядра). */
    fun seal(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(cipher.doFinal(text.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    /** null — запись повреждена или ключ другой. */
    fun unseal(sealed: String): String? = runCatching {
        val (iv, encrypted) = sealed.split(":").also { require(it.size == 2) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "urbelyx.staff.mobile-session.v1"
        const val KEY_LOCAL_LOCK = "local_lock_enabled"
    }
}
