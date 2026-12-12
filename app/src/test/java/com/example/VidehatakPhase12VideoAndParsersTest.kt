package com.example

import com.example.domain.analyzer.PerceptualHashCalculator
import com.example.download.HlsM3u8Downloader
import com.example.download.VttToSrtConverter
import com.example.editor.ColorLabEngine
import com.example.editor.EditorSubtitleCue
import com.example.editor.FrameLumaSample
import com.example.editor.KeyframeEvaluator
import com.example.editor.PerspectiveWarpConfig
import com.example.editor.SubtitleEditorEngine
import com.example.editor.VideoChapter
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
import com.example.player.SubtitleParserAndStudyEngine
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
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

  private fun argb(r: Int, g: Int, b: Int): Int =
    (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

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

  // ---------------------------------------------------------------------------
  // 8. Reinhard Color Match
  // ---------------------------------------------------------------------------

  @Test
  fun reinhardColorMatchShiftsToneContrastAndHandlesIdenticalOrEmptyInputs() {
    val coolDark = IntArray(40) { i -> argb(30 + (i % 5) * 4, 60 + (i % 5) * 3, 130 + (i % 5) * 4) }
    val warmBright = IntArray(40) { i -> argb(210 + (i % 5) * 8, 175 + (i % 5) * 6, 80 + (i % 5) * 4) }

    val matched = ColorLabEngine.computeReinhardColorMatch(coolDark, warmBright)
    assertTrue("Brightness should increase (${matched.brightness})", matched.brightness > 0.15f)
    assertTrue("Temperature should warm up (${matched.temperature})", matched.temperature > 0.30f)
    assertTrue("Red WB gain should exceed blue WB gain", matched.wbGainR > matched.wbGainB)

    // Matching an image with sufficient luma variance with itself -> neutral brightness/temp/tint/contrast
    val variedSource = IntArray(40) { i ->
      val v = 30 + (i * 5)
      argb(v, (v + 15).coerceAtMost(255), (v + 30).coerceAtMost(255))
    }
    val selfMatched = ColorLabEngine.computeReinhardColorMatch(variedSource, variedSource)
    assertEquals(0f, selfMatched.brightness, 0.001f)
    assertEquals(0f, selfMatched.temperature, 0.001f)
    assertEquals(0f, selfMatched.tint, 0.001f)
    assertEquals(1f, selfMatched.contrast, 0.001f)

    // Empty arrays safely return default config
    val emptyFallback = ColorLabEngine.computeReinhardColorMatch(IntArray(0), warmBright)
    assertTrue(emptyFallback.isDefault)
  }

  // ---------------------------------------------------------------------------
  // 9. White Balance Multipliers
  // ---------------------------------------------------------------------------

  @Test
  fun whiteBalanceNeutralizesWarmCoolGreenCastsAndClampsPureBlack() {
    // Warm orange cast (high R, lower B) => B gain > R gain
    val warmCast = ColorLabEngine.computeWhiteBalanceFromPixel(argb(230, 170, 90))
    assertTrue(warmCast.wbGainB > warmCast.wbGainR)

    // Cool blue cast (high B, lower R) => R gain > B gain
    val coolCast = ColorLabEngine.computeWhiteBalanceFromPixel(argb(90, 160, 235))
    assertTrue(coolCast.wbGainR > coolCast.wbGainB)

    // Neutral gray => gains ~ 1.0
    val neutral = ColorLabEngine.computeWhiteBalanceFromPixel(argb(140, 140, 140))
    assertEquals(1f, neutral.wbGainR, 0.01f)
    assertEquals(1f, neutral.wbGainG, 0.01f)
    assertEquals(1f, neutral.wbGainB, 0.01f)

    // Pure black must clamp without NaN or Inf
    val pureBlack = ColorLabEngine.computeWhiteBalanceFromPixel(argb(0, 0, 0))
    assertEquals(1f, pureBlack.wbGainR, 0.01f)
    assertTrue(pureBlack.wbGainR.isFinite() && pureBlack.wbGainG.isFinite() && pureBlack.wbGainB.isFinite())
  }

  // ---------------------------------------------------------------------------
  // 10. .srt Parser, Auto-Break, Overlap Fixer & Study Search
  // ---------------------------------------------------------------------------

  @Test
  fun srtParserAutoBreakOverlapFixerAndStudySyncHandleComplexAndMalformedInputs() {
    assertTrue(SubtitleParserAndStudyEngine.parse("").isEmpty())
    assertTrue(SubtitleParserAndStudyEngine.parse("invalid\nno timestamps here").isEmpty())

    // Out-of-order and overlapping cues + long Arabic cue needing multi-cue split
    val rawSrt =
      """
      1
      00:00:05,000 --> 00:00:07,000
      جملة ثانية متأخرة ولكن مكتوبة أولاً

      2
      00:00:01,000 --> 00:00:06,200
      هذه ترجمة عربية طويلة جداً تحتاج إلى تقسيم تلقائي متوازن إلى عدة مقاطع متتابعة لكي لا تتجاوز العرض المسموح على الشاشة

      3
      00:00:08,500 --> 00:00:07,000
      توقيت معكوس يجب تجاهله
      """.trimIndent()

    val parsed = SubtitleParserAndStudyEngine.parse(rawSrt)
    assertEquals("Reversed end<start cue should be dropped", 2, parsed.size)
    assertTrue("Parser sorts cues chronologically", parsed[0].startMs < parsed[1].startMs)

    val imported = SubtitleEditorEngine.importFromSrtText(rawSrt)
    val fixed = SubtitleEditorEngine.fixOverlappingCues(imported, minGapMs = 100L)
    assertTrue("No cue overlap allowed after fix", fixed[1].startMs >= fixed[0].endMs + 100L)

    val broken = SubtitleEditorEngine.autoBreakLongLines(fixed, maxCharsPerLine = 24)
    assertTrue("Long cue should split into multiple sub-cues", broken.size >= 3)
    assertTrue("Each sub-cue line should stay readable", broken.all { cue -> cue.text.lines().size <= 2 })

    // Export -> re-import preserves cue count & timestamps
    val exported = SubtitleEditorEngine.exportToSrtText(broken)
    val roundTrip = SubtitleEditorEngine.importFromSrtText(exported)
    assertEquals(broken.size, roundTrip.size)
    assertEquals("", SubtitleEditorEngine.exportToSrtText(emptyList()))

    // Study active cue + syncOffsetMs + search
    val studyCues = SubtitleParserAndStudyEngine.parse(exported)
    val firstCue = studyCues.first()
    val hitWithOffset = SubtitleParserAndStudyEngine.findActiveCue(studyCues, firstCue.startMs + 600L, syncOffsetMs = 500L)
    assertNotNull(hitWithOffset)
    assertTrue(SubtitleParserAndStudyEngine.searchCues(studyCues, "تقسيم").isNotEmpty())
  }

  // ---------------------------------------------------------------------------
  // 11. .vtt Converter
  // ---------------------------------------------------------------------------

  @Test
  fun vttConverterNormalizesTimestampsStripsTagsDeduplicatesAndHandlesBlankInput() {
    assertEquals("", VttToSrtConverter.convert(""))
    assertEquals("", VttToSrtConverter.convert("WEBVTT\n\nNOTE comment only\n"))

    val rawVtt =
      """
      WEBVTT
      Kind: captions

      NOTE ignored note block

      00:01.250 --> 00:03.000 align:center
      <c.colorE5E5E5>مرحباً بكم</c>

      00:03.000 --> 00:05.500
      <i>مرحباً بكم</i>

      01:02:03.400 --> 01:02:06.800
      <v Speaker>الدرس الأول</v>
      """.trimIndent()

    val srt = VttToSrtConverter.convert(rawVtt)
    assertFalse(srt.contains("WEBVTT"))
    assertFalse(srt.contains("NOTE"))
    assertFalse(srt.contains("<c"))
    assertFalse(srt.contains("<v"))
    assertTrue("Adjacent identical cues merge endMs", srt.contains("00:00:01,250 --> 00:00:05,500"))
    assertTrue("HH:MM:SS.mmm preserves hours", srt.contains("01:02:03,400 --> 01:02:06,800"))
    assertTrue(srt.contains("الدرس الأول"))
  }

  // ---------------------------------------------------------------------------
  // 12. M3U8 Parser & AES-128 Decryptor
  // ---------------------------------------------------------------------------

  @Test
  fun m3u8ParserAndAes128DecryptorHandleMasterMediaAndBothIvModes() {
    val masterM3u8 =
      """
      #EXTM3U
      #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
      low/prog.m3u8
      #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080
      https://cdn.example.com/high/prog.m3u8
      """.trimIndent()

    val master = HlsM3u8Downloader.parseM3u8("https://cdn.example.com/video/master.m3u8", masterM3u8)
    assertTrue(master.isMaster)
    assertEquals(2, master.variants.size)
    assertEquals("https://cdn.example.com/high/prog.m3u8", master.variants.first().url)
    assertEquals("https://cdn.example.com/video/low/prog.m3u8", master.variants.last().url)

    val explicitIvHex = "0x00112233445566778899AABBCCDDEEFF"
    val mediaM3u8 =
      """
      #EXTM3U
      #EXT-X-MEDIA-SEQUENCE:42
      #EXT-X-KEY:METHOD=AES-128,URI="../keys/main.key",IV=$explicitIvHex
      #EXTINF:6.0,
      seg42.ts
      #EXT-X-KEY:METHOD=AES-128,URI="https://cdn.example.com/keys/next.key"
      #EXTINF:6.0,
      seg43.ts
      """.trimIndent()

    val media = HlsM3u8Downloader.parseM3u8("https://cdn.example.com/streams/index.m3u8", mediaM3u8)
    assertFalse(media.isMaster)
    assertEquals(2, media.segments.size)
    assertEquals(42L, media.segments[0].mediaSequence)
    assertEquals("https://cdn.example.com/keys/main.key", media.segments[0].keyUri)
    assertEquals("00112233445566778899AABBCCDDEEFF", media.segments[0].ivHex)
    assertEquals(43L, media.segments[1].mediaSequence)
    assertNull(media.segments[1].ivHex)

    // AES-128 CBC decrypt round-trip with explicit IV AND sequence-derived IV
    val key = ByteArray(16) { (it * 7 + 3).toByte() }
    val plain = "TS-PACKET-DATA-VIDEHATAK-1234567890".toByteArray()

    // Explicit IV test
    val explicitIvBytes =
      byteArrayOf(
        0x00, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77,
        0x88.toByte(), 0x99.toByte(), 0xAA.toByte(), 0xBB.toByte(),
        0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte(),
      )
    val c1 = Cipher.getInstance("AES/CBC/PKCS5Padding")
    c1.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(explicitIvBytes))
    val dec1 = HlsM3u8Downloader.decryptAes128Segment(c1.doFinal(plain), key, mediaSequence = 42L, explicitIvHex = explicitIvHex)
    assertArrayEquals(plain, dec1)

    // Sequence-derived IV test (big-endian Long in bytes 8..15)
    val seqIv = ByteArray(16)
    ByteBuffer.wrap(seqIv, 8, 8).putLong(43L)
    val c2 = Cipher.getInstance("AES/CBC/PKCS5Padding")
    c2.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(seqIv))
    val dec2 = HlsM3u8Downloader.decryptAes128Segment(c2.doFinal(plain), key, mediaSequence = 43L, explicitIvHex = null)
    assertArrayEquals(plain, dec2)
  }

  // ---------------------------------------------------------------------------
  // 13. .cube 3D LUT Parser & Built-in LUTs
  // ---------------------------------------------------------------------------

  @Test
  fun cubeLutParserRespectsRFastestOrderingDomainScalingAndRejectsInvalidFiles() {
    // 2x2x2 cube with R varying fastest, G middle, B slowest, plus DOMAIN_MIN/MAX [0..2]
    val cubeText =
      """
      # Comment line
      TITLE "Custom Domain Test"
      LUT_3D_SIZE 2
      DOMAIN_MIN 0.0 0.0 0.0
      DOMAIN_MAX 2.0 2.0 2.0
      0.0 0.0 0.0
      2.0 0.0 0.0
      0.0 2.0 0.0
      2.0 2.0 0.0
      0.0 0.0 2.0
      2.0 0.0 2.0
      0.0 2.0 2.0
      2.0 2.0 2.0
      """.trimIndent()

    val parsed = ColorLabEngine.parseCubeLut(cubeText)
    assertNotNull(parsed)
    assertEquals("Custom Domain Test", parsed!!.title)
    assertEquals(2, parsed.size)
    // Verify R-fastest indexing cube[r][g][b]
    assertEquals(argb(255, 0, 0), parsed.cubeRgbInts[1][0][0]) // (R=1,G=0,B=0)
    assertEquals(argb(0, 255, 0), parsed.cubeRgbInts[0][1][0]) // (R=0,G=1,B=0)
    assertEquals(argb(0, 0, 255), parsed.cubeRgbInts[0][0][1]) // (R=0,G=0,B=1)
    assertEquals(argb(255, 255, 255), parsed.cubeRgbInts[1][1][1])

    // Invalid size / missing triplets rejected
    assertNull(ColorLabEngine.parseCubeLut("LUT_3D_SIZE 1\n0 0 0\n"))
    assertNull(ColorLabEngine.parseCubeLut("LUT_3D_SIZE 3\n0 0 0\n1 1 1\n"))
    assertNull(ColorLabEngine.parseCubeLut(""))

    // All built-in presets produce valid opaque ARGB cubes
    for (preset in ColorLabEngine.builtInLutPresets) {
      val arr = ColorLabEngine.buildBuiltInCubeArray(preset.id, size = 9)
      assertEquals(9, arr.size)
      assertEquals(0xFF, (arr[4][4][4] ushr 24) and 0xFF)
    }
  }

  // ---------------------------------------------------------------------------
  // 14. YouTube Chapters Formatter
  // ---------------------------------------------------------------------------

  @Test
  fun youtubeChaptersFormatterSortsHandlesHourMarksBlankTitlesAndEmptyLists() {
    assertEquals("", SubtitleEditorEngine.formatYouTubeChapters(emptyList()))

    val chapters =
      listOf(
        VideoChapter("c3", 3_605_000L, "التصدير النهائي"),
        VideoChapter("c1", -500L, ""),
        VideoChapter("c2", 125_000L, "  مختبر الألوان  "),
      )
    val lines = SubtitleEditorEngine.formatYouTubeChapters(chapters).lines()
    assertEquals(3, lines.size)
    assertEquals("00:00 فصل", lines[0])
    assertEquals("02:05 مختبر الألوان", lines[1])
    assertEquals("1:00:05 التصدير النهائي", lines[2])
  }

  @Test
  fun roadmapMarksPhaseTwelveAsCompleted() {
    val phase12 = com.example.ui.navigation.VidehatakRoadmap.phases.first { it.phaseNumber == 12 }
    assertTrue("Phase 12 should be marked completed in VidehatakRoadmap", phase12.isCompleted)
  }
}
