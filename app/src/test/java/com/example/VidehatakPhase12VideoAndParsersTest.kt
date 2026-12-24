package com.example

import com.example.domain.analyzer.PerceptualHashCalculator
import com.example.editor.FrameLumaSample
import com.example.editor.KeyframeEvaluator
import com.example.editor.PerspectiveWarpConfig
import com.example.editor.VideoFrameAnalyzerEngine
import com.example.editor.automation.AutomationMathAndAnalysisEngine
import com.example.editor.automation.CompressionConfig
import com.example.editor.automation.CompressionPlatformPreset
import com.example.editor.automation.MoovPlacementStatus
import com.example.editor.automation.VideoCodecChoice
import com.example.editor.doctor.CheckSeverity
import com.example.editor.doctor.MediaHealthReport
import com.example.editor.doctor.PlatformTarget
import com.example.editor.doctor.VideoDoctorComplianceAndDiffMath
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * المرحلة (12/14): اختبارات وحدات شاملة لمحركات الفيديو، الألوان، التحليل البصري، وقارئات الملفات.
 */
class VidehatakPhase12VideoAndParsersTest {

  // ---------------------------------------------------------------------------
  // 1. Target-Size Bitrate & Compression Planner
  // ---------------------------------------------------------------------------

  @Test
  fun targetSizeBitratePlannerScalesResolutionEnforcesFloorAndPrefersHevc() {
    val srcBytes = 150L * 1024L * 1024L
    val durMs = 90_000L // 1.5 min

    val plan25Mb =
      AutomationMathAndAnalysisEngine.calculateCompressionPlan(
        durationMs = durMs,
        sourceWidth = 1920,
        sourceHeight = 1080,
        sourceSizeBytes = srcBytes,
        config = CompressionConfig(targetFileSizeMb = 25.0, codec = VideoCodecChoice.H264, targetHeightPx = 1080),
      )
    assertTrue("25MB over 90s should yield >1500 kbps video", plan25Mb.videoBitrateBps > 1_500_000)
    assertTrue("Estimated size should track ~25MB", plan25Mb.estimatedSizeBytes <= 27L * 1024L * 1024L)
    assertNull(plan25Mb.warningMessage)

    // Tiny impossible size target (0.4 MB over 10 minutes) must hit 140 kbps floor, 360p step-down & emit warning
    val tightPlan =
      AutomationMathAndAnalysisEngine.calculateCompressionPlan(
        durationMs = 600_000L,
        sourceWidth = 1920,
        sourceHeight = 1080,
        sourceSizeBytes = 500L * 1024L * 1024L,
        config = CompressionConfig(targetFileSizeMb = 0.4, codec = VideoCodecChoice.H264, targetHeightPx = 1080),
      )
    assertEquals(140_000, tightPlan.videoBitrateBps)
    assertEquals(360, tightPlan.effectiveHeightPx)
    assertNotNull("Extreme target compression should warn user", tightPlan.warningMessage)

    // Zero duration & zero source bytes guard
    val zeroPlan =
      AutomationMathAndAnalysisEngine.calculateCompressionPlan(
        durationMs = 0L,
        sourceWidth = 1280,
        sourceHeight = 720,
        sourceSizeBytes = 0L,
        config = CompressionConfig(preset = CompressionPlatformPreset.WHATSAPP, codec = VideoCodecChoice.HEVC),
      )
    assertEquals(48, zeroPlan.estimatedSavingPercent)
    assertTrue(zeroPlan.effectiveHeightPx >= 240)
    assertEquals(0, zeroPlan.effectiveHeightPx % 2)
  }

  // ---------------------------------------------------------------------------
  // 2. Platform Compliance Rules
  // ---------------------------------------------------------------------------

  @Test
  fun platformComplianceChecksAspectRotationDurationSizeCodecFpsAndMoov() {
    // 1920x1080 rotated 90 degrees => effectiveWidth=1080, effectiveHeight=1920 (valid vertical Reels!)
    val rotatedReelsClip =
      MediaHealthReport(
        uriString = "content://video/10",
        displayName = "reels_rotated.mp4",
        containerFormat = "MP4",
        width = 1920,
        height = 1080,
        rotationDegrees = 90,
        fps = 60f,
        durationMs = 60_000L,
        sizeBytes = 40L * 1024L * 1024L,
        totalBitrateBps = 5_000_000L,
        videoCodecMime = "video/avc",
        audioCodecMime = "audio/mp4a-latm",
        audioSampleRateHz = 48000,
        audioChannelCount = 2,
        sha256Hex = "deadbeef",
        moovPlacement = MoovPlacementStatus.ALREADY_FAST_START,
      )
    val reelsReport = VideoDoctorComplianceAndDiffMath.evaluatePlatformCompliance(rotatedReelsClip, PlatformTarget.INSTAGRAM_REELS)
    assertTrue("90-deg rotated 1920x1080 is effectively vertical 9:16", reelsReport.isReadyToUpload)
    assertEquals(100, reelsReport.scorePercent)

    // Violate horizontal orientation + oversized + excessive duration + high FPS + non-H264 codec + slow moov
    val nonCompliant =
      rotatedReelsClip.copy(
        rotationDegrees = 0,
        fps = 120f,
        durationMs = 240_000L,
        sizeBytes = 200L * 1024L * 1024L,
        videoCodecMime = "video/x-vnd.on2.vp9",
        moovPlacement = MoovPlacementStatus.NEEDS_RELOCATION,
      )
    val tiktokReport = VideoDoctorComplianceAndDiffMath.evaluatePlatformCompliance(nonCompliant, PlatformTarget.TIKTOK)
    assertTrue("Wrong aspect + 120fps + needs moov should reduce score", tiktokReport.scorePercent < 90)
    assertTrue(tiktokReport.checks.any { it.severity == CheckSeverity.WARN })

    val waReport = VideoDoctorComplianceAndDiffMath.evaluatePlatformCompliance(nonCompliant, PlatformTarget.WHATSAPP)
    assertFalse("Oversized 200MB 240s VP9 must FAIL WhatsApp", waReport.isReadyToUpload)
    assertTrue(waReport.checks.count { it.severity == CheckSeverity.FAIL } >= 3)
  }

  // ---------------------------------------------------------------------------
  // 3. Perceptual dHash & Multi-Frame Distance
  // ---------------------------------------------------------------------------

  @Test
  fun perceptualDHashHandlesGradientsInvalidLengthsMultiFrameAndCsvRoundTrip() {
    // Strictly increasing horizontal ramp => every bit = 1 => all-ones 64-bit hash (-1L)
    val ramp = IntArray(72) { idx -> (idx % 9) * 30 }
    assertEquals(-1L, PerceptualHashCalculator.computeDHashFromLuma(ramp))

    // Strictly decreasing horizontal ramp => every bit = 0 => 0L
    val reverseRamp = IntArray(72) { idx -> (8 - (idx % 9)) * 30 }
    assertEquals(0L, PerceptualHashCalculator.computeDHashFromLuma(reverseRamp))
    assertEquals(64, PerceptualHashCalculator.hammingDistance(-1L, 0L))
    assertEquals(0, PerceptualHashCalculator.similarityPercent(64))
    assertEquals(100, PerceptualHashCalculator.similarityPercent(0))

    // Invalid size (< 72) throws IllegalArgumentException via require()
    var threwInvalidSize = false
    try {
      PerceptualHashCalculator.computeDHashFromLuma(IntArray(64) { 100 })
    } catch (_: IllegalArgumentException) {
      threwInvalidSize = true
    }
    assertTrue("Expected IllegalArgumentException for !=72 luma size", threwInvalidSize)

    // Multi-frame distance & CSV encoding/decoding
    assertEquals(64, PerceptualHashCalculator.multiFrameDistance(emptyList(), listOf(1L)))
    val seqA = listOf(0x0F0F0F0F0F0F0F0FL, 0x1111111111111111L)
    val seqB = listOf(0x0F0F0F0F0F0F0F0EL, 0x1111111111111113L) // diff 1 + 1 bit = avg 1
    assertEquals(1, PerceptualHashCalculator.multiFrameDistance(seqA, seqB))

    val csv = PerceptualHashCalculator.encodeHashesCsv(seqA)
    assertEquals(seqA, PerceptualHashCalculator.decodeHashesCsv(csv))
    assertTrue(PerceptualHashCalculator.decodeHashesCsv(" , invalid , ").isEmpty())
  }

  // ---------------------------------------------------------------------------
  // 4. Scene-Cut & Black/Frozen Frame Luma Delta Analyzer
  // ---------------------------------------------------------------------------

  @Test
  fun sceneCutAnalyzerDetectsBlackIntrosFrozenRunsAndAbruptCuts() {
    assertEquals(emptyList<Long>(), VideoFrameAnalyzerEngine.analyzeSceneCutsAndBlackFrames(emptyList(), 0L).sceneCutTimestampsMs)

    val n = 16 * 16
    val black = FloatArray(n) { 4f }
    val scene1 = FloatArray(n) { 95f }
    val scene2 = FloatArray(n) { 185f }
    val scene3 = FloatArray(n) { 42f }

    val samples =
      listOf(
        FrameLumaSample(0L, black),
        FrameLumaSample(400L, black),
        FrameLumaSample(800L, scene1),
        FrameLumaSample(1200L, scene1), // frozen diff = 0
        FrameLumaSample(1600L, scene2), // scene cut (+90 delta)
        FrameLumaSample(2000L, scene3), // debounced (< 800ms after 1600L)
        FrameLumaSample(2600L, scene1), // scene cut after cooldown
        FrameLumaSample(3200L, black), // trailing black
      )

    val result = VideoFrameAnalyzerEngine.analyzeSceneCutsAndBlackFrames(samples, totalDurationMs = 3600L)
    assertEquals(listOf(800L, 1600L, 2600L), result.sceneCutTimestampsMs)
    assertTrue("Expected leading/frozen/trailing ranges", result.blackOrFrozenRangesMs.size >= 2)
    assertEquals(800L, result.recommendedTrimStartMs)
    assertTrue(result.recommendedTrimEndMs <= 3200L)
  }

  // ---------------------------------------------------------------------------
  // 5. Black Bar Crop Detector (Letterbox + Pillarbox)
  // ---------------------------------------------------------------------------

  @Test
  fun blackBarDetectorIdentifiesLetterboxPillarboxAndCleanFrames() {
    val w = 20
    val h = 20

    // Empty / invalid dims fallback to default crop
    assertTrue(VideoFrameAnalyzerEngine.detectBlackBarCrop(emptyList(), w, h).isDefault)
    assertTrue(VideoFrameAnalyzerEngine.detectBlackBarCrop(listOf(FloatArray(16)), 4, 4).isDefault)

    // Full bright frame => default crop
    val clean = FloatArray(w * h) { 180f }
    assertTrue(VideoFrameAnalyzerEngine.detectBlackBarCrop(listOf(clean), w, h).isDefault)

    // Pillarbox: left 4 cols & right 4 cols black
    val pillarbox = FloatArray(w * h) { idx ->
      val x = idx % w
      if (x < 4 || x >= 16) 3f else 200f
    }
    val pillarCrop = VideoFrameAnalyzerEngine.detectBlackBarCrop(listOf(pillarbox), w, h)
    assertFalse(pillarCrop.isDefault)
    assertTrue("Left bar should move left > -0.8 (got ${pillarCrop.left})", pillarCrop.left > -0.8f)
    assertTrue("Right bar should move right < 0.8 (got ${pillarCrop.right})", pillarCrop.right < 0.8f)
    assertEquals(1f, pillarCrop.top, 0.01f)
    assertEquals(-1f, pillarCrop.bottom, 0.01f)

    // Letterbox + Pillarbox combined frame
    val boxed = FloatArray(w * h) { idx ->
      val x = idx % w
      val y = idx / w
      if (x < 3 || x >= 17 || y < 3 || y >= 17) 5f else 190f
    }
    val boxedCrop = VideoFrameAnalyzerEngine.detectBlackBarCrop(listOf(boxed), w, h)
    assertTrue(boxedCrop.left > -0.85f && boxedCrop.right < 0.85f)
    assertTrue(boxedCrop.bottom > -0.85f && boxedCrop.top < 0.85f)
  }

  // ---------------------------------------------------------------------------
  // 6. Camera Shake Stabilization Smoothing (EIS)
  // ---------------------------------------------------------------------------

  @Test
  fun stabilizationSmoothingCompensatesHighFrequencyJitterWithinBounds() {
    val w = 32
    val h = 24
    // Fewer than 3 samples returns empty
    assertTrue(VideoFrameAnalyzerEngine.estimateAndSmoothMotionPath(listOf(FrameLumaSample(0L, FloatArray(w * h))), w, h).isEmpty())

    // High-frequency horizontal & vertical jitter of bright target box
    val jitterFrames =
      (0 until 10).map { i ->
        val luma = FloatArray(w * h) { 18f }
        val cx = 12 + if (i % 2 == 0) -2 else 2
        val cy = 8 + if (i % 2 == 0) 1 else -1
        for (y in cy until cy + 6) {
          for (x in cx until cx + 6) {
            luma[y * w + x] = 230f
          }
        }
        FrameLumaSample(i * 100L, luma)
      }

    val strong = VideoFrameAnalyzerEngine.estimateAndSmoothMotionPath(jitterFrames, w, h, strength = 1.0f)
    val lowStrength = VideoFrameAnalyzerEngine.estimateAndSmoothMotionPath(jitterFrames, w, h, strength = 0.15f)

    assertEquals(10, strong.size)
    assertTrue(strong.all { abs(it.dxNorm) <= 0.12f && abs(it.dyNorm) <= 0.12f })
    assertTrue("EIS should generate non-zero corrective shifts", strong.any { abs(it.dxNorm) > 0.002f })
    val strongPeak = strong.maxOf { abs(it.dxNorm) }
    val lowPeak = lowStrength.maxOf { abs(it.dxNorm) }
    assertTrue("Higher EIS strength should yield stronger correction ($strongPeak > $lowPeak)", strongPeak > lowPeak * 2f)
  }

  // ---------------------------------------------------------------------------
  // 7. 4-Corner Homography Matrix
  // ---------------------------------------------------------------------------

  @Test
  fun fourCornerHomographyMapsAllWarpedCornersBackAndGuardsDegenerateQuads() {
    val identity = KeyframeEvaluator.computeInverseHomography3x3(PerspectiveWarpConfig(enabled = false))
    assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), identity, 1e-6f)

    val warp =
      PerspectiveWarpConfig(
        enabled = true,
        bottomLeftX = -0.08f, bottomLeftY = 0.05f,
        bottomRightX = 0.10f, bottomRightY = -0.04f,
        topRightX = -0.12f, topRightY = 0.07f,
        topLeftX = 0.09f, topLeftY = -0.06f,
      )
    val invH = KeyframeEvaluator.computeInverseHomography3x3(warp)

    val corners =
      listOf(
        Triple(warp.bottomLeftX, warp.bottomLeftY, 0f to 0f),
        Triple(1f + warp.bottomRightX, warp.bottomRightY, 1f to 0f),
        Triple(1f + warp.topRightX, 1f + warp.topRightY, 1f to 1f),
        Triple(warp.topLeftX, 1f + warp.topLeftY, 0f to 1f),
      )
    for ((dx, dy, expected) in corners) {
      val (u, v) = KeyframeEvaluator.projectUv(invH, dx, dy)
      assertEquals(expected.first, u, 0.005f)
      assertEquals(expected.second, v, 0.005f)
    }

    // Degenerate collapsed quad (all corners moved to (0.5, 0.5)) must safely fall back to identity without NaN
    val collapsed =
      PerspectiveWarpConfig(
        enabled = true,
        bottomLeftX = 0.5f, bottomLeftY = 0.5f,
        bottomRightX = -0.5f, bottomRightY = 0.5f,
        topRightX = -0.5f, topRightY = -0.5f,
        topLeftX = 0.5f, topLeftY = -0.5f,
      )
    val safeFallback = KeyframeEvaluator.computeInverseHomography3x3(collapsed)
    assertTrue(safeFallback.all { it.isFinite() })
    assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), safeFallback, 1e-5f)
  }
}
