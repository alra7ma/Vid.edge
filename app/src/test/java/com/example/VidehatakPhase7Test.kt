package com.example

import com.example.editor.audio.AudioCreativeGenerators
import com.example.editor.audio.AudioDspChainConfig
import com.example.editor.audio.AudioDspEngine
import com.example.editor.audio.AudioId3Metadata
import com.example.editor.audio.BuiltInSfxType
import com.example.editor.audio.HumNotchMode
import com.example.editor.audio.LufsTargetPreset
import com.example.editor.audio.MidSideMode
import com.example.editor.audio.MonoRepairMode
import com.example.editor.audio.SoundscapePreset
import com.example.editor.audio.StereoPcmBuffer
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase7Test {

  private fun sineStereo(freqHz: Float, durationSec: Float, amp: Float = 0.5f, sr: Int = 44100): StereoPcmBuffer {
    val n = (durationSec * sr).toInt()
    val l = FloatArray(n) { i -> (sin(2.0 * PI * freqHz * i / sr) * amp).toFloat() }
    return StereoPcmBuffer(l, l.copyOf(), sr)
  }

  private fun rmsOf(arr: FloatArray): Float {
    if (arr.isEmpty()) return 0f
    var sum = 0.0
    for (v in arr) sum += v * v
    return sqrt(sum / arr.size).toFloat()
  }

  @Test
  fun fft32BandSpectrumPeaksNearToneFrequency() {
    val sr = 44100
    val buf = sineStereo(1000f, 0.25f, amp = 0.8f, sr = sr)
    val bands = AudioDspEngine.compute32BandSpectrum(buf.left.copyOf(1024), sr, 1024)
    assertEquals(32, bands.size)
    val peakBandIdx = bands.indices.maxByOrNull { bands[it] } ?: -1
    assertTrue("Peak band $peakBandIdx should be in mid-range around 1kHz (bands 12..20)", peakBandIdx in 12..20)
    assertTrue(bands[peakBandIdx] > 0.7f)
  }

  @Test
  fun humNotch50HzAnd60HzAttenuateElectricalHum() {
    val sr = 44100
    val n = sr
    val hum50 = FloatArray(n) { i -> (sin(2.0 * PI * 50.0 * i / sr) * 0.6).toFloat() }
    val filtered = AudioDspEngine.applyHumNotchFilter(StereoPcmBuffer(hum50, hum50.copyOf(), sr), HumNotchMode.NOTCH_50HZ)
    val beforeRms = rmsOf(hum50)
    val afterRms = rmsOf(filtered.left.copyOfRange(sr / 4, n))
    assertTrue("50Hz hum RMS should drop sharply ($afterRms < ${beforeRms * 0.25f})", afterRms < beforeRms * 0.25f)
  }

  @Test
  fun spectralNoiseSubtractionReducesBroadbandFloor() {
    val sr = 44100
    val noiseOnly = AudioCreativeGenerators.generateSoundscape(SoundscapePreset.WHITE_NOISE, durationSeconds = 2, sampleRate = sr)
    val cleaned = AudioDspEngine.applySpectralNoiseSubtraction(noiseOnly, strength = 0.85f)
    assertTrue(rmsOf(cleaned.left) < rmsOf(noiseOnly.left) * 0.7f)
  }

  @Test
  fun deEsserAttenuatesHighSibilanceBand() {
    val sr = 44100
    val sibilant = sineStereo(6500f, 0.5f, amp = 0.6f, sr = sr)
    val out = AudioDspEngine.applyDeEsser(sibilant, amount = 1.0f)
    assertTrue(rmsOf(out.left) < rmsOf(sibilant.left) * 0.75f)
  }

  @Test
  fun deClickRepairsImpulseSpike() {
    val buf = sineStereo(440f, 0.1f, amp = 0.2f, sr = 44100)
    buf.left[1000] = 0.99f
    val repaired = AudioDspEngine.applyDeClick(buf, amount = 1.0f)
    assertTrue("Impulse spike should be smoothed (${abs(repaired.left[1000])} < 0.4f)", abs(repaired.left[1000]) < 0.4f)
  }

  @Test
  fun autoSilenceRemoverAnd200msCrossfadeMerge() {
    val sr = 44100
    val talk = sineStereo(350f, 0.5f, amp = 0.5f, sr = sr)
    val silence = FloatArray(sr) { 0f } // 1s silence
    val combined = StereoPcmBuffer(talk.left + silence + talk.left, talk.right + silence + talk.right, sr)
    val (jumpCut, removed) = AudioDspEngine.removeSilenceJumpCut(combined, thresholdDb = -38f, minSilenceMs = 400)
    assertTrue(removed >= 1)
    assertTrue(jumpCut.frameCount < combined.frameCount - (sr / 2))

    val merged = AudioDspEngine.mergeWithCrossfade(listOf(talk, talk), crossfadeMs = 200)
    val xfadeFrames = (0.2 * sr).toInt()
    assertEquals(talk.frameCount * 2 - xfadeFrames, merged.frameCount)
  }

  @Test
  fun midSideKaraokeCancelsCenterVocalAndMonoRepairFixesSingleChannel() {
    val sr = 44100
    val centerVocal = sineStereo(500f, 0.2f, amp = 0.7f, sr = sr)
    val karaoke = AudioDspEngine.applyMidSideProcessing(centerVocal, MidSideMode.KARAOKE_MINUS_VOCAL)
    assertTrue("L-R should cancel identical center channel", rmsOf(karaoke.left) < 0.01f)

    val leftOnly = StereoPcmBuffer(centerVocal.left, FloatArray(centerVocal.frameCount), sr)
    val repaired = AudioDspEngine.applyMonoRepair(leftOnly, MonoRepairMode.LEFT_TO_BOTH)
    assertTrue(rmsOf(repaired.right) > 0.4f)
  }

  @Test
  fun wsolaTimeStretchScalesDurationAndPitchShiftPreservesDuration() {
    val sr = 44100
    val tone = sineStereo(440f, 1.0f, amp = 0.5f, sr = sr)
    val spedUp = AudioDspEngine.applyWsolaTimeStretch(tone, tempoScale = 1.5f)
    assertTrue("Expected ~0.66s frames, got ${spedUp.frameCount}", spedUp.frameCount in (sr / 2)..(sr * 3 / 4))

    val pitched = AudioDspEngine.applyPitchShift(tone, semitones = 5f)
    assertEquals(tone.frameCount, pitched.frameCount)
  }

  @Test
  fun lufsNormalizationClippingDetectionAndAutoDucking() {
    val sr = 44100
    val quiet = sineStereo(1000f, 1.0f, amp = 0.04f, sr = sr)
    val normed = AudioDspEngine.normalizeToLufs(quiet, targetLufs = LufsTargetPreset.YOUTUBE.targetLufs)
    val lufsAfter = AudioDspEngine.measureIntegratedLufs(normed)
    assertTrue("LUFS after normalization ($lufsAfter) should approach -14 LUFS", lufsAfter in -17f..-11f)

    val clipped = sineStereo(500f, 0.2f, amp = 1.0f, sr = sr)
    val (clipCount, _) = AudioDspEngine.detectClipping(clipped)
    assertTrue(clipCount > 0)

    val voice = sineStereo(600f, 1.0f, amp = 0.6f, sr = sr)
    val music = sineStereo(200f, 1.0f, amp = 0.5f, sr = sr)
    val ducked = AudioDspEngine.mixWithAutoDucking(voice, music)
    assertEquals(voice.frameCount, ducked.frameCount)

    val mastered = AudioDspEngine.processDspChain(quiet, AudioDspChainConfig(podcastMasterOneTap = true))
    assertTrue(mastered.frameCount == quiet.frameCount)
  }

  @Test
  fun proceduralGeneratorsWavId3AndFlacWorkEndToEnd() {
    val sr = 44100
    val lofi = AudioCreativeGenerators.generateSoundscape(SoundscapePreset.LOFI_CHORDS, durationSeconds = 3, bpm = 82, sampleRate = sr)
    assertEquals(3 * sr, lofi.frameCount)
    assertTrue(rmsOf(lofi.left) > 0.02f)

    val whoosh = AudioCreativeGenerators.generateBuiltInSfx(BuiltInSfxType.WHOOSH, sr)
    assertTrue(whoosh.frameCount > 1000 && rmsOf(whoosh.left) > 0.01f)

    val looped = AudioCreativeGenerators.extendAudioLoopSeamlessly(whoosh, targetDurationMs = 4000L, crossfadeMs = 150)
    assertEquals(4 * sr, looped.frameCount)

    val bumper = AudioCreativeGenerators.mixAudioBumper(sineStereo(440f, 1.0f), whoosh, lofi, targetDurationMs = 4000L)
    assertTrue(bumper.frameCount > sr * 3)

    val wavBytes = AudioCreativeGenerators.writeWavBytes(whoosh)
    val parsed = AudioCreativeGenerators.readWavBytes(wavBytes)
    assertNotNull(parsed)
    assertEquals(whoosh.frameCount, parsed!!.frameCount)

    val id3 = AudioCreativeGenerators.buildId3v23Tag(AudioId3Metadata(title = "بودكاست", artist = "فيديوهاتك"), byteArrayOf(1, 2, 3))
    assertEquals('I'.code.toByte(), id3[0])
    assertEquals('D'.code.toByte(), id3[1])
    assertEquals('3'.code.toByte(), id3[2])

    val tmpFlac = File.createTempFile("test_phase7", ".flac")
    try {
      val flacOk = AudioCreativeGenerators.writeLosslessFlacFile(whoosh, AudioId3Metadata(title = "Test"), tmpFlac)
      assertTrue(flacOk && tmpFlac.length() > 100L)
      val magic = tmpFlac.inputStream().use { ByteArray(4).also { b -> it.read(b) } }.decodeToString()
      assertEquals("fLaC", magic)
    } finally {
      tmpFlac.delete()
    }
  }
}
