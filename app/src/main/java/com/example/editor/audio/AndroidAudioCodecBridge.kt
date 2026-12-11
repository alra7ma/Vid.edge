package com.example.editor.audio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.example.download.YoutubeDlExtractorService
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

data class AudioExportFileResult(
  val outputUriString: String,
  val displayName: String,
  val format: AudioExportFormat,
  val sizeBytes: Long,
  val localCachePath: String,
)

/**
 * Android Codec / FFmpeg / AudioRecord / TextToSpeech Bridge for Phase 7:
 * - Decodes any Audio/Video URI into normalized StereoPcmBuffer (via MediaExtractor+MediaCodec or WAV)
 * - Encodes StereoPcmBuffer to MP3, M4A/AAC, WAV, OGG, FLAC with custom Bitrate, Sample Rate,
 *   ID3 metadata tags, and embedded Album Cover Art
 * - Streams real-time microphone recording via AudioRecord with live dBFS & 32-band FFT meter
 * - Synthesizes Arabic/English TTS speech directly to WAV file via Android TextToSpeech
 */
object AndroidAudioCodecBridge {

  suspend fun decodeUriToStereoPcm(
    context: Context,
    uri: Uri,
    targetSampleRate: Int = 44100,
    startMs: Long = 0L,
    endMs: Long = -1L,
    maxSeconds: Int = 240,
  ): StereoPcmBuffer? =
    withContext(Dispatchers.IO) {
      // Fast path for local WAV files
      if (uri.scheme == "file" && uri.path?.endsWith(".wav", ignoreCase = true) == true) {
        val wavFile = File(uri.path!!)
        if (wavFile.exists()) {
          val decoded = AudioCreativeGenerators.readWavBytes(wavFile.readBytes())
          if (decoded != null) {
            val sliced = sliceBufferMs(decoded, startMs, endMs)
            return@withContext resampleBuffer(sliced, targetSampleRate)
          }
        }
      }

      val extractor = MediaExtractor()
      var decoder: MediaCodec? = null
      try {
        extractor.setDataSource(context, uri, null)
        var trackIdx = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
          val fmt = extractor.getTrackFormat(i)
          val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
          if (mime.startsWith("audio/")) {
            trackIdx = i
            format = fmt
            break
          }
        }
        if (trackIdx < 0 || format == null) return@withContext null

        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val srcSampleRate =
          if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
          else 44100
        var srcChannels =
          if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
          else 2

        extractor.selectTrack(trackIdx)
        if (startMs > 0L) {
          extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        }

        decoder = MediaCodec.createDecoderByType(mime)
        decoder.configure(format, null, null, 0)
        decoder.start()

        val maxFrames = maxSeconds * srcSampleRate
        val leftList = ArrayList<Float>(min(maxFrames, srcSampleRate * 15))
        val rightList = ArrayList<Float>(min(maxFrames, srcSampleRate * 15))

        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        val endUs = if (endMs > startMs) endMs * 1000L else Long.MAX_VALUE

        while (!outputDone && leftList.size < maxFrames) {
          if (!inputDone) {
            val inIdx = decoder.dequeueInputBuffer(10_000L)
            if (inIdx >= 0) {
              val inBuf = decoder.getInputBuffer(inIdx)!!
              val sampleSize = extractor.readSampleData(inBuf, 0)
              val sampleTimeUs = extractor.sampleTime
              if (sampleSize < 0 || sampleTimeUs > endUs) {
                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputDone = true
              } else {
                decoder.queueInputBuffer(inIdx, 0, sampleSize, sampleTimeUs, 0)
                extractor.advance()
              }
            }
          }

          val outIdx = decoder.dequeueOutputBuffer(info, 10_000L)
          when {
            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
              val outFmt = decoder.outputFormat
              if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
              }
            }
            outIdx >= 0 -> {
              val outBuf = decoder.getOutputBuffer(outIdx)
              if (outBuf != null && info.size > 0) {
                outBuf.position(info.offset)
                outBuf.limit(info.offset + info.size)
                val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val totalShorts = shortBuf.remaining()
                val frameStep = srcChannels.coerceAtLeast(1)
                var s = 0
                while (s + frameStep <= totalShorts && leftList.size < maxFrames) {
                  val f0 = shortBuf.get(s) / 32768f
                  val f1 = if (frameStep >= 2) shortBuf.get(s + 1) / 32768f else f0
                  leftList.add(f0)
                  rightList.add(f1)
                  s += frameStep
                }
              }
              decoder.releaseOutputBuffer(outIdx, false)
              if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                outputDone = true
              }
            }
          }
        }

        if (leftList.isEmpty()) return@withContext null
        val raw = StereoPcmBuffer(leftList.toFloatArray(), rightList.toFloatArray(), srcSampleRate)
        resampleBuffer(raw, targetSampleRate)
      } catch (_: Exception) {
        null
      } finally {
        runCatching {
          decoder?.stop()
          decoder?.release()
        }
        runCatching { extractor.release() }
      }
    }

  fun sliceBufferMs(buffer: StereoPcmBuffer, startMs: Long, endMs: Long): StereoPcmBuffer {
    if (startMs <= 0L && (endMs <= 0L || endMs >= buffer.durationMs)) return buffer
    val sr = buffer.sampleRate
    val startIdx = ((startMs.coerceAtLeast(0L) / 1000.0) * sr).roundToInt().coerceIn(0, buffer.frameCount)
    val endIdx =
      if (endMs > startMs) ((endMs / 1000.0) * sr).roundToInt().coerceIn(startIdx, buffer.frameCount)
      else buffer.frameCount
    if (endIdx <= startIdx) return buffer
    return StereoPcmBuffer(
      left = buffer.left.copyOfRange(startIdx, endIdx),
      right = buffer.right.copyOfRange(startIdx, endIdx),
      sampleRate = sr,
    )
  }

  fun resampleBuffer(buffer: StereoPcmBuffer, targetSampleRate: Int): StereoPcmBuffer {
    if (buffer.sampleRate == targetSampleRate || buffer.frameCount < 2) return buffer
    val ratio = buffer.sampleRate.toDouble() / targetSampleRate.toDouble()
    val newLen = max(2, (buffer.frameCount / ratio).roundToInt())
    val outL = FloatArray(newLen)
    val outR = FloatArray(newLen)
    val maxIdx = buffer.frameCount - 2
    for (i in 0 until newLen) {
      val pos = (i * ratio).coerceIn(0.0, maxIdx.toDouble())
      val idx0 = pos.toInt()
      val frac = (pos - idx0).toFloat()
      val idx1 = min(idx0 + 1, buffer.frameCount - 1)
      outL[i] = buffer.left[idx0] + (buffer.left[idx1] - buffer.left[idx0]) * frac
      outR[i] = buffer.right[idx0] + (buffer.right[idx1] - buffer.right[idx0]) * frac
    }
    return StereoPcmBuffer(outL, outR, targetSampleRate)
  }

  suspend fun encodeStereoPcmToFormat(
    context: Context,
    buffer: StereoPcmBuffer,
    format: AudioExportFormat,
    bitrateKbps: Int,
    targetSampleRate: Int,
    metadata: AudioId3Metadata,
    fileBaseName: String,
    saveFolderUriString: String?,
    onProgress: (Int) -> Unit = {},
  ): AudioExportFileResult? =
    withContext(Dispatchers.IO) {
      if (buffer.frameCount == 0) return@withContext null
      val resampled = resampleBuffer(buffer, targetSampleRate.coerceIn(16000, 96000))
      val safeBase =
        fileBaseName.replace(Regex("[^\\p{L}\\p{N}_\\- ]"), "_").trim().ifEmpty { "videhatak_audio" }
      val cacheDir = File(context.cacheDir, "audio_studio_exports").apply { mkdirs() }
      val tempWav = File(cacheDir, "${safeBase}_src_${System.currentTimeMillis()}.wav")
      val outTemp = File(cacheDir, "${safeBase}_${System.currentTimeMillis()}.${format.extension}")

      try {
        onProgress(15)
        val wavBytes = AudioCreativeGenerators.writeWavBytes(resampled)
        tempWav.writeBytes(wavBytes)
        val coverBytes = loadCoverArtJpegBytes(context, metadata.coverArtUri)
        onProgress(35)

        var encodedOk = false
        var actualFormat = format
        var finalFile = outTemp

        when (format) {
          AudioExportFormat.WAV -> {
            tempWav.copyTo(outTemp, overwrite = true)
            encodedOk = outTemp.exists() && outTemp.length() > 44L
          }

          AudioExportFormat.M4A -> {
            val aacSr = targetSampleRate.coerceIn(22050, 48000)
            val aacBuf = resampleBuffer(resampled, aacSr)
            encodedOk = encodePcmToAacM4a(aacBuf, bitrateKbps, outTemp)
            if (encodedOk && (!metadata.title.isBlank() || coverBytes != null)) {
              // Optionally enrich tags via ffmpeg if binary exists
              val tagged = File(cacheDir, "${safeBase}_tagged.m4a")
              if (tryFfmpegTagRemux(context, outTemp, tagged, metadata, coverBytes)) {
                tagged.copyTo(outTemp, overwrite = true)
                tagged.delete()
              }
            }
          }

          AudioExportFormat.MP3 -> {
            encodedOk =
              tryFfmpegTranscode(
                context = context,
                inputWav = tempWav,
                outFile = outTemp,
                codecArgs = listOf("-c:a", "libmp3lame", "-b:a", "${bitrateKbps.coerceIn(64, 320)}k", "-ar", targetSampleRate.toString()),
                metadata = metadata,
                coverArtBytes = coverBytes,
              )
            if (encodedOk) {
              // Ensure deterministic ID3v2.3 + cover art header
              prependId3IfMissing(outTemp, metadata, coverBytes)
            } else {
              // Native fallback to AAC M4A if libmp3lame binary is unavailable on host ABI
              val fallbackM4a = File(cacheDir, "${safeBase}_${System.currentTimeMillis()}.m4a")
              val aacBuf = resampleBuffer(resampled, targetSampleRate.coerceIn(22050, 48000))
              if (encodePcmToAacM4a(aacBuf, bitrateKbps, fallbackM4a)) {
                actualFormat = AudioExportFormat.M4A
                finalFile = fallbackM4a
                encodedOk = true
              }
            }
          }

          AudioExportFormat.OGG -> {
            encodedOk =
              tryFfmpegTranscode(
                context = context,
                inputWav = tempWav,
                outFile = outTemp,
                codecArgs = listOf("-c:a", "libvorbis", "-b:a", "${bitrateKbps.coerceIn(64, 320)}k", "-ar", targetSampleRate.toString()),
                metadata = metadata,
                coverArtBytes = null,
              )
            if (!encodedOk) {
              // Try libopus in ogg container
              encodedOk =
                tryFfmpegTranscode(
                  context = context,
                  inputWav = tempWav,
                  outFile = outTemp,
                  codecArgs = listOf("-c:a", "libopus", "-b:a", "${bitrateKbps.coerceIn(64, 256)}k", "-ar", "48000"),
                  metadata = metadata,
                  coverArtBytes = null,
                )
            }
            if (!encodedOk) {
              val fallbackM4a = File(cacheDir, "${safeBase}_${System.currentTimeMillis()}.m4a")
              val aacBuf = resampleBuffer(resampled, targetSampleRate.coerceIn(22050, 48000))
              if (encodePcmToAacM4a(aacBuf, bitrateKbps, fallbackM4a)) {
                actualFormat = AudioExportFormat.M4A
                finalFile = fallbackM4a
                encodedOk = true
              }
            }
          }

          AudioExportFormat.FLAC -> {
            encodedOk =
              tryFfmpegTranscode(
                context = context,
                inputWav = tempWav,
                outFile = outTemp,
                codecArgs = listOf("-c:a", "flac", "-ar", targetSampleRate.toString()),
                metadata = metadata,
                coverArtBytes = coverBytes,
              )
            if (!encodedOk) {
              // Pure-Kotlin lossless FLAC fallback
              encodedOk = AudioCreativeGenerators.writeLosslessFlacFile(resampled, metadata, outTemp)
            }
          }
        }

        if (!encodedOk || !finalFile.exists() || finalFile.length() == 0L) {
          return@withContext null
        }

        onProgress(85)
        val finalName = "${safeBase}.${actualFormat.extension}"
        val persisted = persistAudioOutput(context, finalFile, finalName, actualFormat, saveFolderUriString)
        onProgress(100)
        persisted
      } finally {
        tempWav.delete()
      }
    }

  fun encodePcmToAacM4a(
    buffer: StereoPcmBuffer,
    bitrateKbps: Int,
    outFile: File,
  ): Boolean {
    val sr = buffer.sampleRate.coerceIn(16000, 48000)
    val bps = (bitrateKbps.coerceIn(64, 320)) * 1000
    var codec: MediaCodec? = null
    var muxer: MediaMuxer? = null
    return try {
      val format =
        MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sr, 2).apply {
          setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
          setInteger(MediaFormat.KEY_BIT_RATE, bps)
          setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
      codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
      codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      codec.start()

      muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      var trackIndex = -1
      var muxerStarted = false

      val totalFrames = buffer.frameCount
      var frameCursor = 0
      var eosSent = false
      var eosReceived = false
      val info = MediaCodec.BufferInfo()

      while (!eosReceived) {
        if (!eosSent) {
          val inIdx = codec.dequeueInputBuffer(10_000L)
          if (inIdx >= 0) {
            val inBuf = codec.getInputBuffer(inIdx)!!
            inBuf.clear()
            if (frameCursor >= totalFrames) {
              codec.queueInputBuffer(inIdx, 0, 0, ((frameCursor * 1_000_000L) / sr), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
              eosSent = true
            } else {
              val maxFramesChunk = inBuf.remaining() / 4
              val chunk = min(maxFramesChunk, totalFrames - frameCursor)
              val shortBuf = inBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
              for (i in 0 until chunk) {
                val sL = (buffer.left[frameCursor + i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                val sR = (buffer.right[frameCursor + i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                shortBuf.put(sL)
                shortBuf.put(sR)
              }
              val ptsUs = (frameCursor * 1_000_000L) / sr
              codec.queueInputBuffer(inIdx, 0, chunk * 4, ptsUs, 0)
              frameCursor += chunk
            }
          }
        }

        val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
        when {
          outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
            if (!muxerStarted) {
              trackIndex = muxer.addTrack(codec.outputFormat)
              muxer.start()
              muxerStarted = true
            }
          }
          outIdx >= 0 -> {
            val outBuf = codec.getOutputBuffer(outIdx)
            if (outBuf != null && info.size > 0 && muxerStarted && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
              outBuf.position(info.offset)
              outBuf.limit(info.offset + info.size)
              muxer.writeSampleData(trackIndex, outBuf, info)
            }
            codec.releaseOutputBuffer(outIdx, false)
            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
              eosReceived = true
            }
          }
        }
      }
      outFile.exists() && outFile.length() > 0L
    } catch (_: Exception) {
      false
    } finally {
      runCatching {
        codec?.stop()
        codec?.release()
      }
      runCatching {
        muxer?.stop()
        muxer?.release()
      }
    }
  }

  private fun findBundledFfmpegBinary(context: Context): File? {
    YoutubeDlExtractorService.ensureInitialized(context)
    val candidates =
      listOf(
        File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so"),
        File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"),
        File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"),
      )
    return candidates.firstOrNull { it.exists() && it.canExecute() }
  }

  private fun tryFfmpegTranscode(
    context: Context,
    inputWav: File,
    outFile: File,
    codecArgs: List<String>,
    metadata: AudioId3Metadata,
    coverArtBytes: ByteArray?,
  ): Boolean {
    val bin = findBundledFfmpegBinary(context) ?: return false
    val coverTmp =
      if (coverArtBytes != null && coverArtBytes.isNotEmpty()) {
        File(context.cacheDir, "cover_${System.currentTimeMillis()}.jpg").apply { writeBytes(coverArtBytes) }
      } else {
        null
      }

    return try {
      val cmd = mutableListOf(bin.absolutePath, "-y", "-i", inputWav.absolutePath)
      if (coverTmp != null) {
        cmd += listOf("-i", coverTmp.absolutePath, "-map", "0:a", "-map", "1:v", "-disposition:v", "attached_pic")
      }
      cmd += codecArgs
      if (metadata.title.isNotBlank()) cmd += listOf("-metadata", "title=${metadata.title}")
      if (metadata.artist.isNotBlank()) cmd += listOf("-metadata", "artist=${metadata.artist}")
      if (metadata.album.isNotBlank()) cmd += listOf("-metadata", "album=${metadata.album}")
      if (metadata.year.isNotBlank()) cmd += listOf("-metadata", "date=${metadata.year}")
      if (metadata.genre.isNotBlank()) cmd += listOf("-metadata", "genre=${metadata.genre}")
      if (metadata.comment.isNotBlank()) cmd += listOf("-metadata", "comment=${metadata.comment}")
      cmd += outFile.absolutePath

      val pb = ProcessBuilder(cmd)
      val libDir1 = File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath
      val libDir2 = context.applicationInfo.nativeLibraryDir
      pb.environment()["LD_LIBRARY_PATH"] = "$libDir1:$libDir2"
      pb.redirectErrorStream(true)
      val proc = pb.start()
      proc.inputStream.bufferedReader().readText()
      val exit = proc.waitFor()
      exit == 0 && outFile.exists() && outFile.length() > 0L
    } catch (_: Exception) {
      false
    } finally {
      coverTmp?.delete()
    }
  }

  private fun tryFfmpegTagRemux(
    context: Context,
    srcFile: File,
    dstFile: File,
    metadata: AudioId3Metadata,
    coverArtBytes: ByteArray?,
  ): Boolean {
    val bin = findBundledFfmpegBinary(context) ?: return false
    val coverTmp =
      if (coverArtBytes != null && coverArtBytes.isNotEmpty()) {
        File(context.cacheDir, "cover_m4a_${System.currentTimeMillis()}.jpg").apply { writeBytes(coverArtBytes) }
      } else {
        null
      }
    return try {
      val cmd = mutableListOf(bin.absolutePath, "-y", "-i", srcFile.absolutePath)
      if (coverTmp != null) {
        cmd += listOf("-i", coverTmp.absolutePath, "-map", "0", "-map", "1", "-c", "copy", "-disposition:v:0", "attached_pic")
      } else {
        cmd += listOf("-c", "copy")
      }
      if (metadata.title.isNotBlank()) cmd += listOf("-metadata", "title=${metadata.title}")
      if (metadata.artist.isNotBlank()) cmd += listOf("-metadata", "artist=${metadata.artist}")
      if (metadata.album.isNotBlank()) cmd += listOf("-metadata", "album=${metadata.album}")
      if (metadata.year.isNotBlank()) cmd += listOf("-metadata", "date=${metadata.year}")
      cmd += dstFile.absolutePath

      val pb = ProcessBuilder(cmd)
      pb.environment()["LD_LIBRARY_PATH"] = context.applicationInfo.nativeLibraryDir
      val proc = pb.start()
      proc.inputStream.bufferedReader().readText()
      proc.waitFor() == 0 && dstFile.exists() && dstFile.length() > 0L
    } catch (_: Exception) {
      false
    } finally {
      coverTmp?.delete()
    }
  }

  private fun prependId3IfMissing(mp3File: File, metadata: AudioId3Metadata, coverArtBytes: ByteArray?) {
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

  private fun loadCoverArtJpegBytes(context: Context, coverUriString: String?): ByteArray? {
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
            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/فيديوهاتك")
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

/**
 * Live Studio Voice & Voiceover Recorder backed by Android [AudioRecord] with real-time dBFS & 32-Band FFT meter.
 * Caller must ensure Manifest.permission.RECORD_AUDIO is granted prior to calling [recordUntilStopped].
 */
class LiveStudioAudioRecorder {

  private val _liveMeterDb = MutableStateFlow(-60f)
  val liveMeterDb: StateFlow<Float> = _liveMeterDb.asStateFlow()

  private val _liveSpectrum = MutableStateFlow(List(32) { 0f })
  val liveSpectrum: StateFlow<List<Float>> = _liveSpectrum.asStateFlow()

  private val _elapsedMs = MutableStateFlow(0L)
  val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

  @Volatile private var recordingActive = false

  @SuppressLint("MissingPermission")
  suspend fun recordUntilStopped(
    sampleRate: Int = 44100,
    liveCleanHum: Boolean = true,
    maxSeconds: Int = 180,
  ): StereoPcmBuffer? =
    withContext(Dispatchers.IO) {
      val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
      if (minBuf <= 0) return@withContext null

      val audioRecord =
        runCatching {
          AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioFormat(
              AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            )
            .setBufferSizeInBytes(max(minBuf * 2, 4096))
            .build()
        }.getOrNull() ?: return@withContext null

      if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
        audioRecord.release()
        return@withContext null
      }

      val samples = ArrayList<Float>(sampleRate * 10)
      val readBuf = ShortArray(1024)
      val floatSlice = FloatArray(1024)
      val maxSamples = sampleRate * maxSeconds

      recordingActive = true
      _elapsedMs.value = 0L
      val startWall = System.currentTimeMillis()

      try {
        audioRecord.startRecording()
        while (recordingActive && isActive && samples.size < maxSamples) {
          val nRead = audioRecord.read(readBuf, 0, readBuf.size)
          if (nRead > 0) {
            var sumSq = 0.0
            for (i in 0 until nRead) {
              val f = readBuf[i] / 32768f
              samples.add(f)
              floatSlice[i] = f
              sumSq += f * f
            }
            val rms = sqrt(sumSq / nRead).toFloat()
            val db = (20f * kotlin.math.log10(rms + 1e-5f)).coerceIn(-60f, 0f)
            _liveMeterDb.value = db
            _elapsedMs.value = System.currentTimeMillis() - startWall
            if (nRead >= 512) {
              _liveSpectrum.value = AudioDspEngine.compute32BandSpectrum(floatSlice.copyOf(nRead), sampleRate, 512)
            }
          }
        }
      } finally {
        recordingActive = false
        runCatching { audioRecord.stop() }
        runCatching { audioRecord.release() }
        _liveMeterDb.value = -60f
        _liveSpectrum.value = List(32) { 0f }
      }

      if (samples.isEmpty()) return@withContext null
      val mono = samples.toFloatArray()
      var captured = StereoPcmBuffer(mono, mono.copyOf(), sampleRate)
      if (liveCleanHum) {
        captured = AudioDspEngine.applyHumNotchFilter(captured, HumNotchMode.BOTH_50_60)
        captured = AudioDspEngine.applySpectralNoiseSubtraction(captured, 0.35f)
      }
      captured
    }

  fun stopRecording() {
    recordingActive = false
  }
}

/**
 * Android TextToSpeech (TTS) Audio Synthesis Bridge for Arabic & English voiceover generation.
 */
class AndroidTtsSynthesisBridge(private val context: Context) {

  private var tts: TextToSpeech? = null
  private var ready = false

  suspend fun synthesizeTextToWav(
    text: String,
    languageTag: String = "ar",
    speechRate: Float = 1.0f,
    pitch: Float = 1.0f,
    outFile: File,
  ): Boolean =
    withContext(Dispatchers.Main) {
      if (text.isBlank()) return@withContext false
      val initDone = CompletableDeferred<Boolean>()
      if (tts == null || !ready) {
        tts =
          TextToSpeech(context.applicationContext) { status ->
            ready = (status == TextToSpeech.SUCCESS)
            initDone.complete(ready)
          }
        if (!initDone.await()) return@withContext false
      }

      val engine = tts ?: return@withContext false
      val locale =
        if (languageTag.startsWith("ar")) Locale.forLanguageTag("ar-SA") else Locale.US
      engine.language = locale
      engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
      engine.setPitch(pitch.coerceIn(0.5f, 2.0f))

      val uttId = "videhatak_tts_${UUID.randomUUID()}"
      val synthDone = CompletableDeferred<Boolean>()
      engine.setOnUtteranceProgressListener(
        object : UtteranceProgressListener() {
          override fun onStart(utteranceId: String?) {}
          override fun onDone(utteranceId: String?) {
            if (utteranceId == uttId) synthDone.complete(true)
          }
          @Deprecated("Deprecated in Java")
          override fun onError(utteranceId: String?) {
            if (utteranceId == uttId) synthDone.complete(false)
          }
          override fun onError(utteranceId: String?, errorCode: Int) {
            if (utteranceId == uttId) synthDone.complete(false)
          }
        }
      )

      val params = Bundle()
      val res = engine.synthesizeToFile(text, params, outFile, uttId)
      if (res != TextToSpeech.SUCCESS) return@withContext false
      val ok = synthDone.await()
      ok && outFile.exists() && outFile.length() > 44L
    }

  suspend fun speakPreview(text: String, languageTag: String = "ar", speechRate: Float = 1.0f, pitch: Float = 1.0f): Boolean =
    withContext(Dispatchers.Main) {
      val initDone = CompletableDeferred<Boolean>()
      if (tts == null || !ready) {
        tts =
          TextToSpeech(context.applicationContext) { status ->
            ready = (status == TextToSpeech.SUCCESS)
            initDone.complete(ready)
          }
        if (!initDone.await()) return@withContext false
      }
      val engine = tts ?: return@withContext false
      engine.language = if (languageTag.startsWith("ar")) Locale.forLanguageTag("ar-SA") else Locale.US
      engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
      engine.setPitch(pitch.coerceIn(0.5f, 2.0f))
      engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "preview_${System.currentTimeMillis()}") == TextToSpeech.SUCCESS
    }

  fun release() {
    runCatching {
      tts?.stop()
      tts?.shutdown()
    }
    tts = null
    ready = false
  }
}
