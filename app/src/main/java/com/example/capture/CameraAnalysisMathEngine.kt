package com.example.capture

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure Kotlin real-time camera & audio analysis algorithms for Phase (10/14):
 * - Live Luma Histogram (24 bins)
 * - Overexposure Zebra Mask detection (luma >= 235)
 * - Sobel 3x3 Edge Focus Peaking & Sharpness Score
 * - Frame-to-frame Motion Delta detection (Motion-Triggered Auto-Record)
 * - Acoustic Voice Activity (Voice-Activated Auto-Scroll) & Clap Impulse detection (Clap-to-Record)
 * - Horizon Roll Angle calculation from accelerometer vector
 */
object CameraAnalysisMathEngine {

  data class LumaFrameAnalysis(
    val snapshot: CameraTelemetrySnapshot,
    val downsampled64x48: ByteArray,
  )

  fun analyzeLumaPlane(
    yPlane: ByteArray,
    width: Int,
    height: Int,
    rowStride: Int = width,
    previousDownsampled: ByteArray? = null,
    enableZebra: Boolean = true,
    enableFocusPeaking: Boolean = true,
  ): LumaFrameAnalysis {
    if (width <= 4 || height <= 4 || yPlane.isEmpty()) {
      return LumaFrameAnalysis(CameraTelemetrySnapshot(), ByteArray(0))
    }

    val gw = 48
    val gh = 36
    val grid = ByteArray(gw * gh)
    val hist = IntArray(24)
    val zebraPoints = mutableListOf<Pair<Float, Float>>()
    var overexposedCount = 0

    for (gy in 0 until gh) {
      val sy = ((gy * height) / gh).coerceIn(0, height - 1)
      val rowOffset = sy * rowStride
      for (gx in 0 until gw) {
        val sx = ((gx * width) / gw).coerceIn(0, width - 1)
        val idx = (rowOffset + sx).coerceIn(0, yPlane.lastIndex)
        val luma = yPlane[idx].toInt() and 0xFF
        grid[gy * gw + gx] = luma.toByte()

        val bin = ((luma * 24) / 256).coerceIn(0, 23)
        hist[bin]++

        if (luma >= 235) {
          overexposedCount++
          if (enableZebra && zebraPoints.size < 260) {
            zebraPoints += ((gx + 0.5f) / gw) to ((gy + 0.5f) / gh)
          }
        }
      }
    }

    // Focus Peaking via 3x3 Sobel edge operator on the 48x36 luma grid
    val peakingPoints = mutableListOf<Pair<Float, Float>>()
    var sobelSum = 0L
    var sobelCount = 0
    for (gy in 1 until gh - 1) {
      for (gx in 1 until gw - 1) {
        fun p(dx: Int, dy: Int): Int = grid[(gy + dy) * gw + (gx + dx)].toInt() and 0xFF
        val gxVal = -p(-1, -1) + p(1, -1) - 2 * p(-1, 0) + 2 * p(1, 0) - p(-1, 1) + p(1, 1)
        val gyVal = -p(-1, -1) - 2 * p(0, -1) - p(1, -1) + p(-1, 1) + 2 * p(0, 1) + p(1, 1)
        val mag = abs(gxVal) + abs(gyVal)
        sobelSum += mag
        sobelCount++
        if (enableFocusPeaking && mag >= 165 && peakingPoints.size < 280) {
          peakingPoints += ((gx + 0.5f) / gw) to ((gy + 0.5f) / gh)
        }
      }
    }

    val motionDeltaPercent =
      if (previousDownsampled != null && previousDownsampled.size == grid.size) {
        var diffSum = 0L
        for (i in grid.indices) {
          diffSum += abs((grid[i].toInt() and 0xFF) - (previousDownsampled[i].toInt() and 0xFF))
        }
        ((diffSum.toFloat() / grid.size.toFloat()) / 255f) * 100f
      } else {
        0f
      }

    val maxBin = (hist.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
    val normHist = hist.map { (it / maxBin).coerceIn(0f, 1f) }
    val totalSamples = (gw * gh).toFloat()
    val avgSobel = if (sobelCount > 0) sobelSum.toFloat() / sobelCount else 0f
    val sharpness = ((avgSobel / 90f) * 100f).toInt().coerceIn(0, 100)

    return LumaFrameAnalysis(
      snapshot =
        CameraTelemetrySnapshot(
          lumaHistogram = normHist,
          overexposedPercent = (overexposedCount * 100f) / totalSamples,
          focusSharpnessPercent = sharpness,
          motionDeltaPercent = motionDeltaPercent,
          zebraCellsNormalized = zebraPoints,
          focusPeakingNormalized = peakingPoints,
        ),
      downsampled64x48 = grid,
    )
  }

  data class AcousticTriggerResult(
    val rmsNormalized: Float,
    val peakNormalized: Float,
    val crestFactor: Float,
    val isVoiceSpeaking: Boolean,
    val isClapDetected: Boolean,
  )

  fun detectAcousticClapAndVoice(pcm: ShortArray): AcousticTriggerResult {
    if (pcm.isEmpty()) return AcousticTriggerResult(0f, 0f, 0f, false, false)
    var sumSq = 0.0
    var maxAbs = 0
    for (s in pcm) {
      val a = abs(s.toInt())
      if (a > maxAbs) maxAbs = a
      val norm = s / 32768.0
      sumSq += norm * norm
    }
    val rms = sqrt(sumSq / pcm.size).toFloat()
    val peak = (maxAbs / 32768f).coerceIn(0f, 1f)
    val crest = if (rms > 1e-4f) peak / rms else 0f

    val speaking = rms >= 0.028f
    val clap = peak >= 0.42f && crest >= 4.0f
    return AcousticTriggerResult(
      rmsNormalized = rms,
      peakNormalized = peak,
      crestFactor = crest,
      isVoiceSpeaking = speaking,
      isClapDetected = clap,
    )
  }

  /**
   * Computes horizon roll tilt in degrees (-90 .. +90) from gravity/accelerometer X and Y axes.
   * 0 degrees = perfectly level portrait/landscape depending on natural holding orientation.
   */
  fun computeHorizonRollDegrees(ax: Float, ay: Float, landscapeMode: Boolean = false): Float {
    val rad =
      if (landscapeMode) atan2(ay.toDouble(), ax.toDouble())
      else atan2(ax.toDouble(), ay.toDouble())
    var deg = Math.toDegrees(rad).toFloat()
    if (deg > 90f) deg -= 180f
    if (deg < -90f) deg += 180f
    return deg.coerceIn(-90f, 90f)
  }
}
