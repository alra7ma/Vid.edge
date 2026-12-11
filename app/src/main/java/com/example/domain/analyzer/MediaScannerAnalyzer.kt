package com.example.domain.analyzer

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.db.entity.MediaAssetEntity
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Extracts authentic video metadata, streaming SHA-256 digests, and distributed multi-frame
 * Perceptual dHashes from Android Photo Picker or SAF DocumentFile URIs.
 */
class MediaScannerAnalyzer(private val context: Context) {

  suspend fun analyzeSingleUri(
    uri: Uri,
    folderName: String = "مكتبة الجهاز",
    computeHashes: Boolean = true,
  ): MediaAssetEntity? =
    withContext(Dispatchers.IO) {
      val contentResolver = context.contentResolver
      val mimeType = contentResolver.getType(uri) ?: "video/mp4"
      if (!mimeType.startsWith("video/") && !uri.toString().endsWith(".mp4", true)) {
        // Still try retriever if mime is generic octet-stream
        if (mimeType != "application/octet-stream" && !mimeType.startsWith("video/")) {
          return@withContext null
        }
      }

      var displayName = "video_${System.currentTimeMillis()}.mp4"
      var sizeBytes = 0L

      runCatching {
        contentResolver.query(
          uri,
          arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
          null,
          null,
          null,
        )?.use { cursor ->
          if (cursor.moveToFirst()) {
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
          }
        }
      }

      if (sizeBytes <= 0L) {
        sizeBytes =
          runCatching {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
          }.getOrDefault(0L)
      }

      var durationMs = 0L
      var width = 0
      var height = 0
      var bitrateBps = 0L
      var frameRate = 30f
      val frameHashes = mutableListOf<Long>()

      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(context, uri)
        durationMs =
          retriever
            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L
        val rawW =
          retriever
            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            ?.toIntOrNull() ?: 0
        val rawH =
          retriever
            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            ?.toIntOrNull() ?: 0
        val rotation =
          retriever
            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            ?.toIntOrNull() ?: 0

        if (rotation == 90 || rotation == 270) {
          width = rawH
          height = rawW
        } else {
          width = rawW
          height = rawH
        }

        bitrateBps =
          retriever
            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
            ?.toLongOrNull() ?: 0L

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
          val frameCount =
            retriever
              .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
              ?.toLongOrNull()
          if (frameCount != null && durationMs > 0L) {
            frameRate = ((frameCount * 1000.0) / durationMs.toDouble()).toFloat()
          }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
          val captureRate =
            retriever
              .extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
              ?.toFloatOrNull()
          if (captureRate != null && captureRate > 0f) {
            frameRate = captureRate
          }
        }

        if (computeHashes) {
          val sampleFractions = listOf(0.15, 0.40, 0.65, 0.85)
          val totalUs = (durationMs.coerceAtLeast(1000L)) * 1000L
          for (fraction in sampleFractions) {
            val timeUs = (totalUs * fraction).toLong()
            val frame =
              runCatching {
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
              }.getOrNull()
            if (frame != null) {
              frameHashes.add(PerceptualHashCalculator.computeDHash(frame))
              frame.recycle()
            }
          }
        }
      } catch (_: Exception) {
        // Ignore broken video metadata gracefully
      } finally {
        runCatching { retriever.release() }
      }

      val sha256 =
        if (computeHashes) {
          computeSha256(uri)
        } else {
          ""
        }

      val formatLabel = resolveFormatLabel(displayName, mimeType)

      MediaAssetEntity(
        uriString = uri.toString(),
        displayName = displayName,
        mimeType = mimeType,
        formatLabel = formatLabel,
        sizeBytes = sizeBytes.coerceAtLeast(0L),
        durationMs = durationMs,
        width = width,
        height = height,
        frameRate = frameRate.coerceIn(1f, 240f),
        bitrateBps = bitrateBps,
        folderName = folderName,
        sha256Hash = sha256,
        dHashesCsv = PerceptualHashCalculator.encodeHashesCsv(frameHashes),
      )
    }

  suspend fun scanSafTreeFolder(
    treeUri: Uri,
    computeHashes: Boolean = true,
    maxFiles: Int = 250,
  ): List<MediaAssetEntity> =
    withContext(Dispatchers.IO) {
      val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
      val rootName = root.name ?: "مجلد خارجي"
      val collected = mutableListOf<MediaAssetEntity>()
      collectVideosRecursive(
        dir = root,
        folderName = rootName,
        computeHashes = computeHashes,
        maxFiles = maxFiles,
        out = collected,
      )
      collected
    }

  private suspend fun collectVideosRecursive(
    dir: DocumentFile,
    folderName: String,
    computeHashes: Boolean,
    maxFiles: Int,
    out: MutableList<MediaAssetEntity>,
  ) {
    if (out.size >= maxFiles) return
    val children = runCatching { dir.listFiles() }.getOrDefault(emptyArray())
    for (child in children) {
      if (out.size >= maxFiles) break
      if (child.isDirectory) {
        collectVideosRecursive(
          dir = child,
          folderName = child.name ?: folderName,
          computeHashes = computeHashes,
          maxFiles = maxFiles,
          out = out,
        )
      } else if (child.isFile && isVideoDocument(child)) {
        analyzeSingleUri(
          uri = child.uri,
          folderName = folderName,
          computeHashes = computeHashes,
        )?.let { out.add(it) }
      }
    }
  }

  private fun isVideoDocument(doc: DocumentFile): Boolean {
    val type = doc.type?.lowercase(Locale.ENGLISH) ?: ""
    if (type.startsWith("video/")) return true
    val name = doc.name?.lowercase(Locale.ENGLISH) ?: return false
    return name.endsWith(".mp4") ||
      name.endsWith(".mkv") ||
      name.endsWith(".webm") ||
      name.endsWith(".mov") ||
      name.endsWith(".3gp") ||
      name.endsWith(".m4v")
  }

  private fun computeSha256(uri: Uri): String {
    return runCatching {
      val digest = MessageDigest.getInstance("SHA-256")
      context.contentResolver.openInputStream(uri)?.use { stream ->
        val buffer = ByteArray(64 * 1024)
        var read = stream.read(buffer)
        while (read > 0) {
          digest.update(buffer, 0, read)
          read = stream.read(buffer)
        }
      } ?: return ""
      digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault("")
  }

  private fun resolveFormatLabel(name: String, mimeType: String): String {
    val lowerName = name.lowercase(Locale.ENGLISH)
    val lowerMime = mimeType.lowercase(Locale.ENGLISH)
    return when {
      lowerName.endsWith(".mkv") || lowerMime.contains("matroska") -> "MKV"
      lowerName.endsWith(".webm") || lowerMime.contains("webm") -> "WEBM"
      lowerName.endsWith(".mov") || lowerMime.contains("quicktime") -> "MOV"
      lowerName.endsWith(".3gp") || lowerMime.contains("3gpp") -> "3GP"
      else -> "MP4"
    }
  }
}
