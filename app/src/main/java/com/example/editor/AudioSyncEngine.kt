package com.example.editor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.core.net.toUri
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Multi-Cam & External Mic Automatic Audio Synchronization Engine.
 * Extracts mono PCM RMS amplitude envelopes via MediaExtractor + MediaCodec and computes
 * Normalized Cross-Correlation to determine the exact millisecond offset between two clips.
 */
object AudioSyncEngine {

  private const val ENVELOPE_STEP_MS = 20L // 50 Hz envelope resolution

  /**
   * Pure Kotlin normalized cross-correlation over lag window [-maxLagFrames..+maxLagFrames].
   * Positive offset means [targetEnv] starts AFTER [referenceEnv] by (lag * ENVELOPE_STEP_MS) ms,
   * so [targetClip] should be shifted to align with [referenceClip].
   */
  fun computeCrossCorrelationOffsetMs(
    referenceEnv: FloatArray,
    targetEnv: FloatArray,
    stepMs: Long = ENVELOPE_STEP_MS,
    maxLagMs: Long = 15_000L,
  ): Pair<Long, Float> {
    if (referenceEnv.size < 10 || targetEnv.size < 10) return 0L to 0f

    val refNorm = zeroMeanNormalize(referenceEnv)
    val tgtNorm = zeroMeanNormalize(targetEnv)
    val maxLagFrames = (maxLagMs / stepMs.coerceAtLeast(1L)).toInt().coerceIn(5, maxOf(refNorm.size, tgtNorm.size))

    var bestLag = 0
    var bestCorr = -1f

    for (lag in -maxLagFrames..maxLagFrames) {
      var dot = 0.0
      var normA = 0.0
      var normB = 0.0
      var overlap = 0

      val startA = max(0, lag)
      val endA = min(refNorm.size, tgtNorm.size + lag)
      for (i in startA until endA) {
        val j = i - lag
        val a = refNorm[i].toDouble()
        val b = tgtNorm[j].toDouble()
        dot += a * b
        normA += a * a
        normB += b * b
        overlap++
      }

      if (overlap >= min(25, min(refNorm.size, tgtNorm.size) / 2)) {
        val denom = sqrt(normA * normB)
        val corr = if (denom > 1e-6) (dot / denom).toFloat() else 0f
        if (corr > bestCorr) {
          bestCorr = corr
          bestLag = lag
        }
      }
    }

    return if (bestCorr <= 1e-4f) 0L to 0f else (bestLag * stepMs) to bestCorr.coerceIn(0f, 1f)
  }

  private fun zeroMeanNormalize(src: FloatArray): FloatArray {
    var sum = 0.0
    for (v in src) sum += v
    val mean = (sum / src.size.coerceAtLeast(1)).toFloat()
    return FloatArray(src.size) { i -> (src[i] - mean).coerceAtLeast(0f) }
  }

  suspend fun synchronizeClipAudioOffset(
    context: Context,
    referenceClip: TimelineClip,
    targetClip: TimelineClip,
  ): AudioSyncResult? =
    withContext(Dispatchers.IO) {
      val refEnv =
        extractRmsEnvelopeFromUri(
          context = context,
          uriString = referenceClip.sourceUri,
          startMs = referenceClip.trimStartMs,
          maxAnalyzeDurationMs = 45_000L,
        )
      val tgtEnv =
        extractRmsEnvelopeFromUri(
          context = context,
          uriString = targetClip.sourceUri,
          startMs = targetClip.trimStartMs,
          maxAnalyzeDurationMs = 45_000L,
        )
      if (refEnv.size < 10 || tgtEnv.size < 10) return@withContext null

      val (offsetMs, confidence) = computeCrossCorrelationOffsetMs(refEnv, tgtEnv)
      AudioSyncResult(
        offsetMs = offsetMs,
        confidence = confidence,
        targetClipId = targetClip.id,
      )
    }

  private fun extractRmsEnvelopeFromUri(
    context: Context,
    uriString: String,
    startMs: Long,
    maxAnalyzeDurationMs: Long,
  ): FloatArray {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
      extractor.setDataSource(context, uriString.toUri(), null)
      var audioIdx = -1
      var audioFmt: MediaFormat? = null
      for (i in 0 until extractor.trackCount) {
        val fmt = extractor.getTrackFormat(i)
        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
        if (mime.startsWith("audio/")) {
          audioIdx = i
          audioFmt = fmt
          break
        }
      }
      if (audioIdx < 0 || audioFmt == null) return FloatArray(0)

      val mime = audioFmt.getString(MediaFormat.KEY_MIME).orEmpty()
      val sampleRate = audioFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 96000)
      val channels = audioFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
      val samplesPerBucket = ((sampleRate * ENVELOPE_STEP_MS) / 1000L).toInt().coerceAtLeast(160)

      extractor.selectTrack(audioIdx)
      if (startMs > 0L) {
        extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
      }

      codec = MediaCodec.createDecoderByType(mime)
      codec.configure(audioFmt, null, null, 0)
      codec.start()

      val envelope = mutableListOf<Float>()
      val info = MediaCodec.BufferInfo()
      var inputDone = false
      var outputDone = false
      val startUs = startMs.coerceAtLeast(0L) * 1000L
      val endUs = startUs + maxAnalyzeDurationMs * 1000L

      var accSq = 0.0
      var accCount = 0

      while (!outputDone && envelope.size < 3000) {
        if (!inputDone) {
          val inIdx = codec.dequeueInputBuffer(5_000L)
          if (inIdx >= 0) {
            val inBuf = codec.getInputBuffer(inIdx)
            val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
            val pts = extractor.sampleTime
            if (sampleSize < 0 || pts > endUs) {
              codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
              inputDone = true
            } else {
              codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
              extractor.advance()
            }
          }
        }

        val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
        if (outIdx >= 0) {
          val outBuf = codec.getOutputBuffer(outIdx)
          if (outBuf != null && info.size > 0) {
            outBuf.order(ByteOrder.LITTLE_ENDIAN)
            val shortCount = info.size / 2
            var i = 0
            while (i + channels <= shortCount) {
              var mono = 0f
              for (c in 0 until channels) {
                mono += outBuf.short.toFloat() / 32768f
              }
              mono /= channels.toFloat()
              accSq += (mono * mono).toDouble()
              accCount++
              if (accCount >= samplesPerBucket) {
                envelope += sqrt(accSq / accCount).toFloat()
                accSq = 0.0
                accCount = 0
              }
              i += channels
            }
          }
          codec.releaseOutputBuffer(outIdx, false)
          if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
            outputDone = true
          }
        } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
          break
        }
      }
      if (accCount > 0) {
        envelope += sqrt(accSq / accCount).toFloat()
      }
      return envelope.toFloatArray()
    } catch (_: Exception) {
      return FloatArray(0)
    } finally {
      runCatching {
        codec?.stop()
        codec?.release()
      }
      runCatching { extractor.release() }
    }
  }
}
