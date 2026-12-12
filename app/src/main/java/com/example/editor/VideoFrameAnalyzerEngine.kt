package com.example.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.net.toUri
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class FrameLumaSample(
  val timeMs: Long,
  val luma: FloatArray,
)

data class SceneAndBlackAnalysisResult(
  val sceneCutTimestampsMs: List<Long>,
  val blackOrFrozenRangesMs: List<LongRangeDto>,
  val recommendedTrimStartMs: Long,
  val recommendedTrimEndMs: Long,
)

object VideoFrameAnalyzerEngine {

  private const val SAMPLE_W = 64
  private const val SAMPLE_H = 36

  fun analyzeSceneCutsAndBlackFrames(
    samples: List<FrameLumaSample>,
    totalDurationMs: Long,
    blackLumaThreshold: Float = 16f,
    frozenDiffThreshold: Float = 2.0f,
    sceneCutDiffThreshold: Float = 34f,
  ): SceneAndBlackAnalysisResult {
    if (samples.isEmpty()) {
      return SceneAndBlackAnalysisResult(emptyList(), emptyList(), 0L, totalDurationMs)
    }

    val sceneCuts = mutableListOf<Long>()
    val badMask = BooleanArray(samples.size)

    for (i in samples.indices) {
      val cur = samples[i]
      val meanLuma = cur.luma.average().toFloat()
      val prevDiff = if (i > 0) meanAbsDiff(samples[i - 1].luma, cur.luma) else 99f

      val isBlack = meanLuma < blackLumaThreshold
      val isFrozen = i > 0 && prevDiff < frozenDiffThreshold
      badMask[i] = isBlack || isFrozen

      if (i > 0 && !isBlack && prevDiff >= sceneCutDiffThreshold) {
        val lastCut = sceneCuts.lastOrNull() ?: -1000L
        if (cur.timeMs - lastCut >= 800L) {
          sceneCuts += cur.timeMs
        }
      }
    }

    val ranges = mutableListOf<LongRangeDto>()
    var runStartIdx = -1
    for (i in badMask.indices) {
      if (badMask[i] && runStartIdx < 0) {
        runStartIdx = i
      } else if (!badMask[i] && runStartIdx >= 0) {
        val startMs = samples[runStartIdx].timeMs
        val endMs = samples[i].timeMs
        if (endMs > startMs) ranges += LongRangeDto(startMs, endMs)
        runStartIdx = -1
      }
    }
    if (runStartIdx >= 0) {
      ranges += LongRangeDto(samples[runStartIdx].timeMs, totalDurationMs.coerceAtLeast(samples.last().timeMs))
    }

    var recStart = 0L
    var recEnd = totalDurationMs
    val firstGoodIdx = badMask.indexOfFirst { !it }
    val lastGoodIdx = badMask.indexOfLast { !it }
    if (firstGoodIdx > 0) recStart = samples[firstGoodIdx].timeMs
    if (lastGoodIdx in 0 until badMask.lastIndex) recEnd = samples[lastGoodIdx + 1].timeMs
    if (recEnd <= recStart + 300L) {
      recStart = 0L
      recEnd = totalDurationMs
    }

    return SceneAndBlackAnalysisResult(
      sceneCutTimestampsMs = sceneCuts,
      blackOrFrozenRangesMs = ranges,
      recommendedTrimStartMs = recStart,
      recommendedTrimEndMs = recEnd,
    )
  }

  fun detectBlackBarCrop(
    lumaFrames: List<FloatArray>,
    width: Int = SAMPLE_W,
    height: Int = SAMPLE_H,
    threshold: Float = 20f,
  ): NormalizedCropRect {
    if (lumaFrames.isEmpty() || width < 8 || height < 8) return NormalizedCropRect()

    val avgFrame = FloatArray(width * height)
    for (frame in lumaFrames) {
      if (frame.size != avgFrame.size) continue
      for (i in avgFrame.indices) avgFrame[i] += frame[i] / lumaFrames.size
    }

    fun rowBrightness(y: Int): Float {
      var sum = 0f
      val rowOffset = y * width
      for (x in 0 until width) sum += avgFrame[rowOffset + x]
      return sum / width
    }

    fun colBrightness(x: Int): Float {
      var sum = 0f
      for (y in 0 until height) sum += avgFrame[y * width + x]
      return sum / height
    }

    var topRow = 0
    while (topRow < height / 3 && rowBrightness(topRow) < threshold) topRow++

    var bottomRow = height - 1
    while (bottomRow > (height * 2) / 3 && rowBrightness(bottomRow) < threshold) bottomRow--

    var leftCol = 0
    while (leftCol < width / 3 && colBrightness(leftCol) < threshold) leftCol++

    var rightCol = width - 1
    while (rightCol > (width * 2) / 3 && colBrightness(rightCol) < threshold) rightCol--

    if (topRow == 0 && bottomRow == height - 1 && leftCol == 0 && rightCol == width - 1) {
      return NormalizedCropRect()
    }

    val leftNdc = (-1f + 2f * (leftCol.toFloat() / width.toFloat())).coerceIn(-1f, -0.1f)
    val rightNdc = (-1f + 2f * ((rightCol + 1).toFloat() / width.toFloat())).coerceIn(0.1f, 1f)
    val topFracFromTop = topRow.toFloat() / height.toFloat()
    val bottomFracFromTop = (bottomRow + 1).toFloat() / height.toFloat()
    val topNdc = (1f - 2f * topFracFromTop).coerceIn(0.1f, 1f)
    val bottomNdc = (1f - 2f * bottomFracFromTop).coerceIn(-1f, -0.1f)

    return NormalizedCropRect(
      left = leftNdc,
      right = rightNdc,
      bottom = bottomNdc,
      top = topNdc,
    )
  }

  fun estimateAndSmoothMotionPath(
    samples: List<FrameLumaSample>,
    width: Int = SAMPLE_W,
    height: Int = SAMPLE_H,
    strength: Float = 0.65f,
  ): List<MotionSampleDto> {
    if (samples.size < 3) return emptyList()
    val n = samples.size
    val rawX = FloatArray(n)
    val rawY = FloatArray(n)

    val marginX = 6
    val marginY = 4
    val searchR = 4

    for (i in 1 until n) {
      val prev = samples[i - 1].luma
      val cur = samples[i].luma
      var bestDx = 0
      var bestDy = 0
      var bestSad = Float.MAX_VALUE

      for (dy in -searchR..searchR) {
        for (dx in -searchR..searchR) {
          var sad = 0f
          var count = 0
          for (y in marginY until (height - marginY) step 2) {
            val py = y + dy
            if (py !in 0 until height) continue
            for (x in marginX until (width - marginX) step 2) {
              val px = x + dx
              if (px !in 0 until width) continue
              sad += abs(cur[y * width + x] - prev[py * width + px])
              count++
            }
          }
          val avgSad = if (count > 0) sad / count else Float.MAX_VALUE
          if (avgSad < bestSad) {
            bestSad = avgSad
            bestDx = dx
            bestDy = dy
          }
        }
      }
      rawX[i] = rawX[i - 1] + bestDx.toFloat()
      rawY[i] = rawY[i - 1] + bestDy.toFloat()
    }

    val radius = 4
    val smoothX = FloatArray(n)
    val smoothY = FloatArray(n)
    for (i in 0 until n) {
      var wSum = 0f
      var xSum = 0f
      var ySum = 0f
      for (k in -radius..radius) {
        val j = (i + k).coerceIn(0, n - 1)
        val w = exp(-(k * k) / 6f)
        wSum += w
        xSum += rawX[j] * w
        ySum += rawY[j] * w
      }
      smoothX[i] = xSum / wSum
      smoothY[i] = ySum / wSum
    }

    val clampedStrength = strength.coerceIn(0.15f, 1.0f)
    return samples.indices.map { i ->
      val corrPxX = ((smoothX[i] - rawX[i]) * clampedStrength)
      val corrPxY = ((smoothY[i] - rawY[i]) * clampedStrength)
      MotionSampleDto(
        timeMs = samples[i].timeMs,
        dxNorm = (corrPxX / width.toFloat()).coerceIn(-0.085f, 0.085f),
        dyNorm = (corrPxY / height.toFloat()).coerceIn(-0.085f, 0.085f),
      )
    }
  }

  private fun meanAbsDiff(a: FloatArray, b: FloatArray): Float {
    val len = minOf(a.size, b.size)
    if (len == 0) return 0f
    var sum = 0f
    for (i in 0 until len) sum += abs(a[i] - b[i])
    return sum / len
  }

  private fun bitmapToLuma(bitmap: Bitmap): FloatArray {
    val scaled =
      if (bitmap.width == SAMPLE_W && bitmap.height == SAMPLE_H) bitmap
      else Bitmap.createScaledBitmap(bitmap, SAMPLE_W, SAMPLE_H, true)
    val pixels = IntArray(SAMPLE_W * SAMPLE_H)
    scaled.getPixels(pixels, 0, SAMPLE_W, 0, 0, SAMPLE_W, SAMPLE_H)
    if (scaled !== bitmap) scaled.recycle()
    return FloatArray(pixels.size) { idx ->
      val c = pixels[idx]
      0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
    }
  }

  suspend fun analyzeVideoClip(
    context: Context,
    clip: TimelineClip,
    sampleCount: Int = 28,
  ): Pair<SceneAndBlackAnalysisResult, NormalizedCropRect> =
    withContext(Dispatchers.IO) {
      val retriever = MediaMetadataRetriever()
      val samples = mutableListOf<FrameLumaSample>()
      try {
        retriever.setDataSource(context, clip.activePlaybackUri.toUri())
        val durMs = clip.sourceDurationMs.coerceAtLeast(1000L)
        val count = sampleCount.coerceIn(8, 48)
        val step = durMs / count
        for (i in 0 until count) {
          val tMs = (i * step).coerceIn(0L, durMs)
          val bmp =
            retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
              ?: continue
          samples += FrameLumaSample(timeMs = tMs, luma = bitmapToLuma(bmp))
          bmp.recycle()
        }
      } catch (_: Exception) {
      } finally {
        runCatching { retriever.release() }
      }
      val sceneRes = analyzeSceneCutsAndBlackFrames(samples, clip.sourceDurationMs)
      val crop = detectBlackBarCrop(samples.map { it.luma })
      sceneRes to crop
    }

  suspend fun analyzeClipMotionOffsets(
    context: Context,
    clip: TimelineClip,
    strength: Float,
  ): List<MotionSampleDto> =
    withContext(Dispatchers.IO) {
      val retriever = MediaMetadataRetriever()
      val samples = mutableListOf<FrameLumaSample>()
      try {
        retriever.setDataSource(context, clip.activePlaybackUri.toUri())
        val startMs = clip.trimStartMs
        val spanMs = (clip.trimEndMs - clip.trimStartMs).coerceAtLeast(500L)
        val count = ((spanMs / 250L).toInt()).coerceIn(8, 42)
        for (i in 0 until count) {
          val tMs = startMs + ((spanMs * i.toDouble()) / count).roundToLong()
          val bmp =
            retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
              ?: continue
          samples += FrameLumaSample(timeMs = tMs - startMs, luma = bitmapToLuma(bmp))
          bmp.recycle()
        }
      } catch (_: Exception) {
      } finally {
        runCatching { retriever.release() }
      }
      estimateAndSmoothMotionPath(samples, strength = strength)
    }

  suspend fun extractTimelineThumbnails(
    context: Context,
    uriString: String,
    startMs: Long,
    endMs: Long,
    count: Int = 6,
  ): List<Bitmap> =
    withContext(Dispatchers.IO) {
      val safeCount = count.coerceIn(1, 10)
      val cacheKey =
        com.example.domain.util.PerformanceAndMemoryManager.buildTimelineStripKey(
          uriString = uriString,
          startMs = startMs,
          endMs = endMs,
          count = safeCount,
        )
      com.example.domain.util.PerformanceAndMemoryManager.getCachedTimelineStrip(cacheKey)?.let { cached ->
        return@withContext cached
      }

      val result = mutableListOf<Bitmap>()
      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(context, uriString.toUri())
        val span = (endMs - startMs).coerceAtLeast(300L)
        for (i in 0 until safeCount) {
          val tMs = startMs + ((span * i.toDouble()) / safeCount).roundToLong()
          val raw =
            retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
              ?: continue
          val thumb = Bitmap.createScaledBitmap(raw, 96, 54, true)
          if (thumb !== raw) raw.recycle()
          result += thumb
        }
      } catch (_: Exception) {
      } finally {
        runCatching { retriever.release() }
      }
      if (result.isNotEmpty()) {
        com.example.domain.util.PerformanceAndMemoryManager.putCachedTimelineStrip(cacheKey, result)
      }
      result
    }

  suspend fun captureFreezeFrameToCache(
    context: Context,
    uriString: String,
    sourcePositionMs: Long,
  ): String? =
    withContext(Dispatchers.IO) {
      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(context, uriString.toUri())
        val bmp =
          retriever.getFrameAtTime(
            sourcePositionMs.coerceAtLeast(0L) * 1000L,
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
          ) ?: return@withContext null
        val dir = File(context.cacheDir, "freeze_frames").apply { mkdirs() }
        val file = File(dir, "freeze_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 95, out) }
        bmp.recycle()
        Uri.fromFile(file).toString()
      } catch (_: Exception) {
        null
      } finally {
        runCatching { retriever.release() }
      }
    }
}
