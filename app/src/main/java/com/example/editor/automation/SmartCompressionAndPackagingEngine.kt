package com.example.editor.automation

import android.content.Context
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.editor.AspectRatioPreset
import com.example.editor.VideoChapter
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Smart Compression, Multi-Aspect Batch Export, Batch Intro/Outro Stamping,
 * Multi-Mode Splitting, and Lossless MediaMuxer / ISO-BMFF Tools for Phase (8/14).
 */
@OptIn(UnstableApi::class)
object SmartCompressionAndPackagingEngine {

  // ---------------------------------------------------------------------------
  // 1. SMART VIDEO COMPRESSOR (H.264 / HEVC + CUSTOM TARGET SIZE MB)
  // ---------------------------------------------------------------------------

  suspend fun compressVideo(
    context: Context,
    sourceUriString: String,
    config: CompressionConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? {
    val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
    val plan =
      AutomationMathAndAnalysisEngine.calculateCompressionPlan(
        durationMs = probe.durationMs,
        sourceWidth = probe.width,
        sourceHeight = probe.height,
        sourceSizeBytes = probe.sizeBytes,
        config = config,
      )

    onProgress(5, "تهيئة ضغط ${config.codec.name} إلى ${plan.effectiveHeightPx}p...")
    val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
    val outFile = File(tempDir, "compressed_${System.currentTimeMillis()}.mp4")

    val encoderFactory =
      DefaultEncoderFactory.Builder(context)
        .setRequestedVideoEncoderSettings(
          VideoEncoderSettings.Builder()
            .setBitrate(plan.videoBitrateBps)
            .build()
        )
        .setEnableFallback(true)
        .build()

    val mediaItem = MediaItem.fromUri(sourceUriString.toUri())
    val editedItem =
      EditedMediaItem.Builder(mediaItem)
        .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(plan.effectiveHeightPx))))
        .build()
    val composition = Composition.Builder(listOf(EditedMediaItemSequence(listOf(editedItem)))).build()

    val ok =
      runTransformer(
        context = context,
        composition = composition,
        outFile = outFile,
        videoMimeType = config.codec.mimeType,
        encoderFactory = encoderFactory,
      ) { pct ->
        onProgress(8 + (pct * 88) / 100, "جارٍ الضغط الذكي (${pct}%)...")
      }

    return try {
      if (!ok || !outFile.exists() || outFile.length() == 0L) null
      else {
        val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "compressed")
        val suffix = if (config.codec == VideoCodecChoice.HEVC) "hevc_${plan.effectiveHeightPx}p" else "h264_${plan.effectiveHeightPx}p"
        val fileName = "${base}_${suffix}_${System.currentTimeMillis()}.mp4"
        val persisted = AutomationOutputStorage.persistVideoOutput(context, outFile, fileName, "video/mp4", saveFolderUriString)
        onProgress(100, "اكتمل الضغط الذكي")
        persisted
      }
    } finally {
      outFile.delete()
    }
  }

  // ---------------------------------------------------------------------------
  // 2. MULTI-ASPECT BATCH EXPORT (16:9 + 9:16 + 1:1)
  // ---------------------------------------------------------------------------

  suspend fun exportMultiAspectBatch(
    context: Context,
    sourceUriString: String,
    titleBase: String,
    ratios: List<AspectRatioPreset>,
    targetHeightPx: Int = 1080,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): List<PersistedAutomationOutput> {
    val activeRatios = ratios.filter { it != AspectRatioPreset.FREE }.ifEmpty {
      listOf(AspectRatioPreset.RATIO_16_9, AspectRatioPreset.RATIO_9_16, AspectRatioPreset.RATIO_1_1)
    }
    val outputs = mutableListOf<PersistedAutomationOutput>()
    val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
    val safeBase = AutomationOutputStorage.sanitizeFileName(titleBase, "videhatak")

    activeRatios.forEachIndexed { idx, preset ->
      val ratioVal = preset.widthRatio / preset.heightRatio.coerceAtLeast(0.1f)
      val outFile = File(tempDir, "aspect_${preset.name}_${System.currentTimeMillis()}.mp4")
      val item =
        EditedMediaItem.Builder(MediaItem.fromUri(sourceUriString.toUri()))
          .setEffects(
            Effects(
              emptyList(),
              listOf(
                Presentation.createForAspectRatio(ratioVal, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
                Presentation.createForHeight(targetHeightPx.coerceIn(480, 1080)),
              ),
            )
          )
          .build()
      val comp = Composition.Builder(listOf(EditedMediaItemSequence(listOf(item)))).build()
      val ok =
        runTransformer(context, comp, outFile) { pct ->
          val overall = ((idx * 100 + pct) / activeRatios.size).coerceIn(1, 99)
          onProgress(overall, "تصدير مقاس ${preset.ratioTag} (${idx + 1}/${activeRatios.size})...")
        }
      if (ok && outFile.exists() && outFile.length() > 0L) {
        val fileName = "${safeBase}_${preset.ratioTag.replace(':', 'x')}.mp4"
        AutomationOutputStorage.persistVideoOutput(context, outFile, fileName, "video/mp4", saveFolderUriString)?.let {
          outputs += it
        }
      }
      outFile.delete()
    }
    onProgress(100, "اكتمل تصدير ${outputs.size} مقاسات مختلفة")
    return outputs
  }

  // ---------------------------------------------------------------------------
  // 3. BATCH INTRO / OUTRO STAMPING
  // ---------------------------------------------------------------------------

  suspend fun stampBatchIntroOutro(
    context: Context,
    introUri: String?,
    outroUri: String?,
    targetVideoUris: List<String>,
    targetHeightPx: Int = 1080,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): List<PersistedAutomationOutput> {
    if (targetVideoUris.isEmpty() || (introUri.isNullOrBlank() && outroUri.isNullOrBlank())) return emptyList()
    val outputs = mutableListOf<PersistedAutomationOutput>()
    val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
    val normEffect = listOf<Effect>(Presentation.createForHeight(targetHeightPx.coerceIn(480, 1080)))

    targetVideoUris.forEachIndexed { idx, mainUri ->
      val probe = AutomationOutputStorage.probeMediaUri(context, mainUri)
      val seqItems = mutableListOf<EditedMediaItem>()
      if (!introUri.isNullOrBlank()) {
        seqItems += EditedMediaItem.Builder(MediaItem.fromUri(introUri.toUri())).setEffects(Effects(emptyList(), normEffect)).build()
      }
      seqItems += EditedMediaItem.Builder(MediaItem.fromUri(mainUri.toUri())).setEffects(Effects(emptyList(), normEffect)).build()
      if (!outroUri.isNullOrBlank()) {
        seqItems += EditedMediaItem.Builder(MediaItem.fromUri(outroUri.toUri())).setEffects(Effects(emptyList(), normEffect)).build()
      }

      val outFile = File(tempDir, "stamped_${idx}_${System.currentTimeMillis()}.mp4")
      val comp = Composition.Builder(listOf(EditedMediaItemSequence(seqItems))).build()
      val ok =
        runTransformer(context, comp, outFile) { pct ->
          val overall = ((idx * 100 + pct) / targetVideoUris.size).coerceIn(1, 99)
          onProgress(overall, "ختم المقدمة/الخاتمة (${idx + 1}/${targetVideoUris.size})...")
        }
      if (ok && outFile.exists() && outFile.length() > 0L) {
        val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "stamped")
        val fileName = "${base}_branded_${idx + 1}.mp4"
        AutomationOutputStorage.persistVideoOutput(context, outFile, fileName, "video/mp4", saveFolderUriString)?.let {
          outputs += it
        }
      }
      outFile.delete()
    }
    onProgress(100, "اكتمل ختم ${outputs.size} فيديو")
    return outputs
  }

  // ---------------------------------------------------------------------------
  // 4. MULTI-MODE VIDEO SPLITTER (LOSSLESS MEDIAMUXER + FALLBACK)
  // ---------------------------------------------------------------------------

  suspend fun splitVideo(
    context: Context,
    sourceUriString: String,
    mode: VideoSplitMode,
    paramValue: Int,
    chapters: List<VideoChapter> = emptyList(),
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): List<PersistedAutomationOutput> {
    val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
    val segments =
      AutomationMathAndAnalysisEngine.planSplitSegments(
        totalDurationMs = probe.durationMs,
        totalFileBytes = probe.sizeBytes,
        mode = mode,
        paramValue = paramValue,
        chapters = chapters,
      )
    if (segments.isEmpty()) return emptyList()

    val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
    val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "split")
    val outputs = mutableListOf<PersistedAutomationOutput>()

    segments.forEachIndexed { idx, seg ->
      onProgress(((idx * 100) / segments.size).coerceIn(2, 95), "تقسيم الجزء ${idx + 1}/${segments.size} (${seg.label})...")
      val outFile = File(tempDir, "${base}_part${seg.index}.mp4")
      var ok = LosslessPackagingSupport.losslessTrimRangeToMp4(context, sourceUriString, seg.startMs, seg.endMs, outFile)
      if (!ok || !outFile.exists() || outFile.length() < 4096L) {
        outFile.delete()
        val item =
          EditedMediaItem.Builder(
            MediaItem.Builder()
              .setUri(sourceUriString.toUri())
              .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                  .setStartPositionMs(seg.startMs)
                  .setEndPositionMs(seg.endMs)
                  .build()
              )
              .build()
          ).build()
        ok = runTransformer(context, Composition.Builder(listOf(EditedMediaItemSequence(listOf(item)))).build(), outFile)
      }
      if (ok && outFile.exists() && outFile.length() > 0L) {
        val segSafe = AutomationOutputStorage.sanitizeFileName(seg.label, "part_${seg.index}")
        val fileName = "${base}_${seg.index}_${segSafe}.mp4"
        AutomationOutputStorage.persistVideoOutput(context, outFile, fileName, "video/mp4", saveFolderUriString)?.let {
          outputs += it
        }
      }
      outFile.delete()
    }

    onProgress(100, "تم تقسيم الفيديو إلى ${outputs.size} ملفات")
    return outputs
  }

  // ---------------------------------------------------------------------------
  // 5. LOSSLESS TOOLS (DELEGATED TO LosslessPackagingSupport)
  // ---------------------------------------------------------------------------

  suspend fun losslessRemuxContainer(
    context: Context,
    sourceUriString: String,
    targetFormat: LosslessContainerFormat,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    LosslessPackagingSupport.losslessRemuxContainer(context, sourceUriString, targetFormat, saveFolderUriString, onProgress)

  suspend fun losslessReplaceAudio(
    context: Context,
    videoUriString: String,
    audioUriString: String,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    LosslessPackagingSupport.losslessReplaceAudio(context, videoUriString, audioUriString, saveFolderUriString, onProgress)

  suspend fun losslessFixRotation(
    context: Context,
    videoUriString: String,
    rotationDegrees: Int,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    LosslessPackagingSupport.losslessFixRotation(context, videoUriString, rotationDegrees, saveFolderUriString, onProgress)

  suspend fun losslessApplyFastStart(
    context: Context,
    videoUriString: String,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): Pair<PersistedAutomationOutput?, MoovPlacementStatus> =
    LosslessPackagingSupport.losslessApplyFastStart(context, videoUriString, saveFolderUriString, onProgress)

  // ---------------------------------------------------------------------------
  // INTERNAL HELPERS
  // ---------------------------------------------------------------------------


  private suspend fun runTransformer(
    context: Context,
    composition: Composition,
    outFile: File,
    videoMimeType: String? = null,
    encoderFactory: DefaultEncoderFactory? = null,
    onProgress: (Int) -> Unit = {},
  ): Boolean =
    withContext(Dispatchers.Main) {
      val deferred = CompletableDeferred<Boolean>()
      val builder =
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
      if (!videoMimeType.isNullOrBlank()) {
        builder.setVideoMimeType(videoMimeType)
      }
      if (encoderFactory != null) {
        builder.setEncoderFactory(encoderFactory)
      }
      val transformer = builder.build()
      transformer.start(composition, outFile.absolutePath)

      val holder = ProgressHolder()
      val poller =
        launch {
          while (!deferred.isCompleted && isActive) {
            if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
              onProgress(holder.progress.coerceIn(0, 99))
            }
            delay(220L)
          }
        }
      val result = deferred.await()
      poller.cancel()
      result
    }
}
