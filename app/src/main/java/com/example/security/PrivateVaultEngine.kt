package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.net.toUri
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.entity.VaultItemEntity
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.PersistedAutomationOutput
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Private Vault Engine for Phase (11/14):
 * - Isolates media inside app-private filesDir/private_vault with a `.nomedia` file
 *   so system Gallery / MediaStore apps never index locked videos.
 * - Streams AES-256-GCM encryption/decryption backed by Android Keystore (`videhatak_vault_aes_v1`).
 * - Provides PBKDF2-HMAC-SHA256 salted PIN hashing for fallback lock verification.
 */
object PrivateVaultEngine {

  private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
  private const val KEY_ALIAS = "videhatak_vault_aes_v1"
  private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
  private const val GCM_TAG_BITS = 128
  private const val MAGIC = "VKLT"

  private fun getVaultDir(context: Context): File {
    val dir = File(context.filesDir, "private_vault").apply { mkdirs() }
    val nomedia = File(dir, ".nomedia")
    if (!nomedia.exists()) {
      runCatching { nomedia.createNewFile() }
    }
    return dir
  }

  private fun getOrCreateKeystoreSecretKey(): SecretKey {
    val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
    val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
    if (existing != null) return existing
    val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
    val spec =
      KeyGenParameterSpec.Builder(
        KEY_ALIAS,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
      )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .build()
    gen.init(spec)
    return gen.generateKey()
  }

  private fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }

  private fun String.hexToBytesOrNull(): ByteArray? {
    if (length % 2 != 0 || isEmpty()) return null
    return runCatching { chunked(2).map { it.toInt(16).toByte() }.toByteArray() }.getOrNull()
  }

  fun hashPinPbkdf2(pin: String, saltBytes: ByteArray? = null): String {
    val salt = saltBytes ?: ByteArray(16).also { SecureRandom().nextBytes(it) }
    val spec = PBEKeySpec(pin.toCharArray(), salt, 100_000, 256)
    val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
    val hash = factory.generateSecret(spec).encoded
    spec.clearPassword()
    return "pbkdf2_sha256:100000:${salt.toHexString()}:${hash.toHexString()}"
  }

  fun verifyPinPbkdf2(pin: String, stored: String): Boolean {
    val parts = stored.split(':')
    if (parts.size != 4 || parts[0] != "pbkdf2_sha256") return false
    val iterations = parts[1].toIntOrNull() ?: return false
    val salt = parts[2].hexToBytesOrNull() ?: return false
    val expected = parts[3].hexToBytesOrNull() ?: return false
    val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, expected.size * 8)
    val actual = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    spec.clearPassword()
    return MessageDigest.isEqual(expected, actual)
  }

  fun encryptBytesAesGcm(plain: ByteArray, key: SecretKey): ByteArray {
    val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, key)
    val iv = cipher.iv
    val enc = cipher.doFinal(plain)
    val bos = ByteArrayOutputStream(4 + 1 + iv.size + enc.size)
    bos.write(MAGIC.toByteArray(Charsets.US_ASCII))
    bos.write(iv.size and 0xFF)
    bos.write(iv)
    bos.write(enc)
    return bos.toByteArray()
  }

  fun decryptBytesAesGcm(payload: ByteArray, key: SecretKey): ByteArray {
    require(payload.size > 6) { "Invalid encrypted vault payload" }
    val header = String(payload, 0, 4, Charsets.US_ASCII)
    require(header == MAGIC) { "Unsupported vault file header" }
    val ivLen = payload[4].toInt() and 0xFF
    require(ivLen in 12..16 && payload.size > 5 + ivLen) { "Invalid GCM IV length" }
    val iv = payload.copyOfRange(5, 5 + ivLen)
    val cipherText = payload.copyOfRange(5 + ivLen, payload.size)
    val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    return cipher.doFinal(cipherText)
  }

  internal fun encryptStream(input: InputStream, output: OutputStream, key: SecretKey) {
    val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, key)
    val iv = cipher.iv
    output.write(MAGIC.toByteArray(Charsets.US_ASCII))
    output.write(iv.size and 0xFF)
    output.write(iv)
    CipherOutputStream(output, cipher).use { cos ->
      input.copyTo(cos, bufferSize = 64 * 1024)
    }
  }

  internal fun readExactly(input: InputStream, count: Int): ByteArray? {
    val buf = ByteArray(count)
    var total = 0
    while (total < count) {
      val read = input.read(buf, total, count - total)
      if (read < 0) return null
      total += read
    }
    return buf
  }

  internal fun decryptStream(input: InputStream, output: OutputStream, key: SecretKey) {
    val magic = readExactly(input, 4)
    require(magic != null && String(magic, Charsets.US_ASCII) == MAGIC) { "Invalid vault format" }
    val ivLen = input.read()
    require(ivLen in 12..16) { "Invalid IV" }
    val iv = readExactly(input, ivLen)
    require(iv != null) { "Truncated IV" }
    val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    CipherInputStream(input, cipher).use { cis ->
      cis.copyTo(output, bufferSize = 64 * 1024)
    }
  }

  suspend fun importToVault(
    context: Context,
    sourceUriString: String,
    mediaDao: MediaAndSystemDao,
  ): VaultItemEntity? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
      val vaultDir = getVaultDir(context)
      val safeBase = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "vault_video")
      val outFile = File(vaultDir, "${safeBase}_${System.currentTimeMillis()}.vlt")
      val key = getOrCreateKeystoreSecretKey()

      val encryptedOk =
        runCatching {
          context.contentResolver.openInputStream(sourceUriString.toUri())?.use { input ->
            outFile.outputStream().use { out ->
              encryptStream(input, out, key)
            }
          }
          outFile.exists() && outFile.length() > 16L
        }.getOrDefault(false)

      if (!encryptedOk) {
        outFile.delete()
        return@withContext null
      }

      val entity =
        VaultItemEntity(
          originalName = probe.displayName,
          encryptedFilePath = outFile.absolutePath,
          mimeType = context.contentResolver.getType(sourceUriString.toUri()) ?: "video/mp4",
          sizeBytes = outFile.length(),
          durationMs = probe.durationMs,
        )
      val id = mediaDao.insertVaultItem(entity)
      entity.copy(id = id)
    }

  suspend fun decryptToTempFile(
    context: Context,
    item: VaultItemEntity,
    purposeDirName: String = "vault_play",
  ): File? =
    withContext(Dispatchers.IO) {
      val vaultDir = getVaultDir(context)
      val src = File(item.encryptedFilePath)
      val canonicalSrc = runCatching { src.canonicalPath }.getOrNull() ?: return@withContext null
      val canonicalBase = vaultDir.canonicalPath + File.separator
      if (!canonicalSrc.startsWith(canonicalBase) || !src.exists()) return@withContext null

      val tmpDir = File(context.cacheDir, purposeDirName).apply { mkdirs() }
      val ext = item.originalName.substringAfterLast('.', "mp4").take(6).ifBlank { "mp4" }
      val safeName = AutomationOutputStorage.sanitizeFileName(item.originalName.substringBeforeLast('.'), "vault")
      val outTmp = File(tmpDir, "${safeName}_dec_${System.currentTimeMillis()}.$ext")
      val key = getOrCreateKeystoreSecretKey()

      val ok =
        runCatching {
          src.inputStream().use { input ->
            outTmp.outputStream().use { out ->
              decryptStream(input, out, key)
            }
          }
          outTmp.exists() && outTmp.length() > 0L
        }.getOrDefault(false)

      if (ok) outTmp else {
        outTmp.delete()
        null
      }
    }

  suspend fun restoreFromVault(
    context: Context,
    item: VaultItemEntity,
    saveFolderUriString: String?,
    mediaDao: MediaAndSystemDao,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val decFile = decryptToTempFile(context, item, purposeDirName = "vault_restore") ?: return@withContext null
      try {
        val persisted =
          AutomationOutputStorage.persistVideoOutput(
            context = context,
            sourceTempFile = decFile,
            fileName = item.originalName.ifBlank { "Restored_${System.currentTimeMillis()}.mp4" },
            mimeType = item.mimeType.ifBlank { "video/mp4" },
            saveFolderUriString = saveFolderUriString,
          )
        if (persisted != null) {
          deleteVaultItemLocked(context, item, mediaDao)
        }
        persisted
      } finally {
        decFile.delete()
      }
    }

  suspend fun deleteVaultItemLocked(
    context: Context,
    item: VaultItemEntity,
    mediaDao: MediaAndSystemDao,
  ) =
    withContext(Dispatchers.IO) {
      val vaultDir = getVaultDir(context)
      val file = File(item.encryptedFilePath)
      val canonicalSrc = runCatching { file.canonicalPath }.getOrNull()
      if (canonicalSrc != null && canonicalSrc.startsWith(vaultDir.canonicalPath + File.separator)) {
        runCatching { file.delete() }
      }
      mediaDao.deleteVaultItem(item.id)
    }

  fun clearDecryptedPlaybackCache(context: Context) {
    File(context.cacheDir, "vault_play").deleteRecursively()
  }
}
