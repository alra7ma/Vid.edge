package com.example.editor.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Biquad IIR filter primitives plus spectrum, waveform, clipping, and ITU-R BS.1770 LUFS analysis
 * helpers backing [AudioDspEngine].
 */
internal object AudioDspBiquadAndAnalysis {

  data class BiquadCoeffs(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double,
  )

  fun applyBiquadCopy(input: FloatArray, c: BiquadCoeffs): FloatArray {
    val out = FloatArray(input.size)
    var x1 = 0.0
    var x2 = 0.0
    var y1 = 0.0
    var y2 = 0.0
    for (i in input.indices) {
      val x0 = input[i].toDouble()
      val y0 = c.b0 * x0 + c.b1 * x1 + c.b2 * x2 - c.a1 * y1 - c.a2 * y2
      x2 = x1
      x1 = x0
      y2 = y1
      y1 = y0
      out[i] = y0.toFloat()
    }
    return out
  }

  fun notchBiquad(sr: Float, freq: Float, q: Float): BiquadCoeffs {
    val w0 = 2.0 * PI * (freq / sr).coerceIn(0.0005f, 0.45f)
    val alpha = kotlin.math.sin(w0) / (2.0 * q.coerceAtLeast(0.5f))
    val cosW0 = kotlin.math.cos(w0)
    val a0 = 1.0 + alpha
    return BiquadCoeffs(
      b0 = 1.0 / a0,
      b1 = (-2.0 * cosW0) / a0,
      b2 = 1.0 / a0,
      a1 = (-2.0 * cosW0) / a0,
      a2 = (1.0 - alpha) / a0,
    )
  }

  fun bandPassBiquad(sr: Float, centerFreq: Float, q: Float): BiquadCoeffs {
    val w0 = 2.0 * PI * (centerFreq / sr).coerceIn(0.001f, 0.45f)
    val alpha = kotlin.math.sin(w0) / (2.0 * q.coerceAtLeast(0.2f))
    val cosW0 = kotlin.math.cos(w0)
    val a0 = 1.0 + alpha
    return BiquadCoeffs(
      b0 = alpha / a0,
      b1 = 0.0,
      b2 = -alpha / a0,
      a1 = (-2.0 * cosW0) / a0,
      a2 = (1.0 - alpha) / a0,
    )
  }

  fun highPassBiquad(sr: Float, freq: Float, q: Float): BiquadCoeffs {
    val w0 = 2.0 * PI * (freq / sr).coerceIn(0.0002f, 0.45f)
    val alpha = kotlin.math.sin(w0) / (2.0 * q.coerceAtLeast(0.2f))
    val cosW0 = kotlin.math.cos(w0)
    val a0 = 1.0 + alpha
    return BiquadCoeffs(
      b0 = ((1.0 + cosW0) / 2.0) / a0,
      b1 = (-(1.0 + cosW0)) / a0,
      b2 = ((1.0 + cosW0) / 2.0) / a0,
      a1 = (-2.0 * cosW0) / a0,
      a2 = (1.0 - alpha) / a0,
    )
  }

  fun highShelfBiquad(sr: Float, freq: Float, q: Float, gainDb: Float): BiquadCoeffs {
    val a = 10.0.pow(gainDb / 40.0)
    val w0 = 2.0 * PI * (freq / sr).coerceIn(0.001f, 0.45f)
    val cosW0 = kotlin.math.cos(w0)
    val sinW0 = kotlin.math.sin(w0)
    val alpha = sinW0 / (2.0 * q)
    val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
    val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
    return BiquadCoeffs(
      b0 = (a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0,
      b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)) / a0,
      b2 = (a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0,
      a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW0)) / a0,
      a2 = ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0,
    )
  }

  fun peakingBiquad(sr: Float, freq: Float, q: Float, gainDb: Float): BiquadCoeffs {
    val a = 10.0.pow(gainDb / 40.0)
    val w0 = 2.0 * PI * (freq / sr).coerceIn(0.0005f, 0.45f)
    val alpha = kotlin.math.sin(w0) / (2.0 * q.coerceAtLeast(0.2f))
    val cosW0 = kotlin.math.cos(w0)
    val a0 = 1.0 + alpha / a
    return BiquadCoeffs(
      b0 = (1.0 + alpha * a) / a0,
      b1 = (-2.0 * cosW0) / a0,
      b2 = (1.0 - alpha * a) / a0,
      a1 = (-2.0 * cosW0) / a0,
      a2 = (1.0 - alpha / a) / a0,
    )
  }

  fun hypot(a: Float, b: Float): Float = sqrt(a * a + b * b)

  fun compute32BandSpectrum(samples: FloatArray, sampleRate: Int, fftSize: Int = 1024): List<Float> {
    if (samples.isEmpty()) return List(32) { 0f }
    val n = fftSize.takeHighestOneBit().coerceIn(256, 4096)
    val re = FloatArray(n)
    val im = FloatArray(n)
    val copyLen = min(samples.size, n)
    for (i in 0 until copyLen) {
      val hann = (0.5f * (1f - kotlin.math.cos(2f * PI.toFloat() * i / (copyLen - 1).coerceAtLeast(1))))
      re[i] = samples[i] * hann
    }
    AudioDspEngine.fft(re, im, inverse = false)

    val half = n / 2
    val magnitudes = FloatArray(half)
    for (k in 0 until half) {
      magnitudes[k] = hypot(re[k], im[k]) / (n * 0.25f)
    }

    val nyquist = (sampleRate / 2f).coerceAtLeast(4000f)
    val minFreq = 30f
    val maxFreq = min(nyquist, 18000f)
    val bands = MutableList(32) { 0f }

    for (b in 0 until 32) {
      val f0 = minFreq * (maxFreq / minFreq).pow(b / 32f)
      val f1 = minFreq * (maxFreq / minFreq).pow((b + 1) / 32f)
      val bin0 = ((f0 * n) / sampleRate).toInt().coerceIn(1, half - 1)
      val bin1 = ((f1 * n) / sampleRate).toInt().coerceIn(bin0, half - 1)
      var peak = 0f
      for (k in bin0..bin1) {
        if (magnitudes[k] > peak) peak = magnitudes[k]
      }
      val db = 20f * log10(peak + 1e-5f)
      bands[b] = ((db + 64f) / 64f).coerceIn(0f, 1f)
    }
    return bands
  }

  fun computeEnergyWaveform(buffer: StereoPcmBuffer, pointsCount: Int = 96): List<Float> {
    val total = buffer.frameCount
    if (total == 0) return List(pointsCount) { 0f }
    val step = max(1, total / pointsCount)
    val result = ArrayList<Float>(pointsCount)
    var i = 0
    while (i < total && result.size < pointsCount) {
      val end = min(total, i + step)
      var sumSq = 0.0
      var count = 0
      for (idx in i until end) {
        val m = 0.5f * (buffer.left[idx] + buffer.right[idx])
        sumSq += m * m
        count++
      }
      val rms = if (count > 0) sqrt(sumSq / count).toFloat() else 0f
      result += rms.coerceIn(0f, 1f)
      i += step
    }
    while (result.size < pointsCount) result += 0f
    return result
  }

  fun detectClipping(buffer: StereoPcmBuffer, thresholdLinear: Float = 0.995f): Pair<Int, List<Long>> {
    var count = 0
    val moments = mutableListOf<Long>()
    var lastMomentMs = -500L
    val n = buffer.frameCount
    for (i in 0 until n) {
      if (abs(buffer.left[i]) >= thresholdLinear || abs(buffer.right[i]) >= thresholdLinear) {
        count++
        val ms = (i * 1000L) / buffer.sampleRate.coerceAtLeast(8000)
        if (ms - lastMomentMs >= 250L && moments.size < 40) {
          moments += ms
          lastMomentMs = ms
        }
      }
    }
    return count to moments
  }

  fun measureIntegratedLufs(buffer: StereoPcmBuffer): Float {
    val n = buffer.frameCount
    if (n == 0) return -70f
    val sr = buffer.sampleRate.coerceAtLeast(8000).toFloat()

    val shelfL = applyBiquadCopy(buffer.left, highShelfBiquad(sr, 1681f, 0.707f, 4.0f))
    val shelfR = applyBiquadCopy(buffer.right, highShelfBiquad(sr, 1681f, 0.707f, 4.0f))
    val kL = applyBiquadCopy(shelfL, highPassBiquad(sr, 38f, 0.5f))
    val kR = applyBiquadCopy(shelfR, highPassBiquad(sr, 38f, 0.5f))

    val blockSize = (0.4f * sr).toInt().coerceAtLeast(256)
    val hopSize = (0.1f * sr).toInt().coerceAtLeast(128)
    val blockLoudness = mutableListOf<Double>()

    var start = 0
    while (start + blockSize <= n) {
      var sumL = 0.0
      var sumR = 0.0
      for (i in start until start + blockSize) {
        sumL += kL[i] * kL[i]
        sumR += kR[i] * kR[i]
      }
      val meanSq = (sumL + sumR) / blockSize
      if (meanSq > 1e-10) {
        val lufs = -0.691 + 10.0 * log10(meanSq)
        if (lufs > -70.0) blockLoudness += meanSq
      }
      start += hopSize
    }

    if (blockLoudness.isEmpty()) {
      var sum = 0.0
      for (i in 0 until n) sum += kL[i] * kL[i] + kR[i] * kR[i]
      val mean = sum / n.coerceAtLeast(1)
      return if (mean > 1e-10) (-0.691 + 10.0 * log10(mean)).toFloat().coerceIn(-70f, 0f) else -70f
    }

    val avgAbs = blockLoudness.average()
    val absLufs = -0.691 + 10.0 * log10(avgAbs)
    val relThreshLinear = 10.0.pow((absLufs - 10.0 + 0.691) / 10.0)
    val gated = blockLoudness.filter { it >= relThreshLinear }
    val finalMean = if (gated.isNotEmpty()) gated.average() else avgAbs
    return (-0.691 + 10.0 * log10(finalMean.coerceAtLeast(1e-10))).toFloat().coerceIn(-70f, 0f)
  }

  fun analyzeBuffer(buffer: StereoPcmBuffer): AudioAnalysisReport {
    val n = buffer.frameCount
    if (n == 0) return AudioAnalysisReport(sampleRate = buffer.sampleRate)
    var peak = 0f
    var sumSq = 0.0
    for (i in 0 until n) {
      val aL = abs(buffer.left[i])
      val aR = abs(buffer.right[i])
      if (aL > peak) peak = aL
      if (aR > peak) peak = aR
      sumSq += buffer.left[i] * buffer.left[i] + buffer.right[i] * buffer.right[i]
    }
    val rms = sqrt(sumSq / (2.0 * n)).toFloat()
    val peakDb = 20f * log10(peak + 1e-6f)
    val rmsDb = 20f * log10(rms + 1e-6f)
    val (clips, clipMoments) = detectClipping(buffer)
    val lufs = measureIntegratedLufs(buffer)
    val midStart = max(0, (n / 2) - 512)
    val slice = FloatArray(min(1024, n - midStart)) { idx ->
      0.5f * (buffer.left[midStart + idx] + buffer.right[midStart + idx])
    }
    val spec = compute32BandSpectrum(slice, buffer.sampleRate)
    val wave = computeEnergyWaveform(buffer, 96)
    val silentCount = AudioDspSpectralAndStretch.detectSilentRanges(buffer, -38f, 450).size
    return AudioAnalysisReport(
      sampleRate = buffer.sampleRate,
      durationMs = buffer.durationMs,
      peakDbfs = peakDb.coerceIn(-96f, 0f),
      rmsDbfs = rmsDb.coerceIn(-96f, 0f),
      integratedLufs = lufs,
      clippedSampleCount = clips,
      clippedMomentsMs = clipMoments,
      spectrum32Bands = spec,
      energyWaveform = wave,
      silentRangesCount = silentCount,
    )
  }
}
