package com.example.editor

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import java.io.File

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
  ): List<Effect> =
    VideoEffectsAndCompositorBuilder.buildVideoEffectsList(project, clip, targetHeightOverride, context)

  /**
   * Builds lightweight real-time GPU effects for ExoPlayer live preview (including Before/After split, Zebra & Phase 6 overlays).
   */
  fun buildLivePreviewEffects(
    project: TimelineProjectState,
    clip: TimelineClip?,
    splitCompareX: Float,
    context: Context? = null,
  ): List<Effect> =
    VideoEffectsAndCompositorBuilder.buildLivePreviewEffects(project, clip, splitCompareX, context)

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
      VideoExportMuxerSupport.runTransformerSingleFile(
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
        val saved = VideoExportMuxerSupport.persistOutputFile(context, tempOut, safeName, saveFolderUriString)
        tempOut.delete()
        onProgress(100, "اكتمل التصدير")
        return saved
      }
      tempOut.delete()
    }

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

    val mainEditedItems = preparedClips.map { clip -> VideoEffectsAndCompositorBuilder.buildEditedMediaItem(context, project, clip) }
    sequences += EditedMediaItemSequence(mainEditedItems)

    val overlayClips = project.clips.filter { it.trackType == TrackType.OVERLAY_VIDEO }.sortedBy { it.timelineStartMs }
    if (overlayClips.isNotEmpty()) {
      val overlayItems = overlayClips.map { clip -> VideoEffectsAndCompositorBuilder.buildEditedMediaItem(context, project, clip) }
      sequences += EditedMediaItemSequence(overlayItems)
    }

    val audioClips = project.clips.filter { it.trackType == TrackType.AUDIO }.sortedBy { it.timelineStartMs }
    if (audioClips.isNotEmpty()) {
      val audioItems = audioClips.map { clip -> VideoEffectsAndCompositorBuilder.buildAudioEditedItem(clip) }
      sequences += EditedMediaItemSequence(audioItems)
    }

    val compBuilder = Composition.Builder(sequences)
    if (overlayClips.isNotEmpty()) {
      compBuilder.setVideoCompositorSettings(VideoEffectsAndCompositorBuilder.buildPipCompositorSettings(overlayClips))
    }
    if (project.hdrToSdr) {
      compBuilder.setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
    }

    val ok =
      VideoExportMuxerSupport.runTransformerSingleFile(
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
    val result = VideoExportMuxerSupport.persistOutputFile(context, tempOut, safeName, saveFolderUriString)
    tempOut.delete()
    onProgress(100, "اكتمل التصدير بنجاح")
    return result
  }

  suspend fun exportLosslessFastTrim(
    context: Context,
    project: TimelineProjectState,
    outFile: File,
    onProgress: (Int, String) -> Unit,
  ): Boolean =
    VideoExportMuxerSupport.exportLosslessFastTrim(context, project, outFile, onProgress)

  suspend fun buildReversedOrBoomerangMp4(
    context: Context,
    clip: TimelineClip,
    boomerang: Boolean,
    onProgress: (Int) -> Unit = {},
  ): File? =
    VideoExportMuxerSupport.buildReversedOrBoomerangMp4(context, clip, boomerang, onProgress)
}
