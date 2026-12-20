package ru.urbelyx.staff.offline

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores the random SQLCipher passphrase wrapped by a non-exportable Android Keystore key. */
internal object OfflineDatabaseKeyVault {
    private const val PREFS = "offline_database_key"
    private const val PREF_IV = "iv"
    private const val PREF_CIPHER = "wrapped_key"
    private const val KEY_ALIAS = "urbelyx.staff.offline.database-wrap.v1"
    private const val KEY_BYTES = 32

    @Synchronized
    fun getOrCreate(context: Context): ByteArray {
        val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ivText = preferences.getString(PREF_IV, null)
        val encryptedText = preferences.getString(PREF_CIPHER, null)
        if ((ivText == null) != (encryptedText == null)) {
            error("Ключ локальной базы повреждён. Файл базы сохранён; восстановите ключ из резервной копии устройства или обратитесь в поддержку.")
        }
        if (ivText != null && encryptedText != null) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(128, Base64.decode(ivText, Base64.NO_WRAP)))
            return cipher.doFinal(Base64.decode(encryptedText, Base64.NO_WRAP)).also {
                require(it.size == KEY_BYTES) { "Некорректный ключ шифрованной базы" }
            }
        }

        val databaseFile = context.applicationContext.getDatabasePath("urbelyx-staff-offline-secure.db")
        require(!databaseFile.exists()) {
            "Ключ шифрованной базы отсутствует. Файл не удалён, чтобы сохранить пользовательские черновики."
        }
        val passphrase = ByteArray(KEY_BYTES).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val committed = preferences.edit()
            .putString(PREF_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(PREF_CIPHER, Base64.encodeToString(cipher.doFinal(passphrase), Base64.NO_WRAP))
            .commit()
        check(committed) { "Не удалось сохранить ключ шифрования локальной базы" }
        return passphrase
    }

    private fun wrappingKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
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
}
