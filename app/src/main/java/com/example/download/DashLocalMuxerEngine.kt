package com.example.download

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PersistedDownloadFile(
  val displayName: String,
  val uriString: String,
  val sizeBytes: Long,
)

/**
 * Lossless DASH separate video+audio track muxer via Android MediaExtractor + MediaMuxer
 * (no transcoding/re-encoding), plus customizable naming templates and SAF folder organization.
 */
object DashLocalMuxerEngine {

  suspend fun muxVideoAndAudioToMp4(
    videoFile: File,
    audioFile: File,
    outputMp4: File,
  ): Boolean =
    withContext(Dispatchers.IO) {
      val videoExtractor = MediaExtractor()
      val audioExtractor = MediaExtractor()
      var muxer: MediaMuxer? = null

      try {
        videoExtractor.setDataSource(videoFile.absolutePath)
        audioExtractor.setDataSource(audioFile.absolutePath)

        muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        var srcVideoTrack = -1
        var muxVideoTrack = -1
        var maxBuf = 512 * 1024

        for (i in 0 until videoExtractor.trackCount) {
          val fmt = videoExtractor.getTrackFormat(i)
          val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
          if (mime.startsWith("video/")) {
            srcVideoTrack = i
            videoExtractor.selectTrack(i)
            muxVideoTrack = muxer.addTrack(fmt)
            if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
              maxBuf = maxOf(maxBuf, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
            break
          }
        }

        var srcAudioTrack = -1
        var muxAudioTrack = -1
        for (i in 0 until audioExtractor.trackCount) {
          val fmt = audioExtractor.getTrackFormat(i)
          val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
          if (mime.startsWith("audio/")) {
            srcAudioTrack = i
            audioExtractor.selectTrack(i)
            muxAudioTrack = muxer.addTrack(fmt)
            if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
              maxBuf = maxOf(maxBuf, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
            break
          }
        }

        if (muxVideoTrack < 0 && muxAudioTrack < 0) return@withContext false

        muxer.start()
        val buffer = ByteBuffer.allocate(maxBuf)
        val info = MediaCodec.BufferInfo()

        if (srcVideoTrack >= 0 && muxVideoTrack >= 0) {
          copyTrackSamples(videoExtractor, muxer, muxVideoTrack, buffer, info)
        }
        if (srcAudioTrack >= 0 && muxAudioTrack >= 0) {
          copyTrackSamples(audioExtractor, muxer, muxAudioTrack, buffer, info)
        }

        muxer.stop()
        true
      } catch (_: Exception) {
        false
      } finally {
        runCatching { muxer?.release() }
        runCatching { videoExtractor.release() }
        runCatching { audioExtractor.release() }
      }
    }

  suspend fun remuxSingleFileToMp4(
    inputFile: File,
    outputMp4: File,
  ): Boolean =
    withContext(Dispatchers.IO) {
      val extractor = MediaExtractor()
      var muxer: MediaMuxer? = null
      try {
        extractor.setDataSource(inputFile.absolutePath)
        muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        var srcVideoTrack = -1
        var muxVideoTrack = -1
        var srcAudioTrack = -1
        var muxAudioTrack = -1
        var maxBuf = 512 * 1024

        for (i in 0 until extractor.trackCount) {
          val fmt = extractor.getTrackFormat(i)
          val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
          if (srcVideoTrack < 0 && mime.startsWith("video/")) {
            srcVideoTrack = i
            muxVideoTrack = muxer.addTrack(fmt)
            if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
              maxBuf = maxOf(maxBuf, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
          } else if (srcAudioTrack < 0 && mime.startsWith("audio/")) {
            srcAudioTrack = i
            muxAudioTrack = muxer.addTrack(fmt)
            if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
              maxBuf = maxOf(maxBuf, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
          }
        }

        if (muxVideoTrack < 0 && muxAudioTrack < 0) return@withContext false

        muxer.start()
        val buffer = ByteBuffer.allocate(maxBuf)
        val info = MediaCodec.BufferInfo()

        if (srcVideoTrack >= 0 && muxVideoTrack >= 0) {
          extractor.selectTrack(srcVideoTrack)
          extractor.seekTo(0L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
          copyTrackSamples(extractor, muxer, muxVideoTrack, buffer, info)
          extractor.unselectTrack(srcVideoTrack)
        }
        if (srcAudioTrack >= 0 && muxAudioTrack >= 0) {
          extractor.selectTrack(srcAudioTrack)
          extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
          copyTrackSamples(extractor, muxer, muxAudioTrack, buffer, info)
        }

        muxer.stop()
        true
      } catch (_: Exception) {
        false
      } finally {
        runCatching { muxer?.release() }
        runCatching { extractor.release() }
      }
    }

  private fun copyTrackSamples(
    extractor: MediaExtractor,
    muxer: MediaMuxer,
    dstTrack: Int,
    buffer: ByteBuffer,
    info: MediaCodec.BufferInfo,
  ) {
    while (true) {
      info.offset = 0
      info.size = extractor.readSampleData(buffer, 0)
      if (info.size < 0) break
      val pts = extractor.sampleTime
      if (pts < 0L) break
      info.presentationTimeUs = pts
      info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(extractor.sampleFlags)
      muxer.writeSampleData(dstTrack, buffer, info)
      if (!extractor.advance()) break
    }
  }

  fun formatOutputFilename(
    template: String,
    title: String,
    quality: String,
    ext: String,
    seriesIndex: Int? = null,
    uploader: String = "",
  ): String {
    val safeTitle = sanitizeFileComponent(title).ifBlank { "videhatak_${System.currentTimeMillis()}" }
    val safeQuality = sanitizeFileComponent(quality.ifBlank { "HD" })
    val safeUploader = sanitizeFileComponent(uploader.ifBlank { "Videhatak" })
    val paddedIndex =
      if (seriesIndex != null && seriesIndex > 0) String.format(Locale.ENGLISH, "%02d", seriesIndex)
      else ""

    var base =
      template
        .replace("{index}", paddedIndex)
        .replace("{title}", safeTitle)
        .replace("{quality}", safeQuality)
        .replace("{channel}", safeUploader)
        .trim()

    // Clean orphan separator when index is absent
    base = base.removePrefix("- ").removePrefix("— ").trim()
    val cleanBase = sanitizeFileComponent(base).ifBlank { safeTitle }.take(110)
    val cleanExt = ext.lowercase(Locale.ENGLISH).trimStart('.').ifBlank { "mp4" }
    return "$cleanBase.$cleanExt"
  }

  fun resolveSubfolderName(
    organizeMode: String,
    platform: String,
    playlistTitle: String,
  ): String {
    return when (organizeMode) {
      "BY_PLAYLIST" -> sanitizeFileComponent(playlistTitle.ifBlank { platform }).take(48)
      "BY_PLATFORM" -> sanitizeFileComponent(platform.ifBlank { "Web" }).take(48)
      else -> ""
    }
  }

  fun sanitizeFileComponent(raw: String): String =
    raw.replace(Regex("""[\\/:*?"<>|\r\n\t]"""), "_")
      .replace(Regex("\\s+"), " ")
      .trim()

  suspend fun persistFileToDownloadsFolder(
    context: Context,
    sourceFile: File,
    targetFileName: String,
    mimeType: String,
    subfolderName: String,
    saveFolderUriString: String?,
  ): PersistedDownloadFile =
    withContext(Dispatchers.IO) {
      if (!saveFolderUriString.isNullOrBlank()) {
        val rootDoc =
          runCatching { DocumentFile.fromTreeUri(context, saveFolderUriString.toUri()) }.getOrNull()
        if (rootDoc != null) {
          val targetDir =
            if (subfolderName.isNotBlank()) {
              rootDoc.findFile(subfolderName)?.takeIf { it.isDirectory }
                ?: rootDoc.createDirectory(subfolderName)
                ?: rootDoc
            } else {
              rootDoc
            }
          val existing = targetDir.findFile(targetFileName)
          existing?.delete()
          val createdDoc = targetDir.createFile(mimeType, targetFileName)
          if (createdDoc != null) {
            val ok =
              runCatching {
                context.contentResolver.openOutputStream(createdDoc.uri)?.use { out ->
                  sourceFile.inputStream().use { input -> input.copyTo(out) }
                }
                true
              }.getOrDefault(false)
            if (ok) {
              return@withContext PersistedDownloadFile(
                displayName = createdDoc.name ?: targetFileName,
                uriString = createdDoc.uri.toString(),
                sizeBytes = sourceFile.length(),
              )
            }
          }
        }
      }

      val baseDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads")
      val dir =
        if (subfolderName.isNotBlank()) File(baseDir, subfolderName).apply { mkdirs() }
        else baseDir.apply { mkdirs() }
      val destFile = File(dir, targetFileName)
      sourceFile.copyTo(destFile, overwrite = true)
      PersistedDownloadFile(
        displayName = destFile.name,
        uriString = Uri.fromFile(destFile).toString(),
        sizeBytes = destFile.length(),
      )
    }
}
