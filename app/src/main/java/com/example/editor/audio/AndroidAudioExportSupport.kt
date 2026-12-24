package com.example.editor.audio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.example.editor.FfmpegRuntimeResolver
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object AndroidAudioExportSupport {

  fun tryFfmpegTranscode(
    context: Context,
    inputWav: File,
    outFile: File,
    codecArgs: List<String>,
    metadata: AudioId3Metadata,
    coverArtBytes: ByteArray?,
  ): Boolean {
    if (FfmpegRuntimeResolver.findExecutable(context) == null) return false
    val coverTmp =
      if (coverArtBytes != null && coverArtBytes.isNotEmpty()) {
        File(context.cacheDir, "cover_${System.currentTimeMillis()}.jpg").apply { writeBytes(coverArtBytes) }
      } else {
        null
      }

    return try {
      val args = mutableListOf("-y", "-i", inputWav.absolutePath)
      if (coverTmp != null) {
        args += listOf("-i", coverTmp.absolutePath, "-map", "0:a", "-map", "1:v", "-disposition:v", "attached_pic")
      }
      args += codecArgs
      if (metadata.title.isNotBlank()) args += listOf("-metadata", "title=${metadata.title}")
      if (metadata.artist.isNotBlank()) args += listOf("-metadata", "artist=${metadata.artist}")
      if (metadata.album.isNotBlank()) args += listOf("-metadata", "album=${metadata.album}")
      if (metadata.year.isNotBlank()) args += listOf("-metadata", "date=${metadata.year}")
      if (metadata.genre.isNotBlank()) args += listOf("-metadata", "genre=${metadata.genre}")
      if (metadata.comment.isNotBlank()) args += listOf("-metadata", "comment=${metadata.comment}")
      args += outFile.absolutePath

      FfmpegRuntimeResolver.runCommand(context, args, outFile, initializeIfNeeded = false)
    } finally {
      coverTmp?.delete()
    }
  }

  fun tryFfmpegTagRemux(
    context: Context,
    srcFile: File,
    dstFile: File,
    metadata: AudioId3Metadata,
    coverArtBytes: ByteArray?,
  ): Boolean {
    if (FfmpegRuntimeResolver.findExecutable(context) == null) return false
    val coverTmp =
      if (coverArtBytes != null && coverArtBytes.isNotEmpty()) {
        File(context.cacheDir, "cover_m4a_${System.currentTimeMillis()}.jpg").apply { writeBytes(coverArtBytes) }
      } else {
        null
      }
    return try {
      val args = mutableListOf("-y", "-i", srcFile.absolutePath)
      if (coverTmp != null) {
        args += listOf("-i", coverTmp.absolutePath, "-map", "0", "-map", "1", "-c", "copy", "-disposition:v:0", "attached_pic")
      } else {
        args += listOf("-c", "copy")
      }
      if (metadata.title.isNotBlank()) args += listOf("-metadata", "title=${metadata.title}")
      if (metadata.artist.isNotBlank()) args += listOf("-metadata", "artist=${metadata.artist}")
      if (metadata.album.isNotBlank()) args += listOf("-metadata", "album=${metadata.album}")
      if (metadata.year.isNotBlank()) args += listOf("-metadata", "date=${metadata.year}")
      args += dstFile.absolutePath

      FfmpegRuntimeResolver.runCommand(context, args, dstFile, initializeIfNeeded = false)
    } finally {
      coverTmp?.delete()
    }
  }

  fun prependId3IfMissing(mp3File: File, metadata: AudioId3Metadata, coverArtBytes: ByteArray?) {
    if (metadata.title.isBlank() && metadata.artist.isBlank() && coverArtBytes == null) return
    val existing = mp3File.readBytes()
    val hasId3 = existing.size > 10 && existing[0] == 'I'.code.toByte() && existing[1] == 'D'.code.toByte() && existing[2] == '3'.code.toByte()
    if (!hasId3) {
      val tag = AudioCreativeGenerators.buildId3v23Tag(metadata, coverArtBytes)
      FileOutputStream(mp3File).use { fos ->
        fos.write(tag)
        fos.write(existing)
      }
    }
  }

  fun loadCoverArtJpegBytes(context: Context, coverUriString: String?): ByteArray? {
    if (coverUriString.isNullOrBlank()) return null
    return runCatching {
      context.contentResolver.openInputStream(coverUriString.toUri())?.use { input ->
        val bmp = BitmapFactory.decodeStream(input) ?: return@runCatching null
        val scaled = Bitmap.createScaledBitmap(bmp, 512, 512, true)
        if (scaled != bmp) bmp.recycle()
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
        scaled.recycle()
        out.toByteArray()
      }
    }.getOrNull()
  }

  suspend fun persistAudioOutput(
    context: Context,
    sourceTempFile: File,
    fileName: String,
    format: AudioExportFormat,
    saveFolderUriString: String?,
  ): AudioExportFileResult =
    withContext(Dispatchers.IO) {
      val permanentDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "audio_studio").apply { mkdirs() }
      val cachedCopy = File(permanentDir, fileName)
      if (sourceTempFile.absolutePath != cachedCopy.absolutePath) {
        sourceTempFile.copyTo(cachedCopy, overwrite = true)
      }

      if (!saveFolderUriString.isNullOrBlank()) {
        val treeDoc = runCatching { DocumentFile.fromTreeUri(context, saveFolderUriString.toUri()) }.getOrNull()
        val targetDoc = treeDoc?.createFile(format.mimeType, fileName)
        if (targetDoc != null) {
          val ok =
            runCatching {
              context.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
                cachedCopy.inputStream().use { input -> input.copyTo(out) }
              }
              true
            }.getOrDefault(false)
          if (ok) {
            return@withContext AudioExportFileResult(
              outputUriString = targetDoc.uri.toString(),
              displayName = targetDoc.name ?: fileName,
              format = format,
              sizeBytes = cachedCopy.length(),
              localCachePath = cachedCopy.absolutePath,
            )
          }
        }
      }

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values =
          android.content.ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Audio.Media.MIME_TYPE, format.mimeType)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/فيديوهاتك edge/الاستوديو_الصوتي")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
          }
        val uri =
          runCatching {
            context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
          }.getOrNull()
        if (uri != null) {
          val ok =
            runCatching {
              context.contentResolver.openOutputStream(uri)?.use { out ->
                cachedCopy.inputStream().use { input -> input.copyTo(out) }
              }
              values.clear()
              values.put(MediaStore.Audio.Media.IS_PENDING, 0)
              context.contentResolver.update(uri, values, null, null)
              true
            }.getOrDefault(false)
          if (ok) {
            return@withContext AudioExportFileResult(
              outputUriString = uri.toString(),
              displayName = fileName,
              format = format,
              sizeBytes = cachedCopy.length(),
              localCachePath = cachedCopy.absolutePath,
            )
          }
        }
      }

      AudioExportFileResult(
        outputUriString = Uri.fromFile(cachedCopy).toString(),
        displayName = cachedCopy.name,
        format = format,
        sizeBytes = cachedCopy.length(),
        localCachePath = cachedCopy.absolutePath,
      )
    }
}
