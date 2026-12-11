package com.example.editor

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

/**
 * Exports & imports portable ".videhatak.zip" project bundles containing project timeline JSON,
 * clip references, curves, compound clip graphs, and preset metadata via SAF streams.
 */
object PortableProjectPackager {

  fun encodeBundleJson(project: TimelineProjectState): String {
    val bundle = PortableProjectBundle(project = project)
    return TimelineEngine.json.encodeToString(bundle)
  }

  fun decodeBundleJson(raw: String): PortableProjectBundle? =
    runCatching {
      TimelineEngine.json.decodeFromString<PortableProjectBundle>(raw)
    }.getOrElse {
      TimelineEngine.decodeState(raw)?.let { PortableProjectBundle(project = it) }
    }

  fun writeBundleZipToStream(project: TimelineProjectState, outputStream: OutputStream) {
    val jsonBytes = encodeBundleJson(project).toByteArray(Charsets.UTF_8)
    ZipOutputStream(outputStream).use { zip ->
      zip.putNextEntry(ZipEntry("project.json"))
      zip.write(jsonBytes)
      zip.closeEntry()

      val readme =
        buildString {
          appendLine("حزمة مشروع فيديوهاتك المحمولة")
          appendLine("Project Title: ${project.title}")
          appendLine("Clips: ${project.clips.size}")
          appendLine("Aspect Ratio: ${project.aspectRatio.ratioTag}")
          appendLine("Target FPS: ${project.targetFps}")
        }.toByteArray(Charsets.UTF_8)
      zip.putNextEntry(ZipEntry("manifest.txt"))
      zip.write(readme)
      zip.closeEntry()
    }
  }

  fun readBundleFromStream(inputStream: InputStream): PortableProjectBundle? {
    val rawBytes = inputStream.readBytes()
    if (rawBytes.size >= 2 && rawBytes[0] == 0x50.toByte() && rawBytes[1] == 0x4B.toByte()) {
      ZipInputStream(rawBytes.inputStream()).use { zip ->
        var entry = zip.nextEntry
        while (entry != null) {
          if (entry.name.endsWith("project.json", ignoreCase = true)) {
            val bos = ByteArrayOutputStream()
            zip.copyTo(bos)
            return decodeBundleJson(bos.toString(Charsets.UTF_8.name()))
          }
          entry = zip.nextEntry
        }
      }
      return null
    }
    return decodeBundleJson(String(rawBytes, Charsets.UTF_8))
  }

  suspend fun exportProjectToSafUri(
    context: Context,
    project: TimelineProjectState,
    targetUri: Uri,
  ): Boolean =
    withContext(Dispatchers.IO) {
      runCatching {
        context.contentResolver.openOutputStream(targetUri)?.use { out ->
          writeBundleZipToStream(project, out)
        }
        true
      }.getOrDefault(false)
    }

  suspend fun importProjectFromSafUri(
    context: Context,
    sourceUri: Uri,
  ): PortableProjectBundle? =
    withContext(Dispatchers.IO) {
      runCatching {
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
          readBundleFromStream(input)
        }
      }.getOrNull()
    }
}
