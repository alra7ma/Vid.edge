package com.example.editor.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure Kotlin DSP engine facade for Phase 7/14 ("هندسة الصوت الكاملة والإنتاج الإبداعي").
 * Delegates biquad/analysis to [AudioDspBiquadAndAnalysis] and cleanup/stretch to
 * [AudioDspSpectralAndStretch].
 */
object AudioDspEngine {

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

  fun compute32BandSpectrum(samples: FloatArray, sampleRate: Int, fftSize: Int = 1024): List<Float> =
    AudioDspBiquadAndAnalysis.compute32BandSpectrum(samples, sampleRate, fftSize)

  fun computeEnergyWaveform(buffer: StereoPcmBuffer, pointsCount: Int = 96): List<Float> =
    AudioDspBiquadAndAnalysis.computeEnergyWaveform(buffer, pointsCount)

  fun detectClipping(buffer: StereoPcmBuffer, thresholdLinear: Float = 0.995f): Pair<Int, List<Long>> =
    AudioDspBiquadAndAnalysis.detectClipping(buffer, thresholdLinear)

  fun measureIntegratedLufs(buffer: StereoPcmBuffer): Float =
    AudioDspBiquadAndAnalysis.measureIntegratedLufs(buffer)

  fun analyzeBuffer(buffer: StereoPcmBuffer): AudioAnalysisReport =
    AudioDspBiquadAndAnalysis.analyzeBuffer(buffer)

  fun applyHumNotchFilter(buffer: StereoPcmBuffer, mode: HumNotchMode): StereoPcmBuffer =
    AudioDspSpectralAndStretch.applyHumNotchFilter(buffer, mode)

  fun applySpectralNoiseSubtraction(buffer: StereoPcmBuffer, strength: Float): StereoPcmBuffer =
    AudioDspSpectralAndStretch.applySpectralNoiseSubtraction(buffer, strength)

  fun applyDeEsser(buffer: StereoPcmBuffer, amount: Float): StereoPcmBuffer =
    AudioDspSpectralAndStretch.applyDeEsser(buffer, amount)

  fun applyDeClick(buffer: StereoPcmBuffer, amount: Float): StereoPcmBuffer =
    AudioDspSpectralAndStretch.applyDeClick(buffer, amount)

  fun detectSilentRanges(
    buffer: StereoPcmBuffer,
    thresholdDb: Float = -38f,
    minSilenceMs: Int = 450,
  ): List<IntRange> = AudioDspSpectralAndStretch.detectSilentRanges(buffer, thresholdDb, minSilenceMs)

  fun removeSilenceJumpCut(
    buffer: StereoPcmBuffer,
    thresholdDb: Float = -38f,
    minSilenceMs: Int = 450,
    keepPadMs: Int = 45,
  ): Pair<StereoPcmBuffer, Int> =
    AudioDspSpectralAndStretch.removeSilenceJumpCut(buffer, thresholdDb, minSilenceMs, keepPadMs)

  fun mergeWithCrossfade(
    clips: List<StereoPcmBuffer>,
    crossfadeMs: Int = 200,
  ): StereoPcmBuffer = AudioDspSpectralAndStretch.mergeWithCrossfade(clips, crossfadeMs)

  fun applyWsolaTimeStretch(buffer: StereoPcmBuffer, tempoScale: Float): StereoPcmBuffer =
    AudioDspSpectralAndStretch.applyWsolaTimeStretch(buffer, tempoScale)

  fun applyPitchShift(buffer: StereoPcmBuffer, semitones: Float): StereoPcmBuffer =
    AudioDspSpectralAndStretch.applyPitchShift(buffer, semitones)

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
        val c = AudioDspBiquadAndAnalysis.peakingBiquad(sr, freq, q = 1.0f, gainDb = gainDb.coerceIn(-12f, 12f))
        l = AudioDspBiquadAndAnalysis.applyBiquadCopy(l, c)
        r = AudioDspBiquadAndAnalysis.applyBiquadCopy(r, c)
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
      outL[i] = (buffer.left[i] * g).coerceIn(-ceilingLin, ceilingLin)
      outR[i] = (buffer.right[i] * g).coerceIn(-ceilingLin, ceilingLin)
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

  fun mixWithAutoDucking(
    voice: StereoPcmBuffer,
    music: StereoPcmBuffer,
    duckAmount: Float = 0.72f,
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
      val pan = sin(phase).toFloat()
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
}
