package com.example.editor

import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Pure deterministic multi-track timeline engine supporting:
 * - Magnetic Ripple Edit vs Overwrite Edit modes (with linked audio/overlay layer sync)
 * - Trim, Split at playhead, Middle-cut, Freeze Frame insertion, Reordering
 * - Beat-locked timeline snapping & Auto-Beat / Fixed-Interval cut generator
 * - Compound Clips grouping & ungrouping
 * - Speed ramping curves evaluation & Render estimation
 */
object TimelineEngine {

  val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = false
  }

  fun encodeState(state: TimelineProjectState): String = json.encodeToString(state)

  fun decodeState(rawJson: String): TimelineProjectState? =
    runCatching { json.decodeFromString<TimelineProjectState>(rawJson) }.getOrNull()

  fun keyframesForPreset(preset: SpeedRampPreset): List<SpeedKeyframe> =
    when (preset) {
      SpeedRampPreset.CONSTANT -> emptyList()
      SpeedRampPreset.MONTAGE_HERO ->
        listOf(
          SpeedKeyframe(0.0f, 3.0f),
          SpeedKeyframe(0.30f, 0.55f),
          SpeedKeyframe(0.70f, 0.55f),
          SpeedKeyframe(1.0f, 3.0f),
        )
      SpeedRampPreset.BULLET_TIME ->
        listOf(
          SpeedKeyframe(0.0f, 2.2f),
          SpeedKeyframe(0.25f, 0.30f),
          SpeedKeyframe(0.75f, 0.30f),
          SpeedKeyframe(1.0f, 2.2f),
        )
      SpeedRampPreset.RAMP_IN ->
        listOf(
          SpeedKeyframe(0.0f, 0.40f),
          SpeedKeyframe(0.55f, 1.0f),
          SpeedKeyframe(1.0f, 3.2f),
        )
      SpeedRampPreset.RAMP_OUT ->
        listOf(
          SpeedKeyframe(0.0f, 3.2f),
          SpeedKeyframe(0.45f, 1.0f),
          SpeedKeyframe(1.0f, 0.40f),
        )
      SpeedRampPreset.PULSE ->
        listOf(
          SpeedKeyframe(0.0f, 1.0f),
          SpeedKeyframe(0.25f, 2.6f),
          SpeedKeyframe(0.50f, 0.65f),
          SpeedKeyframe(0.75f, 2.6f),
          SpeedKeyframe(1.0f, 1.0f),
        )
    }

  fun evaluateSpeedAtFraction(attributes: ClipAttributes, fraction: Float): Float {
    val keys =
      if (attributes.speedKeyframes.isNotEmpty()) attributes.speedKeyframes
      else keyframesForPreset(attributes.speedRampPreset)

    if (keys.isEmpty() || attributes.speedRampPreset == SpeedRampPreset.CONSTANT) {
      return attributes.speed.coerceIn(0.25f, 8.0f)
    }
    val sorted = keys.sortedBy { it.fraction }
    val f = fraction.coerceIn(0f, 1f)
    if (f <= sorted.first().fraction) return sorted.first().speed.coerceIn(0.25f, 8.0f)
    if (f >= sorted.last().fraction) return sorted.last().speed.coerceIn(0.25f, 8.0f)

    for (i in 0 until sorted.lastIndex) {
      val a = sorted[i]
      val b = sorted[i + 1]
      if (f in a.fraction..b.fraction) {
        val span = (b.fraction - a.fraction).coerceAtLeast(0.0001f)
        val t = (f - a.fraction) / span
        val smoothT = t * t * (3f - 2f * t)
        return (a.speed + (b.speed - a.speed) * smoothT).coerceIn(0.25f, 8.0f)
      }
    }
    return attributes.speed.coerceIn(0.25f, 8.0f)
  }

  fun averageSpeedFactor(attributes: ClipAttributes): Float {
    if (attributes.speedRampPreset == SpeedRampPreset.CONSTANT && attributes.speedKeyframes.isEmpty()) {
      return attributes.speed.coerceIn(0.25f, 8.0f)
    }
    val samples = 16
    var totalInvSpeed = 0.0
    for (i in 0 until samples) {
      val f = (i + 0.5f) / samples.toFloat()
      totalInvSpeed += 1.0 / evaluateSpeedAtFraction(attributes, f).toDouble()
    }
    return (samples.toDouble() / totalInvSpeed).toFloat().coerceIn(0.25f, 8.0f)
  }

  fun effectiveDurationMs(clip: TimelineClip): Long {
    if (clip.isFreezeFrame) return clip.freezeDurationMs.coerceAtLeast(300L)
    val baseSpan = (clip.trimEndMs - clip.trimStartMs).coerceAtLeast(250L)
    val avgSpeed = averageSpeedFactor(clip.attributes).coerceIn(0.25f, 8.0f)
    val speedAdjusted = (baseSpan.toDouble() / avgSpeed.toDouble()).roundToLong().coerceAtLeast(250L)
    return if (clip.attributes.isBoomerang) speedAdjusted * 2L else speedAdjusted
  }

  fun totalTimelineDurationMs(state: TimelineProjectState): Long {
    return state.clips.maxOfOrNull { it.timelineStartMs + effectiveDurationMs(it) } ?: 0L
  }

  fun reflowMainTrackRipple(state: TimelineProjectState): TimelineProjectState {
    val mainClips = state.clips.filter { it.trackType == TrackType.MAIN_VIDEO }.sortedBy { it.timelineStartMs }
    val otherClips = state.clips.filter { it.trackType != TrackType.MAIN_VIDEO }

    val oldStarts = mainClips.associate { it.id to it.timelineStartMs }
    val newStarts = mutableMapOf<String, Long>()
    var cursor = 0L
    val updatedMain =
      mainClips.map { clip ->
        val updated = clip.copy(timelineStartMs = cursor)
        newStarts[clip.id] = cursor
        cursor += effectiveDurationMs(updated)
        updated
      }

    val updatedOthers =
      otherClips.map { child ->
        val parentId = child.linkedParentClipId
        if (parentId != null && newStarts.containsKey(parentId) && oldStarts.containsKey(parentId)) {
          val delta = newStarts.getValue(parentId) - oldStarts.getValue(parentId)
          child.copy(timelineStartMs = (child.timelineStartMs + delta).coerceAtLeast(0L))
        } else {
          child
        }
      }

    return state.copy(clips = updatedMain + updatedOthers)
  }

  fun snapToBeatGrid(
    positionMs: Long,
    beatGrid: BeatGridConfig,
    toleranceMs: Long = 140L,
  ): Long {
    if (!beatGrid.enabled || !beatGrid.snapToGrid) return positionMs.coerceAtLeast(0L)
    val interval = beatGrid.beatIntervalMs
    val nearest = ((positionMs.toDouble() / interval).roundToLong() * interval).coerceAtLeast(0L)
    return if (abs(nearest - positionMs) <= toleranceMs) nearest else positionMs.coerceAtLeast(0L)
  }

  fun appendClip(
    state: TimelineProjectState,
    clip: TimelineClip,
    trackType: TrackType = TrackType.MAIN_VIDEO,
    atTimelineMs: Long? = null,
    linkedParentId: String? = null,
  ): TimelineProjectState {
    val startMs =
      atTimelineMs
        ?: if (trackType == TrackType.MAIN_VIDEO) {
          state.clips
            .filter { it.trackType == TrackType.MAIN_VIDEO }
            .maxOfOrNull { it.timelineStartMs + effectiveDurationMs(it) } ?: 0L
        } else {
          0L
        }
    val positioned =
      clip.copy(
        trackType = trackType,
        timelineStartMs = startMs.coerceAtLeast(0L),
        linkedParentClipId = linkedParentId ?: clip.linkedParentClipId,
      )
    val next = state.copy(clips = state.clips + positioned)
    return if (state.editMode == EditMode.RIPPLE && trackType == TrackType.MAIN_VIDEO) {
      reflowMainTrackRipple(next)
    } else {
      next
    }
  }

  fun trimClip(
    state: TimelineProjectState,
    clipId: String,
    newTrimStartMs: Long,
    newTrimEndMs: Long,
  ): TimelineProjectState {
    val target = state.clips.firstOrNull { it.id == clipId } ?: return state
    val safeStart = newTrimStartMs.coerceIn(0L, (target.sourceDurationMs - 250L).coerceAtLeast(0L))
    val safeEnd = newTrimEndMs.coerceIn(safeStart + 250L, target.sourceDurationMs.coerceAtLeast(safeStart + 250L))
    val oldDur = effectiveDurationMs(target)
    val updatedTarget = target.copy(trimStartMs = safeStart, trimEndMs = safeEnd)
    val newDur = effectiveDurationMs(updatedTarget)
    val delta = newDur - oldDur

    if (state.editMode == EditMode.OVERWRITE || target.trackType != TrackType.MAIN_VIDEO) {
      return state.copy(clips = state.clips.map { if (it.id == clipId) updatedTarget else it })
    }

    val targetOldEnd = target.timelineStartMs + oldDur
    val shiftedIds = mutableSetOf<String>()
    val updated =
      state.clips.map { clip ->
        when {
          clip.id == clipId -> updatedTarget
          clip.trackType == TrackType.MAIN_VIDEO && clip.timelineStartMs >= targetOldEnd - 5L -> {
            shiftedIds.add(clip.id)
            clip.copy(timelineStartMs = (clip.timelineStartMs + delta).coerceAtLeast(0L))
          }
          else -> clip
        }
      }.map { clip ->
        val parent = clip.linkedParentClipId
        if (parent != null && parent in shiftedIds) {
          clip.copy(timelineStartMs = (clip.timelineStartMs + delta).coerceAtLeast(0L))
        } else {
          clip
        }
      }
    return reflowMainTrackRipple(state.copy(clips = updated))
  }

  fun splitClipAtTimelineMs(
    state: TimelineProjectState,
    clipId: String,
    playheadMs: Long,
  ): TimelineProjectState {
    val target = state.clips.firstOrNull { it.id == clipId } ?: return state
    if (target.isFreezeFrame) return state
    val snappedPlayhead = snapToBeatGrid(playheadMs, state.beatGrid)
    val clipEffDur = effectiveDurationMs(target)
    val localOffsetMs = snappedPlayhead - target.timelineStartMs
    if (localOffsetMs <= 200L || localOffsetMs >= clipEffDur - 200L) return state

    val fraction = localOffsetMs.toDouble() / clipEffDur.toDouble()
    val splitSourceMs =
      (target.trimStartMs + ((target.trimEndMs - target.trimStartMs) * fraction).roundToLong())
        .coerceIn(target.trimStartMs + 150L, target.trimEndMs - 150L)

    val firstHalf = target.copy(trimEndMs = splitSourceMs)
    val secondId = UUID.randomUUID().toString()
    val firstEff = effectiveDurationMs(firstHalf)
    val secondHalf =
      target.copy(
        id = secondId,
        displayName = "${target.displayName} (جزء 2)",
        trimStartMs = splitSourceMs,
        timelineStartMs = target.timelineStartMs + firstEff,
      )

    val replaced =
      state.clips.flatMap { clip ->
        if (clip.id == clipId) listOf(firstHalf, secondHalf) else listOf(clip)
      }
    val updatedGroups =
      state.compoundGroups.map { g ->
        if (clipId in g.memberClipIds) g.copy(memberClipIds = g.memberClipIds + secondId) else g
      }
    val next = state.copy(clips = replaced, compoundGroups = updatedGroups)
    return if (state.editMode == EditMode.RIPPLE && target.trackType == TrackType.MAIN_VIDEO) {
      reflowMainTrackRipple(next)
    } else {
      next
    }
  }

  fun middleCutClip(
    state: TimelineProjectState,
    clipId: String,
    cutStartTimelineMs: Long,
    cutEndTimelineMs: Long,
  ): TimelineProjectState {
    val target = state.clips.firstOrNull { it.id == clipId } ?: return state
    if (target.isFreezeFrame) return state
    val clipEff = effectiveDurationMs(target)
    val relStart = (cutStartTimelineMs - target.timelineStartMs).coerceIn(150L, clipEff - 300L)
    val relEnd = (cutEndTimelineMs - target.timelineStartMs).coerceIn(relStart + 150L, clipEff - 150L)
    if (relEnd <= relStart + 100L) return state

    val span = target.trimEndMs - target.trimStartMs
    val cutSrcStart = target.trimStartMs + ((span * (relStart.toDouble() / clipEff)).roundToLong())
    val cutSrcEnd = target.trimStartMs + ((span * (relEnd.toDouble() / clipEff)).roundToLong())

    val leftPart = target.copy(trimEndMs = cutSrcStart.coerceAtLeast(target.trimStartMs + 150L))
    val rightId = UUID.randomUUID().toString()
    val rightPart =
      target.copy(
        id = rightId,
        displayName = "${target.displayName} (بعد القص الوسطي)",
        trimStartMs = cutSrcEnd.coerceAtMost(target.trimEndMs - 150L),
        timelineStartMs = target.timelineStartMs + effectiveDurationMs(leftPart),
      )

    val replaced =
      state.clips.flatMap { clip ->
        if (clip.id == clipId) listOf(leftPart, rightPart) else listOf(clip)
      }
    return reflowMainTrackRipple(state.copy(clips = replaced))
  }

  fun deleteClip(
    state: TimelineProjectState,
    clipId: String,
  ): TimelineProjectState {
    val target = state.clips.firstOrNull { it.id == clipId } ?: return state
    val removedDur = effectiveDurationMs(target)

    val remaining =
      if (state.editMode == EditMode.RIPPLE) {
        val withoutTarget = state.clips.filterNot { it.id == clipId || it.linkedParentClipId == clipId }
        if (target.trackType == TrackType.MAIN_VIDEO) {
          val shifted =
            withoutTarget.map { clip ->
              if (clip.trackType == TrackType.MAIN_VIDEO && clip.timelineStartMs > target.timelineStartMs) {
                clip.copy(timelineStartMs = (clip.timelineStartMs - removedDur).coerceAtLeast(0L))
              } else {
                clip
              }
            }
          return reflowMainTrackRipple(state.copy(clips = shifted)).cleanupGroups()
        }
        withoutTarget
      } else {
        state.clips.filterNot { it.id == clipId }
      }
    return state.copy(clips = remaining).cleanupGroups()
  }

  fun reorderMainClip(
    state: TimelineProjectState,
    clipId: String,
    moveEarlier: Boolean,
  ): TimelineProjectState {
    val mainClips = state.clips.filter { it.trackType == TrackType.MAIN_VIDEO }.sortedBy { it.timelineStartMs }.toMutableList()
    val idx = mainClips.indexOfFirst { it.id == clipId }
    if (idx < 0) return state
    val newIdx = if (moveEarlier) idx - 1 else idx + 1
    if (newIdx !in mainClips.indices) return state
    val item = mainClips.removeAt(idx)
    mainClips.add(newIdx, item)

    var cursor = 0L
    val repositioned =
      mainClips.map { clip ->
        val updated = clip.copy(timelineStartMs = cursor)
        cursor += effectiveDurationMs(updated)
        updated
      }
    val others = state.clips.filter { it.trackType != TrackType.MAIN_VIDEO }
    return state.copy(clips = repositioned + others)
  }

  fun autoCutByBeatOrInterval(
    state: TimelineProjectState,
    clipId: String,
    intervalMs: Long,
  ): TimelineProjectState {
    val target = state.clips.firstOrNull { it.id == clipId } ?: return state
    if (target.isFreezeFrame) return state
    val safeStep = intervalMs.coerceAtLeast(350L)
    val totalEff = effectiveDurationMs(target)
    if (totalEff <= safeStep + 250L) return state

    val slices = mutableListOf<TimelineClip>()
    val count = (totalEff / safeStep).toInt().coerceIn(2, 48)
    val sourceSpan = target.trimEndMs - target.trimStartMs
    val srcStep = sourceSpan / count
    var timelineCursor = target.timelineStartMs

    for (i in 0 until count) {
      val sStart = target.trimStartMs + i * srcStep
      val sEnd = if (i == count - 1) target.trimEndMs else (sStart + srcStep)
      if (sEnd - sStart < 150L) continue
      val piece =
        target.copy(
          id = if (i == 0) target.id else UUID.randomUUID().toString(),
          displayName = "${target.displayName} #${i + 1}",
          trimStartMs = sStart,
          trimEndMs = sEnd,
          timelineStartMs = timelineCursor,
        )
      slices += piece
      timelineCursor += effectiveDurationMs(piece)
    }
    if (slices.size <= 1) return state

    val replaced = state.clips.flatMap { clip -> if (clip.id == clipId) slices else listOf(clip) }
    val next = state.copy(clips = replaced)
    return if (state.editMode == EditMode.RIPPLE && target.trackType == TrackType.MAIN_VIDEO) {
      reflowMainTrackRipple(next)
    } else {
      next
    }
  }

  fun insertFreezeFrame(
    state: TimelineProjectState,
    targetClipId: String,
    playheadMs: Long,
    freezeImageUri: String,
    freezeDurationMs: Long = 2000L,
  ): TimelineProjectState {
    val splitState = splitClipAtTimelineMs(state, targetClipId, playheadMs)
    val mainSorted = splitState.clips.filter { it.trackType == TrackType.MAIN_VIDEO }.sortedBy { it.timelineStartMs }
    val insertAfterIdx =
      mainSorted.indexOfLast { it.timelineStartMs <= playheadMs }.coerceAtLeast(0)
    val anchor = mainSorted.getOrNull(insertAfterIdx) ?: return state
    val freezeClip =
      TimelineClip(
        id = UUID.randomUUID().toString(),
        trackType = TrackType.MAIN_VIDEO,
        sourceUri = freezeImageUri,
        freezeImageUri = freezeImageUri,
        displayName = "تجميد لقطة (${freezeDurationMs / 1000f}ث)",
        sourceDurationMs = freezeDurationMs,
        trimStartMs = 0L,
        trimEndMs = freezeDurationMs,
        timelineStartMs = anchor.timelineStartMs + effectiveDurationMs(anchor),
        isFreezeFrame = true,
        freezeDurationMs = freezeDurationMs,
        sourceWidth = anchor.sourceWidth,
        sourceHeight = anchor.sourceHeight,
      )
    val newList = mainSorted.toMutableList().apply { add((insertAfterIdx + 1).coerceAtMost(size), freezeClip) }
    val others = splitState.clips.filter { it.trackType != TrackType.MAIN_VIDEO }
    return reflowMainTrackRipple(splitState.copy(clips = newList + others))
  }

  fun groupCompoundClip(
    state: TimelineProjectState,
    clipIds: List<String>,
    title: String,
  ): TimelineProjectState {
    val targetIds = clipIds.toSet()
    val matched = state.clips.filter { it.id in targetIds && it.trackType == TrackType.MAIN_VIDEO }
    if (matched.size < 2) return state
    val groupId = UUID.randomUUID().toString()
    val cleanTitle = title.trim().ifEmpty { "مقطع مركب (${matched.size})" }
    val updatedClips =
      state.clips.map { clip ->
        if (clip.id in targetIds) {
          clip.copy(compoundGroupId = groupId, compoundGroupTitle = cleanTitle)
        } else {
          clip
        }
      }
    val group = CompoundGroup(id = groupId, title = cleanTitle, collapsed = false, memberClipIds = matched.map { it.id })
    return state.copy(clips = updatedClips, compoundGroups = state.compoundGroups + group)
  }

  fun ungroupCompoundClip(state: TimelineProjectState, groupId: String): TimelineProjectState {
    val updatedClips =
      state.clips.map { clip ->
        if (clip.compoundGroupId == groupId) {
          clip.copy(compoundGroupId = null, compoundGroupTitle = null)
        } else {
          clip
        }
      }
    val updatedGroups = state.compoundGroups.filterNot { it.id == groupId }
    return state.copy(clips = updatedClips, compoundGroups = updatedGroups)
  }

  fun toggleCompoundCollapsed(state: TimelineProjectState, groupId: String): TimelineProjectState {
    return state.copy(
      compoundGroups =
        state.compoundGroups.map { g -> if (g.id == groupId) g.copy(collapsed = !g.collapsed) else g }
    )
  }

  fun pasteAttributes(
    state: TimelineProjectState,
    targetClipId: String,
    attributes: ClipAttributes,
    applyToAll: Boolean,
  ): TimelineProjectState {
    val updated =
      state.clips.map { clip ->
        if (applyToAll || clip.id == targetClipId) {
          clip.copy(attributes = attributes)
        } else {
          clip
        }
      }
    val next = state.copy(clips = updated)
    return if (state.editMode == EditMode.RIPPLE) reflowMainTrackRipple(next) else next
  }

  fun applyPersonalTemplate(
    state: TimelineProjectState,
    payloadJson: String,
  ): TimelineProjectState {
    val payload = runCatching { json.decodeFromString<EditorPresetTemplatePayload>(payloadJson) }.getOrNull()
      ?: return state
    val updated =
      state.copy(
        aspectRatio = payload.aspectRatio,
        targetFps = payload.targetFps,
        targetHeightPx = payload.targetHeightPx,
        hdrToSdr = payload.hdrToSdr,
        beatGrid = payload.beatGrid,
        clips = state.clips.map { it.copy(attributes = payload.defaultAttributes) },
      )
    return if (state.editMode == EditMode.RIPPLE) reflowMainTrackRipple(updated) else updated
  }

  fun canLosslessFastTrim(state: TimelineProjectState): Boolean {
    if (!state.losslessFastTrim) return false
    val main = state.clips.filter { it.trackType == TrackType.MAIN_VIDEO }
    if (main.isEmpty()) return false
    if (state.clips.any { it.trackType != TrackType.MAIN_VIDEO }) return false
    if (state.aspectRatio != AspectRatioPreset.FREE) return false
    val hasProjectOverlays =
      state.textLayers.isNotEmpty() ||
        state.motionTemplates.isNotEmpty() ||
        state.pathDrawings.isNotEmpty() ||
        (state.chapterProgressBar.enabled && state.chapters.isNotEmpty()) ||
        state.qrOverlay.enabled ||
        state.timecodeStamp.enabled ||
        state.watermark.enabled ||
        (state.subtitleStyle.burnInEnabled && state.subtitles.isNotEmpty())
    if (hasProjectOverlays) return false
    return main.all { clip ->
      !clip.isFreezeFrame &&
        !clip.isProceduralGenerator &&
        !clip.attributes.isReversed &&
        !clip.attributes.isBoomerang &&
        !clip.attributes.stabilizeEis &&
        !clip.attributes.kenBurns.enabled &&
        !clip.attributes.jumpPunchIn.enabled &&
        clip.attributes.cropRect.isDefault &&
        clip.attributes.rotationDegrees == 0f &&
        !clip.attributes.flipHorizontal &&
        !clip.attributes.flipVertical &&
        abs(clip.attributes.speed - 1f) < 0.01f &&
        clip.attributes.speedRampPreset == SpeedRampPreset.CONSTANT &&
        clip.attributes.transformKeyframes.isEmpty() &&
        clip.attributes.transitionIn.type == TransitionType.NONE &&
        !clip.attributes.chromaKey.enabled &&
        clip.attributes.perspectiveWarp.isIdentity &&
        clip.attributes.shapeMask.type == ShapeMaskType.NONE &&
        clip.attributes.colorGrading.isDefault &&
        clip.attributes.shaderType == GlslShaderType.NONE &&
        clip.attributes.proceduralBg == ProceduralBgType.NONE &&
        !clip.attributes.autoFaceBlurEnabled &&
        clip.attributes.trackedObjects.isEmpty() &&
        !clip.attributes.autoReframe.enabled &&
        clip.attributes.manualBlurRegions.isEmpty() &&
        clip.attributes.textMatteLayer == null
    }
  }

  fun estimateRender(state: TimelineProjectState): RenderEstimate {
    val totalMs = totalTimelineDurationMs(state)
    val durationSec = (totalMs / 1000.0).coerceAtLeast(0.5)
    val lossless = canLosslessFastTrim(state)

    val effectiveHeight =
      if (state.exportOriginal4K) maxOf(state.targetHeightPx, state.clips.maxOfOrNull { it.sourceHeight } ?: 1080).coerceAtMost(2160)
      else state.targetHeightPx

    val baseVideoBitrateBps =
      when {
        effectiveHeight >= 2160 -> 24_000_000L
        effectiveHeight >= 1440 -> 14_000_000L
        effectiveHeight >= 1080 -> 8_500_000L
        else -> 4_500_000L
      } * (if (state.targetFps >= 55) 135L else 100L) / 100L

    val audioBitrateBps = 192_000L
    val estimatedBytes = ((baseVideoBitrateBps + audioBitrateBps) / 8.0 * durationSec).roundToLong()

    val hasHeavyEffects =
      state.clips.any {
        it.attributes.isReversed || it.attributes.isBoomerang || it.attributes.stabilizeEis
      }
    val hasGpuShaders =
      state.clips.any {
        !it.attributes.colorGrading.isDefault ||
          it.attributes.shaderType != GlslShaderType.NONE ||
          it.attributes.chromaKey.enabled ||
          !it.attributes.perspectiveWarp.isIdentity ||
          it.attributes.shapeMask.type != ShapeMaskType.NONE ||
          it.attributes.proceduralBg != ProceduralBgType.NONE ||
          it.attributes.transformKeyframes.isNotEmpty() ||
          it.attributes.autoFaceBlurEnabled ||
          it.attributes.autoReframe.enabled ||
          it.attributes.manualBlurRegions.isNotEmpty() ||
          it.attributes.textMatteLayer != null
      }
    val hasDynamicOverlays =
      state.textLayers.isNotEmpty() ||
        state.motionTemplates.isNotEmpty() ||
        state.pathDrawings.isNotEmpty() ||
        state.qrOverlay.enabled ||
        state.timecodeStamp.enabled ||
        state.watermark.enabled ||
        (state.subtitleStyle.burnInEnabled && state.subtitles.isNotEmpty())
    val renderSpeedRatio =
      when {
        lossless -> 0.12
        hasHeavyEffects -> 1.85
        (hasGpuShaders || hasDynamicOverlays) && effectiveHeight >= 2160 -> 1.60
        hasGpuShaders || hasDynamicOverlays -> 0.82
        effectiveHeight >= 2160 -> 1.35
        else -> 0.55
      }
    val estRenderSec = (durationSec * renderSpeedRatio).roundToInt().coerceAtLeast(if (totalMs > 0) 2 else 0)
    val label =
      when {
        lossless -> "قص سريع بدون إعادة ترميز (MediaMuxer)"
        hasHeavyEffects -> "تصدير Media3 + معالجة عكس/تثبيت EIS"
        hasDynamicOverlays -> "تصدير GPU Shaders + الطبقات والنصوص والترجمة (${effectiveHeight}p)"
        hasGpuShaders -> "تصدير GPU Shaders + ألوان 3D LUT عتادي (${effectiveHeight}p)"
        state.exportOriginal4K && effectiveHeight >= 2160 -> "تصدير أصلي 4K UHD (${state.targetFps}fps)"
        else -> "ترميز Media3 عتادي ${effectiveHeight}p (${state.targetFps}fps)"
      }

    return RenderEstimate(
      estimatedDurationMs = totalMs,
      estimatedSizeBytes = estimatedBytes,
      estimatedRenderSeconds = estRenderSec,
      modeLabelAr = label,
      willLosslessTransmux = lossless,
    )
  }

  private fun TimelineProjectState.cleanupGroups(): TimelineProjectState {
    val existingIds = clips.map { it.id }.toSet()
    val validGroups =
      compoundGroups.mapNotNull { g ->
        val filtered = g.memberClipIds.filter { it in existingIds }
        if (filtered.size >= 2) g.copy(memberClipIds = filtered) else null
      }
    return copy(compoundGroups = validGroups)
  }
}
