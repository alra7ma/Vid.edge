package com.example.editor.automation

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.example.editor.AspectRatioPreset
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MediaProbeInfo(
  val uriString: String,
  val displayName: String,
  val durationMs: Long,
  val width: Int,
  val height: Int,
  val sizeBytes: Long,
  val rotationDegrees: Int,
)

data class PersistedAutomationOutput(
  val outputUriString: String,
  val displayName: String,
  val sizeBytes: Long,
  val mimeType: String,
  val localCachePath: String = "",
)

/**
 * Shared storage, bitmap decoding, URI probing, and SAF/MediaStore persistence utilities for Phase 8.
 */
object AutomationOutputStorage {

  fun resolveDimensions(aspectRatio: AspectRatioPreset, targetShortOrHeightPx: Int): Pair<Int, Int> {
    val base = targetShortOrHeightPx.coerceIn(360, 2160)
    val (w, h) =
      when (aspectRatio) {
        AspectRatioPreset.RATIO_9_16 -> {
          val w0 = (base * 9f / 16f).roundToInt()
          w0 to base
        }
        AspectRatioPreset.RATIO_1_1 -> base to base
        AspectRatioPreset.RATIO_4_5 -> {
          val w0 = (base * 4f / 5f).roundToInt()
          w0 to base
        }
        AspectRatioPreset.RATIO_235_1 -> {
          val w0 = (base * 2.35f).roundToInt()
          w0 to base
        }
        AspectRatioPreset.RATIO_16_9, AspectRatioPreset.FREE -> {
          val w0 = (base * 16f / 9f).roundToInt()
          w0 to base
        }
      }
    return ((w and 0xFFFE).coerceIn(320, 3840)) to ((h and 0xFFFE).coerceIn(320, 2160))
  }

  fun sanitizeFileName(raw: String, fallback: String): String =
    raw
      .replace(Regex("[^\\p{L}\\p{N}_\\- ]"), "_")
      .replace(Regex("\\s+"), "_")
      .trim('_')
      .ifEmpty { fallback }
      .take(72)

  suspend fun probeMediaUri(context: Context, uriString: String): MediaProbeInfo =
    withContext(Dispatchers.IO) {
      val uri = uriString.toUri()
      var name = "video_${System.currentTimeMillis()}"
      var size = 0L

      val filePath = uri.path
      if (uri.scheme == "file" && filePath != null) {
        val f = File(filePath)
        name = f.name
        size = f.length()
      } else {
        runCatching {
          context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
              val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
              val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
              if (nIdx >= 0 && !c.isNull(nIdx)) name = c.getString(nIdx)
              if (sIdx >= 0 && !c.isNull(sIdx)) size = c.getLong(sIdx)
            }
          }
        }
      }

      var dur = 0L
      var w = 1280
      var h = 720
      var rot = 0
      val retriever = MediaMetadataRetriever()
      runCatching {
        retriever.setDataSource(context, uri)
        dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
        h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
        rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
      }.also {
        runCatching { retriever.release() }
      }

      MediaProbeInfo(
        uriString = uriString,
        displayName = name,
        durationMs = dur.coerceAtLeast(1000L),
        width = w.coerceAtLeast(240),
        height = h.coerceAtLeast(240),
        sizeBytes = size,
        rotationDegrees = rot,
      )
    }

  suspend fun copyUriToTempFile(context: Context, uriString: String, prefix: String, ext: String = "mp4"): File? =
    withContext(Dispatchers.IO) {
      val uri = uriString.toUri()
      val dir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
      val dst = File(dir, "${prefix}_${System.currentTimeMillis()}.${ext.trimStart('.')}")
      val ok =
        runCatching {
          context.contentResolver.openInputStream(uri)?.use { input ->
            dst.outputStream().use { out -> input.copyTo(out) }
          }
          dst.exists() && dst.length() > 0L
        }.getOrDefault(false)
      if (ok) dst else {
        dst.delete()
        null
      }
    }

  fun decodeSampledBitmap(context: Context, uri: Uri, maxDim: Int = 1440): Bitmap? {
    return runCatching {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

      var sample = 1
      val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
      while (maxSide / sample > maxDim * 2) {
        sample *= 2
      }
      val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
      }
      val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
      val rot = readExifRotationDegrees(context, uri)
      if (rot == 0) raw
      else {
        val m = Matrix().apply { postRotate(rot.toFloat()) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        if (rotated !== raw) raw.recycle()
        rotated
      }
    }.getOrNull()
  }

  private fun readExifRotationDegrees(context: Context, uri: Uri): Int {
    return runCatching {
      context.contentResolver.openInputStream(uri)?.use { stream ->
        val exif = android.media.ExifInterface(stream)
        when (exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)) {
          android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90
          android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180
          android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270
          else -> 0
        }
      } ?: 0
    }.getOrDefault(0)
  }

  fun inferOutputSubfolder(fileName: String): String {
    val lower = fileName.lowercase(Locale.ENGLISH)
    return when {
      lower.startsWith("compressed_") ||
        lower.startsWith("split_") ||
        lower.contains("_faststart") ||
        lower.contains("_rot") ||
        lower.contains("_remux") ||
        lower.contains("_new_audio") ||
        lower.startsWith("multi_") -> "الضغط_والتغليف"
      lower.startsWith("slideshow") ||
        lower.startsWith("reel") ||
        lower.startsWith("promo") ||
        lower.startsWith("timelapse") ||
        lower.startsWith("stopmotion") ||
        lower.startsWith("collage") ||
        lower.startsWith("highlight") -> "المحتوى_الآلي"
      lower.startsWith("screen_rec") ||
        lower.startsWith("teleprompter") ||
        lower.startsWith("reaction") ||
        lower.startsWith("cutout") ||
        lower.startsWith("ai_bgcutout") ||
        lower.startsWith("doc_cam") -> "التصوير_والتسجيل"
      lower.startsWith("before_after") ||
        lower.startsWith("split_screen") ||
        lower.startsWith("device_mockup") ||
        lower.contains("_repaired") ||
        lower.contains("_no_metadata") ||
        lower.contains("_synced_") -> "طبيب_الفيديو"
      lower.startsWith("vault_") || lower.startsWith("backup_") -> "الخزنة_والنسخ"
      else -> "المخرجات"
    }
  }

  suspend fun persistVideoOutput(
    context: Context,
    sourceTempFile: File,
    fileName: String,
    mimeType: String = "video/mp4",
    saveFolderUriString: String? = null,
    keepCacheCopy: Boolean = false,
    outputSubfolder: String = inferOutputSubfolder(fileName),
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      if (!sourceTempFile.exists() || sourceTempFile.length() == 0L) return@withContext null

      val cacheKeep =
        if (keepCacheCopy) {
          val dir = File(context.cacheDir, "automation_ready").apply { mkdirs() }
          File(dir, fileName).also { sourceTempFile.copyTo(it, overwrite = true) }.absolutePath
        } else ""

      if (!saveFolderUriString.isNullOrBlank()) {
        val rootDoc = runCatching { DocumentFile.fromTreeUri(context, saveFolderUriString.toUri()) }.getOrNull()
        val targetFolder =
          rootDoc?.let { root ->
            root.findFile(outputSubfolder)?.takeIf { it.isDirectory }
              ?: runCatching { root.createDirectory(outputSubfolder) }.getOrNull()
              ?: root
          }
        val existing = targetFolder?.findFile(fileName)
        existing?.delete()
        val targetDoc = targetFolder?.createFile(mimeType, fileName)
        if (targetDoc != null) {
          val ok =
            runCatching {
              context.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
                sourceTempFile.inputStream().use { input -> input.copyTo(out) }
              }
              true
            }.getOrDefault(false)
          if (ok) {
            return@withContext PersistedAutomationOutput(
              outputUriString = targetDoc.uri.toString(),
              displayName = targetDoc.name ?: fileName,
              sizeBytes = sourceTempFile.length(),
              mimeType = mimeType,
              localCachePath = cacheKeep,
            )
          }
        }
      }

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mimeType.startsWith("video/")) {
        val values =
          ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, mimeType)
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/فيديوهاتك edge/$outputSubfolder")
            put(MediaStore.Video.Media.IS_PENDING, 1)
          }
        val uri = runCatching { context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull()
        if (uri != null) {
          val written =
            runCatching {
              context.contentResolver.openOutputStream(uri)?.use { out ->
                sourceTempFile.inputStream().use { input -> input.copyTo(out) }
              }
              values.clear()
              values.put(MediaStore.Video.Media.IS_PENDING, 0)
              context.contentResolver.update(uri, values, null, null)
              true
            }.getOrDefault(false)
          if (written) {
            return@withContext PersistedAutomationOutput(
              outputUriString = uri.toString(),
              displayName = fileName,
              sizeBytes = sourceTempFile.length(),
              mimeType = mimeType,
              localCachePath = cacheKeep,
            )
          }
        }
      }

      val exportsDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "exports/$outputSubfolder").apply { mkdirs() }
      val destFile = File(exportsDir, fileName)
      sourceTempFile.copyTo(destFile, overwrite = true)
      PersistedAutomationOutput(
        outputUriString = Uri.fromFile(destFile).toString(),
        displayName = destFile.name,
        sizeBytes = destFile.length(),
        mimeType = mimeType,
        localCachePath = cacheKeep.ifEmpty { destFile.absolutePath },
      )
    }

  fun formatClock(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return String.format(Locale.ENGLISH, "%02d:%02d", m, s)
  }
}
