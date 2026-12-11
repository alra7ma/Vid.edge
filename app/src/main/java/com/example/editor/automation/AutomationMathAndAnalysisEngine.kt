package com.example.editor.automation

import com.example.editor.VideoChapter
import com.example.editor.audio.StereoPcmBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Pure Kotlin algorithmic engines for Phase (8/14):
 * - Audio Beat Sync Peak Detection (energy onset flux + adaptive peak picking + BPM estimation)
 * - Smart Video Compression Bitrate & Target File Size Planner
 * - Text-to-Video Arabic/English Script Segmenter & Duration Synchronizer
 * - Multi-Mode Video Splitter Boundary Planner (30s/60s, Size MB, Count, Duration, Chapters)
 */
object AutomationMathAndAnalysisEngine {

  // ---------------------------------------------------------------------------
  // 1. AUDIO BEAT SYNC DETECTION & SLIDE TIMING ALIGNMENT
  // ---------------------------------------------------------------------------

  fun detectAudioBeatPeaks(
    buffer: StereoPcmBuffer,
    minGapMs: Long = 380L,
  ): BeatSyncAnalysis {
    if (buffer.frameCount < 512) {
      return BeatSyncAnalysis(estimatedBpm = 120, beatTimestampsMs = emptyList(), durationMs = buffer.durationMs)
    }

    val sr = buffer.sampleRate.coerceAtLeast(8000)
    val hopSamples = max(256, (sr * 0.025).roundToInt()) // 25ms hop
    val frameCount = buffer.frameCount
    val energies = ArrayList<Float>((frameCount / hopSamples) + 1)

    var idx = 0
    while (idx + hopSamples <= frameCount) {
      var sumSq = 0.0
      for (i in idx until idx + hopSamples) {
        val mono = 0.5f * (buffer.left[i] + buffer.right[i])
        sumSq += mono * mono
      }
      energies += sqrt(sumSq / hopSamples).toFloat()
      idx += hopSamples
    }

    if (energies.size < 4) {
      return BeatSyncAnalysis(estimatedBpm = 120, beatTimestampsMs = emptyList(), durationMs = buffer.durationMs)
    }

    // Half-wave rectified spectral/energy flux (positive onset energy changes)
    val flux = FloatArray(energies.size)
    for (i in 1 until energies.size) {
      flux[i] = max(0f, energies[i] - energies[i - 1])
    }

    // Adaptive local mean + peak picking
    val window = 12
    val minGapFrames = max(2, ((minGapMs / 1000.0) * sr / hopSamples).roundToInt())
    val beatsMs = mutableListOf<Long>()
    val strengths = mutableListOf<Float>()
    var lastPeakIdx = -minGapFrames

    val maxFlux = flux.maxOrNull()?.coerceAtLeast(1e-5f) ?: 1e-5f

    for (i in 1 until flux.lastIndex) {
      val wStart = max(0, i - window)
      val wEnd = min(flux.lastIndex, i + window)
      var localSum = 0f
      for (k in wStart..wEnd) localSum += flux[k]
      val localMean = localSum / (wEnd - wStart + 1)
      val threshold = localMean * 1.48f + maxFlux * 0.08f

      val isLocalMax = flux[i] >= flux[i - 1] && flux[i] >= flux[i + 1]
      if (isLocalMax && flux[i] > threshold && (i - lastPeakIdx) >= minGapFrames) {
        val timeMs = ((i.toLong() * hopSamples * 1000L) / sr)
        beatsMs += timeMs
        strengths += (flux[i] / maxFlux).coerceIn(0f, 1f)
        lastPeakIdx = i
      }
    }

    val estimatedBpm =
      if (beatsMs.size >= 3) {
        val intervals =
          (1 until beatsMs.size)
            .map { (beatsMs[it] - beatsMs[it - 1]).coerceIn(250L, 2000L) }
            .sorted()
        val medianIntervalMs = intervals[intervals.size / 2].coerceAtLeast(250L)
        (60_000.0 / medianIntervalMs).roundToInt().coerceIn(55, 200)
      } else {
        120
      }

    return BeatSyncAnalysis(
      estimatedBpm = estimatedBpm,
      beatTimestampsMs = beatsMs,
      peakStrengths = strengths,
      durationMs = buffer.durationMs,
    )
  }

  /**
   * Aligns slide durations to detected musical beat peaks (snapping cuts to strong beats).
   */
  fun computeBeatSyncedSlideDurations(
    slideCount: Int,
    beatsMs: List<Long>,
    fallbackSlideMs: Long = 2000L,
    minSlideMs: Long = 850L,
    maxSlideMs: Long = 4500L,
  ): List<Long> {
    if (slideCount <= 0) return emptyList()
    if (beatsMs.size < 2) return List(slideCount) { fallbackSlideMs.coerceIn(minSlideMs, maxSlideMs) }

    // Group beats so each slide spans roughly around fallbackSlideMs
    val cutPoints = mutableListOf(0L)
    var cursor = 0L
    for (s in 0 until slideCount) {
      val desiredEnd = cursor + fallbackSlideMs
      val candidate =
        beatsMs
          .filter { it >= cursor + minSlideMs && it <= cursor + maxSlideMs }
          .minByOrNull { kotlin.math.abs(it - desiredEnd) }
      val nextPoint = candidate ?: desiredEnd
      cutPoints += nextPoint
      cursor = nextPoint
    }

    return (0 until slideCount).map { i ->
      (cutPoints[i + 1] - cutPoints[i]).coerceIn(minSlideMs, maxSlideMs)
    }
  }

  // ---------------------------------------------------------------------------
  // 2. SMART COMPRESSION & TARGET FILE SIZE (MB) BITRATE PLANNER
  // ---------------------------------------------------------------------------

  fun calculateCompressionPlan(
    durationMs: Long,
    sourceWidth: Int,
    sourceHeight: Int,
    sourceSizeBytes: Long,
    config: CompressionConfig,
  ): CompressionPlan {
    val durSec = (durationMs.coerceAtLeast(1000L) / 1000.0)
    val hevcFactor = if (config.codec == VideoCodecChoice.HEVC) 0.56 else 1.0
    val audioBps = (config.audioBitrateKbps.coerceIn(48, 320)) * 1000

    var targetHeight = config.targetHeightPx.coerceIn(240, 2160)
    val srcH = sourceHeight.coerceAtLeast(240)
    if (targetHeight > srcH) targetHeight = srcH

    var videoBps: Int
    var warning: String? = null

    val targetMb = config.targetFileSizeMb
    if (targetMb != null && targetMb > 0.2) {
      // Reserve 3% container overhead + audio track bytes
      val usableTotalBits = targetMb * 1024.0 * 1024.0 * 8.0 * 0.965
      val totalBps = (usableTotalBits / durSec).roundToInt()
      val rawVideoBps = totalBps - audioBps

      if (rawVideoBps < 140_000) {
        warning = "الحجم المستهدف صغير جداً مقارنة بمدة الفيديو؛ تم تفعيل الحد الأدنى المقروء للبت."
      }
      videoBps = rawVideoBps.coerceIn(140_000, 35_000_000)

      // Automatically step down resolution if bits/pixel budget is tight
      val effectiveEquivBps = (videoBps / hevcFactor).roundToInt()
      targetHeight =
        when {
          effectiveEquivBps < 450_000 -> min(targetHeight, 360)
          effectiveEquivBps < 950_000 -> min(targetHeight, 480)
          effectiveEquivBps < 2_100_000 -> min(targetHeight, 720)
          else -> targetHeight
        }
    } else {
      val baseVideoBps = config.videoBitrateKbps.coerceIn(200, 50_000) * 1000
      // When switching H.264 preset to HEVC without manual size override, HEVC achieves equivalent quality at ~55% bitrate
      videoBps =
        if (config.preset != CompressionPlatformPreset.CUSTOM && config.codec == VideoCodecChoice.HEVC && config.preset.codec == VideoCodecChoice.H264) {
          (baseVideoBps * 0.55).roundToInt().coerceAtLeast(280_000)
        } else {
          baseVideoBps
        }
    }

    val estBytes = (((videoBps + audioBps) / 8.0) * durSec * 1.03).roundToLong().coerceAtLeast(16_384L)
    val savingPct =
      if (sourceSizeBytes > 0L) {
        (((sourceSizeBytes - estBytes).toDouble() / sourceSizeBytes.toDouble()) * 100.0).roundToInt().coerceIn(-50, 96)
      } else {
        if (config.codec == VideoCodecChoice.HEVC) 48 else 28
      }

    // Keep height even
    val evenHeight = (targetHeight and 0xFFFE).coerceAtLeast(240)

    return CompressionPlan(
      effectiveHeightPx = evenHeight,
      videoBitrateBps = videoBps,
      audioBitrateBps = audioBps,
      estimatedSizeBytes = estBytes,
      estimatedSavingPercent = savingPct,
      warningMessage = warning,
    )
  }

  // ---------------------------------------------------------------------------
  // 3. TEXT-TO-VIDEO ARTICLE / SCRIPT SEGMENTATION
  // ---------------------------------------------------------------------------

  fun segmentArticleIntoSlides(
    rawScript: String,
    speechRate: Float = 1.0f,
    maxWordsPerSlide: Int = 11,
  ): List<TextSlideItem> {
    val cleaned = rawScript.replace(Regex("\\s+"), " ").trim()
    if (cleaned.isEmpty()) return emptyList()

    val sentences =
      cleaned
        .split(Regex("""(?<=[.!؟?\n،؛])\s+"""))
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    val chunks = mutableListOf<String>()
    for (sentence in sentences) {
      val words = sentence.split(" ").filter { it.isNotBlank() }
      if (words.size <= maxWordsPerSlide) {
        chunks += sentence
      } else {
        var i = 0
        while (i < words.size) {
          val end = min(words.size, i + maxWordsPerSlide)
          chunks += words.subList(i, end).joinToString(" ")
          i = end
        }
      }
    }

    val rate = speechRate.coerceIn(0.6f, 1.8f)
    return chunks.mapIndexed { idx, txt ->
      val wc = txt.split(" ").count { it.isNotBlank() }.coerceAtLeast(1)
      // Approximate Arabic/English speaking speed ~2.3 words/sec + 450ms visual pause
      val estMs = (((wc / (2.3f * rate)) * 1000f) + 500f).roundToLong().coerceIn(1600L, 8500L)
      TextSlideItem(index = idx + 1, text = txt, durationMs = estMs)
    }
  }

  // ---------------------------------------------------------------------------
  // 4. MULTI-MODE VIDEO SPLITTER PLANNER
  // ---------------------------------------------------------------------------

  fun planSplitSegments(
    totalDurationMs: Long,
    totalFileBytes: Long,
    mode: VideoSplitMode,
    paramValue: Int,
    chapters: List<VideoChapter> = emptyList(),
  ): List<VideoSplitSegment> {
    val safeDur = totalDurationMs.coerceAtLeast(1000L)
    return when (mode) {
      VideoSplitMode.STATUS_30S -> buildFixedDurationSegments(safeDur, 30_000L, "حالة")
      VideoSplitMode.STATUS_60S -> buildFixedDurationSegments(safeDur, 60_000L, "ريلز")
      VideoSplitMode.BY_DURATION_SEC -> {
        val segMs = paramValue.coerceIn(3, 3600) * 1000L
        buildFixedDurationSegments(safeDur, segMs, "جزء")
      }
      VideoSplitMode.BY_COUNT -> {
        val count = paramValue.coerceIn(2, 50)
        val step = (safeDur / count).coerceAtLeast(500L)
        (0 until count).map { i ->
          val s = i * step
          val e = if (i == count - 1) safeDur else min(safeDur, (i + 1) * step)
          VideoSplitSegment(index = i + 1, label = "جزء ${i + 1}/$count", startMs = s, endMs = e)
        }.filter { it.endMs > it.startMs + 250L }
      }
      VideoSplitMode.BY_SIZE_MB -> {
        val targetBytes = paramValue.coerceIn(1, 2000).toLong() * 1024L * 1024L
        if (totalFileBytes <= targetBytes || totalFileBytes <= 0L) {
          listOf(VideoSplitSegment(1, "الملف الكامل", 0L, safeDur))
        } else {
          val bytesPerMs = totalFileBytes.toDouble() / safeDur.toDouble()
          val segMs = (targetBytes.toDouble() / bytesPerMs.coerceAtLeast(1.0)).roundToLong().coerceAtLeast(2000L)
          buildFixedDurationSegments(safeDur, segMs, "حجم_${paramValue}MB")
        }
      }
      VideoSplitMode.BY_CHAPTERS -> {
        val sorted = chapters.sortedBy { it.startMs }
        if (sorted.isEmpty()) {
          listOf(VideoSplitSegment(1, "الفصل 1", 0L, safeDur))
        } else {
          sorted.mapIndexed { idx, ch ->
            val s = ch.startMs.coerceIn(0L, safeDur - 300L)
            val e =
              sorted.getOrNull(idx + 1)?.startMs?.coerceIn(s + 300L, safeDur)
                ?: safeDur
            VideoSplitSegment(
              index = idx + 1,
              label = ch.title.ifBlank { "فصل ${idx + 1}" },
              startMs = s,
              endMs = e,
            )
          }.filter { it.endMs > it.startMs + 250L }
        }
      }
    }
  }

  private fun buildFixedDurationSegments(
    totalDurationMs: Long,
    segmentMs: Long,
    prefix: String,
  ): List<VideoSplitSegment> {
    val result = mutableListOf<VideoSplitSegment>()
    var cursor = 0L
    var idx = 1
    while (cursor < totalDurationMs) {
      val end = min(totalDurationMs, cursor + segmentMs)
      if (end - cursor >= 400L || result.isEmpty()) {
        result += VideoSplitSegment(index = idx, label = "${prefix}_$idx", startMs = cursor, endMs = end)
        idx++
      }
      cursor = end
    }
    return result
  }
}
