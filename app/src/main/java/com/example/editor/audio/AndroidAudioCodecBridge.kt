package com.example.editor.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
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
      val wavPath = uri.path
      if (uri.scheme == "file" && wavPath != null && wavPath.endsWith(".wav", ignoreCase = true)) {
        val wavFile = File(wavPath)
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

        val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext null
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
              val inBuf = decoder.getInputBuffer(inIdx)
              if (inBuf != null) {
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
        val coverBytes = AndroidAudioExportSupport.loadCoverArtJpegBytes(context, metadata.coverArtUri)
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
              if (AndroidAudioExportSupport.tryFfmpegTagRemux(context, outTemp, tagged, metadata, coverBytes)) {
                tagged.copyTo(outTemp, overwrite = true)
                tagged.delete()
              }
            }
          }

          AudioExportFormat.MP3 -> {
            encodedOk =
              AndroidAudioExportSupport.tryFfmpegTranscode(
                context = context,
                inputWav = tempWav,
                outFile = outTemp,
                codecArgs = listOf("-c:a", "libmp3lame", "-b:a", "${bitrateKbps.coerceIn(64, 320)}k", "-ar", targetSampleRate.toString()),
                metadata = metadata,
                coverArtBytes = coverBytes,
              )
            if (encodedOk) {
              // Ensure deterministic ID3v2.3 + cover art header
              AndroidAudioExportSupport.prependId3IfMissing(outTemp, metadata, coverBytes)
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
              AndroidAudioExportSupport.tryFfmpegTranscode(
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
                AndroidAudioExportSupport.tryFfmpegTranscode(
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
              AndroidAudioExportSupport.tryFfmpegTranscode(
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
            val inBuf = codec.getInputBuffer(inIdx)
            if (inBuf != null) {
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

  suspend fun persistAudioOutput(
    context: Context,
    sourceTempFile: File,
    fileName: String,
    format: AudioExportFormat,
    saveFolderUriString: String?,
  ): AudioExportFileResult =
    AndroidAudioExportSupport.persistAudioOutput(context, sourceTempFile, fileName, format, saveFolderUriString)
}
