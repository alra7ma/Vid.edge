package com.example.editor.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cleanup (hum notch, spectral noise subtraction, de-esser, de-click), jump-cut silence removal,
 * equal-power crossfade merging, WSOLA time-stretching, and pitch shifting backing [AudioDspEngine].
 */
internal object AudioDspSpectralAndStretch {

  private const val MIN_EPS = 1e-9f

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
      val c = AudioDspBiquadAndAnalysis.notchBiquad(sr, f, q = 14f)
      l = AudioDspBiquadAndAnalysis.applyBiquadCopy(l, c)
      r = AudioDspBiquadAndAnalysis.applyBiquadCopy(r, c)
    }
    return StereoPcmBuffer(l, r, buffer.sampleRate)
  }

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
      AudioDspEngine.fft(re, im, inverse = false)
      val mag = FloatArray(half)
      var energy = 0f
      for (k in 0 until half) {
        val m = AudioDspBiquadAndAnalysis.hypot(re[k], im[k])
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
      AudioDspEngine.fft(re, im, inverse = false)

      for (k in 0 until half) {
        val mag = AudioDspBiquadAndAnalysis.hypot(re[k], im[k])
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

      AudioDspEngine.fft(re, im, inverse = true)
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

  fun applyDeEsser(buffer: StereoPcmBuffer, amount: Float): StereoPcmBuffer {
    val amt = amount.coerceIn(0f, 1f)
    if (amt <= 0.01f) return buffer
    val sr = buffer.sampleRate.toFloat()
    val bpCoeff = AudioDspBiquadAndAnalysis.bandPassBiquad(sr, centerFreq = 6500f, q = 1.6f)
    val outL = deEssChannel(buffer.left, bpCoeff, amt, sr)
    val outR = deEssChannel(buffer.right, bpCoeff, amt, sr)
    return StereoPcmBuffer(outL, outR, buffer.sampleRate)
  }

  private fun deEssChannel(input: FloatArray, bpCoeff: AudioDspBiquadAndAnalysis.BiquadCoeffs, amount: Float, sr: Float): FloatArray {
    val sibBand = AudioDspBiquadAndAnalysis.applyBiquadCopy(input, bpCoeff)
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
      out[i] = input[i] - s * (1f - reduction)
    }
    return out
  }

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

    val firstCopy = min(winSize, n)
    for (i in 0 until firstCopy) {
      out[i] += input[i] * hann[i]
      norm[i] += hann[i]
    }

    var outPos = synHop
    while (outPos + winSize < outLen) {
      val nomInPos = (outPos * speed).roundToInt()
      if (nomInPos + winSize >= n) break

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

  fun applyPitchShift(buffer: StereoPcmBuffer, semitones: Float): StereoPcmBuffer {
    val st = semitones.coerceIn(-12f, 12f)
    if (abs(st) < 0.05f || buffer.frameCount < 1024) return buffer
    val ratio = 2.0.pow(st / 12.0).toFloat()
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
}
