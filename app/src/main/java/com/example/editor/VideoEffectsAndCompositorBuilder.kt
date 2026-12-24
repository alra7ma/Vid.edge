package com.example.editor

import android.content.Context
import android.graphics.Matrix
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.VideoCompositorSettings
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import com.example.editor.gl.LutEffectFactory
import com.example.editor.gl.TextMatteGlEffect
import com.example.editor.gl.VidehatakDynamicOverlay
import com.example.editor.gl.VidehatakMasterGlEffect
import kotlin.math.abs

/**
 * Builds Media3 video/audio effects, dynamic matrix transforms, PiP compositor settings,
 * and edited timeline media items for [VideoTransformerEngine].
 */
@OptIn(UnstableApi::class)
internal object VideoEffectsAndCompositorBuilder {

  fun buildVideoEffectsList(
    project: TimelineProjectState,
    clip: TimelineClip,
    targetHeightOverride: Int? = null,
    context: Context? = null,
  ): List<Effect> {
    val effects = mutableListOf<Effect>()
    val attr = clip.attributes

    if (!attr.cropRect.isDefault) {
      effects +=
        Crop(
          attr.cropRect.left.coerceIn(-1f, 0.8f),
          attr.cropRect.right.coerceIn(-0.8f, 1f),
          attr.cropRect.bottom.coerceIn(-1f, 0.8f),
          attr.cropRect.top.coerceIn(-0.8f, 1f),
        )
    }

    val rot = ((attr.rotationDegrees % 360f) + 360f) % 360f
    if (rot != 0f) {
      effects += ScaleAndRotateTransformation.Builder().setRotationDegrees(rot).build()
    }

    val needsDynamicMatrix =
      attr.flipHorizontal ||
        attr.flipVertical ||
        attr.kenBurns.enabled ||
        attr.jumpPunchIn.enabled ||
        (clip.trackType == TrackType.MAIN_VIDEO && attr.transformKeyframes.isNotEmpty()) ||
        (attr.stabilizeEis && clip.motionOffsets.isNotEmpty())

    if (needsDynamicMatrix) {
      val spanUs = ((clip.sourceSpanMs).coerceAtLeast(300L)) * 1000L
      val motionSamples = clip.motionOffsets
      effects +=
        MatrixTransformation { presentationTimeUs ->
          val m = Matrix()
          val tFrac = (presentationTimeUs.toFloat() / spanUs.toFloat()).coerceIn(0f, 1f)
          val timeMs = presentationTimeUs / 1000L

          var sx = if (attr.flipHorizontal) -1f else 1f
          var sy = if (attr.flipVertical) -1f else 1f
          var tx = 0f
          var ty = 0f
          var kfRot = 0f

          if (clip.trackType == TrackType.MAIN_VIDEO && attr.transformKeyframes.isNotEmpty()) {
            val eval = KeyframeEvaluator.evaluate(attr.transformKeyframes, tFrac)
            sx *= eval.scale
            sy *= eval.scale
            tx += eval.posX
            ty += eval.posY
            kfRot = eval.rotationDeg
          }

          if (attr.kenBurns.enabled) {
            val kb = attr.kenBurns
            val smooth = tFrac * tFrac * (3f - 2f * tFrac)
            val kbScale = kb.startScale + (kb.endScale - kb.startScale) * smooth
            sx *= kbScale
            sy *= kbScale
            tx += kb.startPanX + (kb.endPanX - kb.startPanX) * smooth
            ty += kb.startPanY + (kb.endPanY - kb.startPanY) * smooth
          }

          if (attr.jumpPunchIn.enabled) {
            val jp = attr.jumpPunchIn
            val endOffset = jp.startOffsetMs + jp.durationMs
            if (timeMs in jp.startOffsetMs..endOffset) {
              val edge = 180L.coerceAtMost(jp.durationMs / 3L)
              val punchFactor =
                when {
                  edge > 0L && timeMs < jp.startOffsetMs + edge ->
                    (timeMs - jp.startOffsetMs).toFloat() / edge.toFloat()
                  edge > 0L && timeMs > endOffset - edge ->
                    (endOffset - timeMs).toFloat() / edge.toFloat()
                  else -> 1f
                }.coerceIn(0f, 1f)
              val punchScale = 1f + (jp.scale - 1f) * punchFactor
              sx *= punchScale
              sy *= punchScale
            }
          }

          if (attr.stabilizeEis && motionSamples.isNotEmpty()) {
            val zoomPad = 1f + (0.14f * attr.eisStrength.coerceIn(0.15f, 1f))
            sx *= zoomPad
            sy *= zoomPad
            val (dxNorm, dyNorm) = interpolateMotionOffset(motionSamples, timeMs)
            tx += dxNorm * 2f
            ty -= dyNorm * 2f
          }

          m.postScale(sx, sy)
          if (kfRot != 0f) {
            m.postRotate(kfRot)
          }
          if (tx != 0f || ty != 0f) {
            m.postTranslate(tx, ty)
          }
          m
        }
    }

    val masterGl = VidehatakMasterGlEffect(clip = clip, project = project, splitCompareX = -1f)
    if (!masterGl.isNoOp(clip.sourceWidth, clip.sourceHeight)) {
      effects += masterGl
    }

    LutEffectFactory.createSingleColorLut(attr.colorGrading)?.let { lutEffect ->
      effects += lutEffect
    }

    val activeMatte = attr.textMatteLayer ?: project.textLayers.firstOrNull { it.useVideoMatte }
    if (activeMatte != null && activeMatte.useVideoMatte && activeMatte.text.isNotBlank()) {
      effects += TextMatteGlEffect(activeMatte)
    }

    if (context != null && clip.trackType == TrackType.MAIN_VIDEO) {
      VidehatakDynamicOverlay.buildOverlayEffectIfNeeded(context, project, clip)?.let { overlayFx ->
        effects += overlayFx
      }
    }

    val effectiveFps =
      if (attr.frameBlendingSlowMo && attr.speed < 0.9f) maxOf(project.targetFps, 60)
      else project.targetFps

    if (effectiveFps in 15..120) {
      effects += FrameDropEffect.createDefaultFrameDropEffect(effectiveFps.toFloat())
    }

    if (targetHeightOverride == null && project.aspectRatio != AspectRatioPreset.FREE) {
      val ratio = project.aspectRatio.widthRatio / project.aspectRatio.heightRatio.coerceAtLeast(0.1f)
      val layoutMode =
        if (project.aspectRatio == AspectRatioPreset.RATIO_9_16 && attr.autoReframe.enabled) {
          Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        } else {
          Presentation.LAYOUT_SCALE_TO_FIT
        }
      effects += Presentation.createForAspectRatio(ratio, layoutMode)
    }

    val maxSourceHeight = project.clips.maxOfOrNull { it.sourceHeight } ?: 1080
    val resolvedHeight =
      targetHeightOverride
        ?: if (project.exportOriginal4K) maxOf(project.targetHeightPx, maxSourceHeight).coerceAtMost(2160)
        else project.targetHeightPx
    if (resolvedHeight > 0) {
      effects += Presentation.createForHeight(resolvedHeight)
    }

    return effects
  }

  fun buildLivePreviewEffects(
    project: TimelineProjectState,
    clip: TimelineClip?,
    splitCompareX: Float,
    context: Context? = null,
  ): List<Effect> {
    if (clip == null) return emptyList()
    val list = mutableListOf<Effect>()
    val attr = clip.attributes
    val rot = ((attr.rotationDegrees % 360f) + 360f) % 360f
    if (rot != 0f) {
      list += ScaleAndRotateTransformation.Builder().setRotationDegrees(rot).build()
    }
    if (attr.flipHorizontal || attr.flipVertical) {
      list +=
        MatrixTransformation {
          Matrix().apply {
            postScale(if (attr.flipHorizontal) -1f else 1f, if (attr.flipVertical) -1f else 1f)
          }
        }
    }
    val gl = VidehatakMasterGlEffect(clip = clip, project = project, splitCompareX = splitCompareX)
    if (!gl.isNoOp(clip.sourceWidth, clip.sourceHeight)) {
      list += gl
    }
    LutEffectFactory.createSingleColorLut(attr.colorGrading)?.let { list += it }

    val activeMatte = attr.textMatteLayer ?: project.textLayers.firstOrNull { it.useVideoMatte }
    if (activeMatte != null && activeMatte.useVideoMatte && activeMatte.text.isNotBlank()) {
      list += TextMatteGlEffect(activeMatte)
    }

    if (context != null) {
      VidehatakDynamicOverlay.buildOverlayEffectIfNeeded(context, project, clip)?.let { overlayFx ->
        list += overlayFx
      }
    }
    if (project.aspectRatio == AspectRatioPreset.RATIO_9_16 && attr.autoReframe.enabled) {
      list += Presentation.createForAspectRatio(9f / 16f, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
    }
    return list
  }

  private fun interpolateMotionOffset(samples: List<MotionSampleDto>, timeMs: Long): Pair<Float, Float> {
    if (samples.isEmpty()) return 0f to 0f
    if (timeMs <= samples.first().timeMs) return samples.first().dxNorm to samples.first().dyNorm
    if (timeMs >= samples.last().timeMs) return samples.last().dxNorm to samples.last().dyNorm
    for (i in 0 until samples.lastIndex) {
      val a = samples[i]
      val b = samples[i + 1]
      if (timeMs in a.timeMs..b.timeMs) {
        val span = (b.timeMs - a.timeMs).coerceAtLeast(1L).toFloat()
        val f = (timeMs - a.timeMs).toFloat() / span
        return (a.dxNorm + (b.dxNorm - a.dxNorm) * f) to (a.dyNorm + (b.dyNorm - a.dyNorm) * f)
      }
    }
    return 0f to 0f
  }

  fun buildPipCompositorSettings(overlayClips: List<TimelineClip>): VideoCompositorSettings {
    return object : VideoCompositorSettings {
      override fun getOutputSize(inputSizes: List<androidx.media3.common.util.Size>): androidx.media3.common.util.Size {
        return VideoCompositorSettings.DEFAULT.getOutputSize(inputSizes)
      }

      override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
        if (inputId == 0) {
          return OverlaySettings.Builder().build()
        }
        val tMs = presentationTimeUs / 1000L
        val activeOverlay =
          overlayClips.firstOrNull {
            tMs in it.timelineStartMs..(it.timelineStartMs + TimelineEngine.effectiveDurationMs(it))
          } ?: overlayClips.first()
        val effDur = TimelineEngine.effectiveDurationMs(activeOverlay).coerceAtLeast(300L)
        val frac = ((tMs - activeOverlay.timelineStartMs).toFloat() / effDur.toFloat()).coerceIn(0f, 1f)
        val attr = activeOverlay.attributes

        val eval =
          if (attr.transformKeyframes.isNotEmpty()) {
            KeyframeEvaluator.evaluate(attr.transformKeyframes, frac)
          } else {
            EvaluatedTransform(posX = 0.55f, posY = 0.55f, scale = 0.36f, rotationDeg = 0f, opacity = 1f)
          }

        val blendOpacityBoost =
          when (attr.blendMode) {
            BlendModeType.NORMAL -> 1.0f
            BlendModeType.SCREEN -> 0.85f
            BlendModeType.MULTIPLY -> 0.88f
            BlendModeType.OVERLAY -> 0.82f
            BlendModeType.ADD -> 0.90f
          }

        return OverlaySettings.Builder()
          .setBackgroundFrameAnchor(eval.posX.coerceIn(-1f, 1f), eval.posY.coerceIn(-1f, 1f))
          .setOverlayFrameAnchor(0f, 0f)
          .setScale(eval.scale.coerceIn(0.15f, 2.5f), eval.scale.coerceIn(0.15f, 2.5f))
          .setRotationDegrees(-eval.rotationDeg)
          .setAlphaScale((eval.opacity * blendOpacityBoost).coerceIn(0f, 1f))
          .build()
      }
    }
  }

  fun buildEditedMediaItem(context: Context, project: TimelineProjectState, clip: TimelineClip): EditedMediaItem {
    val itemBuilder = MediaItem.Builder().setUri(clip.activePlaybackUri.toUri())
    if (!clip.isFreezeFrame) {
      val clipConfig =
        MediaItem.ClippingConfiguration.Builder()
          .setStartPositionMs(clip.trimStartMs.coerceAtLeast(0L))
          .setEndPositionMs(clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 250L))
          .build()
      itemBuilder.setClippingConfiguration(clipConfig)
    }

    val audioProcessors = mutableListOf<AudioProcessor>()
    val videoEffects = buildVideoEffectsList(project, clip, context = context).toMutableList()
    val attr = clip.attributes

    if (!clip.isFreezeFrame) {
      val spanUs = (clip.trimEndMs - clip.trimStartMs).coerceAtLeast(250L) * 1000L
      if (attr.speedRampPreset != SpeedRampPreset.CONSTANT) {
        val provider =
          object : SpeedProvider {
            override fun getSpeed(timeUs: Long): Float {
              val f = (timeUs.toFloat() / spanUs.toFloat()).coerceIn(0f, 1f)
              return TimelineEngine.evaluateSpeedAtFraction(attr, f)
            }

            override fun getNextSpeedChangeTimeUs(timeUs: Long): Long {
              val next = timeUs + 100_000L
              return if (next >= spanUs) C.TIME_UNSET else next
            }
          }
        val pair = Effects.createExperimentalSpeedChangingEffect(provider)
        if (!attr.isMuted) audioProcessors += pair.first
        videoEffects += pair.second
      } else if (abs(attr.speed - 1f) > 0.02f) {
        val clamped = attr.speed.coerceIn(0.25f, 8.0f)
        if (!attr.isMuted) {
          audioProcessors += SonicAudioProcessor().apply { setSpeed(clamped) }
        }
        videoEffects += SpeedChangeEffect(clamped)
      }
    }

    val editedBuilder =
      EditedMediaItem.Builder(itemBuilder.build())
        .setEffects(Effects(audioProcessors, videoEffects))
        .setRemoveAudio(clip.isFreezeFrame || attr.isMuted)

    if (clip.isFreezeFrame) {
      editedBuilder
        .setDurationUs(clip.freezeDurationMs.coerceAtLeast(300L) * 1000L)
        .setFrameRate(project.targetFps.coerceIn(15, 60))
    }

    return editedBuilder.build()
  }

  fun buildAudioEditedItem(clip: TimelineClip): EditedMediaItem {
    val itemBuilder =
      MediaItem.Builder()
        .setUri(clip.sourceUri.toUri())
        .setClippingConfiguration(
          MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(clip.trimStartMs.coerceAtLeast(0L))
            .setEndPositionMs(clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 250L))
            .build()
        )
    val processors = mutableListOf<AudioProcessor>()
    val sp = clip.attributes.speed.coerceIn(0.25f, 8.0f)
    if (abs(sp - 1f) > 0.02f) {
      processors += SonicAudioProcessor().apply { setSpeed(sp) }
    }
    return EditedMediaItem.Builder(itemBuilder.build())
      .setRemoveVideo(true)
      .setRemoveAudio(clip.attributes.isMuted)
      .setEffects(Effects(processors, emptyList()))
      .build()
  }
}
