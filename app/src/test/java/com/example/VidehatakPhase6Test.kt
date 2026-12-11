package com.example

import com.example.editor.AnimatedGeometryMath
import com.example.editor.AspectRatioPreset
import com.example.editor.AudioSyncEngine
import com.example.editor.AutoReframeConfig
import com.example.editor.ClipAttributes
import com.example.editor.EditorSubtitleCue
import com.example.editor.ManualBlurRegion
import com.example.editor.NormalizedBoxKeyframe
import com.example.editor.ReframeSample
import com.example.editor.SubtitleEditorEngine
import com.example.editor.TimedNormalizedBox
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.example.editor.TrackedFaceCluster
import com.example.editor.VideoChapter
import com.example.editor.WatermarkConfig
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase6Test {

  @Test
  fun audioCrossCorrelationDetectsExactMillisecondOffset() {
    // 250 samples at 20ms step = 5 seconds
    val ref = FloatArray(250) { 0.05f }
    // Sharp clapperboard transient around index 40 (800ms)
    for (i in 38..44) ref[i] = 0.92f
    for (i in 110..118) ref[i] = 0.78f

    // Target mic started 600ms earlier relative to reference (peak shifted by +30 frames = +600ms lag)
    val shiftFrames = 30
    val tgt = FloatArray(250) { i ->
      val srcIdx = i - shiftFrames
      if (srcIdx in ref.indices) ref[srcIdx] else 0.05f
    }

    val (offsetMs, confidence) = AudioSyncEngine.computeCrossCorrelationOffsetMs(ref, tgt, stepMs = 20L)
    assertTrue("Expected lag magnitude around 600ms, got $offsetMs", abs(abs(offsetMs) - 600L) <= 20L)
    assertTrue("Expected strong correlation confidence > 0.85, got $confidence", confidence > 0.85f)
  }

  @Test
  fun srtEditorRoundTripAutoBreakOverlapFixAndKaraokeWorkDeterministically() {
    val overlappingRaw =
      """
      1
      00:00:01,000 --> 00:00:04,500
      مرحباً بكم في تطبيق فيديوهاتك للمونتاج الاحترافي والذكاء البصري المحلي على الأندرويد

      2
      00:00:03,200 --> 00:00:05,800
      هذه الجملة متداخلة زمنياً مع الجملة الأولى
      """.trimIndent()

    val imported = SubtitleEditorEngine.importFromSrtText(overlappingRaw)
    assertEquals(2, imported.size)

    val fixed = SubtitleEditorEngine.fixOverlappingCues(imported, minGapMs = 80L)
    assertTrue("Second cue must start strictly after first cue ends", fixed[1].startMs >= fixed[0].endMs + 80L)

    val wrapped = SubtitleEditorEngine.autoBreakLongLines(fixed, maxCharsPerLine = 26)
    assertTrue("Long line should split or wrap cleanly", wrapped.size >= 2 && wrapped.first().text.isNotBlank())

    val exported = SubtitleEditorEngine.exportToSrtText(wrapped)
    assertTrue(exported.contains("-->"))
    val reImported = SubtitleEditorEngine.importFromSrtText(exported)
    assertEquals(wrapped.size, reImported.size)

    val cue = EditorSubtitleCue("k1", 1000L, 4000L, "كلمة أولى ثانية ثالثة")
    val (litEarly, words) = SubtitleEditorEngine.computeKaraokeProgress(cue, 1750L)
    val (litLate, _) = SubtitleEditorEngine.computeKaraokeProgress(cue, 3900L)
    assertEquals(4, words.size)
    assertTrue(litLate > litEarly)
  }

  @Test
  fun youtubeChaptersFormatterProducesStandardTimestamps() {
    val chapters =
      listOf(
        VideoChapter("c2", 75_000L, "التجربة العملية"),
        VideoChapter("c1", 0L, "المقدمة"),
        VideoChapter("c3", 3_665_000L, "الخلاصة"),
      )
    val formatted = SubtitleEditorEngine.formatYouTubeChapters(chapters)
    val lines = formatted.lines()
    assertEquals(3, lines.size)
    assertEquals("00:00 المقدمة", lines[0])
    assertEquals("01:15 التجربة العملية", lines[1])
    assertEquals("1:01:05 الخلاصة", lines[2])
  }

  @Test
  fun faceExclusionAndManualBlurKeyframesCollectProperBlurBoxes() {
    val clip =
      TimelineClip(
        id = "clip1",
        sourceUri = "file:///sample.mp4",
        displayName = "sample",
        sourceDurationMs = 10_000L,
        attributes =
          ClipAttributes(
            autoFaceBlurEnabled = true,
            trackedFaces =
              listOf(
                TrackedFaceCluster(
                  clusterId = 1,
                  labelAr = "وجه #1",
                  sampleCenterX = 0.25f,
                  sampleCenterY = 0.35f,
                  sampleWidthNorm = 0.15f,
                  sampleHeightNorm = 0.20f,
                  excludedFromBlur = true, // Host excluded!
                  detections = listOf(TimedNormalizedBox(1000L, 0.25f, 0.35f, 0.15f, 0.20f)),
                ),
                TrackedFaceCluster(
                  clusterId = 2,
                  labelAr = "وجه #2",
                  sampleCenterX = 0.72f,
                  sampleCenterY = 0.40f,
                  sampleWidthNorm = 0.16f,
                  sampleHeightNorm = 0.22f,
                  excludedFromBlur = false, // Bystander blurred!
                  detections = listOf(TimedNormalizedBox(1000L, 0.72f, 0.40f, 0.16f, 0.22f)),
                ),
              ),
            manualBlurRegions =
              listOf(
                ManualBlurRegion(
                  id = "m1",
                  startMs = 0L,
                  endMs = 4000L,
                  keyframes =
                    listOf(
                      NormalizedBoxKeyframe(0f, 0.2f, 0.2f, 0.1f, 0.1f),
                      NormalizedBoxKeyframe(1f, 0.8f, 0.6f, 0.2f, 0.2f),
                    ),
                )
              ),
          ),
      )

    val boxes = AnimatedGeometryMath.collectActiveBlurBoxes(clip, clipLocalTimeMs = 2000L, timelineMs = 2000L)
    assertEquals(2, boxes.size)
    assertEquals(0.72f, boxes[0].centerX, 0.01f)
    assertEquals(0.50f, boxes[1].centerX, 0.01f)
    assertEquals(0.40f, boxes[1].centerY, 0.01f)
  }

  @Test
  fun autoReframeAndBouncingWatermarkStayWithinSafeBounds() {
    val reframe =
      AutoReframeConfig(
        enabled = true,
        samples = listOf(ReframeSample(0L, 0.2f), ReframeSample(2000L, 0.8f)),
      )
    val midX = AnimatedGeometryMath.interpolateReframeCenterX(reframe, 1000L)
    assertEquals(0.5f, midX, 0.01f)

    val p1 = AnimatedGeometryMath.computeBouncingPosition(1500L)
    val p2 = AnimatedGeometryMath.computeBouncingPosition(4200L)
    assertNotEquals(p1, p2)
    assertTrue(p1.first in 0.10f..0.90f && p1.second in 0.10f..0.90f)
    assertTrue(p2.first in 0.10f..0.90f && p2.second in 0.10f..0.90f)
    assertEquals("00:00:01:15", AnimatedGeometryMath.formatSmpteTimecode(1500L, fps = 30))
  }

  @Test
  fun phase6OverlaysDisableLosslessFastTrim() {
    val cleanClip =
      TimelineClip(
        id = "c1",
        sourceUri = "file:///a.mp4",
        displayName = "a",
        sourceDurationMs = 4000L,
      )
    val baseProject =
      TimelineProjectState(
        aspectRatio = AspectRatioPreset.FREE,
        losslessFastTrim = true,
        clips = listOf(cleanClip),
      )
    assertTrue(TimelineEngine.canLosslessFastTrim(baseProject))

    val withWatermark = baseProject.copy(watermark = WatermarkConfig(enabled = true, text = "@Studio"))
    assertFalse(TimelineEngine.canLosslessFastTrim(withWatermark))
  }
}
