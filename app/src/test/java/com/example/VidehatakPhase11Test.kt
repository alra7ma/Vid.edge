package com.example

import com.example.security.BackupProjectDto
import com.example.security.BackupSceneDto
import com.example.security.BackupScriptDto
import com.example.security.BackupSettingsDto
import com.example.security.BackupTemplateDto
import com.example.security.EncryptedShareAndBackupEngine
import com.example.security.ExportSafetyLevel
import com.example.security.PrivateVaultEngine
import com.example.security.ThermalAndBatteryGuard
import com.example.security.VidehatakFullBackupPayload
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase11Test {

  @Test
  fun privateVaultAesGcmRoundTripAndTamperDetection() {
    val rawKey = ByteArray(32) { (it + 1).toByte() }
    val key = SecretKeySpec(rawKey, "AES")
    val original = "Videhatak sensitive frame payload 1234567890".toByteArray(Charsets.UTF_8)

    val encrypted = PrivateVaultEngine.encryptBytesAesGcm(original, key)
    val decrypted = PrivateVaultEngine.decryptBytesAesGcm(encrypted, key)
    assertArrayEquals(original, decrypted)

    // Tamper the ciphertext and verify GCM tag fails
    val tampered = encrypted.copyOf()
    tampered[tampered.lastIndex] = (tampered.last().toInt() xor 0xFF).toByte()
    assertThrows(Exception::class.java) {
      PrivateVaultEngine.decryptBytesAesGcm(tampered, key)
    }
  }

  @Test
  fun pbkdf2PinHashingAndVerification() {
    val hash = PrivateVaultEngine.hashPinPbkdf2("7391")
    assertTrue(hash.startsWith("pbkdf2_sha256:100000:"))
    assertTrue(PrivateVaultEngine.verifyPinPbkdf2("7391", hash))
    assertFalse(PrivateVaultEngine.verifyPinPbkdf2("0000", hash))
  }

  @Test
  fun fullBackupZipRoundTripPreservesProjectsScriptsTemplatesAndSettings() {
    val payload =
      VidehatakFullBackupPayload(
        settings =
          BackupSettingsDto(
            appLanguage = "ar",
            defaultExportFps = 60,
            defaultExportBitrateMbps = 14,
            thermalGuardEnabled = true,
            requireChargingForHeavyExports = true,
            proxyHost = "127.0.0.1",
            proxyPort = 8080,
          ),
        projects = listOf(BackupProjectDto(title = "ريلز الأمان", targetResolution = "1080p", targetFps = 60)),
        templates = listOf(BackupTemplateDto(name = "قالب ذهبي", category = "REELS", presetJson = "{}")),
        scripts =
          listOf(
            BackupScriptDto(
              title = "سكريبت الملقّن",
              scenes = listOf(BackupSceneDto(sceneOrder = 1, heading = "المقدمة", bodyText = "أهلاً بكم")),
            )
          ),
        tags = listOf("مونتاج", "خاصة"),
      )

    val bos = ByteArrayOutputStream()
    EncryptedShareAndBackupEngine.writeBackupZipToStream(payload, bos)
    val rawZip = bos.toByteArray()
    val decoded = EncryptedShareAndBackupEngine.decodeBackupZipBytes(rawZip)
    val decodedFromStream = EncryptedShareAndBackupEngine.decodeBackupZipStream(ByteArrayInputStream(rawZip))
    assertEquals(decoded, decodedFromStream)

    assertNotNull(decoded)
    assertEquals(60, decoded!!.settings.defaultExportFps)
    assertEquals(true, decoded.settings.requireChargingForHeavyExports)
    assertEquals("127.0.0.1", decoded.settings.proxyHost)
    assertEquals(1, decoded.projects.size)
    assertEquals("ريلز الأمان", decoded.projects.first().title)
    assertEquals(1, decoded.scripts.size)
    assertEquals("المقدمة", decoded.scripts.first().scenes.first().heading)
    assertEquals(listOf("مونتاج", "خاصة"), decoded.tags)
  }

  @Test
  fun thermalAndBatteryGuardEvaluatesSafeWarningAndBlockedStates() {
    val safe =
      ThermalAndBatteryGuard.evaluateExportSafety(
        batteryPct = 78,
        isCharging = false,
        thermalStatusCode = 0,
        batteryTempC = 32.5f,
        thermalGuardEnabled = true,
        requireChargingForHeavyExports = false,
        isHeavyExport = true,
      )
    assertEquals(ExportSafetyLevel.SAFE, safe.level)

    val thermalWarn =
      ThermalAndBatteryGuard.evaluateExportSafety(
        batteryPct = 65,
        isCharging = false,
        thermalStatusCode = 3,
        batteryTempC = 43.2f,
        thermalGuardEnabled = true,
        requireChargingForHeavyExports = false,
        isHeavyExport = true,
      )
    assertEquals(ExportSafetyLevel.WARNING, thermalWarn.level)

    val lowBatteryWarn =
      ThermalAndBatteryGuard.evaluateExportSafety(
        batteryPct = 11,
        isCharging = false,
        thermalStatusCode = 0,
        batteryTempC = 31.0f,
        thermalGuardEnabled = true,
        requireChargingForHeavyExports = false,
        isHeavyExport = true,
      )
    assertEquals(ExportSafetyLevel.WARNING, lowBatteryWarn.level)

    val blockedCharging =
      ThermalAndBatteryGuard.evaluateExportSafety(
        batteryPct = 55,
        isCharging = false,
        thermalStatusCode = 0,
        batteryTempC = 30.0f,
        thermalGuardEnabled = true,
        requireChargingForHeavyExports = true,
        isHeavyExport = true,
      )
    assertEquals(ExportSafetyLevel.BLOCKED_REQUIRES_CHARGING, blockedCharging.level)
  }

  @Test
  fun privateVaultStreamHandlesChunkedPartialInputReadsWithoutTruncatingHeader() {
    val rawKey = ByteArray(32) { (it * 3 + 7).toByte() }
    val key = SecretKeySpec(rawKey, "AES")
    val original = ("Videhatak Edge Vault Stream Payload — " + "0123456789ABCDEF".repeat(120)).toByteArray(Charsets.UTF_8)

    val encryptedOut = ByteArrayOutputStream()
    PrivateVaultEngine.encryptStream(ByteArrayInputStream(original), encryptedOut, key)

    // Simulate a slow/fragmented InputStream returning at most 3 bytes per read() call
    val fragmentedInput =
      object : FilterInputStream(ByteArrayInputStream(encryptedOut.toByteArray())) {
        override fun read(b: ByteArray, off: Int, len: Int): Int =
          super.read(b, off, minOf(len, 3))
      }

    val decryptedOut = ByteArrayOutputStream()
    PrivateVaultEngine.decryptStream(fragmentedInput, decryptedOut, key)
    assertArrayEquals(original, decryptedOut.toByteArray())
  }
}
