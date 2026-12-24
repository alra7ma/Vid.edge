package com.example.ui.viewmodel

import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import com.example.data.local.db.entity.TaskLogEntity
import com.example.editor.MlKitVisionEngine
import com.example.editor.TimelineClip
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.PersistedAutomationOutput
import com.example.editor.doctor.OcrAndFrameSheetEngine
import com.example.editor.doctor.PublishKitAndReportEngine
import com.example.editor.doctor.ThumbnailAndMockupStudioEngine
import com.example.editor.doctor.VideoDoctorAnalysisEngine
import com.example.player.ClipAndPaletteEngine
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun VideoDoctorViewModel.performSelectPrimaryVideo(uriString: String) {
  viewModelScope.launch {
    isBusy.value = true
    progressPercent.value = 15
    progressMessage.value = "فحص المواصفات وصحة الذرات وحساب SHA-256..."
    val report = VideoDoctorAnalysisEngine.inspectMediaHealth(ctx, uriString)
    healthReport.value = report
    inspectTimestampMs.value = (report.durationMs / 3L).coerceAtMost(report.durationMs)
    publishKitTitle.value = report.displayName.substringBeforeLast('.')
    gifConfig.value = gifConfig.value.copy(startMs = 0L, endMs = report.durationMs.coerceAtMost(4000L))
    stickerConfig.value = stickerConfig.value.copy(startMs = 0L, endMs = report.durationMs.coerceAtMost(2800L))

    val bmp = ClipAndPaletteEngine.extractFrameAt(ctx, uriString.toUri(), inspectTimestampMs.value)
    previewFrameBitmap.value = bmp
    if (bmp != null) {
      thumbBaseBitmap = bmp
      val pal = ClipAndPaletteEngine.extractDominantPalette(bmp)
      thumbConfig.value = thumbConfig.value.copy(primaryColorArgb = pal.vibrant, accentColorArgb = pal.secondaryGlow)
      refreshThumbnailPreview()
    }

    val vP = obtainSyncVideoPlayer()
    val aP = obtainSyncAudioPlayer()
    vP.setMediaItem(MediaItem.fromUri(uriString.toUri()))
    aP.setMediaItem(MediaItem.fromUri(uriString.toUri()))
    vP.prepare()
    aP.prepare()
    vP.playWhenReady = false
    aP.playWhenReady = false
    isSyncPreviewPlaying.value = false

    isBusy.value = false
    progressPercent.value = 0
    progressMessage.value = ""
    statusMessage.value = "تم فحص ${report.displayName} بنجاح"
  }
}

internal fun VideoDoctorViewModel.performRunVisualDiffNow() {
  val a = healthReport.value?.uriString ?: return
  val b = compareUriString.value.takeIf { it.isNotBlank() } ?: return
  viewModelScope.launch {
    isBusy.value = true
    progressMessage.value = "حساب PSNR / SSIM وخريطة الفروقات..."
    val diff = VideoDoctorAnalysisEngine.computeVisualDiffAtTimestamp(ctx, a, b, inspectTimestampMs.value)
    visualDiffResult.value = diff
    isBusy.value = false
    progressMessage.value = ""
    statusMessage.value = diff?.let { "PSNR: ${"%.1f".format(it.metrics.psnrDb)} dB • SSIM: ${"%.3f".format(it.metrics.ssimScore)}" }
  }
}

internal fun VideoDoctorViewModel.performToggleLiveAudioSyncPreview() {
  val h = healthReport.value ?: return
  val vP = obtainSyncVideoPlayer()
  val aP = obtainSyncAudioPlayer()
  if (isSyncPreviewPlaying.value) {
    vP.pause()
    aP.pause()
    isSyncPreviewPlaying.value = false
    syncLoopJob?.cancel()
  } else {
    val startPos = vP.currentPosition.coerceIn(0L, h.durationMs)
    aP.seekTo((startPos - audioSyncOffsetMs.value).coerceAtLeast(0L))
    vP.play()
    aP.play()
    isSyncPreviewPlaying.value = true
    syncLoopJob?.cancel()
    syncLoopJob =
      viewModelScope.launch {
        while (isActive && isSyncPreviewPlaying.value) {
          val expectedAudio = (vP.currentPosition - audioSyncOffsetMs.value).coerceAtLeast(0L)
          if (abs(aP.currentPosition - expectedAudio) > 85L) {
            aP.seekTo(expectedAudio)
          }
          delay(250L)
        }
      }
  }
}

internal fun VideoDoctorViewModel.performGenerateSocialPublishKit() {
  val h = healthReport.value ?: return
  if (isBusy.value) return
  viewModelScope.launch {
    isBusy.value = true
    val settings = settingsRepository.settingsFlow.first()
    val kit =
      PublishKitAndReportEngine.generateSocialPublishKit(
        context = ctx,
        sourceUriString = h.uriString,
        kitTitle = publishKitTitle.value,
        coverBitmap = thumbPreviewBitmap.value,
        chapters = emptyList(),
        srtOverride = publishKitSrtText.value,
        saveFolderUriString = settings.saveFolderUri,
      ) { p, m -> progressPercent.value = p; progressMessage.value = m }
    lastPublishKit.value = kit
    if (kit != null) {
      logDoctorTask("توليد حزمة النشر الكاملة", kit.kitFolderName, kit.totalSizeBytes)
      statusMessage.value = "تم إنشاء مجلد حزمة النشر: ${kit.kitFolderName}"
    } else {
      statusMessage.value = "تعذر إنشاء حزمة النشر"
    }
    isBusy.value = false
    progressPercent.value = 0
    progressMessage.value = ""
  }
}

internal fun VideoDoctorViewModel.performRunFrameOcrNow() {
  val h = healthReport.value ?: return
  if (isBusy.value) return
  viewModelScope.launch {
    isBusy.value = true
    progressMessage.value = "قراءة النص من الإطار عبر Google ML Kit..."
    val res = OcrAndFrameSheetEngine.extractFrameOcr(ctx, h.uriString, inspectTimestampMs.value)
    ocrResult.value = res
    isBusy.value = false
    progressMessage.value = ""
    statusMessage.value =
      if (res != null && res.fullText.isNotBlank()) "تم استخراج ${res.blocks.size} كتلة نصية"
      else "لم يتم العثور على نص واضح في هذا الإطار"
  }
}

internal fun VideoDoctorViewModel.performExportSequentialFramesNow(asPng: Boolean) {
  val h = healthReport.value ?: return
  if (isBusy.value) return
  viewModelScope.launch {
    isBusy.value = true
    val settings = settingsRepository.settingsFlow.first()
    val bundle =
      OcrAndFrameSheetEngine.exportSequentialFrames(ctx, h.uriString, frameIntervalSec.value, 30, asPng, settings.saveFolderUri) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    lastFrameBundle.value = bundle
    if (bundle != null) {
      logDoctorTask("استخراج لقطات متتابعة", "${bundle.exportedCount} لقطة", bundle.totalSizeBytes)
      statusMessage.value = "تم استخراج ${bundle.exportedCount} لقطة داخل ${bundle.folderDisplayName}"
    }
    isBusy.value = false
    progressPercent.value = 0
    progressMessage.value = ""
  }
}

internal fun VideoDoctorViewModel.performExportSpriteSheetNow() {
  val h = healthReport.value ?: return
  if (isBusy.value) return
  viewModelScope.launch {
    isBusy.value = true
    val settings = settingsRepository.settingsFlow.first()
    val res =
      OcrAndFrameSheetEngine.generateSpriteSheetAndVtt(ctx, h.uriString, 5, 4, 192, settings.saveFolderUri) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    spriteResult.value = res
    if (res != null) {
      recentOutputs.value = listOf(PersistedAutomationOutput(res.imageUriString, res.displayName, res.sizeBytes, "image/jpeg")) + recentOutputs.value
      logDoctorTask("توليد Sprite Sheet + WebVTT", res.displayName, res.sizeBytes)
      statusMessage.value = "تم تصدير Sprite Sheet + WebVTT بنجاح"
    }
    isBusy.value = false
    progressPercent.value = 0
    progressMessage.value = ""
  }
}

internal fun VideoDoctorViewModel.performPickBestSmilingFrame() {
  val h = healthReport.value ?: return
  if (isBusy.value) return
  viewModelScope.launch {
    isBusy.value = true
    progressMessage.value = "بحث ML Kit عن أفضل لقطة مبتسمة للغلاف..."
    val clip = TimelineClip(id = "doc_smile", sourceUri = h.uriString, displayName = h.displayName, sourceDurationMs = h.durationMs, trimStartMs = 0L, trimEndMs = h.durationMs)
    val list = MlKitVisionEngine.findBestSmilingFrames(ctx, clip, sampleCount = 12)
    val best = list.firstOrNull()
    if (best != null) {
      val bmp = AutomationOutputStorage.decodeSampledBitmap(ctx, best.previewUriString.toUri(), 1280)
      if (bmp != null) {
        thumbBaseBitmap = bmp
        val pal = ClipAndPaletteEngine.extractDominantPalette(bmp)
        thumbConfig.value = thumbConfig.value.copy(primaryColorArgb = pal.vibrant, accentColorArgb = pal.secondaryGlow)
        refreshThumbnailPreview()
      }
      statusMessage.value = "تم اختيار أفضل لقطة مبتسمة (${(best.smileScore * 100).roundToInt()}%) واستخراج ألوان Palette"
    } else {
      statusMessage.value = "لم يتم رصد ابتسامة واضحة — تم الإبقاء على اللقطة الحالية"
    }
    isBusy.value = false
    progressMessage.value = ""
  }
}

internal fun VideoDoctorViewModel.runDoctorSingleOutputTask(
  title: String,
  block: suspend (String?) -> PersistedAutomationOutput?,
) {
  viewModelScope.launch {
    isBusy.value = true
    progressPercent.value = 5
    progressMessage.value = "جاري $title..."
    val settings = settingsRepository.settingsFlow.first()
    val out = runCatching { block(settings.saveFolderUri) }.getOrNull()
    if (out != null) {
      recentOutputs.value = listOf(out) + recentOutputs.value
      logDoctorTask(title, out.displayName, out.sizeBytes)
      statusMessage.value = "اكتمل $title: ${out.displayName}"
    } else {
      statusMessage.value = "تعذر إكمال $title"
    }
    isBusy.value = false
    progressPercent.value = 0
    progressMessage.value = ""
  }
}

internal suspend fun VideoDoctorViewModel.logDoctorTask(title: String, details: String, bytes: Long) {
  withContext(Dispatchers.IO) {
    mediaDao.insertTaskLog(
      TaskLogEntity(
        taskType = "VIDEO_DOCTOR",
        title = title,
        details = details,
        bytesProcessed = bytes,
        status = "SUCCESS",
      )
    )
  }
}

internal fun VideoDoctorViewModel.performRefreshThumbnailPreview() {
  val base = thumbBaseBitmap ?: previewFrameBitmap.value ?: return
  viewModelScope.launch {
    val rendered = ThumbnailAndMockupStudioEngine.renderThumbnail16x9(ctx, base, thumbConfig.value.copy(export1080p = false))
    thumbPreviewBitmap.value = rendered
  }
}
