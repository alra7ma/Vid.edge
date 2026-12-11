package com.example.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ParsedCubeLut(
  val title: String,
  val size: Int,
  val cubeRgbInts: Array<Array<IntArray>>,
)

data class BuiltInLutPreset(
  val id: String,
  val nameAr: String,
  val subtitleAr: String,
)

/**
 * Pure color science & GPU data preparation engine:
 * - Adobe .cube 3D LUT parser & built-in cinematic 3D LUT generators
 * - Reinhard (2001) l-alpha-beta statistical color matching
 * - White Balance Eyedropper Auto-Neutralize
 * - Live RGB Histogram & Luma Waveform Monitor + Clipped/Crushed IRE stats
 */
object ColorLabEngine {

  val builtInLutPresets: List<BuiltInLutPreset> =
    listOf(
      BuiltInLutPreset("teal_orange", "تيل آند أورنج", "سينمائي هوليوود"),
      BuiltInLutPreset("warm_kodak", "كوداك دافئ", "ألوان أفلام كلاسيكية"),
      BuiltInLutPreset("noir_mood", "نوار درامي", "تباين عميق وتبريد"),
      BuiltInLutPreset("cyber_neon", "سايبر نيون", "مظهر ليلي مشبع"),
    )

  private fun packArgb(r: Int, g: Int, b: Int): Int =
    (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

  fun buildBuiltInCubeArray(lutId: String, size: Int = 17): Array<Array<IntArray>> {
    val n = size.coerceIn(8, 33)
    return Array(n) { rIdx ->
      Array(n) { gIdx ->
        IntArray(n) { bIdx ->
          val r = rIdx.toFloat() / (n - 1).toFloat()
          val g = gIdx.toFloat() / (n - 1).toFloat()
          val b = bIdx.toFloat() / (n - 1).toFloat()
          val luma = 0.299f * r + 0.587f * g + 0.114f * b

          var or = r
          var og = g
          var ob = b
          when (lutId) {
            "teal_orange" -> {
              val shadowW = (1f - luma).pow(1.4f)
              val highW = luma.pow(1.2f)
              or = r + highW * 0.13f - shadowW * 0.08f
              og = g + shadowW * 0.05f + highW * 0.03f
              ob = b + shadowW * 0.14f - highW * 0.11f
            }
            "warm_kodak" -> {
              or = r.pow(0.92f) * 1.06f
              og = g.pow(0.98f) * 1.01f
              ob = b.pow(1.10f) * 0.90f
            }
            "noir_mood" -> {
              val sat = 0.35f
              val cLuma = ((luma - 0.5f) * 1.30f + 0.5f).coerceIn(0f, 1f)
              or = cLuma + (r - luma) * sat - 0.02f
              og = cLuma + (g - luma) * sat
              ob = cLuma + (b - luma) * sat + 0.04f
            }
            "cyber_neon" -> {
              or = r + (r - luma) * 0.25f + (1f - luma) * 0.05f
              og = g * 0.94f + luma * 0.04f
              ob = b + (1f - luma) * 0.16f + (b - luma) * 0.2f
            }
          }
          packArgb(
            (or.coerceIn(0f, 1f) * 255f).roundToInt(),
            (og.coerceIn(0f, 1f) * 255f).roundToInt(),
            (ob.coerceIn(0f, 1f) * 255f).roundToInt(),
          )
        }
      }
    }
  }

  /**
   * Parses Adobe .cube 3D LUT text (LUT_3D_SIZE N with R-fastest loop ordering).
   */
  fun parseCubeLut(rawText: String): ParsedCubeLut? {
    var title = "ملف LUT مخصص"
    var size = 0
    val domainMin = floatArrayOf(0f, 0f, 0f)
    val domainMax = floatArrayOf(1f, 1f, 1f)
    val triplets = mutableListOf<Int>()

    for (rawLine in rawText.lineSequence()) {
      val line = rawLine.substringBefore('#').trim()
      if (line.isEmpty()) continue
      when {
        line.startsWith("TITLE", ignoreCase = true) -> {
          title = line.substringAfter("TITLE", "").trim().trim('"').ifEmpty { title }
        }
        line.startsWith("LUT_3D_SIZE", ignoreCase = true) -> {
          size = line.substringAfter("LUT_3D_SIZE", "").trim().toIntOrNull() ?: 0
        }
        line.startsWith("DOMAIN_MIN", ignoreCase = true) -> {
          val parts = line.split(Regex("\\s+")).drop(1).mapNotNull { it.toFloatOrNull() }
          if (parts.size >= 3) {
            domainMin[0] = parts[0]; domainMin[1] = parts[1]; domainMin[2] = parts[2]
          }
        }
        line.startsWith("DOMAIN_MAX", ignoreCase = true) -> {
          val parts = line.split(Regex("\\s+")).drop(1).mapNotNull { it.toFloatOrNull() }
          if (parts.size >= 3) {
            domainMax[0] = parts[0]; domainMax[1] = parts[1]; domainMax[2] = parts[2]
          }
        }
        line[0].isDigit() || line[0] == '-' || line[0] == '.' -> {
          val parts = line.split(Regex("\\s+"))
          if (parts.size >= 3) {
            val rf = parts[0].toFloatOrNull()
            val gf = parts[1].toFloatOrNull()
            val bf = parts[2].toFloatOrNull()
            if (rf != null && gf != null && bf != null) {
              val rn = ((rf - domainMin[0]) / (domainMax[0] - domainMin[0]).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
              val gn = ((gf - domainMin[1]) / (domainMax[1] - domainMin[1]).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
              val bn = ((bf - domainMin[2]) / (domainMax[2] - domainMin[2]).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
              triplets +=
                packArgb(
                  (rn * 255f).roundToInt(),
                  (gn * 255f).roundToInt(),
                  (bn * 255f).roundToInt(),
                )
            }
          }
        }
      }
    }

    if (size !in 2..65) return null
    val expected = size * size * size
    if (triplets.size < expected) return null

    // .cube specification: R varies fastest, then G, then B -> index = r + size * g + size * size * b
    val cube =
      Array(size) { r ->
        Array(size) { g ->
          IntArray(size) { b ->
            triplets[r + size * g + size * size * b]
          }
        }
      }
    return ParsedCubeLut(title = title, size = size, cubeRgbInts = cube)
  }

  /**
   * Computes statistical Reinhard Color Match (l-alpha-beta mean & std matching) between source pixels
   * and a reference image's pixels, yielding ColorGradingConfig parameters for GPU execution.
   */
  fun computeReinhardColorMatch(
    sourceRgbPixels: IntArray,
    refRgbPixels: IntArray,
    baseConfig: ColorGradingConfig = ColorGradingConfig(),
  ): ColorGradingConfig {
    if (sourceRgbPixels.isEmpty() || refRgbPixels.isEmpty()) return baseConfig

    val srcStats = computeLabStats(sourceRgbPixels)
    val refStats = computeLabStats(refRgbPixels)

    val lRatio = (refStats.stdL / srcStats.stdL.coerceAtLeast(0.04f)).coerceIn(0.65f, 1.55f)
    val lShift = ((refStats.meanL - srcStats.meanL) * 0.45f).coerceIn(-0.30f, 0.30f)

    // alpha controls yellow-blue (warmth/temp), beta controls red-green (tint)
    val tempShift = ((refStats.meanAlpha - srcStats.meanAlpha) * 1.15f).coerceIn(-0.75f, 0.75f)
    val tintShift = ((refStats.meanBeta - srcStats.meanBeta) * 1.15f).coerceIn(-0.65f, 0.65f)
    val satScale =
      (((refStats.stdAlpha + refStats.stdBeta) / (srcStats.stdAlpha + srcStats.stdBeta).coerceAtLeast(0.05f)))
        .coerceIn(0.65f, 1.55f)

    val gainR = (1f + tempShift * 0.16f + tintShift * 0.08f).coerceIn(0.65f, 1.45f)
    val gainG = (1f - tintShift * 0.12f).coerceIn(0.65f, 1.45f)
    val gainB = (1f - tempShift * 0.16f + tintShift * 0.08f).coerceIn(0.65f, 1.45f)

    return baseConfig.copy(
      brightness = lShift,
      contrast = lRatio,
      saturation = satScale,
      temperature = tempShift,
      tint = tintShift,
      wbGainR = gainR,
      wbGainG = gainG,
      wbGainB = gainB,
    )
  }

  private data class LabStats(
    val meanL: Float,
    val stdL: Float,
    val meanAlpha: Float,
    val stdAlpha: Float,
    val meanBeta: Float,
    val stdBeta: Float,
  )

  private fun computeLabStats(pixels: IntArray): LabStats {
    val n = pixels.size.coerceAtLeast(1)
    val lArr = FloatArray(n)
    val aArr = FloatArray(n)
    val bArr = FloatArray(n)
    var sumL = 0f
    var sumA = 0f
    var sumB = 0f

    for (i in 0 until n) {
      val c = pixels[i]
      val r = ((c ushr 16) and 0xFF) / 255f
      val g = ((c ushr 8) and 0xFF) / 255f
      val b = (c and 0xFF) / 255f
      // Approximate l-alpha-beta decorrelated space
      val l = 0.299f * r + 0.587f * g + 0.114f * b
      val alpha = (r + g) * 0.5f - b // +warm / -cool
      val beta = r - g // +magenta/red / -green
      lArr[i] = l; aArr[i] = alpha; bArr[i] = beta
      sumL += l; sumA += alpha; sumB += beta
    }
    val mL = sumL / n
    val mA = sumA / n
    val mB = sumB / n

    var vL = 0f
    var vA = 0f
    var vB = 0f
    for (i in 0 until n) {
      val dL = lArr[i] - mL
      val dA = aArr[i] - mA
      val dB = bArr[i] - mB
      vL += dL * dL
      vA += dA * dA
      vB += dB * dB
    }
    return LabStats(
      meanL = mL,
      stdL = sqrt(vL / n),
      meanAlpha = mA,
      stdAlpha = sqrt(vA / n),
      meanBeta = mB,
      stdBeta = sqrt(vB / n),
    )
  }

  /**
   * White Balance Eyedropper Auto-Neutralize from an RGB sample pixel:
   * computes neutral gray multipliers so sampled cast becomes neutral gray.
   */
  fun computeWhiteBalanceFromPixel(
    rgbColor: Int,
    baseConfig: ColorGradingConfig = ColorGradingConfig(),
  ): ColorGradingConfig {
    val r = (((rgbColor ushr 16) and 0xFF) / 255f).coerceAtLeast(0.06f)
    val g = (((rgbColor ushr 8) and 0xFF) / 255f).coerceAtLeast(0.06f)
    val b = ((rgbColor and 0xFF) / 255f).coerceAtLeast(0.06f)
    val avg = (r + g + b) / 3f

    val gainR = (avg / r).coerceIn(0.55f, 1.75f)
    val gainG = (avg / g).coerceIn(0.55f, 1.75f)
    val gainB = (avg / b).coerceIn(0.55f, 1.75f)

    // Normalize center around 1.0
    val meanGain = (gainR + gainG + gainB) / 3f
    return baseConfig.copy(
      wbGainR = (gainR / meanGain).coerceIn(0.55f, 1.75f),
      wbGainG = (gainG / meanGain).coerceIn(0.55f, 1.75f),
      wbGainB = (gainB / meanGain).coerceIn(0.55f, 1.75f),
    )
  }

  /**
   * Computes live Video Scopes (32-bin RGB & Luma Histogram + 48x16 Luma Waveform Monitor + Broadcast Safe IRE alerts).
   */
  fun analyzeScopesFromPixels(pixels: IntArray, width: Int, height: Int): VideoScopeData {
    if (pixels.isEmpty() || width <= 0 || height <= 0) return VideoScopeData()
    val rBins = IntArray(32)
    val gBins = IntArray(32)
    val bBins = IntArray(32)
    val yBins = IntArray(32)
    val wCols = 48
    val wRows = 16
    val waveCounts = IntArray(wCols * wRows)

    var clippedCount = 0
    var crushedCount = 0
    val total = width * height

    for (py in 0 until height) {
      val rowOffset = py * width
      for (px in 0 until width) {
        val c = pixels[rowOffset + px]
        val r = (c ushr 16) and 0xFF
        val g = (c ushr 8) and 0xFF
        val b = c and 0xFF
        val y = ((0.299f * r + 0.587f * g + 0.114f * b).roundToInt()).coerceIn(0, 255)

        rBins[(r * 31) / 255]++
        gBins[(g * 31) / 255]++
        bBins[(b * 31) / 255]++
        yBins[(y * 31) / 255]++

        if (y >= 240) clippedCount++
        if (y <= 14) crushedCount++

        val col = ((px * wCols) / width).coerceIn(0, wCols - 1)
        val row = (wRows - 1 - ((y * (wRows - 1)) / 255)).coerceIn(0, wRows - 1)
        waveCounts[row * wCols + col]++
      }
    }

    val maxBin =
      maxOf(
        rBins.maxOrNull() ?: 1,
        gBins.maxOrNull() ?: 1,
        bBins.maxOrNull() ?: 1,
        yBins.maxOrNull() ?: 1,
        1,
      ).toFloat()
    val maxWave = (waveCounts.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()

    return VideoScopeData(
      lumaBins = FloatArray(32) { yBins[it] / maxBin },
      redBins = FloatArray(32) { rBins[it] / maxBin },
      greenBins = FloatArray(32) { gBins[it] / maxBin },
      blueBins = FloatArray(32) { bBins[it] / maxBin },
      waveformCols = wCols,
      waveformRows = wRows,
      waveformGrid = FloatArray(wCols * wRows) { (waveCounts[it] / maxWave).pow(0.55f) },
      clippedHighlightPercent = (clippedCount * 100f) / total.toFloat(),
      crushedShadowPercent = (crushedCount * 100f) / total.toFloat(),
    )
  }

  fun analyzeScopesFromBitmap(bitmap: Bitmap): VideoScopeData {
    val scaled =
      if (bitmap.width <= 160 && bitmap.height <= 90) bitmap
      else Bitmap.createScaledBitmap(bitmap, 160, 90, true)
    val pixels = IntArray(scaled.width * scaled.height)
    scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
    val res = analyzeScopesFromPixels(pixels, scaled.width, scaled.height)
    if (scaled !== bitmap) scaled.recycle()
    return res
  }

  suspend fun loadBitmapSampleFromUri(context: Context, uri: Uri, maxDim: Int = 256): Bitmap? =
    withContext(Dispatchers.IO) {
      runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        val maxSide = max(opts.outWidth, opts.outHeight)
        while (maxSide / sample > maxDim * 2) sample *= 2
        val decOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decOpts) }
      }.getOrNull()
    }
}
