package ru.urbelyx.app.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Ключ входа на телефоне: хранится только зашифрованным, сам ключ шифра не покидает Android Keystore.
 * Перенесено из старого приложения без изменения способа хранения.
 */
class SessionVault(context: Context, file: String = "platform_session", private val alias: String = KEY_ALIAS) {
    private val preferences = context.getSharedPreferences(file, Context.MODE_PRIVATE)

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
            .commit()
    }

    fun clear() { preferences.edit().clear().commit() }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "urbelyx.platform.session.v1"
    }
}

/**
 * Доверенный телефон: номер установки (случайный, создаётся один раз) и секрет для кодов входа в панель.
 * Секрет — зашифрован ключом из Android Keystore, как ключ входа. Выход из приложения их не стирает:
 * телефон остаётся доверенным для того же сотрудника.
 */
class DeviceVault(context: Context) {
    private val plain = context.getSharedPreferences("platform_device_id", Context.MODE_PRIVATE)
    private val secretVault = SessionVault(context, "platform_device", "urbelyx.platform.device.v1")

    val deviceId: String get() = plain.getString("id", null) ?: java.util.UUID.randomUUID().toString().also { plain.edit().putString("id", it).commit() }

    val deviceName: String get() = listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL)
        .map { it.orEmpty().trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" ").replaceFirstChar { it.uppercase() }.take(60).ifBlank { "Android" }

    /** Секрет только того сотрудника, чей телефон подтвердили: вошёл другой — секрета для него нет. */
    fun secret(personId: String): String? = secretVault.read()?.takeIf { plain.getString("owner", null) == personId }

    fun saveSecret(personId: String, secret: String) { secretVault.write(secret); plain.edit().putString("owner", personId).commit() }

    fun clearSecret() { secretVault.clear(); plain.edit().remove("owner").commit() }
}
