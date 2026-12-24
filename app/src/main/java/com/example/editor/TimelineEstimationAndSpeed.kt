package com.example.editor

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal object TimelineEstimationAndSpeed {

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

  fun estimateRender(state: TimelineProjectState, totalMs: Long): RenderEstimate {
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
}
