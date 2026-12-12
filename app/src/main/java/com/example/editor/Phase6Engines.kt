package com.example.editor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.core.net.toUri
import com.example.player.SubtitleParserAndStudyEngine
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pure Kotlin mathematical & deterministic geometry/timing helpers for Phase 6 overlays,
 * privacy blur tracks, auto-reframe interpolation, bouncing anti-piracy watermarks,
 * and SMPTE timecodes. Safe for JVM unit testing without Android framework mocks.
 */
object AnimatedGeometryMath {

  data class NormBox(
    val centerX: Float,
    val centerY: Float,
    val widthNorm: Float,
    val heightNorm: Float,
  )

  fun interpolateTimedBoxes(boxes: List<TimedNormalizedBox>, timeMs: Long): NormBox? {
    if (boxes.isEmpty()) return null
    val sorted = boxes.sortedBy { it.timeMs }
    if (sorted.size == 1 || timeMs <= sorted.first().timeMs) {
      val b = sorted.first()
      return NormBox(b.centerX, b.centerY, b.widthNorm, b.heightNorm)
    }
    if (timeMs >= sorted.last().timeMs) {
      val b = sorted.last()
      return NormBox(b.centerX, b.centerY, b.widthNorm, b.heightNorm)
    }
    for (i in 0 until sorted.lastIndex) {
      val a = sorted[i]
      val b = sorted[i + 1]
      if (timeMs in a.timeMs..b.timeMs) {
        val span = (b.timeMs - a.timeMs).coerceAtLeast(1L).toFloat()
        val t = ((timeMs - a.timeMs).toFloat() / span).coerceIn(0f, 1f)
        return NormBox(
          centerX = a.centerX + (b.centerX - a.centerX) * t,
          centerY = a.centerY + (b.centerY - a.centerY) * t,
          widthNorm = a.widthNorm + (b.widthNorm - a.widthNorm) * t,
          heightNorm = a.heightNorm + (b.heightNorm - a.heightNorm) * t,
        )
      }
    }
    val last = sorted.last()
    return NormBox(last.centerX, last.centerY, last.widthNorm, last.heightNorm)
  }

  fun interpolateManualBlur(region: ManualBlurRegion, timeMs: Long): NormBox? {
    if (timeMs !in region.startMs..region.endMs || region.keyframes.isEmpty()) return null
    val span = (region.endMs - region.startMs).coerceAtLeast(1L).toFloat()
    val frac = ((timeMs - region.startMs).toFloat() / span).coerceIn(0f, 1f)
    val sorted = region.keyframes.sortedBy { it.timeFraction }
    if (sorted.size == 1 || frac <= sorted.first().timeFraction) {
      val k = sorted.first()
      return NormBox(k.centerX, k.centerY, k.widthNorm, k.heightNorm)
    }
    if (frac >= sorted.last().timeFraction) {
      val k = sorted.last()
      return NormBox(k.centerX, k.centerY, k.widthNorm, k.heightNorm)
    }
    for (i in 0 until sorted.lastIndex) {
      val a = sorted[i]
      val b = sorted[i + 1]
      if (frac in a.timeFraction..b.timeFraction) {
        val kSpan = (b.timeFraction - a.timeFraction).coerceAtLeast(0.0001f)
        val t = ((frac - a.timeFraction) / kSpan).coerceIn(0f, 1f)
        val smoothT = t * t * (3f - 2f * t)
        return NormBox(
          centerX = a.centerX + (b.centerX - a.centerX) * smoothT,
          centerY = a.centerY + (b.centerY - a.centerY) * smoothT,
          widthNorm = a.widthNorm + (b.widthNorm - a.widthNorm) * smoothT,
          heightNorm = a.heightNorm + (b.heightNorm - a.heightNorm) * smoothT,
        )
      }
    }
    val last = sorted.last()
    return NormBox(last.centerX, last.centerY, last.widthNorm, last.heightNorm)
  }

  fun interpolateReframeCenterX(config: AutoReframeConfig, timeMs: Long): Float {
    if (!config.enabled || config.samples.isEmpty()) return 0.5f
    val sorted = config.samples.sortedBy { it.timeMs }
    if (timeMs <= sorted.first().timeMs) return sorted.first().centerXNorm.coerceIn(0.18f, 0.82f)
    if (timeMs >= sorted.last().timeMs) return sorted.last().centerXNorm.coerceIn(0.18f, 0.82f)
    for (i in 0 until sorted.lastIndex) {
      val a = sorted[i]
      val b = sorted[i + 1]
      if (timeMs in a.timeMs..b.timeMs) {
        val span = (b.timeMs - a.timeMs).coerceAtLeast(1L).toFloat()
        val t = ((timeMs - a.timeMs).toFloat() / span).coerceIn(0f, 1f)
        val smooth = t * t * (3f - 2f * t)
        return (a.centerXNorm + (b.centerXNorm - a.centerXNorm) * smooth).coerceIn(0.18f, 0.82f)
      }
    }
    return 0.5f
  }

  /**
   * Collects up to 4 active blur boxes (normalized UV space 0..1) for the GPU shader at [clipLocalTimeMs]
   * and [timelineMs] combining excluded-aware faces, blur-attached tracked objects, and manual keyframed blurs.
   */
  fun collectActiveBlurBoxes(
    clip: TimelineClip,
    clipLocalTimeMs: Long,
    timelineMs: Long,
  ): List<NormBox> {
    val result = mutableListOf<NormBox>()
    val attr = clip.attributes

    if (attr.autoFaceBlurEnabled) {
      for (cluster in attr.trackedFaces) {
        if (cluster.excludedFromBlur) continue
        val box = interpolateTimedBoxes(cluster.detections, clipLocalTimeMs)
        if (box != null) {
          // Slightly inflate around face for full privacy coverage
          result +=
            box.copy(
              widthNorm = (box.widthNorm * 1.18f).coerceIn(0.05f, 0.7f),
              heightNorm = (box.heightNorm * 1.25f).coerceIn(0.05f, 0.7f),
            )
        }
        if (result.size >= 4) return result
      }
    }

    for (obj in attr.trackedObjects) {
      if (obj.attachMode == ObjectAttachMode.BLUR) {
        val box = interpolateTimedBoxes(obj.samples, clipLocalTimeMs)
        if (box != null) {
          result += box
        }
        if (result.size >= 4) return result
      }
    }

    for (manual in attr.manualBlurRegions) {
      val box = interpolateManualBlur(manual, timelineMs)
      if (box != null) {
        result += box
      }
      if (result.size >= 4) return result
    }

    return result
  }

  /**
   * Deterministic triangle-wave DVD-style bouncing position inside [0.10..0.90] bounds.
   */
  fun computeBouncingPosition(timeMs: Long, speedX: Float = 0.14f, speedY: Float = 0.11f): Pair<Float, Float> {
    val tSec = timeMs.coerceAtLeast(0L) / 1000f
    fun triangleWave(phase: Float): Float {
      val p = phase % 2f
      val raw = if (p <= 1f) p else 2f - p
      return 0.12f + raw * 0.76f
    }
    val x = triangleWave(tSec * speedX + 0.15f)
    val y = triangleWave(tSec * speedY + 0.35f)
    return x to y
  }

  fun formatSmpteTimecode(timeMs: Long, fps: Int = 30): String {
    val safeMs = timeMs.coerceAtLeast(0L)
    val safeFps = fps.coerceIn(15, 60)
    val totalSec = safeMs / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    val frame = (((safeMs % 1000L) * safeFps) / 1000L).coerceIn(0L, safeFps - 1L)
    return String.format(Locale.ENGLISH, "%02d:%02d:%02d:%02d", h, m, s, frame)
  }
}

/**
 * Pure Kotlin Subtitle Editor, Auto-Break, Overlap Fixer, Karaoke word highlighter, and YouTube Chapters engine.
 */
object SubtitleEditorEngine {

  fun importFromSrtText(rawSrt: String): List<EditorSubtitleCue> {
    return SubtitleParserAndStudyEngine.parse(rawSrt).map { cue ->
      EditorSubtitleCue(
        id = UUID.randomUUID().toString(),
        startMs = cue.startMs,
        endMs = cue.endMs.coerceAtLeast(cue.startMs + 250L),
        text = cue.text,
      )
    }
  }

  fun exportToSrtText(cues: List<EditorSubtitleCue>): String {
    val sorted = cues.sortedBy { it.startMs }
    if (sorted.isEmpty()) return ""
    val sb = StringBuilder()
    sorted.forEachIndexed { index, cue ->
      sb.append(index + 1).append('\n')
      sb.append(formatSrtTime(cue.startMs))
        .append(" --> ")
        .append(formatSrtTime(cue.endMs.coerceAtLeast(cue.startMs + 200L)))
        .append('\n')
      sb.append(cue.text.trim()).append("\n\n")
    }
    return sb.toString().trimEnd() + "\n"
  }

  fun formatSrtTime(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val h = safe / 3_600_000L
    val m = (safe % 3_600_000L) / 60_000L
    val s = (safe % 60_000L) / 1000L
    val rem = safe % 1000L
    return String.format(Locale.ENGLISH, "%02d:%02d:%02d,%03d", h, m, s, rem)
  }

  /**
   * Resolves overlapping timestamps so every cue strictly ends before the next begins with at least [minGapMs].
   */
  fun fixOverlappingCues(
    cues: List<EditorSubtitleCue>,
    minGapMs: Long = 60L,
  ): List<EditorSubtitleCue> {
    if (cues.isEmpty()) return emptyList()
    val sorted = cues.sortedBy { it.startMs }.toMutableList()
    val fixed = mutableListOf<EditorSubtitleCue>()

    for (i in sorted.indices) {
      val current = sorted[i]
      val prevEnd = fixed.lastOrNull()?.endMs ?: 0L
      val adjustedStart =
        if (fixed.isNotEmpty() && current.startMs < prevEnd + minGapMs) {
          prevEnd + minGapMs
        } else {
          current.startMs.coerceAtLeast(0L)
        }
      val nextStart = sorted.getOrNull(i + 1)?.startMs
      val minDuration = 350L
      val maxAllowedEnd =
        if (nextStart != null && nextStart > adjustedStart + minDuration + minGapMs) {
          min(current.endMs, nextStart - minGapMs)
        } else {
          current.endMs
        }
      val finalEnd = max(adjustedStart + minDuration, maxAllowedEnd)
      fixed += current.copy(startMs = adjustedStart, endMs = finalEnd)
    }
    return fixed
  }

  /**
   * Splits overly long subtitle cues (> maxCharsPerLine * 2) into shorter sequential cues,
   * and wraps medium cues cleanly into 2 balanced lines at word boundaries.
   */
  fun autoBreakLongLines(
    cues: List<EditorSubtitleCue>,
    maxCharsPerLine: Int = 36,
  ): List<EditorSubtitleCue> {
    val limit = maxCharsPerLine.coerceIn(18, 60)
    val result = mutableListOf<EditorSubtitleCue>()

    for (cue in cues) {
      val words = cue.text.replace('\n', ' ').trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
      if (words.isEmpty()) continue
      val joined = words.joinToString(" ")
      if (joined.length <= limit) {
        result += cue.copy(text = joined)
        continue
      }

      if (joined.length <= limit * 2) {
        result += cue.copy(text = wrapIntoTwoBalancedLines(words, limit))
        continue
      }

      // Split into multiple timed sub-cues proportional to word character count
      val chunks = mutableListOf<String>()
      var currentChunk = StringBuilder()
      for (w in words) {
        if (currentChunk.isNotEmpty() && currentChunk.length + 1 + w.length > limit * 2) {
          chunks += wrapIntoTwoBalancedLines(currentChunk.toString().split(" "), limit)
          currentChunk = StringBuilder(w)
        } else {
          if (currentChunk.isNotEmpty()) currentChunk.append(' ')
          currentChunk.append(w)
        }
      }
      if (currentChunk.isNotEmpty()) {
        chunks += wrapIntoTwoBalancedLines(currentChunk.toString().split(" "), limit)
      }

      val totalSpan = (cue.endMs - cue.startMs).coerceAtLeast(chunks.size * 500L)
      val totalChars = chunks.sumOf { it.length }.coerceAtLeast(1)
      var cursor = cue.startMs
      chunks.forEachIndexed { idx, chunk ->
        val share =
          if (idx == chunks.lastIndex) (cue.startMs + totalSpan - cursor).coerceAtLeast(400L)
          else ((totalSpan * chunk.length) / totalChars).coerceAtLeast(450L)
        result +=
          EditorSubtitleCue(
            id = if (idx == 0) cue.id else UUID.randomUUID().toString(),
            startMs = cursor,
            endMs = cursor + share,
            text = chunk,
          )
        cursor += share + 40L
      }
    }
    return result
  }

  private fun wrapIntoTwoBalancedLines(words: List<String>, maxPerLine: Int): String {
    if (words.size <= 1) return words.firstOrNull().orEmpty()
    val full = words.joinToString(" ")
    if (full.length <= maxPerLine) return full
    val targetHalf = full.length / 2
    var bestSplitIdx = 1
    var bestDiff = Int.MAX_VALUE
    var accLen = 0
    for (i in 0 until words.lastIndex) {
      accLen += words[i].length + (if (i > 0) 1 else 0)
      val diff = abs(accLen - targetHalf)
      if (diff < bestDiff) {
        bestDiff = diff
        bestSplitIdx = i + 1
      }
    }
    val line1 = words.take(bestSplitIdx).joinToString(" ")
    val line2 = words.drop(bestSplitIdx).joinToString(" ")
    return "$line1\n$line2"
  }

  /**
   * Returns pair of (highlightedWordCount, wordsList) for Karaoke word-by-word highlight at [currentMs].
   */
  fun computeKaraokeProgress(cue: EditorSubtitleCue, currentMs: Long): Pair<Int, List<String>> {
    val words = cue.text.replace('\n', ' ').trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return 0 to emptyList()
    val dur = (cue.endMs - cue.startMs).coerceAtLeast(1L).toFloat()
    val frac = ((currentMs - cue.startMs).toFloat() / dur).coerceIn(0f, 1f)
    val highlightedCount = (frac * words.size).roundToInt().coerceIn(if (currentMs >= cue.startMs) 1 else 0, words.size)
    return highlightedCount to words
  }

  fun formatYouTubeChapters(chapters: List<VideoChapter>): String {
    if (chapters.isEmpty()) return ""
    return chapters
      .sortedBy { it.startMs }
      .joinToString("\n") { ch ->
        val safeSec = ch.startMs.coerceAtLeast(0L) / 1000L
        val h = safeSec / 3600L
        val m = (safeSec % 3600L) / 60L
        val s = safeSec % 60L
        val ts =
          if (h > 0) String.format(Locale.ENGLISH, "%d:%02d:%02d", h, m, s)
          else String.format(Locale.ENGLISH, "%02d:%02d", m, s)
        "$ts ${ch.title.trim().ifEmpty { "فصل" }}"
      }
  }
}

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
