package com.example

import com.example.editor.AspectRatioPreset
import com.example.editor.BeatGridConfig
import com.example.editor.ClipAttributes
import com.example.editor.EditMode
import com.example.editor.FrameLumaSample
import com.example.editor.PortableProjectPackager
import com.example.editor.SpeedRampPreset
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.example.editor.TrackType
import com.example.editor.VideoFrameAnalyzerEngine
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase4Test {

  private fun sampleClip(
    id: String,
    durationMs: Long = 5000L,
    startMs: Long = 0L,
    track: TrackType = TrackType.MAIN_VIDEO,
    linkedParentId: String? = null,
  ) =
    TimelineClip(
      id = id,
      trackType = track,
      sourceUri = "content://media/video/$id",
      displayName = "Clip $id",
      sourceDurationMs = durationMs,
      trimStartMs = 0L,
      trimEndMs = durationMs,
      timelineStartMs = startMs,
      linkedParentClipId = linkedParentId,
    )

  @Test
  fun rippleEditShiftsDownstreamAndLinkedOverlayTrack() {
    var project = TimelineProjectState(editMode = EditMode.RIPPLE)
    val c1 = sampleClip("c1", durationMs = 4000L)
    val c2 = sampleClip("c2", durationMs = 4000L)
    val linkedAudio = sampleClip("a2", durationMs = 2000L, track = TrackType.AUDIO)

    project = TimelineEngine.appendClip(project, c1)
    project = TimelineEngine.appendClip(project, c2)
    project = TimelineEngine.appendClip(project, linkedAudio, trackType = TrackType.AUDIO, atTimelineMs = 4000L, linkedParentId = "c2")

    // Trim c1 from 4000ms down to 2000ms -> c2 and a2 must shift left by 2000ms
    val trimmed = TimelineEngine.trimClip(project, "c1", 0L, 2000L)
    val updatedC2 = trimmed.clips.first { it.id == "c2" }
    val updatedA2 = trimmed.clips.first { it.id == "a2" }

    assertEquals(2000L, updatedC2.timelineStartMs)
    assertEquals(2000L, updatedA2.timelineStartMs)
  }

  @Test
  fun overwriteModePreservesDownstreamPositions() {
    var project = TimelineProjectState(editMode = EditMode.OVERWRITE)
    val c1 = sampleClip("c1", durationMs = 4000L, startMs = 0L)
    val c2 = sampleClip("c2", durationMs = 4000L, startMs = 4000L)
    project = project.copy(clips = listOf(c1, c2))

    val trimmed = TimelineEngine.trimClip(project, "c1", 0L, 1500L)
    val updatedC2 = trimmed.clips.first { it.id == "c2" }
    assertEquals(4000L, updatedC2.timelineStartMs)
  }

  @Test
  fun splitMiddleCutAndAutoBeatCutWorkDeterministically() {
    var project =
      TimelineProjectState(
        editMode = EditMode.RIPPLE,
        beatGrid = BeatGridConfig(enabled = true, bpm = 120, beatsPerCut = 2, snapToGrid = true),
      )
    project = TimelineEngine.appendClip(project, sampleClip("c1", durationMs = 8000L))

    // Beat interval at 120 BPM * 2 beats = 1000ms
    assertEquals(1000L, project.beatGrid.autoCutIntervalMs)
    val autoCut = TimelineEngine.autoCutByBeatOrInterval(project, "c1", 2000L)
    assertEquals(4, autoCut.clips.size)

    // Middle cut first 2s piece -> remove [500..1500]ms
    val first = autoCut.clips.first()
    val midCut = TimelineEngine.middleCutClip(autoCut, first.id, first.timelineStartMs + 500L, first.timelineStartMs + 1500L)
    assertEquals(5, midCut.clips.size)
    assertEquals(7000L, TimelineEngine.totalTimelineDurationMs(midCut))
  }

  @Test
  fun speedRampCompoundAndLosslessEstimatorAreAccurate() {
    val rampAttrs = ClipAttributes(speedRampPreset = SpeedRampPreset.MONTAGE_HERO)
    assertTrue(TimelineEngine.evaluateSpeedAtFraction(rampAttrs, 0.0f) > 2.5f)
    assertTrue(TimelineEngine.evaluateSpeedAtFraction(rampAttrs, 0.5f) < 0.7f)

    var project = TimelineProjectState(aspectRatio = AspectRatioPreset.FREE, losslessFastTrim = true)
    project = TimelineEngine.appendClip(project, sampleClip("c1", durationMs = 6000L))
    project = TimelineEngine.appendClip(project, sampleClip("c2", durationMs = 4000L))
    val estLossless = TimelineEngine.estimateRender(project)
    assertTrue(estLossless.willLosslessTransmux)

    val grouped = TimelineEngine.groupCompoundClip(project, listOf("c1", "c2"), "المشهد الأول")
    assertEquals(1, grouped.compoundGroups.size)
    assertTrue(grouped.clips.all { it.compoundGroupId == grouped.compoundGroups.first().id })

    // Applying speed ramp disables lossless transmux
    val pasted = TimelineEngine.pasteAttributes(grouped, "c1", rampAttrs, applyToAll = false)
    val estTranscode = TimelineEngine.estimateRender(pasted)
    assertFalse(estTranscode.willLosslessTransmux)
  }

  @Test
  fun detectBlackBarCropIdentifiesLetterboxAndPillarbox() {
    val w = 16
    val h = 12
    val frame = FloatArray(w * h) { idx ->
      val y = idx / w
      if (y < 2 || y >= 10) 4f else 180f
    }
    val crop = VideoFrameAnalyzerEngine.detectBlackBarCrop(listOf(frame), width = w, height = h)
    assertFalse(crop.isDefault)
    assertTrue(crop.top < 0.75f)
    assertTrue(crop.bottom > -0.75f)
  }

  @Test
  fun analyzeSceneCutsBlackFramesAndEisSmoothingWork() {
    val w = 32
    val h = 18
    val black = FloatArray(w * h) { 5f }
    val brightA = FloatArray(w * h) { 120f }
    val brightB = FloatArray(w * h) { 210f }

    val samples =
      listOf(
        FrameLumaSample(0L, black),
        FrameLumaSample(500L, brightA),
        FrameLumaSample(1000L, brightA), // frozen frame diff = 0
        FrameLumaSample(1800L, brightB), // scene cut diff = 90
      )
    val analysis = VideoFrameAnalyzerEngine.analyzeSceneCutsAndBlackFrames(samples, totalDurationMs = 2400L)
    assertTrue(analysis.blackOrFrozenRangesMs.isNotEmpty())
    assertTrue(analysis.sceneCutTimestampsMs.contains(1800L))
    assertEquals(500L, analysis.recommendedTrimStartMs)

    // EIS stabilization on shifting square pattern
    val motionFrames =
      (0 until 6).map { i ->
        val luma = FloatArray(w * h) { 20f }
        val cx = 12 + (if (i % 2 == 0) 0 else 2)
        val cy = 6
        for (y in cy until cy + 4) {
          for (x in cx until cx + 4) luma[y * w + x] = 220f
        }
        FrameLumaSample((i * 250L), luma)
      }
    val offsets = VideoFrameAnalyzerEngine.estimateAndSmoothMotionPath(motionFrames, width = w, height = h, strength = 0.8f)
    assertEquals(6, offsets.size)
    assertTrue(offsets.any { kotlin.math.abs(it.dxNorm) > 0.001f })
  }

  @Test
  fun portableZipBundleRoundTripPreservesTimeline() {
    var project = TimelineProjectState(title = "مشروع تجريبي 4K", targetFps = 60, hdrToSdr = false)
    project = TimelineEngine.appendClip(project, sampleClip("c1", durationMs = 5000L))
    val bos = ByteArrayOutputStream()
    PortableProjectPackager.writeBundleZipToStream(project, bos)
    val imported = PortableProjectPackager.readBundleFromStream(bos.toByteArray().inputStream())
    assertNotNull(imported)
    assertEquals("مشروع تجريبي 4K", imported!!.project.title)
    assertEquals(60, imported.project.targetFps)
    assertEquals(1, imported.project.clips.size)
  }
}
