package com.example

import com.example.editor.VideoChapter
import com.example.editor.audio.StereoPcmBuffer
import com.example.editor.automation.AutomationMathAndAnalysisEngine
import com.example.editor.automation.CompressionConfig
import com.example.editor.automation.CompressionPlatformPreset
import com.example.editor.automation.MoovPlacementStatus
import com.example.editor.automation.Mp4FastStartRelocator
import com.example.editor.automation.VideoCodecChoice
import com.example.editor.automation.VideoSplitMode
import com.example.ui.navigation.VidehatakRoadmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase8Test {

  @Test
  fun beatSyncPeakDetectionIdentifiesRhythmicPulsesAndAlignsSlides() {
    val sr = 44100
    val durationSec = 6
    val totalFrames = sr * durationSec
    val pcm = FloatArray(totalFrames)

    // Inject clear rhythmic drum-like bursts every 0.5s (= 120 BPM)
    val beatStep = sr / 2
    var b = 0
    while (b + 3000 < totalFrames) {
      for (i in 0 until 3000) {
        val env = 1f - (i / 3000f)
        pcm[b + i] = (sin(2.0 * PI * 140.0 * i / sr) * env * 0.9).toFloat()
      }
      b += beatStep
    }

    val analysis = AutomationMathAndAnalysisEngine.detectAudioBeatPeaks(StereoPcmBuffer(pcm, pcm.copyOf(), sr))
    assertTrue("Should detect rhythmic beats (found ${analysis.beatTimestampsMs.size})", analysis.beatTimestampsMs.size >= 8)
    assertTrue("Estimated BPM should be near 120 (got ${analysis.estimatedBpm})", analysis.estimatedBpm in 105..135)

    val slideDurations =
      AutomationMathAndAnalysisEngine.computeBeatSyncedSlideDurations(
        slideCount = 4,
        beatsMs = analysis.beatTimestampsMs,
        fallbackSlideMs = 1500L,
      )
    assertEquals(4, slideDurations.size)
    assertTrue(slideDurations.all { it in 850L..4500L })
  }

  @Test
  fun smartCompressionPlannerCalculatesOneTapCustomMbAndHevcSavings() {
    val durMs = 120_000L // 2 minutes
    val srcBytes = 120L * 1024L * 1024L

    val plan10Mb =
      AutomationMathAndAnalysisEngine.calculateCompressionPlan(
        durationMs = durMs,
        sourceWidth = 1920,
        sourceHeight = 1080,
        sourceSizeBytes = srcBytes,
        config = CompressionConfig(targetFileSizeMb = 10.0, codec = VideoCodecChoice.H264, targetHeightPx = 1080),
      )
    // Target ~10MB for 120s requires tight bitrate and automatic downscaling below 1080p
    assertTrue("Expected downscaling below 1080p, got ${plan10Mb.effectiveHeightPx}", plan10Mb.effectiveHeightPx <= 720)
    assertTrue(plan10Mb.estimatedSizeBytes <= 11L * 1024L * 1024L)
    assertTrue(plan10Mb.estimatedSavingPercent > 80)

    val h264Preset =
      AutomationMathAndAnalysisEngine.calculateCompressionPlan(
        durationMs = 60_000L,
        sourceWidth = 1920,
        sourceHeight = 1080,
        sourceSizeBytes = 60L * 1024L * 1024L,
        config = CompressionConfig(preset = CompressionPlatformPreset.YOUTUBE_HD, codec = VideoCodecChoice.H264, targetHeightPx = 1080, videoBitrateKbps = 8000, targetFileSizeMb = null),
      )
    val hevcPreset =
      AutomationMathAndAnalysisEngine.calculateCompressionPlan(
        durationMs = 60_000L,
        sourceWidth = 1920,
        sourceHeight = 1080,
        sourceSizeBytes = 60L * 1024L * 1024L,
        config = CompressionConfig(preset = CompressionPlatformPreset.YOUTUBE_HD, codec = VideoCodecChoice.HEVC, targetHeightPx = 1080, videoBitrateKbps = 8000, targetFileSizeMb = null),
      )
    assertTrue("HEVC should estimate smaller output than H.264", hevcPreset.estimatedSizeBytes < h264Preset.estimatedSizeBytes)
  }

  @Test
  fun articleScriptSegmenterSplitsArabicSentencesIntoTimedSlides() {
    val script =
      "أهلاً بكم في تطبيق فيديوهاتك الاحترافي. يمكنك الآن تحويل أي مقال طويل إلى فيديو ريلز متكامل مع تعليق صوتي عربي متزامن ومؤثرات بصرية جذابة!"
    val slides = AutomationMathAndAnalysisEngine.segmentArticleIntoSlides(script, speechRate = 1.0f, maxWordsPerSlide = 8)
    assertTrue("Should produce multiple timed slides", slides.size >= 3)
    assertTrue(slides.all { it.text.isNotBlank() && it.durationMs in 1600L..8500L })
  }

  @Test
  fun multiModeSplitterPlansAllSixSplittingModesAccurately() {
    val durMs = 125_000L
    val totalBytes = 50L * 1024L * 1024L

    val s30 = AutomationMathAndAnalysisEngine.planSplitSegments(durMs, totalBytes, VideoSplitMode.STATUS_30S, 30)
    assertEquals(5, s30.size)
    assertEquals(0L, s30.first().startMs)
    assertEquals(durMs, s30.last().endMs)

    val s60 = AutomationMathAndAnalysisEngine.planSplitSegments(durMs, totalBytes, VideoSplitMode.STATUS_60S, 60)
    assertEquals(3, s60.size)

    val byCount = AutomationMathAndAnalysisEngine.planSplitSegments(durMs, totalBytes, VideoSplitMode.BY_COUNT, 4)
    assertEquals(4, byCount.size)
    assertEquals(durMs, byCount.last().endMs)

    val bySize = AutomationMathAndAnalysisEngine.planSplitSegments(durMs, totalBytes, VideoSplitMode.BY_SIZE_MB, 20)
    assertTrue("50MB split into <=20MB chunks should produce >= 2 parts", bySize.size >= 2)

    val byChapters =
      AutomationMathAndAnalysisEngine.planSplitSegments(
        durMs,
        totalBytes,
        VideoSplitMode.BY_CHAPTERS,
        1,
        chapters =
          listOf(
            VideoChapter(id = "c1", startMs = 0L, title = "مقدمة"),
            VideoChapter(id = "c2", startMs = 30_000L, title = "الشرح"),
            VideoChapter(id = "c3", startMs = 90_000L, title = "الخاتمة"),
          ),
      )
    assertEquals(3, byChapters.size)
    assertEquals("الشرح", byChapters[1].label)
    assertEquals(30_000L, byChapters[1].startMs)
    assertEquals(90_000L, byChapters[1].endMs)
  }

  @Test
  fun mp4FastStartRelocatorMovesMoovBeforeMdatAndShiftsStcoAndCo64Offsets() {
    fun buildBox(type: String, payload: ByteArray): ByteArray {
      val total = 8 + payload.size
      val out = ByteArray(total)
      ByteBuffer.wrap(out).order(ByteOrder.BIG_ENDIAN).putInt(total)
      System.arraycopy(type.toByteArray(StandardCharsets.US_ASCII), 0, out, 4, 4)
      System.arraycopy(payload, 0, out, 8, payload.size)
      return out
    }

    fun buildStco(offsets: List<Int>): ByteArray {
      val payload = ByteArray(8 + offsets.size * 4)
      val bb = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)
      bb.putInt(0) // version + flags
      bb.putInt(offsets.size)
      offsets.forEach { bb.putInt(it) }
      return buildBox("stco", payload)
    }

    fun buildCo64(offsets: List<Long>): ByteArray {
      val payload = ByteArray(8 + offsets.size * 8)
      val bb = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)
      bb.putInt(0)
      bb.putInt(offsets.size)
      offsets.forEach { bb.putLong(it) }
      return buildBox("co64", payload)
    }

    val ftyp = buildBox("ftyp", ByteArray(16) { 0x4D })
    val mdat = buildBox("mdat", ByteArray(1024) { 0x2A })
    // Original sample offsets inside mdat (after ftyp(24) + mdat header(8) = 32)
    val stco = buildStco(listOf(32, 288))
    val co64 = buildCo64(listOf(544L))
    val stbl = buildBox("stbl", stco + co64)
    val minf = buildBox("minf", stbl)
    val mdia = buildBox("mdia", minf)
    val trak = buildBox("trak", mdia)
    val moov = buildBox("moov", trak)

    val tmpIn = File.createTempFile("mp4_slow_", ".mp4")
    val tmpOut = File.createTempFile("mp4_fast_", ".mp4")
    try {
      ByteArrayOutputStream().use { bos ->
        bos.write(ftyp)
        bos.write(mdat)
        bos.write(moov)
        tmpIn.writeBytes(bos.toByteArray())
      }

      assertEquals(MoovPlacementStatus.NEEDS_RELOCATION, Mp4FastStartRelocator.inspectMoovPlacement(tmpIn))
      val relocated = Mp4FastStartRelocator.relocateMoovBeforeMdat(tmpIn, tmpOut)
      assertTrue(relocated)
      assertEquals(tmpIn.length(), tmpOut.length())
      assertEquals(MoovPlacementStatus.ALREADY_FAST_START, Mp4FastStartRelocator.inspectMoovPlacement(tmpOut))

      val topBoxes = Mp4FastStartRelocator.readTopLevelBoxes(tmpOut)
      assertEquals(listOf("ftyp", "moov", "mdat"), topBoxes.map { it.type })

      // Verify stco and co64 offsets inside relocated moov were shifted by +moov.size
      val outBytes = tmpOut.readBytes()
      val moovBox = topBoxes[1]
      val moovSlice = outBytes.copyOfRange(moovBox.offset.toInt(), (moovBox.offset + moovBox.size).toInt())
      val stcoIdx = findAsciiTag(moovSlice, "stco")
      assertTrue(stcoIdx > 0)
      val bbStco = ByteBuffer.wrap(moovSlice, stcoIdx + 4, 16).slice().order(ByteOrder.BIG_ENDIAN)
      assertEquals(2, bbStco.getInt(4))
      assertEquals(32 + moov.size, bbStco.getInt(8))
      assertEquals(288 + moov.size, bbStco.getInt(12))

      val co64Idx = findAsciiTag(moovSlice, "co64")
      assertTrue(co64Idx > 0)
      val bbCo64 = ByteBuffer.wrap(moovSlice, co64Idx + 4, 16).slice().order(ByteOrder.BIG_ENDIAN)
      assertEquals(1, bbCo64.getInt(4))
      assertEquals(544L + moov.size.toLong(), bbCo64.getLong(8))
    } finally {
      tmpIn.delete()
      tmpOut.delete()
    }
  }

  @Test
  fun roadmapMarksPhaseEightAsCompleted() {
    val phase8 = VidehatakRoadmap.phases.first { it.phaseNumber == 8 }
    assertTrue("Phase 8 should be marked completed in VidehatakRoadmap", phase8.isCompleted)
  }

  private fun findAsciiTag(haystack: ByteArray, tag: String): Int {
    val needle = tag.toByteArray(StandardCharsets.US_ASCII)
    outer@ for (i in 0..(haystack.size - needle.size)) {
      for (j in needle.indices) {
        if (haystack[i + j] != needle[j]) continue@outer
      }
      return i
    }
    return -1
  }
}
