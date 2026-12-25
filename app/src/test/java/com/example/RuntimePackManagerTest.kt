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

  @Test
  fun mavenAssetsFor_returnsPinnedArm64Assets() {
    val pyAssets = RuntimePackConfig.mavenAssetsFor(com.example.runtime.RuntimePackId.YTDLP_PYTHON, "arm64-v8a")
    val ffAssets = RuntimePackConfig.mavenAssetsFor(com.example.runtime.RuntimePackId.FFMPEG, "arm64-v8a")
    assertEquals(2, pyAssets.size)
    assertEquals(1, ffAssets.size)
    assertTrue(pyAssets.all { it.sha256.length == 64 && it.aarUrl.startsWith("https://repo1.maven.org/") })
    assertTrue(ffAssets.all { it.sha256.length == 64 && it.aarUrl.startsWith("https://repo1.maven.org/") })
  }

  @Test
  fun remoteZipParser_findsEntryInRealZipCentralDirectory() {
    val zipFile = temp.newFile("range_demo.zip")
    ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
      zos.putNextEntry(ZipEntry("jni/arm64-v8a/libdemo.zip.so"))
      zos.write("range-payload-123456".toByteArray())
      zos.closeEntry()
    }
    val allBytes = zipFile.readBytes()
    val (cdOffset, cdSize) = com.example.runtime.RemoteZipRangeFetcher.parseEocd(allBytes)
    val cdBytes = allBytes.copyOfRange(cdOffset.toInt(), (cdOffset + cdSize).toInt())
    val found = com.example.runtime.RemoteZipRangeFetcher.findEntryInCentralDirectory(cdBytes, "jni/arm64-v8a/libdemo.zip.so")
    assertTrue(found != null)
    assertEquals(20L, found!!.uncompressedSize)
  }
}
