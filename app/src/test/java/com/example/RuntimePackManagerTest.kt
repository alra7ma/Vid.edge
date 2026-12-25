package com.example

import com.example.runtime.RuntimePackConfig
import com.example.runtime.RuntimePackManager
import com.example.runtime.RuntimePackManifest
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RuntimePackManagerTest {

  @get:Rule val temp = TemporaryFolder()

  @Test
  fun computeSha256_matchesKnownDigest() {
    val file = temp.newFile("sample.bin")
    file.writeText("videhatak")
    val expected = "47250cb5b3860b3faf0cf932741e46ac64baf8c3c418142dc3cde0ead3d9d1d3"
    assertEquals(expected, RuntimePackManager.computeSha256(file))
  }

  @Test
  fun safeUnzip_extractsValidEntries() {
    val zipFile = temp.newFile("valid.zip")
    ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
      zos.putNextEntry(ZipEntry("usr/lib/libdemo.so"))
      zos.write("hello-lib".toByteArray())
      zos.closeEntry()
    }
    val dest = temp.newFolder("extract_ok")
    RuntimePackManager.safeUnzip(zipFile, dest)
    val extracted = File(dest, "usr/lib/libdemo.so")
    assertTrue(extracted.exists())
    assertEquals("hello-lib", extracted.readText())
  }

  @Test(expected = SecurityException::class)
  fun safeUnzip_blocksZipSlipTraversal() {
    val zipFile = temp.newFile("evil.zip")
    ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
      zos.putNextEntry(ZipEntry("../escape.txt"))
      zos.write("nope".toByteArray())
      zos.closeEntry()
    }
    val dest = temp.newFolder("extract_evil")
    RuntimePackManager.safeUnzip(zipFile, dest)
  }

  @Test
  fun manifestJson_decodesPublisherSchema() {
    val raw =
      """
      {
        "version": "runtime-packs-v1",
        "assets": [
          {
            "fileName": "ffmpeg-arm64-v8a.zip",
            "url": "https://github.com/alra7ma/Vid.edge/releases/download/runtime-packs-v1/ffmpeg-arm64-v8a.zip",
            "sha256": "abc123",
            "sizeBytes": 35612345,
            "abi": "arm64-v8a",
            "targetKind": "${RuntimePackConfig.KIND_FFMPEG_ZIP}"
          }
        ]
      }
      """.trimIndent()
    val parsed = Json.decodeFromString(RuntimePackManifest.serializer(), raw)
    assertEquals("runtime-packs-v1", parsed.version)
    assertEquals(1, parsed.assets.size)
    assertEquals("arm64-v8a", parsed.assets.first().abi)
  }
}
