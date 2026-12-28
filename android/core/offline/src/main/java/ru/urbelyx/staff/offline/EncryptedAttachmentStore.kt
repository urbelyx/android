package ru.urbelyx.staff.offline

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Per-profile AES-GCM photo store. Plain bytes exist only in the caller's memory. */
class EncryptedAttachmentStore(
    context: Context,
    /** Ключ шифрования по профилю; null — из хранилища ключей Android. Подменяется только в тестах без телефона. */
    private val keySource: ((String) -> SecretKey)? = null,
) {
    private val root = File(context.applicationContext.filesDir, "worker-attachments").apply { mkdirs() }

    fun pathFor(profileKey: String, attachmentId: String): String {
        require(attachmentId.matches(Regex("[0-9a-fA-F-]{36}")))
        val profileScope = digest(profileKey.toByteArray()).take(24)
        return File(File(root, profileScope), "$attachmentId.enc").absolutePath
    }

    fun write(profileKey: String, attachmentId: String, bytes: ByteArray): StoredAttachment {
        require(bytes.isNotEmpty()) { "Пустая фотография" }
        val profileScope = digest(profileKey.toByteArray()).take(24)
        val directory = File(root, profileScope).apply { mkdirs() }
        val target = File(pathFor(profileKey, attachmentId))
        val staging = File(directory, "$attachmentId.staging")
        require(!target.exists()) { "Фотография с таким локальным ID уже сохранена" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(profileScope))
        cipher.updateAAD("$profileKey:$attachmentId".toByteArray())
        val encrypted = cipher.doFinal(bytes)
        FileOutputStream(staging).use { output ->
            output.write(cipher.iv)
            output.write(encrypted)
            output.fd.sync()
        }
        check(staging.renameTo(target)) { "Не удалось сохранить зашифрованную фотографию" }
        return StoredAttachment(target.absolutePath, digest(bytes), bytes.size.toLong())
    }

    /** Completes an import interrupted after Room reserved its attachment row. */
    fun recover(profileKey: String, attachmentId: String, path: String): StoredAttachment? {
        val target = validatedFile(profileKey, path)
        val staging = File(target.parentFile, "$attachmentId.staging")
        val candidate = when {
            target.exists() -> target
            staging.exists() -> staging
            else -> return null
        }
        val bytes = runCatching { decrypt(profileKey, attachmentId, candidate) }.getOrNull() ?: return null
        if (candidate == staging && !staging.renameTo(target)) return null
        return StoredAttachment(target.absolutePath, digest(bytes), bytes.size.toLong())
    }

    fun read(profileKey: String, attachmentId: String, path: String): ByteArray {
        return decrypt(profileKey, attachmentId, validatedFile(profileKey, path))
    }

    private fun decrypt(profileKey: String, attachmentId: String, file: File): ByteArray {
        val encoded = file.readBytes()
        require(encoded.size > IV_BYTES) { "Повреждённый файл вложения" }
        val iv = encoded.copyOfRange(0, IV_BYTES)
        val encrypted = encoded.copyOfRange(IV_BYTES, encoded.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(digest(profileKey.toByteArray()).take(24)), GCMParameterSpec(128, iv))
        cipher.updateAAD("$profileKey:$attachmentId".toByteArray())
        return cipher.doFinal(encrypted)
    }

    private fun validatedFile(profileKey: String, path: String): File {
        val file = File(path)
        require(file.canonicalFile.parentFile == root.resolve(digest(profileKey.toByteArray()).take(24)).canonicalFile) {
            "Некорректный путь вложения"
        }
        return file
    }

    private fun key(scope: String): SecretKey {
        keySource?.let { return it(scope) }
        val alias = "urbelyx.staff.photo.$scope.v1"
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

    private fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object { const val IV_BYTES = 12 }
}

data class StoredAttachment(val path: String, val sha256: String, val byteCount: Long)
