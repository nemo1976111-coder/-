package com.example.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class VaultStats(
    val bookCount: Int = 0,
    val totalBytes: Long = 0L
)

/**
 * Hardware-backed AES-256-GCM encrypted local storage inside the app's private filesDir.
 * Uses 256 KB buffered direct Cipher update/doFinal (avoiding Java's 512-byte CipherStream overhead)
 * so large 25-150 MB books encrypt/decrypt rapidly.
 */
object EncryptedBookVault {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "ghazaliya_library_vault_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val VAULT_DIR_NAME = "encrypted_books"
    private const val TEMP_DECRYPT_PREFIX = "dec_book_"
    private const val IV_SIZE_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val BUFFER_SIZE = 512 * 1024

    private fun getVaultDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, VAULT_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun getEncryptedFile(context: Context, postId: String): File {
        val safeId = postId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        return File(getVaultDir(context), "$safeId.enc")
    }

    private fun getTempDecryptedFile(context: Context, postId: String): File {
        val safeId = postId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        return File(context.applicationContext.cacheDir, "$TEMP_DECRYPT_PREFIX$safeId.pdf")
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun isBookInVault(context: Context, postId: String): Boolean {
        val file = getEncryptedFile(context, postId)
        return file.exists() && file.length() > IV_SIZE_BYTES
    }

    fun getVaultBookIds(context: Context): Set<String> {
        val dir = getVaultDir(context)
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".enc") && it.length() > IV_SIZE_BYTES }
            ?.map { it.name.removeSuffix(".enc") }
            ?.toSet()
            ?: emptySet()
    }

    fun getVaultStats(context: Context): VaultStats {
        val files = getVaultDir(context).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".enc") && it.length() > IV_SIZE_BYTES }
            ?: emptyList()
        return VaultStats(
            bookCount = files.size,
            totalBytes = files.sumOf { it.length() }
        )
    }

    suspend fun encryptFileToVault(context: Context, sourceFile: File, postId: String): Result<File> =
        withContext(Dispatchers.IO) {
            val destFile = getEncryptedFile(context, postId)
            val tempDest = File(getVaultDir(context), "${destFile.name}.tmp")
            try {
                val key = getOrCreateSecretKey()
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val iv = cipher.iv
                require(iv.size == IV_SIZE_BYTES) { "Unexpected GCM IV length" }

                BufferedInputStream(FileInputStream(sourceFile), BUFFER_SIZE).use { bis ->
                    BufferedOutputStream(FileOutputStream(tempDest), BUFFER_SIZE).use { bos ->
                        bos.write(iv)
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val read = bis.read(buffer)
                            if (read <= 0) break
                            val encrypted = cipher.update(buffer, 0, read)
                            if (encrypted != null && encrypted.isNotEmpty()) {
                                bos.write(encrypted)
                            }
                        }
                        val finalBlock = cipher.doFinal()
                        if (finalBlock != null && finalBlock.isNotEmpty()) {
                            bos.write(finalBlock)
                        }
                        bos.flush()
                    }
                }
                if (destFile.exists()) destFile.delete()
                if (!tempDest.renameTo(destFile)) {
                    tempDest.copyTo(destFile, overwrite = true)
                    tempDest.delete()
                }
                Result.success(destFile)
            } catch (e: Exception) {
                tempDest.delete()
                Result.failure(e)
            }
        }

    suspend fun decryptBookFromVault(context: Context, postId: String): Result<File> =
        withContext(Dispatchers.IO) {
            val encFile = getEncryptedFile(context, postId)
            if (!encFile.exists() || encFile.length() <= IV_SIZE_BYTES) {
                return@withContext Result.failure(IllegalStateException("الملف المشفر غير موجود على الجهاز"))
            }
            val outFile = getTempDecryptedFile(context, postId)
            try {
                val key = getOrCreateSecretKey()
                BufferedInputStream(FileInputStream(encFile), BUFFER_SIZE).use { bis ->
                    val iv = ByteArray(IV_SIZE_BYTES)
                    var ivRead = 0
                    while (ivRead < IV_SIZE_BYTES) {
                        val r = bis.read(iv, ivRead, IV_SIZE_BYTES - ivRead)
                        if (r <= 0) throw IllegalStateException("تعذر قراءة ترويسة التشفير")
                        ivRead += r
                    }
                    val cipher = Cipher.getInstance(TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))

                    BufferedOutputStream(FileOutputStream(outFile), BUFFER_SIZE).use { bos ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val read = bis.read(buffer)
                            if (read <= 0) break
                            val decrypted = cipher.update(buffer, 0, read)
                            if (decrypted != null && decrypted.isNotEmpty()) {
                                bos.write(decrypted)
                            }
                        }
                        val finalBlock = cipher.doFinal()
                        if (finalBlock != null && finalBlock.isNotEmpty()) {
                            bos.write(finalBlock)
                        }
                        bos.flush()
                    }
                }
                Result.success(outFile)
            } catch (e: Exception) {
                outFile.delete()
                Result.failure(e)
            }
        }

    fun promoteTempToDecryptedFile(context: Context, tempFile: File, postId: String): File {
        val outFile = getTempDecryptedFile(context, postId)
        if (outFile.exists()) outFile.delete()
        if (!tempFile.renameTo(outFile)) {
            tempFile.copyTo(outFile, overwrite = true)
            tempFile.delete()
        }
        return outFile
    }

    fun deleteTempDecryptedFile(context: Context, postId: String) {
        getTempDecryptedFile(context, postId).delete()
    }

    fun cleanupTempDecryptedFiles(context: Context) {
        context.applicationContext.cacheDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(TEMP_DECRYPT_PREFIX) }
            ?.forEach { it.delete() }
    }

    fun deleteFromVault(context: Context, postId: String) {
        getEncryptedFile(context, postId).delete()
        deleteTempDecryptedFile(context, postId)
    }
}
