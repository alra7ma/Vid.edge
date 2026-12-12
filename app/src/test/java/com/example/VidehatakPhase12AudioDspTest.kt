package com.example

import com.example.editor.AudioSyncEngine
import com.example.editor.audio.AudioDspEngine
import com.example.editor.audio.HumNotchMode
import com.example.editor.audio.LufsTargetPreset
import com.example.editor.audio.MidSideMode
import com.example.editor.audio.MonoRepairMode
import com.example.editor.audio.StereoPcmBuffer
import com.example.editor.automation.AutomationMathAndAnalysisEngine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * المرحلة (12/14): اختبارات وحدات شاملة لمحركات الصوت والـ DSP وكشف الإيقاع ومزامنة الصوت.
 */
class VidehatakPhase12AudioDspTest {

  private fun sine(freqHz: Float, durationSec: Float, amp: Float, sr: Int = 44100): FloatArray {
    val n = (durationSec * sr).toInt()
    return FloatArray(n) { i -> (sin(2.0 * PI * freqHz * i / sr) * amp).toFloat() }
  }

  private fun stereoSine(freqHz: Float, durationSec: Float, amp: Float, sr: Int = 44100): StereoPcmBuffer {
    val s = sine(freqHz, durationSec, amp, sr)
    return StereoPcmBuffer(s, s.copyOf(), sr)
  }

  private fun rms(arr: FloatArray, from: Int = 0, to: Int = arr.size): Float {
    val start = from.coerceIn(0, arr.size)
    val end = to.coerceIn(start, arr.size)
    if (end <= start) return 0f
    var sum = 0.0
    for (i in start until end) sum += arr[i] * arr[i]
    return sqrt(sum / (end - start)).toFloat()
  }

  /**
   * Computes single-frequency DFT magnitude using Goertzel-style projection for exact band verification.
   */
  private fun toneMagnitude(arr: FloatArray, targetHz: Float, sr: Int, from: Int = 0, to: Int = arr.size): Float {
    val start = from.coerceIn(0, arr.size)
    val end = to.coerceIn(start, arr.size)
    val count = end - start
    if (count <= 0) return 0f
    var sumSin = 0.0
    var sumCos = 0.0
    val w = 2.0 * PI * targetHz / sr
    for (i in start until end) {
      val v = arr[i].toDouble()
      sumSin += v * sin(w * i)
      sumCos += v * kotlin.math.cos(w * i)
    }
    return (2.0 * kotlin.math.hypot(sumSin, sumCos) / count).toFloat()
  }

  // ---------------------------------------------------------------------------
  // 1. PCM Silence Detector & Jump-Cut
  // ---------------------------------------------------------------------------

  @Test
  fun silenceDetectorAndJumpCutRemoveLongSilenceKeepShortPauseAndHandleEmpty() {
    val sr = 44100
    assertTrue(AudioDspEngine.detectSilentRanges(StereoPcmBuffer(FloatArray(0), FloatArray(0), sr)).isEmpty())

    val speech = stereoSine(300f, 0.4f, amp = 0.5f, sr = sr)
    val shortPause = FloatArray((0.15f * sr).toInt()) { 0f } // < 400ms minSilenceMs (keep!)
    val longSilence = FloatArray((1.0f * sr).toInt()) { 0f } // >= 400ms (remove!)

    val combined =
      StereoPcmBuffer(
        speech.left + shortPause + speech.left + longSilence + speech.left,
        speech.right + shortPause + speech.right + longSilence + speech.right,
        sr,
      )

    val ranges = AudioDspEngine.detectSilentRanges(combined, thresholdDb = -38f, minSilenceMs = 400)
    assertEquals("Only the 1.0s silence gap should trigger detection", 1, ranges.size)

    val (cut, removedCount) = AudioDspEngine.removeSilenceJumpCut(combined, thresholdDb = -38f, minSilenceMs = 400)
    assertEquals(1, removedCount)
    assertTrue("Output should drop 1.0s silence and keep ~1.44s (${cut.frameCount} frames)", cut.frameCount in (sr * 11 / 10)..(sr * 16 / 10))

    // All-loud buffer => 0 silent segments
    val (unchanged, countZero) = AudioDspEngine.removeSilenceJumpCut(speech, thresholdDb = -38f, minSilenceMs = 400)
    assertEquals(0, countZero)
    assertEquals(speech.frameCount, unchanged.frameCount)
  }

  // ---------------------------------------------------------------------------
  // 2. Auto Audio Crossfade
  // ---------------------------------------------------------------------------

  @Test
  fun autoCrossfadeMaintainsEqualPowerOverlapAndGuardsShortOrEmptyClips() {
    assertEquals(0, AudioDspEngine.mergeWithCrossfade(emptyList()).frameCount)

    val sr = 44100
    val single = stereoSine(440f, 0.2f, 0.5f, sr)
    val singleOut = AudioDspEngine.mergeWithCrossfade(listOf(single), crossfadeMs = 200)
    assertEquals(single.frameCount, singleOut.frameCount)

    // 3 identical DC clips at amplitude 0.6 merged with 200ms equal-power crossfade
    val clipLen = (0.5 * sr).toInt()
    val dcClip = StereoPcmBuffer(FloatArray(clipLen) { 0.6f }, FloatArray(clipLen) { 0.6f }, sr)
    val merged = AudioDspEngine.mergeWithCrossfade(listOf(dcClip, dcClip, dcClip), crossfadeMs = 200)
    val xfadeFrames = (0.2 * sr).toInt()
    assertEquals(clipLen * 3 - xfadeFrames * 2, merged.frameCount)

    // Verify no zero-dip or excessive peak inside crossfade region (cos + sin equal-power sum of 0.6 <= 0.85)
    val midOverlapIdx = clipLen - xfadeFrames / 2
    assertTrue("Crossfade midpoint should never dip below 0.6", merged.left[midOverlapIdx] >= 0.6f)
    assertTrue("Crossfade midpoint should stay <= 0.86 (no linear doubling)", merged.left[midOverlapIdx] <= 0.86f)
  }

  // ---------------------------------------------------------------------------
  // 3. De-Click / De-Pop
  // ---------------------------------------------------------------------------

  @Test
  fun deClickRepairsInjectedTransientSpikesWhilePreservingCleanSignal() {
    val sr = 44100
    val buf = stereoSine(440f, 0.1f, amp = 0.18f, sr = sr)
    val cleanCopy = buf.left.copyOf()

    buf.left[500] = 0.96f
    buf.left[1500] = -0.94f
    buf.right[900] = 0.92f

    val repaired = AudioDspEngine.applyDeClick(buf, amount = 1.0f)
    assertTrue("Positive spike at 500 should drop sharply", abs(repaired.left[500] - cleanCopy[500]) < 0.05f)
    assertTrue("Negative spike at 1500 should drop sharply", abs(repaired.left[1500] - cleanCopy[1500]) < 0.05f)
    assertTrue("Right spike at 900 should drop sharply", abs(repaired.right[900] - cleanCopy[900]) < 0.05f)

    // Non-spike neighbor regions remain identical
    assertEquals(cleanCopy[700], repaired.left[700], 1e-5f)

    // Amount = 0 returns unaltered buffer
    val bypass = AudioDspEngine.applyDeClick(buf, amount = 0f)
    assertEquals(0.96f, bypass.left[500], 1e-5f)
  }

  // ---------------------------------------------------------------------------
  // 4. Beat Peak Detection & Slide Duration Alignment
  // ---------------------------------------------------------------------------

  @Test
  fun beatDetectorDistinguishes120Vs90BpmAndHandlesSilentOrShortInputs() {
    val sr = 44100
    // Empty/short buffer => no beats, default 120 BPM
    val emptyAnalysis = AutomationMathAndAnalysisEngine.detectAudioBeatPeaks(StereoPcmBuffer(FloatArray(500), FloatArray(500), sr))
    assertTrue(emptyAnalysis.beatTimestampsMs.isEmpty())
    assertEquals(120, emptyAnalysis.estimatedBpm)

    fun makeRhythmicTrack(stepSec: Double, durationSec: Int): StereoPcmBuffer {
      val total = sr * durationSec
      val pcm = FloatArray(total)
      val step = (sr * stepSec).toInt()
      var pos = 0
      while (pos + 2600 < total) {
        for (i in 0 until 2600) {
          val env = 1f - (i / 2600f)
          pcm[pos + i] = (sin(2.0 * PI * 120.0 * i / sr) * env * 0.92).toFloat()
        }
        pos += step
      }
      return StereoPcmBuffer(pcm, pcm.copyOf(), sr)
    }

    val track120 = makeRhythmicTrack(stepSec = 0.5, durationSec = 7) // 120 BPM
    val res120 = AutomationMathAndAnalysisEngine.detectAudioBeatPeaks(track120)
    assertTrue("120 BPM track should detect >= 10 beats", res120.beatTimestampsMs.size >= 10)
    assertTrue("120 BPM estimate (${res120.estimatedBpm}) out of bounds", res120.estimatedBpm in 110..130)

    val track90 = makeRhythmicTrack(stepSec = 60.0 / 90.0, durationSec = 8) // 90 BPM
    val res90 = AutomationMathAndAnalysisEngine.detectAudioBeatPeaks(track90)
    assertTrue("90 BPM estimate (${res90.estimatedBpm}) should sit near 90", res90.estimatedBpm in 80..102)

    // Fallback durations when beats list is empty
    val fallback = AutomationMathAndAnalysisEngine.computeBeatSyncedSlideDurations(3, emptyList(), fallbackSlideMs = 1800L)
    assertEquals(listOf(1800L, 1800L, 1800L), fallback)
  }

  // ---------------------------------------------------------------------------
  // 5. FFT Spectral Noise Subtraction
  // ---------------------------------------------------------------------------

  @Test
  fun spectralNoiseSubtractionImprovesSnrAndBypassesZeroStrength() {
    val sr = 44100
    // 1.0s low-level broadband hiss followed by 1.0s strong 1000Hz tone + hiss
    val n = sr * 2
    var seed = 1337L
    fun nextNoise(): Float {
      seed = (seed * 1103515245L + 12345L) and 0x7FFFFFFFL
      return ((seed / 2147483647.0) * 2.0 - 1.0).toFloat() * 0.04f
    }

    val signal = FloatArray(n) { i ->
      val noise = nextNoise()
      val tone = if (i >= sr) (sin(2.0 * PI * 1000.0 * i / sr) * 0.50).toFloat() else 0f
      noise + tone
    }
    val buf = StereoPcmBuffer(signal, signal.copyOf(), sr)

    val noiseFloorBefore = rms(buf.left, sr / 10, (sr * 9) / 10)
    val toneBefore = rms(buf.left, sr + sr / 10, n - sr / 10)

    val cleaned = AudioDspEngine.applySpectralNoiseSubtraction(buf, strength = 0.85f)
    val noiseFloorAfter = rms(cleaned.left, sr / 10, (sr * 9) / 10)
    val toneAfter = rms(cleaned.left, sr + sr / 10, n - sr / 10)

    assertTrue("Noise floor RMS must drop cleanly ($noiseFloorAfter < ${noiseFloorBefore * 0.65f})", noiseFloorAfter < noiseFloorBefore * 0.65f)
    val snrBefore = toneBefore / noiseFloorBefore.coerceAtLeast(1e-6f)
    val snrAfter = toneAfter / noiseFloorAfter.coerceAtLeast(1e-6f)
    assertTrue("SNR must improve ($snrAfter > $snrBefore)", snrAfter > snrBefore * 1.4f)

    // Strength = 0 returns input directly
    val bypass = AudioDspEngine.applySpectralNoiseSubtraction(buf, strength = 0f)
    assertEquals(buf.frameCount, bypass.frameCount)
    assertEquals(noiseFloorBefore, rms(bypass.left, sr / 10, (sr * 9) / 10), 1e-5f)
  }

  // ---------------------------------------------------------------------------
  // 6. 50Hz / 60Hz Hum Notch IIR Filter
  // ---------------------------------------------------------------------------

  @Test
  fun humNotch50HzAnd60HzSelectivelyRemoveHumWithoutAttenuating1kHzSignal() {
    val sr = 44100
    val n = sr
    val voice1k = sine(1000f, 1.0f, amp = 0.4f, sr = sr)
    val hum50 = sine(50f, 1.0f, amp = 0.5f, sr = sr)
    val hum60 = sine(60f, 1.0f, amp = 0.5f, sr = sr)

    val mix50 = FloatArray(n) { i -> voice1k[i] + hum50[i] }
    val out50 = AudioDspEngine.applyHumNotchFilter(StereoPcmBuffer(mix50, mix50.copyOf(), sr), HumNotchMode.NOTCH_50HZ)
    val hum50After = toneMagnitude(out50.left, 50f, sr, from = sr / 4, to = n)
    val voiceAfter50 = toneMagnitude(out50.left, 1000f, sr, from = sr / 4, to = n)
    assertTrue("50Hz tone should be deeply notched ($hum50After < 0.08)", hum50After < 0.08f)
    assertTrue("1000Hz voice should stay >= 0.36 (got $voiceAfter50)", voiceAfter50 >= 0.36f)

    val mix60 = FloatArray(n) { i -> voice1k[i] + hum60[i] }
    val out60 = AudioDspEngine.applyHumNotchFilter(StereoPcmBuffer(mix60, mix60.copyOf(), sr), HumNotchMode.NOTCH_60HZ)
    val hum60After = toneMagnitude(out60.left, 60f, sr, from = sr / 4, to = n)
    val voiceAfter60 = toneMagnitude(out60.left, 1000f, sr, from = sr / 4, to = n)
    assertTrue("60Hz tone should be deeply notched ($hum60After < 0.08)", hum60After < 0.08f)
    assertTrue("1000Hz voice should stay >= 0.36 (got $voiceAfter60)", voiceAfter60 >= 0.36f)

    // BOTH_50_60 removes both frequencies simultaneously
    val mixBoth = FloatArray(n) { i -> voice1k[i] + hum50[i] * 0.5f + hum60[i] * 0.5f }
    val outBoth = AudioDspEngine.applyHumNotchFilter(StereoPcmBuffer(mixBoth, mixBoth.copyOf(), sr), HumNotchMode.BOTH_50_60)
    assertTrue(toneMagnitude(outBoth.left, 50f, sr, sr / 4, n) < 0.08f)
    assertTrue(toneMagnitude(outBoth.left, 60f, sr, sr / 4, n) < 0.08f)
    assertTrue(toneMagnitude(outBoth.left, 1000f, sr, sr / 4, n) >= 0.35f)
  }

  // ---------------------------------------------------------------------------
  // 7. De-Esser (5kHz–8kHz)
  // ---------------------------------------------------------------------------

  @Test
  fun deEsserReduces6500HzSibilanceWhilePreserving400HzVocalFundamental() {
    val sr = 44100
    val n = sr / 2
    val vocal400 = sine(400f, 0.5f, amp = 0.35f, sr = sr)
    val sibilance6500 = sine(6500f, 0.5f, amp = 0.55f, sr = sr)
    val mixed = FloatArray(n) { i -> vocal400[i] + sibilance6500[i] }

    val out = AudioDspEngine.applyDeEsser(StereoPcmBuffer(mixed, mixed.copyOf(), sr), amount = 1.0f)
    val mag400Before = toneMagnitude(mixed, 400f, sr, from = sr / 10, to = n)
    val mag400After = toneMagnitude(out.left, 400f, sr, from = sr / 10, to = n)
    val mag6500Before = toneMagnitude(mixed, 6500f, sr, from = sr / 10, to = n)
    val mag6500After = toneMagnitude(out.left, 6500f, sr, from = sr / 10, to = n)

    assertTrue("6.5kHz sibilance should drop noticeably ($mag6500After < ${mag6500Before * 0.7f})", mag6500After < mag6500Before * 0.7f)
    assertTrue("400Hz fundamental must remain preserved ($mag400After vs $mag400Before)", mag400After > mag400Before * 0.90f)
  }

  // ---------------------------------------------------------------------------
  // 8. Mid-Side Stereo Processing & Karaoke L-R Vocal Isolation
  // ---------------------------------------------------------------------------

  @Test
  fun midSideKaraokeCancelsCenterVocalRetainsStereoSideAndBoostsCenterOrWidth() {
    val sr = 44100
    val n = sr / 4
    val centerVocal = sine(500f, 0.25f, amp = 0.45f, sr = sr) // L == R
    val sideSynth = sine(1200f, 0.25f, amp = 0.30f, sr = sr) // L = +S, R = -S

    val mixL = FloatArray(n) { i -> centerVocal[i] + sideSynth[i] }
    val mixR = FloatArray(n) { i -> centerVocal[i] - sideSynth[i] }
    val buf = StereoPcmBuffer(mixL, mixR, sr)

    val karaoke = AudioDspEngine.applyMidSideProcessing(buf, MidSideMode.KARAOKE_MINUS_VOCAL)
    assertTrue("Center 500Hz vocal should cancel to ~0", toneMagnitude(karaoke.left, 500f, sr) < 0.01f)
    assertTrue("Stereo side 1200Hz synth should survive cleanly", toneMagnitude(karaoke.left, 1200f, sr) > 0.40f)

    val centerBoost = AudioDspEngine.applyMidSideProcessing(buf, MidSideMode.VOCAL_CENTER_BOOST)
    assertTrue("Center vocal magnitude should increase", toneMagnitude(centerBoost.left, 500f, sr) > toneMagnitude(mixL, 500f, sr) * 1.25f)

    val wide = AudioDspEngine.applyMidSideProcessing(buf, MidSideMode.WIDE_STEREO)
    assertTrue("Side energy should increase", toneMagnitude(wide.left, 1200f, sr) > toneMagnitude(mixL, 1200f, sr) * 1.35f)
  }

  // ---------------------------------------------------------------------------
  // 9. K-Weighted LUFS Loudness & Normalizer
  // ---------------------------------------------------------------------------

  @Test
  fun lufsMeasurementAndNormalizationHitTargetsAndHandleSilence() {
    val sr = 44100
    val silence = StereoPcmBuffer(FloatArray(sr), FloatArray(sr), sr)
    assertEquals(-70f, AudioDspEngine.measureIntegratedLufs(silence), 0.1f)
    val normSilence = AudioDspEngine.normalizeToLufs(silence, LufsTargetPreset.YOUTUBE.targetLufs)
    assertArrayEquals(silence.left, normSilence.left, 1e-6f)

    val quiet = stereoSine(1000f, 1.5f, amp = 0.04f, sr = sr)
    val lufsBefore = AudioDspEngine.measureIntegratedLufs(quiet)
    assertTrue("Quiet tone should measure below -24 LUFS (got $lufsBefore)", lufsBefore < -24f)

    val normYoutube = AudioDspEngine.normalizeToLufs(quiet, LufsTargetPreset.YOUTUBE.targetLufs, ceilingDb = -1.0f)
    val lufsYt = AudioDspEngine.measureIntegratedLufs(normYoutube)
    assertTrue("Normalized YouTube LUFS ($lufsYt) should be near -14 LUFS", lufsYt in -15.5f..-12.5f)

    val normPodcast = AudioDspEngine.normalizeToLufs(quiet, LufsTargetPreset.PODCAST.targetLufs, ceilingDb = -1.0f)
    val lufsPod = AudioDspEngine.measureIntegratedLufs(normPodcast)
    assertTrue("Podcast (-16) should be quieter than YouTube (-14)", lufsPod < lufsYt)
  }

  // ---------------------------------------------------------------------------
  // 10. Compressor & Limiter
  // ---------------------------------------------------------------------------

  @Test
  fun compressorReducesDynamicRangeAndLimiterHardCapsCeiling() {
    val sr = 44100
    val quietPart = stereoSine(500f, 0.5f, amp = 0.04f, sr = sr)
    val loudPart = stereoSine(500f, 0.5f, amp = 0.96f, sr = sr)
    val input = StereoPcmBuffer(quietPart.left + loudPart.left, quietPart.right + loudPart.right, sr)

    val ceilingDb = -1.5f
    val ceilingLin = 10f.pow(ceilingDb / 20f)
    val out = AudioDspEngine.applyCompressorAndLimiter(
      buffer = input,
      thresholdDb = -20f,
      ratio = 5.0f,
      ceilingDb = ceilingDb,
      makeupGainDb = 4.0f,
    )

    val quietBefore = rms(input.left, sr / 10, sr / 2 - sr / 10)
    val loudBefore = rms(input.left, sr / 2 + sr / 10, sr - sr / 10)
    val ratioBefore = loudBefore / quietBefore

    val quietAfter = rms(out.left, sr / 10, sr / 2 - sr / 10)
    val loudAfter = rms(out.left, sr / 2 + sr / 10, sr - sr / 10)
    val ratioAfter = loudAfter / quietAfter

    assertTrue("Dynamic range ratio should shrink ($ratioAfter < $ratioBefore)", ratioAfter < ratioBefore * 0.75f)
    assertTrue("Every sample must stay within limiter ceiling", out.left.all { abs(it) <= ceilingLin + 1e-4f })
    assertTrue("Right channel must stay within limiter ceiling", out.right.all { abs(it) <= ceilingLin + 1e-4f })
  }

  // ---------------------------------------------------------------------------
  // 11. Mono-to-Dual-Mono Repair
  // ---------------------------------------------------------------------------

  @Test
  fun monoRepairSupportsLeftRightAndSumModesCleanly() {
    val sr = 44100
    val leftSignal = floatArrayOf(0.2f, -0.4f, 0.8f, -0.1f)
    val rightSignal = floatArrayOf(0.6f, 0.2f, -0.2f, 0.5f)
    val deadRight = StereoPcmBuffer(leftSignal, FloatArray(4), sr)
    val deadLeft = StereoPcmBuffer(FloatArray(4), rightSignal, sr)
    val stereo = StereoPcmBuffer(leftSignal, rightSignal, sr)

    val fixedL2B = AudioDspEngine.applyMonoRepair(deadRight, MonoRepairMode.LEFT_TO_BOTH)
    assertArrayEquals(leftSignal, fixedL2B.left, 1e-6f)
    assertArrayEquals(leftSignal, fixedL2B.right, 1e-6f)

    val fixedR2B = AudioDspEngine.applyMonoRepair(deadLeft, MonoRepairMode.RIGHT_TO_BOTH)
    assertArrayEquals(rightSignal, fixedR2B.left, 1e-6f)
    assertArrayEquals(rightSignal, fixedR2B.right, 1e-6f)

    val summed = AudioDspEngine.applyMonoRepair(stereo, MonoRepairMode.SUM_TO_DUAL_MONO)
    val expectedSum = FloatArray(4) { i -> 0.5f * (leftSignal[i] + rightSignal[i]) }
    assertArrayEquals(expectedSum, summed.left, 1e-6f)
    assertArrayEquals(expectedSum, summed.right, 1e-6f)
  }

  // ---------------------------------------------------------------------------
  // 12. Audio Sync Normalized Cross-Correlation
  // ---------------------------------------------------------------------------

  @Test
  fun audioSyncCrossCorrelationRecoversPositiveNegativeZeroLagsAndGuardsEdgeCases() {
    // Guard short & flat inputs
    assertEquals(0L to 0f, AudioSyncEngine.computeCrossCorrelationOffsetMs(FloatArray(5), FloatArray(5)))
    val flat = FloatArray(60) { 0.2f }
    val (flatOffset, flatConf) = AudioSyncEngine.computeCrossCorrelationOffsetMs(flat, flat)
    assertEquals(0L, flatOffset)
    assertEquals(0f, flatConf, 1e-5f)

    val ref = FloatArray(200) { 0.04f }
    for (i in 45..52) ref[i] = 0.90f
    for (i in 120..126) ref[i] = 0.72f

    // Exact 0 lag
    val (zeroLag, zeroConf) = AudioSyncEngine.computeCrossCorrelationOffsetMs(ref, ref.copyOf(), stepMs = 20L)
    assertEquals(0L, zeroLag)
    assertTrue(zeroConf > 0.99f)

    // Positive shift (+17 frames = +340ms)
    val posShifted = FloatArray(200) { i ->
      val idx = i - 17
      if (idx in ref.indices) ref[idx] else 0.04f
    }
    val (posOffset, posConf) = AudioSyncEngine.computeCrossCorrelationOffsetMs(ref, posShifted, stepMs = 20L)
    assertEquals(-340L, posOffset)
    assertTrue(posConf > 0.90f)

    // Negative shift (-13 frames => ref delayed relative to target -> +260ms)
    val negShifted = FloatArray(200) { i ->
      val idx = i + 13
      if (idx in ref.indices) ref[idx] else 0.04f
    }
    val (negOffset, negConf) = AudioSyncEngine.computeCrossCorrelationOffsetMs(ref, negShifted, stepMs = 20L)
    assertEquals(260L, negOffset)
    assertTrue(negConf > 0.90f)
  }
}
