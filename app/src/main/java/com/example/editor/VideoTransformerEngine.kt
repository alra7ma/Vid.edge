package com.example.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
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
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.editor.gl.LutEffectFactory
import com.example.editor.gl.TextMatteGlEffect
import com.example.editor.gl.VidehatakDynamicOverlay
import com.example.editor.gl.VidehatakMasterGlEffect
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class VideoExportResult(
  val outputUriString: String,
  val displayName: String,
  val sizeBytes: Long,
)

@OptIn(UnstableApi::class)
object VideoTransformerEngine {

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

    // Single-pass GPU Shader + Color Grading + Chroma Key + Homography Warp + Mask + Transition + Zebra
    val masterGl = VidehatakMasterGlEffect(clip = clip, project = project, splitCompareX = -1f)
    if (!masterGl.isNoOp(clip.sourceWidth, clip.sourceHeight)) {
      effects += masterGl
    }

    // Hardware 3D LUT Texture (.cube or built-in preset)
    LutEffectFactory.createSingleColorLut(attr.colorGrading)?.let { lutEffect ->
      effects += lutEffect
    }

    // Phase 6: Video-Inside-Text Matte Shader Mask (dual-texture GLSL)
    val activeMatte = attr.textMatteLayer ?: project.textLayers.firstOrNull { it.useVideoMatte }
    if (activeMatte != null && activeMatte.useVideoMatte && activeMatte.text.isNotBlank()) {
      effects += TextMatteGlEffect(activeMatte)
    }

    // Phase 6: Composite BitmapOverlay (Arabic styled text, templates, paths, QR, timecode, watermark, chapters bar, SRT, tracking tags)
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

  /**
   * Builds lightweight real-time GPU effects for ExoPlayer live preview (including Before/After split, Zebra & Phase 6 overlays).
   */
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

  suspend fun generate720pProxy(
    context: Context,
    sourceUriString: String,
    clipId: String,
    onProgress: (Int) -> Unit = {},
  ): String? {
    val proxyDir = File(context.cacheDir, "proxies").apply { mkdirs() }
    val outFile = File(proxyDir, "proxy_${clipId.take(16)}_${System.currentTimeMillis()}.mp4")
    val mediaItem = MediaItem.fromUri(sourceUriString.toUri())
    val videoEffects =
      listOf<Effect>(
        FrameDropEffect.createDefaultFrameDropEffect(30f),
        Presentation.createForHeight(720),
      )
    val edited =
      EditedMediaItem.Builder(mediaItem)
        .setEffects(Effects(emptyList(), videoEffects))
        .build()

    val ok =
      runTransformerSingleFile(
        context = context,
        composition = Composition.Builder(listOf(EditedMediaItemSequence(listOf(edited)))).build(),
        outputFile = outFile,
        onProgress = onProgress,
      )
    return if (ok && outFile.exists() && outFile.length() > 0L) {
      Uri.fromFile(outFile).toString()
    } else {
      outFile.delete()
      null
    }
  }

  suspend fun exportTimelineProject(
    context: Context,
    project: TimelineProjectState,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): VideoExportResult? {
    val mainClips = project.clips.filter { it.trackType == TrackType.MAIN_VIDEO }.sortedBy { it.timelineStartMs }
    if (mainClips.isEmpty()) return null

    val tempDir = File(context.cacheDir, "editor_exports").apply { mkdirs() }
    val safeName =
      project.title
        .replace(Regex("[^\\p{L}\\p{N}_\\- ]"), "_")
        .trim()
        .ifEmpty { "videhatak_edit" } + "_${System.currentTimeMillis()}.mp4"
    val tempOut = File(tempDir, safeName)

    if (TimelineEngine.canLosslessFastTrim(project)) {
      onProgress(10, "قص سريع فوري بدون إعادة ترميز (MediaMuxer)...")
      val fastOk = exportLosslessFastTrim(context, project, tempOut, onProgress)
      if (fastOk && tempOut.exists() && tempOut.length() > 0L) {
        onProgress(98, "حفظ الفيديو في مجلد الإخراج...")
        val saved = persistOutputFile(context, tempOut, safeName, saveFolderUriString)
        tempOut.delete()
        onProgress(100, "اكتمل التصدير")
        return saved
      }
      tempOut.delete()
    }

    // 1. Pre-render Reverse / Boomerang clips via MediaCodec + MediaMuxer
    onProgress(8, "تجهيز المقاطع ومؤثرات العكس والتثبيت...")
    val preparedClips = mutableListOf<TimelineClip>()
    for ((idx, clip) in mainClips.withIndex()) {
      if ((clip.attributes.isReversed || clip.attributes.isBoomerang) && !clip.isFreezeFrame) {
        val revFile =
          buildReversedOrBoomerangMp4(
            context = context,
            clip = clip,
            boomerang = clip.attributes.isBoomerang,
          ) { p ->
            val overall = 8 + ((idx * 100 + p) / mainClips.size.coerceAtLeast(1)) / 4
            onProgress(overall.coerceIn(8, 35), "معالجة العكس / Boomerang للمقطع ${idx + 1}...")
          }
        if (revFile != null && revFile.exists() && revFile.length() > 0L) {
          val revUri = Uri.fromFile(revFile).toString()
          val expectedDur =
            if (clip.attributes.isBoomerang) (clip.trimEndMs - clip.trimStartMs) * 2L
            else (clip.trimEndMs - clip.trimStartMs)
          preparedClips +=
            clip.copy(
              sourceUri = revUri,
              reversedCacheUri = revUri,
              sourceDurationMs = expectedDur.coerceAtLeast(300L),
              trimStartMs = 0L,
              trimEndMs = expectedDur.coerceAtLeast(300L),
            )
        } else {
          preparedClips += clip
        }
      } else {
        preparedClips += clip
      }
    }

    onProgress(35, "بناء مسارات Media3 Transformer...")
    val sequences = mutableListOf<EditedMediaItemSequence>()

    val mainEditedItems = preparedClips.map { clip -> buildEditedMediaItem(context, project, clip) }
    sequences += EditedMediaItemSequence(mainEditedItems)

    val overlayClips = project.clips.filter { it.trackType == TrackType.OVERLAY_VIDEO }.sortedBy { it.timelineStartMs }
    if (overlayClips.isNotEmpty()) {
      val overlayItems = overlayClips.map { clip -> buildEditedMediaItem(context, project, clip) }
      sequences += EditedMediaItemSequence(overlayItems)
    }

    val audioClips = project.clips.filter { it.trackType == TrackType.AUDIO }.sortedBy { it.timelineStartMs }
    if (audioClips.isNotEmpty()) {
      val audioItems = audioClips.map { clip -> buildAudioEditedItem(clip) }
      sequences += EditedMediaItemSequence(audioItems)
    }

    val compBuilder = Composition.Builder(sequences)
    if (overlayClips.isNotEmpty()) {
      compBuilder.setVideoCompositorSettings(buildPipCompositorSettings(overlayClips))
    }
    if (project.hdrToSdr) {
      compBuilder.setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
    }

    val ok =
      runTransformerSingleFile(
        context = context,
        composition = compBuilder.build(),
        outputFile = tempOut,
      ) { pct ->
        val scaled = 35 + ((pct * 60) / 100)
        onProgress(scaled.coerceIn(35, 95), "جارٍ التصدير بالترميز العتادي Media3...")
      }

    if (!ok || !tempOut.exists() || tempOut.length() == 0L) {
      tempOut.delete()
      return null
    }

    onProgress(97, "حفظ الملف النهائي...")
    val result = persistOutputFile(context, tempOut, safeName, saveFolderUriString)
    tempOut.delete()
    onProgress(100, "اكتمل التصدير بنجاح")
    return result
  }

  private fun buildPipCompositorSettings(overlayClips: List<TimelineClip>): VideoCompositorSettings {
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

  private fun buildEditedMediaItem(context: Context, project: TimelineProjectState, clip: TimelineClip): EditedMediaItem {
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

  private fun buildAudioEditedItem(clip: TimelineClip): EditedMediaItem {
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

  private suspend fun runTransformerSingleFile(
    context: Context,
    composition: Composition,
    outputFile: File,
    onProgress: (Int) -> Unit,
  ): Boolean =
    withContext(Dispatchers.Main) {
      val deferred = CompletableDeferred<Boolean>()
      val transformer =
        Transformer.Builder(context)
          .addListener(
            object : Transformer.Listener {
              override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                deferred.complete(true)
              }

              override fun onError(
                composition: Composition,
                exportResult: ExportResult,
                exportException: ExportException,
              ) {
                deferred.complete(false)
              }
            }
          )
          .build()

      transformer.start(composition, outputFile.absolutePath)

      val holder = ProgressHolder()
      val poller =
        launch {
          while (!deferred.isCompleted && isActive) {
            val state = transformer.getProgress(holder)
            if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
              onProgress(holder.progress.coerceIn(0, 99))
            }
            delay(200L)
          }
        }

      val result = deferred.await()
      poller.cancel()
      result
    }

  suspend fun exportLosslessFastTrim(
    context: Context,
    project: TimelineProjectState,
    outFile: File,
    onProgress: (Int, String) -> Unit,
  ): Boolean =
    withContext(Dispatchers.IO) {
      val mainClips = project.clips.filter { it.trackType == TrackType.MAIN_VIDEO }.sortedBy { it.timelineStartMs }
      if (mainClips.isEmpty()) return@withContext false

      var muxer: MediaMuxer? = null
      try {
        val firstExtractor = MediaExtractor()
        firstExtractor.setDataSource(context, mainClips.first().sourceUri.toUri(), null)

        var firstVideoIdx = -1
        var firstAudioIdx = -1
        var videoFormat: MediaFormat? = null
        var audioFormat: MediaFormat? = null

        for (i in 0 until firstExtractor.trackCount) {
          val fmt = firstExtractor.getTrackFormat(i)
          val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
          if (firstVideoIdx < 0 && mime.startsWith("video/")) {
            firstVideoIdx = i
            videoFormat = fmt
          } else if (firstAudioIdx < 0 && mime.startsWith("audio/")) {
            firstAudioIdx = i
            audioFormat = fmt
          }
        }
        firstExtractor.release()
        if (videoFormat == null) return@withContext false

        muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val muxVideoTrack = muxer.addTrack(videoFormat)
        val muxAudioTrack = if (audioFormat != null) muxer.addTrack(audioFormat) else -1
        muxer.start()

        val buffer = ByteBuffer.allocateDirect(1024 * 1024)
        val info = MediaCodec.BufferInfo()
        var videoPtsOffsetUs = 0L
        var audioPtsOffsetUs = 0L

        for ((clipIdx, clip) in mainClips.withIndex()) {
          val extractor = MediaExtractor()
          try {
            extractor.setDataSource(context, clip.sourceUri.toUri(), null)
            var vIdx = -1
            var aIdx = -1
            for (i in 0 until extractor.trackCount) {
              val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
              if (vIdx < 0 && mime.startsWith("video/")) vIdx = i
              else if (aIdx < 0 && mime.startsWith("audio/")) aIdx = i
            }
            if (vIdx < 0) return@withContext false

            val startUs = clip.trimStartMs.coerceAtLeast(0L) * 1000L
            val endUs = clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 250L) * 1000L

            var maxClipVideoDurUs = 0L
            extractor.selectTrack(vIdx)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var firstSampleV = -1L
            while (true) {
              val size = extractor.readSampleData(buffer, 0)
              if (size < 0) break
              val pts = extractor.sampleTime
              if (pts > endUs) break
              if (pts >= startUs || (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                if (firstSampleV < 0L) firstSampleV = pts
                val relPts = (pts - firstSampleV).coerceAtLeast(0L)
                maxClipVideoDurUs = maxOf(maxClipVideoDurUs, relPts)
                info.offset = 0
                info.size = size
                info.presentationTimeUs = videoPtsOffsetUs + relPts
                info.flags = mapExtractorFlagsToCodecFlags(extractor.sampleFlags)
                muxer.writeSampleData(muxVideoTrack, buffer, info)
              }
              extractor.advance()
            }
            extractor.unselectTrack(vIdx)

            var maxClipAudioDurUs = 0L
            if (aIdx >= 0 && muxAudioTrack >= 0) {
              extractor.selectTrack(aIdx)
              extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
              var firstSampleA = -1L
              while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val pts = extractor.sampleTime
                if (pts > endUs) break
                if (pts >= startUs) {
                  if (firstSampleA < 0L) firstSampleA = pts
                  val relPts = (pts - firstSampleA).coerceAtLeast(0L)
                  maxClipAudioDurUs = maxOf(maxClipAudioDurUs, relPts)
                  info.offset = 0
                  info.size = size
                  info.presentationTimeUs = audioPtsOffsetUs + relPts
                  info.flags = mapExtractorFlagsToCodecFlags(extractor.sampleFlags)
                  muxer.writeSampleData(muxAudioTrack, buffer, info)
                }
                extractor.advance()
              }
            }

            val advanceUs = maxOf(maxClipVideoDurUs + 33_333L, 100_000L)
            videoPtsOffsetUs += advanceUs
            audioPtsOffsetUs += maxOf(maxClipAudioDurUs + 21_333L, advanceUs)

            val pct = 15 + ((clipIdx + 1) * 75) / mainClips.size
            onProgress(pct, "قص سريع بدون إعادة ترميز (${clipIdx + 1}/${mainClips.size})...")
          } finally {
            runCatching { extractor.release() }
          }
        }
        true
      } catch (_: Exception) {
        false
      } finally {
        runCatching {
          muxer?.stop()
          muxer?.release()
        }
      }
    }

  suspend fun buildReversedOrBoomerangMp4(
    context: Context,
    clip: TimelineClip,
    boomerang: Boolean,
    onProgress: (Int) -> Unit = {},
  ): File? =
    withContext(Dispatchers.IO) {
      val revDir = File(context.cacheDir, "reversed_clips").apply { mkdirs() }
      val outFile = File(revDir, "rev_${clip.id.take(12)}_${if (boomerang) "boom" else "rev"}.mp4")
      val retriever = MediaMetadataRetriever()
      var encoder: MediaCodec? = null
      var muxer: MediaMuxer? = null

      try {
        retriever.setDataSource(context, clip.activePlaybackUri.toUri())
        val rawW =
          (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            ?: clip.sourceWidth).coerceAtLeast(320)
        val rawH =
          (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            ?: clip.sourceHeight).coerceAtLeast(240)

        val scale = if (maxOf(rawW, rawH) > 1280) 1280f / maxOf(rawW, rawH).toFloat() else 1f
        val encW = (((rawW * scale).roundToInt()) and 0xFFFE).coerceIn(320, 1280)
        val encH = (((rawH * scale).roundToInt()) and 0xFFFE).coerceIn(240, 1280)

        val fps = 24
        val startMs = clip.trimStartMs.coerceAtLeast(0L)
        val endMs = clip.trimEndMs.coerceAtLeast(startMs + 400L)
        val spanMs = (endMs - startMs).coerceAtMost(20_000L)
        val frameCount = ((spanMs / 1000.0) * fps).roundToInt().coerceIn(8, 240)
        val stepUs = (spanMs * 1000L) / frameCount

        val timestampsUs =
          if (boomerang) {
            val fwd = (0 until frameCount).map { i -> startMs * 1000L + i * stepUs }
            val bwd = fwd.reversed().drop(1)
            fwd + bwd
          } else {
            ((frameCount - 1) downTo 0).map { i -> startMs * 1000L + i * stepUs }
          }

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
          setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
          setInteger(MediaFormat.KEY_BIT_RATE, 4_500_000)
          setInteger(MediaFormat.KEY_FRAME_RATE, fps)
          setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = encoder.createInputSurface()
        encoder.start()

        muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val bufferInfo = MediaCodec.BufferInfo()

        fun drainEncoder(endOfStream: Boolean) {
          if (endOfStream) encoder.signalEndOfInputStream()
          while (true) {
            val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
            when {
              outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                if (!endOfStream) break
              }
              outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                if (!muxerStarted) {
                  trackIndex = muxer.addTrack(encoder.outputFormat)
                  muxer.start()
                  muxerStarted = true
                }
              }
              outIdx >= 0 -> {
                val outBuf = encoder.getOutputBuffer(outIdx)
                if (outBuf != null && bufferInfo.size > 0 && muxerStarted) {
                  if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    outBuf.position(bufferInfo.offset)
                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                    muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                  }
                }
                encoder.releaseOutputBuffer(outIdx, false)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
              }
            }
          }
        }

        val frameDurationUs = 1_000_000L / fps
        val dstRect = Rect(0, 0, encW, encH)
        for ((idx, srcUs) in timestampsUs.withIndex()) {
          val bmp: Bitmap? =
            retriever.getFrameAtTime(srcUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
          if (bmp != null) {
            val canvas: Canvas = inputSurface.lockCanvas(null)
            try {
              canvas.drawBitmap(bmp, null, dstRect, null)
            } finally {
              inputSurface.unlockCanvasAndPost(canvas)
            }
            bmp.recycle()
          }
          drainEncoder(false)
          if (idx % 4 == 0) {
            onProgress(((idx + 1) * 100) / timestampsUs.size.coerceAtLeast(1))
          }
        }
        drainEncoder(true)
        onProgress(100)
        if (outFile.exists() && outFile.length() > 0L) outFile else null
      } catch (_: Exception) {
        outFile.delete()
        null
      } finally {
        runCatching { retriever.release() }
        runCatching {
          encoder?.stop()
          encoder?.release()
        }
        runCatching {
          muxer?.stop()
          muxer?.release()
        }
      }
    }

  private suspend fun persistOutputFile(
    context: Context,
    sourceTempFile: File,
    fileName: String,
    saveFolderUriString: String?,
  ): VideoExportResult? =
    withContext(Dispatchers.IO) {
      if (!sourceTempFile.exists() || sourceTempFile.length() == 0L) return@withContext null

      if (!saveFolderUriString.isNullOrBlank()) {
        val treeDoc = runCatching { DocumentFile.fromTreeUri(context, saveFolderUriString.toUri()) }.getOrNull()
        val targetDoc = treeDoc?.createFile("video/mp4", fileName)
        if (targetDoc != null) {
          val ok =
            runCatching {
              context.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
                sourceTempFile.inputStream().use { input -> input.copyTo(out) }
              }
              true
            }.getOrDefault(false)
          if (ok) {
            return@withContext VideoExportResult(
              outputUriString = targetDoc.uri.toString(),
              displayName = targetDoc.name ?: fileName,
              sizeBytes = sourceTempFile.length(),
            )
          }
        }
      }

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values =
          android.content.ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/فيديوهاتك")
            put(MediaStore.Video.Media.IS_PENDING, 1)
          }
        val uri =
          runCatching {
            context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
          }.getOrNull()
        if (uri != null) {
          val written =
            runCatching {
              context.contentResolver.openOutputStream(uri)?.use { out ->
                sourceTempFile.inputStream().use { input -> input.copyTo(out) }
              }
              values.clear()
              values.put(MediaStore.Video.Media.IS_PENDING, 0)
              context.contentResolver.update(uri, values, null, null)
              true
            }.getOrDefault(false)
          if (written) {
            return@withContext VideoExportResult(
              outputUriString = uri.toString(),
              displayName = fileName,
              sizeBytes = sourceTempFile.length(),
            )
          }
        }
      }

      val exportsDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "exports").apply { mkdirs() }
      val destFile = File(exportsDir, fileName)
      sourceTempFile.copyTo(destFile, overwrite = true)
      VideoExportResult(
        outputUriString = Uri.fromFile(destFile).toString(),
        displayName = destFile.name,
        sizeBytes = destFile.length(),
      )
    }
}
