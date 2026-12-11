package com.example.editor.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin DSP engine for Phase 7/14 ("هندسة الصوت الكاملة والإنتاج الإبداعي"):
 * - Radix-2 Cooley-Tukey FFT & IFFT
 * - 32-Band Real-Time Spectrum Analyzer & Energy Waveform Chart
 * - Clipping Detector (0 dBFS) & ITU-R BS.1770 K-Weighted LUFS Loudness Meter + Normalizer
 * - Spectral Noise Subtraction (FFT)
 * - 50Hz / 60Hz Electrical Hum IIR Notch Biquad Filter (+ harmonics)
 * - De-Esser (5kHz-8kHz band-limited dynamic suppressor)
 * - De-Click / De-Pop (impulse transient spike detector & cubic/linear repair)
 * - Auto Silence Remover / Jump-Cut (PCM RMS) & 200ms Equal-Power Crossfade Merger
 * - Mid-Side Stereo Processing (Karaoke L-R vocal removal, Center Vocal Boost, Stereo Width)
 * - WSOLA Time-Stretching (pitch-preserving speed) & Duration-Preserving Pitch Shifter
 * - 5-Band Peaking EQ, Compressor & Limiter, Podcast Mastering Chain, Auto Audio Ducking
 * - Mono-to-Dual-Mono Repair, Fade In/Out, Acoustic Space Presets, Vocal Doubler, 8D Spatial Audio
 */
object AudioDspEngine {

  private const val MIN_EPS = 1e-9f

  // ---------------------------------------------------------------------------
  // 1. RADIX-2 FFT / IFFT + 32-BAND SPECTRUM + ENERGY + CLIPPING + LUFS
  // ---------------------------------------------------------------------------

  fun fft(real: FloatArray, imag: FloatArray, inverse: Boolean = false) {
    val n = real.size
    require(n > 0 && (n and (n - 1)) == 0) { "FFT size must be power of two" }

    var j = 0
    for (i in 1 until n) {
      var bit = n shr 1
      while ((j and bit) != 0) {
        j = j xor bit
        bit = bit shr 1
      }
      j = j xor bit
      if (i < j) {
        val tr = real[i]
        real[i] = real[j]
        real[j] = tr
        val ti = imag[i]
        imag[i] = imag[j]
        imag[j] = ti
      }
    }

    val sign = if (inverse) 1.0 else -1.0
    var len = 2
    while (len <= n) {
      val ang = sign * (2.0 * PI / len)
      val wLenCos = cos(ang)
      val wLenSin = sin(ang)
      var i = 0
      while (i < n) {
        var wCos = 1.0
        var wSin = 0.0
        val half = len shr 1
        for (k in 0 until half) {
          val uR = real[i + k].toDouble()
          val uI = imag[i + k].toDouble()
          val idx = i + k + half
          val vR = real[idx] * wCos - imag[idx] * wSin
          val vI = real[idx] * wSin + imag[idx] * wCos
          real[i + k] = (uR + vR).toFloat()
          imag[i + k] = (uI + vI).toFloat()
          real[idx] = (uR - vR).toFloat()
          imag[idx] = (uI - vI).toFloat()
          val nextCos = wCos * wLenCos - wSin * wLenSin
          wSin = wCos * wLenSin + wSin * wLenCos
          wCos = nextCos
        }
        i += len
      }
      len = len shl 1
    }

    if (inverse) {
      val invN = 1f / n.toFloat()
      for (i in 0 until n) {
        real[i] *= invN
        imag[i] *= invN
      }
    }
  }

  /**
   * Computes a normalized 32-band logarithmic frequency spectrum (20 Hz .. Nyquist) in [0f..1f].
   */
  fun compute32BandSpectrum(samples: FloatArray, sampleRate: Int, fftSize: Int = 1024): List<Float> {
    if (samples.isEmpty()) return List(32) { 0f }
    val n = fftSize.takeHighestOneBit().coerceIn(256, 4096)
    val re = FloatArray(n)
    val im = FloatArray(n)
    val copyLen = min(samples.size, n)
    for (i in 0 until copyLen) {
      val hann = (0.5f * (1f - cos(2f * PI.toFloat() * i / (copyLen - 1).coerceAtLeast(1))))
      re[i] = samples[i] * hann
    }
    fft(re, im, inverse = false)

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

  /**
   * ITU-R BS.1770 K-Weighted integrated LUFS calculation.
   * Stage 1: High-shelf (+4 dB @ ~1500Hz); Stage 2: High-pass RLB (~38Hz).
   */
  fun measureIntegratedLufs(buffer: StereoPcmBuffer): Float {
    val n = buffer.frameCount
    if (n == 0) return -70f
    val sr = buffer.sampleRate.coerceAtLeast(8000).toFloat()

    // Stage 1 pre-filter (high shelf +4dB above 1681 Hz)
    val shelfL = applyBiquadCopy(buffer.left, highShelfBiquad(sr, 1681f, 0.707f, 4.0f))
    val shelfR = applyBiquadCopy(buffer.right, highShelfBiquad(sr, 1681f, 0.707f, 4.0f))
    // Stage 2 RLB high-pass (38 Hz)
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
    val silentCount = detectSilentRanges(buffer, -38f, 450).size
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

  // ---------------------------------------------------------------------------
  // 2. CLEANUP & JUMP-CUT: HUM NOTCH, SPECTRAL NOISE, SILENCE REMOVER, DE-ESSER, DE-CLICK
  // ---------------------------------------------------------------------------

  fun applyHumNotchFilter(buffer: StereoPcmBuffer, mode: HumNotchMode): StereoPcmBuffer {
    if (mode == HumNotchMode.OFF) return buffer
    val sr = buffer.sampleRate.toFloat()
    var l = buffer.left.copyOf()
    var r = buffer.right.copyOf()

    val freqs =
      when (mode) {
        HumNotchMode.OFF -> emptyList()
        HumNotchMode.NOTCH_50HZ -> listOf(50f, 100f)
        HumNotchMode.NOTCH_60HZ -> listOf(60f, 120f)
        HumNotchMode.BOTH_50_60 -> listOf(50f, 60f, 100f, 120f)
      }
    for (f in freqs) {
      val c = notchBiquad(sr, f, q = 14f)
      l = applyBiquadCopy(l, c)
      r = applyBiquadCopy(r, c)
    }
    return StereoPcmBuffer(l, r, buffer.sampleRate)
  }

  /**
   * FFT Overlap-Add Spectral Noise Subtraction.
   * Estimates noise magnitude floor from the lowest-energy 20% STFT frames, then subtracts
   * alpha * noiseProfile with spectral floor beta to avoid musical noise artifacts.
   */
  fun applySpectralNoiseSubtraction(buffer: StereoPcmBuffer, strength: Float): StereoPcmBuffer {
    val s = strength.coerceIn(0f, 1f)
    if (s <= 0.01f || buffer.frameCount < 512) return buffer
    val fftSize = 512
    val hop = fftSize / 2
    val outL = spectralSubtractChannel(buffer.left, fftSize, hop, s)
    val outR = spectralSubtractChannel(buffer.right, fftSize, hop, s)
    return StereoPcmBuffer(outL, outR, buffer.sampleRate)
  }

  private fun spectralSubtractChannel(input: FloatArray, fftSize: Int, hop: Int, strength: Float): FloatArray {
    val n = input.size
    val half = fftSize / 2 + 1
    val window = FloatArray(fftSize) { i ->
      sqrt(0.5f * (1f - cos(2f * PI.toFloat() * i / fftSize))).coerceAtLeast(0f)
    }

    val frameMags = mutableListOf<Pair<Float, FloatArray>>()
    var pos = 0
    val re = FloatArray(fftSize)
    val im = FloatArray(fftSize)
    while (pos < n) {
      for (i in 0 until fftSize) {
        val sample = if (pos + i < n) input[pos + i] else 0f
        re[i] = sample * window[i]
        im[i] = 0f
      }
      fft(re, im, inverse = false)
      val mag = FloatArray(half)
      var energy = 0f
      for (k in 0 until half) {
        val m = hypot(re[k], im[k])
        mag[k] = m
        energy += m * m
      }
      frameMags += energy to mag
      pos += hop
    }

    if (frameMags.isEmpty()) return input.copyOf()
    val sorted = frameMags.sortedBy { it.first }
    val quietCount = max(1, (sorted.size * 0.2f).roundToInt())
    val noiseProfile = FloatArray(half)
    for (q in 0 until quietCount) {
      val mag = sorted[q].second
      for (k in 0 until half) {
        noiseProfile[k] += mag[k] / quietCount
      }
    }

    val alpha = 1.0f + strength * 2.2f
    val floorGain = 0.08f + (1f - strength) * 0.25f
    val out = FloatArray(n)
    pos = 0
    while (pos < n) {
      for (i in 0 until fftSize) {
        val sample = if (pos + i < n) input[pos + i] else 0f
        re[i] = sample * window[i]
        im[i] = 0f
      }
      fft(re, im, inverse = false)

      for (k in 0 until half) {
        val mag = hypot(re[k], im[k])
        if (mag > MIN_EPS) {
          val cleaned = max(mag - alpha * noiseProfile[k], floorGain * mag)
          val ratio = cleaned / mag
          re[k] *= ratio
          im[k] *= ratio
          if (k in 1 until fftSize / 2) {
            val sym = fftSize - k
            re[sym] *= ratio
            im[sym] *= ratio
          }
        }
      }

      fft(re, im, inverse = true)
      for (i in 0 until fftSize) {
        val idx = pos + i
        if (idx < n) {
          out[idx] += re[i] * window[i]
        }
      }
      pos += hop
    }
    return out
  }

  /**
   * 5kHz - 8kHz De-Esser: detects high-frequency sibilance energy via bandpass filter
   * and selectively attenuates the sibilant band when exceeding threshold.
   */
  fun applyDeEsser(buffer: StereoPcmBuffer, amount: Float): StereoPcmBuffer {
    val amt = amount.coerceIn(0f, 1f)
    if (amt <= 0.01f) return buffer
    val sr = buffer.sampleRate.toFloat()
    val bpCoeff = bandPassBiquad(sr, centerFreq = 6500f, q = 1.6f)
    val outL = deEssChannel(buffer.left, bpCoeff, amt, sr)
    val outR = deEssChannel(buffer.right, bpCoeff, amt, sr)
    return StereoPcmBuffer(outL, outR, buffer.sampleRate)
  }

  private fun deEssChannel(input: FloatArray, bpCoeff: BiquadCoeffs, amount: Float, sr: Float): FloatArray {
    val sibBand = applyBiquadCopy(input, bpCoeff)
    val out = FloatArray(input.size)
    val thresh = 0.03f * (1.25f - amount * 0.75f)
    var env = 0f
    val atk = 1f - kotlin.math.exp(-1f / (0.002f * sr))
    val rel = 1f - kotlin.math.exp(-1f / (0.045f * sr))
    for (i in input.indices) {
      val s = sibBand[i]
      val a = abs(s)
      env += (if (a > env) atk else rel) * (a - env)
      val reduction =
        if (env > thresh) {
          val over = (env - thresh) / env.coerceAtLeast(MIN_EPS)
          (1f - over * amount * 0.85f).coerceIn(0.18f, 1f)
        } else {
          1f
        }
      // Subtract attenuated difference of sibilance band
      out[i] = input[i] - s * (1f - reduction)
    }
    return out
  }

  /**
   * De-Click / De-Pop: repairs impulsive spikes where a sample deviates sharply from its local median.
   */
  fun applyDeClick(buffer: StereoPcmBuffer, amount: Float): StereoPcmBuffer {
    val amt = amount.coerceIn(0f, 1f)
    if (amt <= 0.01f || buffer.frameCount < 8) return buffer
    val threshold = 0.35f - amt * 0.25f
    return StereoPcmBuffer(
      left = deClickChannel(buffer.left, threshold),
      right = deClickChannel(buffer.right, threshold),
      sampleRate = buffer.sampleRate,
    )
  }

  private fun deClickChannel(input: FloatArray, deltaThreshold: Float): FloatArray {
    val out = input.copyOf()
    for (i in 2 until input.size - 2) {
      val neighborAvg = 0.25f * (input[i - 2] + input[i - 1] + input[i + 1] + input[i + 2])
      val localSpread =
        0.5f * (abs(input[i - 1] - input[i + 1]) + abs(input[i - 2] - input[i + 2]))
      val dev = abs(input[i] - neighborAvg)
      if (dev > deltaThreshold && dev > localSpread * 4.5f) {
        out[i] = 0.5f * (input[i - 1] + input[i + 1])
      }
    }
    return out
  }

  fun detectSilentRanges(
    buffer: StereoPcmBuffer,
    thresholdDb: Float = -38f,
    minSilenceMs: Int = 450,
  ): List<IntRange> {
    val n = buffer.frameCount
    if (n == 0) return emptyList()
    val sr = buffer.sampleRate.coerceAtLeast(8000)
    val win = (sr * 0.02f).toInt().coerceAtLeast(64)
    val minFrames = ((minSilenceMs / 1000f) * sr).toInt().coerceAtLeast(win)
    val threshLinear = 10f.pow(thresholdDb / 20f)

    val silentRanges = mutableListOf<IntRange>()
    var runStart = -1
    var i = 0
    while (i < n) {
      val end = min(n, i + win)
      var peak = 0f
      for (k in i until end) {
        val m = max(abs(buffer.left[k]), abs(buffer.right[k]))
        if (m > peak) peak = m
      }
      if (peak < threshLinear) {
        if (runStart < 0) runStart = i
      } else {
        if (runStart >= 0 && (i - runStart) >= minFrames) {
          silentRanges += runStart until i
        }
        runStart = -1
      }
      i += win
    }
    if (runStart >= 0 && (n - runStart) >= minFrames) {
      silentRanges += runStart until n
    }
    return silentRanges
  }

  fun removeSilenceJumpCut(
    buffer: StereoPcmBuffer,
    thresholdDb: Float = -38f,
    minSilenceMs: Int = 450,
    keepPadMs: Int = 45,
  ): Pair<StereoPcmBuffer, Int> {
    val ranges = detectSilentRanges(buffer, thresholdDb, minSilenceMs)
    if (ranges.isEmpty()) return buffer to 0
    val padFrames = ((keepPadMs / 1000f) * buffer.sampleRate).toInt().coerceAtLeast(32)
    val keepSpans = mutableListOf<IntRange>()
    var cursor = 0
    for (r in ranges) {
      val keepEnd = min(buffer.frameCount, r.first + padFrames)
      if (keepEnd > cursor) {
        keepSpans += cursor until keepEnd
      }
      cursor = max(keepEnd, r.last + 1 - padFrames)
    }
    if (cursor < buffer.frameCount) {
      keepSpans += cursor until buffer.frameCount
    }
    if (keepSpans.isEmpty()) return buffer to 0

    val xfadeFrames = min((0.012f * buffer.sampleRate).toInt(), 256)
    val totalLen = keepSpans.sumOf { it.last - it.first + 1 }
    val outL = FloatArray(totalLen)
    val outR = FloatArray(totalLen)
    var writePos = 0
    for (span in keepSpans) {
      val len = span.last - span.first + 1
      for (j in 0 until len) {
        var fade = 1f
        if (j < xfadeFrames) fade = min(fade, j.toFloat() / xfadeFrames.coerceAtLeast(1))
        if (j >= len - xfadeFrames) fade = min(fade, (len - 1 - j).toFloat() / xfadeFrames.coerceAtLeast(1))
        outL[writePos + j] = buffer.left[span.first + j] * fade
        outR[writePos + j] = buffer.right[span.first + j] * fade
      }
      writePos += len
    }
    return StereoPcmBuffer(outL, outR, buffer.sampleRate) to ranges.size
  }

  /**
   * Merges multiple clips sequentially with an automatic smooth 200ms equal-power audio crossfade.
   */
  fun mergeWithCrossfade(
    clips: List<StereoPcmBuffer>,
    crossfadeMs: Int = 200,
  ): StereoPcmBuffer {
    if (clips.isEmpty()) return StereoPcmBuffer(FloatArray(0), FloatArray(0), 44100)
    if (clips.size == 1) return clips.first().copy()
    val sr = clips.first().sampleRate
    val xfadeFrames = ((crossfadeMs.coerceIn(0, 2000) / 1000.0) * sr).toInt()

    var accL = clips.first().left.copyOf()
    var accR = clips.first().right.copyOf()

    for (idx in 1 until clips.size) {
      val next = clips[idx]
      val overlap = min(xfadeFrames, min(accL.size / 2, next.frameCount / 2)).coerceAtLeast(0)
      val outLen = accL.size + next.frameCount - overlap
      val newL = FloatArray(outLen)
      val newR = FloatArray(outLen)

      val prefixEnd = accL.size - overlap
      accL.copyInto(newL, 0, 0, prefixEnd)
      accR.copyInto(newR, 0, 0, prefixEnd)

      for (k in 0 until overlap) {
        val t = (k + 0.5f) / overlap.coerceAtLeast(1)
        val gainA = cos(t * (PI * 0.5)).toFloat()
        val gainB = sin(t * (PI * 0.5)).toFloat()
        newL[prefixEnd + k] = accL[prefixEnd + k] * gainA + next.left[k] * gainB
        newR[prefixEnd + k] = accR[prefixEnd + k] * gainA + next.right[k] * gainB
      }

      if (next.frameCount > overlap) {
        next.left.copyInto(newL, accL.size, overlap, next.frameCount)
        next.right.copyInto(newR, accR.size, overlap, next.frameCount)
      }
      accL = newL
      accR = newR
    }
    return StereoPcmBuffer(accL, accR, sr)
  }

  // ---------------------------------------------------------------------------
  // 3. STEREO MID-SIDE, MONO REPAIR, WSOLA TIME-STRETCH, PITCH SHIFT
  // ---------------------------------------------------------------------------

  fun applyMonoRepair(buffer: StereoPcmBuffer, mode: MonoRepairMode): StereoPcmBuffer {
    if (mode == MonoRepairMode.NONE) return buffer
    val n = buffer.frameCount
    val l = FloatArray(n)
    val r = FloatArray(n)
    when (mode) {
      MonoRepairMode.NONE -> return buffer
      MonoRepairMode.LEFT_TO_BOTH -> {
        for (i in 0 until n) {
          l[i] = buffer.left[i]
          r[i] = buffer.left[i]
        }
      }
      MonoRepairMode.RIGHT_TO_BOTH -> {
        for (i in 0 until n) {
          l[i] = buffer.right[i]
          r[i] = buffer.right[i]
        }
      }
      MonoRepairMode.SUM_TO_DUAL_MONO -> {
        for (i in 0 until n) {
          val m = 0.5f * (buffer.left[i] + buffer.right[i])
          l[i] = m
          r[i] = m
        }
      }
    }
    return StereoPcmBuffer(l, r, buffer.sampleRate)
  }

  fun applyMidSideProcessing(
    buffer: StereoPcmBuffer,
    mode: MidSideMode,
    midGain: Float = 1.0f,
    sideGain: Float = 1.0f,
  ): StereoPcmBuffer {
    if (mode == MidSideMode.NORMAL && abs(midGain - 1f) < 0.01f && abs(sideGain - 1f) < 0.01f) {
      return buffer
    }
    val n = buffer.frameCount
    val outL = FloatArray(n)
    val outR = FloatArray(n)
    for (i in 0 until n) {
      val left = buffer.left[i]
      val right = buffer.right[i]
      when (mode) {
        MidSideMode.KARAOKE_MINUS_VOCAL -> {
          // L - R cancels center-panned lead vocals while retaining stereo instruments
          val diff = (left - right) * 0.85f
          outL[i] = diff.coerceIn(-1f, 1f)
          outR[i] = (-diff).coerceIn(-1f, 1f)
        }
        MidSideMode.VOCAL_CENTER_BOOST -> {
          val mid = 0.5f * (left + right) * 1.45f * midGain
          val side = 0.5f * (left - right) * 0.65f * sideGain
          outL[i] = (mid + side).coerceIn(-1f, 1f)
          outR[i] = (mid - side).coerceIn(-1f, 1f)
        }
        MidSideMode.WIDE_STEREO -> {
          val mid = 0.5f * (left + right) * midGain
          val side = 0.5f * (left - right) * 1.65f * sideGain
          outL[i] = (mid + side).coerceIn(-1f, 1f)
          outR[i] = (mid - side).coerceIn(-1f, 1f)
        }
        MidSideMode.NORMAL -> {
          val mid = 0.5f * (left + right) * midGain
          val side = 0.5f * (left - right) * sideGain
          outL[i] = (mid + side).coerceIn(-1f, 1f)
          outR[i] = (mid - side).coerceIn(-1f, 1f)
        }
      }
    }
    return StereoPcmBuffer(outL, outR, buffer.sampleRate)
  }

  /**
   * WSOLA (Waveform Similarity Overlap-Add) time-stretching: changes tempo without changing pitch.
   * [tempoScale] > 1.0 speeds up (shorter output); < 1.0 slows down (longer output).
   */
  fun applyWsolaTimeStretch(buffer: StereoPcmBuffer, tempoScale: Float): StereoPcmBuffer {
    val speed = tempoScale.coerceIn(0.4f, 2.5f)
    if (abs(speed - 1f) < 0.015f || buffer.frameCount < 1024) return buffer
    val outL = wsolaChannel(buffer.left, buffer.sampleRate, speed)
    val outR = wsolaChannel(buffer.right, buffer.sampleRate, speed)
    val len = min(outL.size, outR.size)
    return StereoPcmBuffer(outL.copyOf(len), outR.copyOf(len), buffer.sampleRate)
  }

  private fun wsolaChannel(input: FloatArray, sampleRate: Int, speed: Float): FloatArray {
    val n = input.size
    val winSize = (0.040f * sampleRate).toInt().coerceIn(512, 2048) and 0xFFFE
    val synHop = winSize / 2
    val tol = winSize / 4
    val outLen = max(winSize, (n / speed).roundToInt())
    val out = FloatArray(outLen + winSize)
    val norm = FloatArray(outLen + winSize)
    val hann = FloatArray(winSize) { i -> 0.5f * (1f - cos(2f * PI.toFloat() * i / (winSize - 1))) }

    // Copy initial frame
    val firstCopy = min(winSize, n)
    for (i in 0 until firstCopy) {
      out[i] += input[i] * hann[i]
      norm[i] += hann[i]
    }

    var outPos = synHop
    while (outPos + winSize < outLen) {
      val nomInPos = (outPos * speed).roundToInt()
      if (nomInPos + winSize >= n) break

      // Search around nomInPos for best waveform correlation with overlap tail in out
      val searchStart = max(0, nomInPos - tol)
      val searchEnd = min(n - winSize, nomInPos + tol)
      var bestPos = nomInPos
      var bestCorr = Float.NEGATIVE_INFINITY
      val overlapLen = synHop
      val stepSearch = max(1, tol / 16)

      var cand = searchStart
      while (cand <= searchEnd) {
        var dot = 0f
        var magA = 0f
        var magB = 0f
        for (k in 0 until overlapLen step 2) {
          val a = out[outPos + k]
          val b = input[cand + k]
          dot += a * b
          magA += a * a
          magB += b * b
        }
        val denom = sqrt((magA * magB).coerceAtLeast(1e-8f))
        val corr = dot / denom
        if (corr > bestCorr) {
          bestCorr = corr
          bestPos = cand
        }
        cand += stepSearch
      }

      for (i in 0 until winSize) {
        out[outPos + i] += input[bestPos + i] * hann[i]
        norm[outPos + i] += hann[i]
      }
      outPos += synHop
    }

    val finalLen = min(outLen, outPos + synHop)
    return FloatArray(finalLen) { i ->
      if (norm[i] > 1e-4f) (out[i] / norm[i]).coerceIn(-1f, 1f) else out[i].coerceIn(-1f, 1f)
    }
  }

  /**
   * Independent Pitch Shifter in semitones (-12..+12) preserving original duration
   * by resampling by 2^(semitones/12) then WSOLA stretching back to original length.
   */
  fun applyPitchShift(buffer: StereoPcmBuffer, semitones: Float): StereoPcmBuffer {
    val st = semitones.coerceIn(-12f, 12f)
    if (abs(st) < 0.05f || buffer.frameCount < 1024) return buffer
    val ratio = 2.0.pow(st / 12.0).toFloat()
    // First time-stretch by 1/ratio so after resampling by ratio duration stays unchanged
    val stretched = applyWsolaTimeStretch(buffer, tempoScale = 1f / ratio)
    val resampledLen = buffer.frameCount
    val outL = FloatArray(resampledLen)
    val outR = FloatArray(resampledLen)
    val maxIdx = (stretched.frameCount - 2).coerceAtLeast(0)
    for (i in 0 until resampledLen) {
      val srcPos = (i * ratio).coerceIn(0f, maxIdx.toFloat())
      val idx0 = srcPos.toInt()
      val frac = srcPos - idx0
      val idx1 = min(idx0 + 1, stretched.frameCount - 1)
      outL[i] = stretched.left[idx0] + (stretched.left[idx1] - stretched.left[idx0]) * frac
      outR[i] = stretched.right[idx0] + (stretched.right[idx1] - stretched.right[idx0]) * frac
    }
    return StereoPcmBuffer(outL, outR, buffer.sampleRate)
  }

  // ---------------------------------------------------------------------------
  // 4. 5-BAND EQ, COMPRESSOR/LIMITER, LUFS NORMALIZER, DUCKING, FADE, SPACE, DOUBLER, 8D
  // ---------------------------------------------------------------------------

  fun applyFiveBandEq(buffer: StereoPcmBuffer, eq: FiveBandEqConfig): StereoPcmBuffer {
    if (eq.isFlat) return buffer
    val sr = buffer.sampleRate.toFloat()
    var l = buffer.left.copyOf()
    var r = buffer.right.copyOf()
    val bands =
      listOf(
        60f to eq.band60HzDb,
        250f to eq.band250HzDb,
        1000f to eq.band1kHzDb,
        4000f to eq.band4kHzDb,
        12000f to eq.band12kHzDb,
      )
    for ((freq, gainDb) in bands) {
      if (abs(gainDb) > 0.05f) {
        val c = peakingBiquad(sr, freq, q = 1.0f, gainDb = gainDb.coerceIn(-12f, 12f))
        l = applyBiquadCopy(l, c)
        r = applyBiquadCopy(r, c)
      }
    }
    return StereoPcmBuffer(l, r, buffer.sampleRate)
  }

  fun applyCompressorAndLimiter(
    buffer: StereoPcmBuffer,
    thresholdDb: Float = -18f,
    ratio: Float = 4.0f,
    ceilingDb: Float = -0.8f,
    makeupGainDb: Float = 2.5f,
  ): StereoPcmBuffer {
    val n = buffer.frameCount
    if (n == 0) return buffer
    val sr = buffer.sampleRate.toFloat()
    val outL = FloatArray(n)
    val outR = FloatArray(n)
    val atk = 1f - kotlin.math.exp(-1f / (0.008f * sr))
    val rel = 1f - kotlin.math.exp(-1f / (0.120f * sr))
    val ceilingLin = 10f.pow(ceilingDb / 20f).coerceIn(0.2f, 0.999f)
    val makeupLin = 10f.pow(makeupGainDb / 20f)
    var envDb = -60f

    for (i in 0 until n) {
      val peak = max(abs(buffer.left[i]), abs(buffer.right[i]))
      val inDb = 20f * log10(peak + 1e-6f)
      val coeff = if (inDb > envDb) atk else rel
      envDb += coeff * (inDb - envDb)
      val gainRedDb =
        if (envDb > thresholdDb) {
          (thresholdDb + (envDb - thresholdDb) / ratio.coerceAtLeast(1f)) - envDb
        } else {
          0f
        }
      val g = 10f.pow(gainRedDb / 20f) * makeupLin
      val l = (buffer.left[i] * g).coerceIn(-ceilingLin, ceilingLin)
      val r = (buffer.right[i] * g).coerceIn(-ceilingLin, ceilingLin)
      outL[i] = l
      outR[i] = r
    }
    return StereoPcmBuffer(outL, outR, buffer.sampleRate)
  }

  fun normalizeToLufs(
    buffer: StereoPcmBuffer,
    targetLufs: Float,
    ceilingDb: Float = -1.0f,
  ): StereoPcmBuffer {
    if (targetLufs >= 0f || buffer.frameCount == 0) return buffer
    val currentLufs = measureIntegratedLufs(buffer)
    if (currentLufs <= -68f) return buffer
    val diffDb = (targetLufs - currentLufs).coerceIn(-24f, 24f)
    val gainLin = 10f.pow(diffDb / 20f)
    val ceiling = 10f.pow(ceilingDb / 20f).coerceIn(0.2f, 0.995f)
    val n = buffer.frameCount
    val outL = FloatArray(n)
    val outR = FloatArray(n)
    for (i in 0 until n) {
      outL[i] = softLimit(buffer.left[i] * gainLin, ceiling)
      outR[i] = softLimit(buffer.right[i] * gainLin, ceiling)
    }
    return StereoPcmBuffer(outL, outR, buffer.sampleRate)
  }

  private fun softLimit(sample: Float, ceiling: Float): Float {
    val a = abs(sample)
    if (a <= ceiling) return sample
    val sign = if (sample >= 0f) 1f else -1f
    val excess = (a - ceiling) / ceiling
    return sign * (ceiling * (1f - 0.1f / (1f + excess * 4f)))
  }

  /**
   * Auto Audio Ducking: ducks [music] volume cleanly whenever [voice] exceeds speech threshold,
   * and mixes both tracks together.
   */
  fun mixWithAutoDucking(
    voice: StereoPcmBuffer,
    music: StereoPcmBuffer,
    duckAmount: Float = 0.72f, // 0..0.95 reduction
    musicBaseGain: Float = 0.75f,
  ): StereoPcmBuffer {
    val sr = voice.sampleRate
    val outLen = max(voice.frameCount, music.frameCount)
    val outL = FloatArray(outLen)
    val outR = FloatArray(outLen)
    val atk = 1f - kotlin.math.exp(-1f / (0.025f * sr))
    val rel = 1f - kotlin.math.exp(-1f / (0.350f * sr))
    var voiceEnv = 0f
    val speechThresh = 0.028f

    for (i in 0 until outLen) {
      val vL = if (i < voice.frameCount) voice.left[i] else 0f
      val vR = if (i < voice.frameCount) voice.right[i] else 0f
      val vMag = max(abs(vL), abs(vR))
      val c = if (vMag > voiceEnv) atk else rel
      voiceEnv += c * (vMag - voiceEnv)

      val duckFactor =
        if (voiceEnv > speechThresh) {
          val ratio = ((voiceEnv - speechThresh) / 0.06f).coerceIn(0f, 1f)
          1f - ratio * duckAmount.coerceIn(0f, 0.92f)
        } else {
          1f
        }

      val mL = if (i < music.frameCount) music.left[i] * musicBaseGain * duckFactor else 0f
      val mR = if (i < music.frameCount) music.right[i] * musicBaseGain * duckFactor else 0f
      outL[i] = (vL + mL).coerceIn(-1f, 1f)
      outR[i] = (vR + mR).coerceIn(-1f, 1f)
    }
    return StereoPcmBuffer(outL, outR, sr)
  }

  fun applyFadeInOut(buffer: StereoPcmBuffer, fadeInMs: Int, fadeOutMs: Int): StereoPcmBuffer {
    if (fadeInMs <= 0 && fadeOutMs <= 0) return buffer
    val n = buffer.frameCount
    if (n == 0) return buffer
    val outL = buffer.left.copyOf()
    val outR = buffer.right.copyOf()
    val inFrames = ((fadeInMs.coerceAtLeast(0) / 1000.0) * buffer.sampleRate).toInt().coerceAtMost(n)
    val outFrames = ((fadeOutMs.coerceAtLeast(0) / 1000.0) * buffer.sampleRate).toInt().coerceAtMost(n)
    for (i in 0 until inFrames) {
      val g = i.toFloat() / inFrames.coerceAtLeast(1)
      outL[i] *= g
      outR[i] *= g
    }
    for (i in 0 until outFrames) {
      val idx = n - 1 - i
      val g = i.toFloat() / outFrames.coerceAtLeast(1)
      outL[idx] *= g
      outR[idx] *= g
    }
    return StereoPcmBuffer(outL, outR, buffer.sampleRate)
  }

  fun applyAcousticSpaceReverb(buffer: StereoPcmBuffer, preset: AcousticSpacePreset): StereoPcmBuffer {
    if (preset == AcousticSpacePreset.DRY || buffer.frameCount == 0) return buffer
    val sr = buffer.sampleRate
    val n = buffer.frameCount
    val wet = preset.wetMix
    val dry = 1f - wet * 0.4f
    val scale = preset.roomScale

    val tapMsL = listOf(19f, 37f, 59f, 89f, 131f).map { ((it * scale / 1000f) * sr).toInt().coerceAtLeast(1) }
    val tapMsR = listOf(23f, 43f, 67f, 97f, 143f).map { ((it * scale / 1000f) * sr).toInt().coerceAtLeast(1) }
    val tapWeights = listOf(0.50f, 0.36f, 0.25f, 0.17f, 0.11f)

    val outL = FloatArray(n)
    val outR = FloatArray(n)
    for (i in 0 until n) {
      var revL = 0f
      var revR = 0f
      for (t in tapMsL.indices) {
        val dL = i - tapMsL[t]
        val dR = i - tapMsR[t]
        if (dL >= 0) revL += buffer.left[dL] * tapWeights[t]
        if (dR >= 0) revR += buffer.right[dR] * tapWeights[t]
      }
      outL[i] = (buffer.left[i] * dry + (revL * 0.75f + revR * 0.25f) * wet).coerceIn(-1f, 1f)
      outR[i] = (buffer.right[i] * dry + (revR * 0.75f + revL * 0.25f) * wet).coerceIn(-1f, 1f)
    }
    return StereoPcmBuffer(outL, outR, sr)
  }

  fun applyVocalDoubler(buffer: StereoPcmBuffer, amount: Float): StereoPcmBuffer {
    val amt = amount.coerceIn(0f, 1f)
    if (amt <= 0.01f || buffer.frameCount == 0) return buffer
    val sr = buffer.sampleRate
    val delayL = (0.014f * sr).toInt().coerceAtLeast(1)
    val delayR = (0.023f * sr).toInt().coerceAtLeast(1)
    val n = buffer.frameCount
    val outL = FloatArray(n)
    val outR = FloatArray(n)
    for (i in 0 until n) {
      val modL = (delayL + sin(2.0 * PI * 1.1 * i / sr) * 18.0).toInt().coerceAtLeast(0)
      val modR = (delayR + cos(2.0 * PI * 1.4 * i / sr) * 20.0).toInt().coerceAtLeast(0)
      val dblL = if (i - modL >= 0) buffer.right[i - modL] else 0f
      val dblR = if (i - modR >= 0) buffer.left[i - modR] else 0f
      outL[i] = (buffer.left[i] + dblL * amt * 0.45f).coerceIn(-1f, 1f)
      outR[i] = (buffer.right[i] + dblR * amt * 0.45f).coerceIn(-1f, 1f)
    }
    return StereoPcmBuffer(outL, outR, sr)
  }

  /**
   * 8D Spatial Audio: smooth sinusoidal stereo azimuth auto-panner + subtle Haas spatial widening.
   */
  fun apply8DSpatialAudio(buffer: StereoPcmBuffer, rotationRateHz: Float = 0.25f): StereoPcmBuffer {
    val n = buffer.frameCount
    if (n == 0) return buffer
    val sr = buffer.sampleRate.toFloat()
    val rate = rotationRateHz.coerceIn(0.08f, 1.5f)
    val haasDelay = (0.009f * sr).toInt().coerceAtLeast(1)
    val outL = FloatArray(n)
    val outR = FloatArray(n)

    for (i in 0 until n) {
      val phase = 2.0 * PI * rate * (i / sr)
      val pan = sin(phase).toFloat() // -1 (Left) .. +1 (Right)
      val angle = ((pan + 1f) * 0.5f) * (PI.toFloat() * 0.5f)
      val gainL = cos(angle) * 0.92f + 0.14f
      val gainR = sin(angle) * 0.92f + 0.14f
      val mid = 0.5f * (buffer.left[i] + buffer.right[i])
      val delayed = if (i >= haasDelay) 0.5f * (buffer.left[i - haasDelay] + buffer.right[i - haasDelay]) else 0f
      outL[i] = (mid * gainL + delayed * 0.18f * (1f - gainL)).coerceIn(-1f, 1f)
      outR[i] = (mid * gainR + delayed * 0.18f * (1f - gainR)).coerceIn(-1f, 1f)
    }
    return StereoPcmBuffer(outL, outR, buffer.sampleRate)
  }

  /**
   * Executes the complete configured DSP mastering chain in professional order.
   */
  fun processDspChain(input: StereoPcmBuffer, rawConfig: AudioDspChainConfig): StereoPcmBuffer {
    val cfg =
      if (rawConfig.podcastMasterOneTap) {
        rawConfig.copy(
          humNotchMode = if (rawConfig.humNotchMode == HumNotchMode.OFF) HumNotchMode.BOTH_50_60 else rawConfig.humNotchMode,
          deEsserAmount = max(rawConfig.deEsserAmount, 0.45f),
          spectralNoiseReduction = max(rawConfig.spectralNoiseReduction, 0.35f),
          eq =
            if (rawConfig.eq.isFlat) FiveBandEqConfig(band60HzDb = -2.5f, band250HzDb = -1.5f, band1kHzDb = 1.5f, band4kHzDb = 3.0f, band12kHzDb = 1.8f)
            else rawConfig.eq,
          compressorEnabled = true,
          compThresholdDb = -18f,
          compRatio = 3.8f,
          lufsTarget = if (rawConfig.lufsTarget == LufsTargetPreset.NONE) LufsTargetPreset.PODCAST else rawConfig.lufsTarget,
        )
      } else {
        rawConfig
      }

    var buf = input.copy()
    buf = applyMonoRepair(buf, cfg.monoRepairMode)
    buf = applyHumNotchFilter(buf, cfg.humNotchMode)
    buf = applyDeClick(buf, cfg.deClickAmount)
    buf = applySpectralNoiseSubtraction(buf, cfg.spectralNoiseReduction)
    if (cfg.autoSilenceRemoval) {
      buf = removeSilenceJumpCut(buf, cfg.silenceThresholdDb, cfg.minSilenceMs).first
    }
    buf = applyDeEsser(buf, cfg.deEsserAmount)
    buf = applyFiveBandEq(buf, cfg.eq)
    buf = applyMidSideProcessing(buf, cfg.midSideMode, cfg.midGain, cfg.sideGain)
    if (abs(cfg.tempoScale - 1f) >= 0.02f) {
      buf = applyWsolaTimeStretch(buf, cfg.tempoScale)
    }
    if (abs(cfg.pitchSemitones) >= 0.05f) {
      buf = applyPitchShift(buf, cfg.pitchSemitones)
    }
    buf = applyVocalDoubler(buf, cfg.vocalDoublerAmount)
    buf = applyAcousticSpaceReverb(buf, cfg.acousticSpace)
    if (cfg.spatial8dEnabled) {
      buf = apply8DSpatialAudio(buf, cfg.spatial8dRateHz)
    }
    if (cfg.compressorEnabled) {
      buf = applyCompressorAndLimiter(buf, cfg.compThresholdDb, cfg.compRatio, cfg.limiterCeilingDb)
    }
    if (cfg.lufsTarget != LufsTargetPreset.NONE) {
      buf = normalizeToLufs(buf, cfg.lufsTarget.targetLufs, cfg.limiterCeilingDb)
    }
    buf = applyFadeInOut(buf, cfg.fadeInMs, cfg.fadeOutMs)
    return buf
  }

  // ---------------------------------------------------------------------------
  // BIQUAD IIR HELPERS
  // ---------------------------------------------------------------------------

  private data class BiquadCoeffs(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double,
  )

  private fun applyBiquadCopy(input: FloatArray, c: BiquadCoeffs): FloatArray {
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

  private fun notchBiquad(sr: Float, freq: Float, q: Float): BiquadCoeffs {
    val w0 = 2.0 * PI * (freq / sr).coerceIn(0.0005f, 0.45f)
    val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.5f))
    val cosW0 = cos(w0)
    val a0 = 1.0 + alpha
    return BiquadCoeffs(
      b0 = 1.0 / a0,
      b1 = (-2.0 * cosW0) / a0,
      b2 = 1.0 / a0,
      a1 = (-2.0 * cosW0) / a0,
      a2 = (1.0 - alpha) / a0,
    )
  }

  private fun bandPassBiquad(sr: Float, centerFreq: Float, q: Float): BiquadCoeffs {
    val w0 = 2.0 * PI * (centerFreq / sr).coerceIn(0.001f, 0.45f)
    val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.2f))
    val cosW0 = cos(w0)
    val a0 = 1.0 + alpha
    return BiquadCoeffs(
      b0 = alpha / a0,
      b1 = 0.0,
      b2 = -alpha / a0,
      a1 = (-2.0 * cosW0) / a0,
      a2 = (1.0 - alpha) / a0,
    )
  }

  private fun highPassBiquad(sr: Float, freq: Float, q: Float): BiquadCoeffs {
    val w0 = 2.0 * PI * (freq / sr).coerceIn(0.0002f, 0.45f)
    val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.2f))
    val cosW0 = cos(w0)
    val a0 = 1.0 + alpha
    return BiquadCoeffs(
      b0 = ((1.0 + cosW0) / 2.0) / a0,
      b1 = (-(1.0 + cosW0)) / a0,
      b2 = ((1.0 + cosW0) / 2.0) / a0,
      a1 = (-2.0 * cosW0) / a0,
      a2 = (1.0 - alpha) / a0,
    )
  }

  private fun highShelfBiquad(sr: Float, freq: Float, q: Float, gainDb: Float): BiquadCoeffs {
    val a = 10.0.pow(gainDb / 40.0)
    val w0 = 2.0 * PI * (freq / sr).coerceIn(0.001f, 0.45f)
    val cosW0 = cos(w0)
    val sinW0 = sin(w0)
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

  private fun peakingBiquad(sr: Float, freq: Float, q: Float, gainDb: Float): BiquadCoeffs {
    val a = 10.0.pow(gainDb / 40.0)
    val w0 = 2.0 * PI * (freq / sr).coerceIn(0.0005f, 0.45f)
    val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.2f))
    val cosW0 = cos(w0)
    val a0 = 1.0 + alpha / a
    return BiquadCoeffs(
      b0 = (1.0 + alpha * a) / a0,
      b1 = (-2.0 * cosW0) / a0,
      b2 = (1.0 - alpha * a) / a0,
      a1 = (-2.0 * cosW0) / a0,
      a2 = (1.0 - alpha / a) / a0,
    )
  }

  private fun hypot(a: Float, b: Float): Float = sqrt(a * a + b * b)
}
