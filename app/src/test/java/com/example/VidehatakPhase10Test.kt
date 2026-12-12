package com.example

import com.example.capture.CameraAnalysisMathEngine
import com.example.capture.DigitalClapperAndReactionEngine
import com.example.capture.SelfieSegmentationEngine
import com.example.ui.navigation.VidehatakRoadmap
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase10Test {

  @Test
  fun analyzeLumaPlane_detectsZebraSobelEdgesAndMotion() {
    val w = 64
    val h = 48
    // Checkerboard high-contrast + right-half bright overexposed region (>= 235)
    val frame1 =
      ByteArray(w * h) { idx ->
        val x = idx % w
        val y = idx / w
        if (x > w / 2) 248.toByte()
        else if ((x / 4 + y / 4) % 2 == 0) 20.toByte() else 200.toByte()
      }
    val frame2 =
      ByteArray(w * h) { idx ->
        val x = idx % w
        if (x > w / 2) 40.toByte() else 220.toByte()
      }

    val res1 = CameraAnalysisMathEngine.analyzeLumaPlane(frame1, w, h, enableZebra = true, enableFocusPeaking = true)
    assertEquals(24, res1.snapshot.lumaHistogram.size)
    assertTrue("Expected overexposed >= 30%", res1.snapshot.overexposedPercent >= 30f)
    assertTrue("Expected zebra points", res1.snapshot.zebraCellsNormalized.isNotEmpty())
    assertTrue("Expected Sobel focus peaking points", res1.snapshot.focusPeakingNormalized.isNotEmpty())
    assertTrue("Expected high sharpness", res1.snapshot.focusSharpnessPercent > 20)

    val res2 = CameraAnalysisMathEngine.analyzeLumaPlane(frame2, w, h, previousDownsampled = res1.downsampled64x48)
    assertTrue("Expected significant frame motion delta", res2.snapshot.motionDeltaPercent > 15f)
  }

  @Test
  fun acousticDetector_distinguishesSilenceSpeechAndClap() {
    val silence = ShortArray(1024) { 0 }
    val silenceRes = CameraAnalysisMathEngine.detectAcousticClapAndVoice(silence)
    assertFalse(silenceRes.isVoiceSpeaking)
    assertFalse(silenceRes.isClapDetected)

    // Steady speech-level sine (amplitude ~0.12 => RMS ~0.085, crest ~1.41)
    val speech =
      ShortArray(1024) { i ->
        (kotlin.math.sin(2.0 * Math.PI * 220.0 * i / 16000.0) * (0.12 * Short.MAX_VALUE)).toInt().toShort()
      }
    val speechRes = CameraAnalysisMathEngine.detectAcousticClapAndVoice(speech)
    assertTrue("Expected voice speaking true", speechRes.isVoiceSpeaking)
    assertFalse("Steady speech should not trigger clap", speechRes.isClapDetected)

    // Sharp transient impulse (high peak >= 0.85 with low background RMS -> high crest >= 4)
    val clap = ShortArray(1024) { 80 }
    clap[200] = (0.90 * Short.MAX_VALUE).toInt().toShort()
    clap[201] = (-0.88 * Short.MAX_VALUE).toInt().toShort()
    val clapRes = CameraAnalysisMathEngine.detectAcousticClapAndVoice(clap)
    assertTrue("Impulse must detect clap", clapRes.isClapDetected)
  }

  @Test
  fun horizonRollCalculator_computesAccurateTiltDegrees() {
    val levelPortrait = CameraAnalysisMathEngine.computeHorizonRollDegrees(0f, 9.81f, landscapeMode = false)
    assertTrue(abs(levelPortrait) < 0.1f)

    val tilted45 = CameraAnalysisMathEngine.computeHorizonRollDegrees(6.93f, 6.93f, landscapeMode = false)
    assertTrue(abs(tilted45 - 45f) < 1.0f)
  }

  @Test
  fun clapper1kHzSynth_generatesDecayingToneBurst() {
    val pcm = DigitalClapperAndReactionEngine.synthesize1kHzClapPcm(sampleRate = 44100, durationMs = 110)
    assertTrue(pcm.size > 4000)
    val maxPeak = pcm.maxOf { abs(it.toInt()) }
    assertTrue("Expected strong peak amplitude", maxPeak > 20_000)
    val tailPeak = pcm.takeLast(300).maxOf { abs(it.toInt()) }
    assertTrue("Expected decaying tail < initial peak", tailPeak < maxPeak / 3)
  }

  @Test
  fun selfieSegmentationMaskBlend_handlesTransparentStickerAndBackdrop() {
    val w = 2
    val h = 2
    val fg = intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFFFFFFFF.toInt())
    val bg = intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt())
    val mask = floatArrayOf(1.0f, 0.0f, 0.9f, 0.1f)

    val sticker = SelfieSegmentationEngine.blendForegroundMask(fg, null, mask, w, h)
    assertEquals(255, (sticker[0] ushr 24) and 0xFF)
    assertEquals(0, (sticker[1] ushr 24) and 0xFF)

    val replaced = SelfieSegmentationEngine.blendForegroundMask(fg, bg, mask, w, h)
    assertEquals(0xFFFF0000.toInt(), replaced[0])
    assertEquals(0xFF000000.toInt(), replaced[1])
  }

  @Test
  fun roadmapMarksPhase10Completed() {
    val p10 = VidehatakRoadmap.phases.first { it.phaseNumber == 10 }
    assertTrue(p10.isCompleted)
  }
}
