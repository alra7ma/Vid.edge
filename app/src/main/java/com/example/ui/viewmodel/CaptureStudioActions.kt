package com.example.ui.viewmodel

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import com.example.capture.CameraColorFilter
import com.example.capture.DigitalClapperAndReactionEngine
import com.example.capture.DocumentaryTimestampBurner
import com.example.capture.ScreenRecorderForegroundService
import com.example.capture.SelfieSegmentationEngine
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.local.db.entity.TeleprompterSceneEntity
import com.example.data.local.db.entity.TeleprompterScriptEntity
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.PersistedAutomationOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun CaptureStudioViewModel.performSeedDefaultScriptIfEmpty() {
  viewModelScope.launch(Dispatchers.IO) {
    val existing = studioRepository.scriptsFlow.first()
    if (existing.isEmpty()) {
      val scriptId =
        studioRepository.saveScript(
          TeleprompterScriptEntity(
            title = "حلقة استوديو فيديوهاتك",
            language = "ar",
            scrollSpeedWpm = 130,
            fontSizeSp = 28,
            mirrorText = false,
            targetDurationSec = 60,
          )
        )
      studioRepository.saveScene(
        TeleprompterSceneEntity(
          scriptId = scriptId,
          sceneOrder = 1,
          heading = "المقدمة والخطاف البصري",
          bodyText = "مرحباً بكم في حلقة جديدة! في هذا الفيديو نستعرض أهم أسرار تصوير المحتوى باحترافية عالية وإضاءة متوازنة.",
          estimatedSeconds = 20,
        )
      )
      studioRepository.saveScene(
        TeleprompterSceneEntity(
          scriptId = scriptId,
          sceneOrder = 2,
          heading = "المحتوى الأساسي والخاتمة",
          bodyText = "ابدأ دائماً بضبط مستوى الأفق وقفل التعريض الضوئي، ولا تنسَ تفعيل التمرير التلقائي بالصوت لتصوير مريح بلا تشتت.",
          estimatedSeconds = 25,
        )
      )
      selectedScriptId.value = scriptId
    } else if (selectedScriptId.value == 0L) {
      selectedScriptId.value = existing.first().id
    }
  }
}

internal fun CaptureStudioViewModel.performStartScreenRecordingFromResult(resultCode: Int, data: Intent) {
  viewModelScope.launch {
    val cfg = screenRecorderConfig.value
    val settings = settingsRepository.settingsFlow.first()
    val wm = ctx.getSystemService(WindowManager::class.java)
    val dm = DisplayMetrics()
    @Suppress("DEPRECATION")
    wm?.defaultDisplay?.getRealMetrics(dm)
    val rawW = dm.widthPixels.coerceAtLeast(720)
    val rawH = dm.heightPixels.coerceAtLeast(1280)
    val aspect = rawH.toFloat() / rawW.toFloat()
    val shortSide = cfg.resolution.shortSidePx
    val (w, h) =
      if (rawW <= rawH) shortSide to (shortSide * aspect).toInt()
      else (shortSide / aspect).toInt() to shortSide

    ScreenRecorderForegroundService.startRecording(
      context = ctx,
      resultCode = resultCode,
      data = data,
      width = w,
      height = h,
      densityDpi = dm.densityDpi.coerceAtLeast(160),
      config = cfg,
      saveFolderUri = settings.saveFolderUri,
    )
    mediaDao.insertTaskLog(
      TaskLogEntity(
        taskType = "SCREEN_RECORD",
        title = "بدء تسجيل الشاشة",
        details = "${cfg.resolution.labelAr} • ${cfg.fps} FPS • ${cfg.audioMode.labelAr}",
        status = "RUNNING",
      )
    )
  }
}

internal fun CaptureStudioViewModel.performMergeReactionVideo() {
  val src = reactionSourceUri.value
  val cam = reactionRecordedCamUri.value
  if (src.isBlank() || cam.isBlank() || isBusy.value) {
    statusMessage.value = "يرجى اختيار الفيديو الأساسي وتسجيل كاميرا ردة الفعل أولاً"
    return
  }
  launchCaptureTask("جاري دمج فيديو ردة الفعل...") { saveFolder ->
    val out =
      DigitalClapperAndReactionEngine.mergeReactionVideo(
        context = ctx,
        sourceVideoUri = src,
        reactionCamUri = cam,
        layoutMode = reactionLayoutMode.value,
        saveFolderUriString = saveFolder,
        onProgress = { p, m -> updateCaptureProgress(p, m) },
      )
    if (out != null) {
      addRecentOutput(out)
      logCaptureSuccess("REACTION_VIDEO", "دمج فيديو ردة الفعل", out.displayName, out.sizeBytes)
      statusMessage.value = "تم دمج فيديو ردة الفعل: ${out.displayName}"
    } else {
      statusMessage.value = "تعذر دمج فيديو ردة الفعل"
    }
  }
}

internal fun CaptureStudioViewModel.performOnTeleprompterTakeRecorded(
  rawVideoUriString: String,
  sceneId: Long?,
  recordingStartedEpochMs: Long,
  onAutoOutputReady: (PersistedAutomationOutput) -> Unit,
) {
  val doc = documentaryMode.value
  val filter = selectedColorFilter.value
  if (!doc && filter == CameraColorFilter.NONE) {
    viewModelScope.launch(Dispatchers.IO) {
      if (sceneId != null && sceneId > 0L) {
        studioRepository.recordSceneTake(sceneId, rawVideoUriString)
      }
      val probe = AutomationOutputStorage.probeMediaUri(ctx, rawVideoUriString)
      val out =
        PersistedAutomationOutput(
          outputUriString = rawVideoUriString,
          displayName = probe.displayName,
          sizeBytes = probe.sizeBytes,
          mimeType = "video/mp4",
        )
      addRecentOutput(out)
      onAutoOutputReady(out)
      statusMessage.value = "تم حفظ لقطة التصوير بنجاح"
    }
    return
  }

  launchCaptureTask("تطبيق طابع التوثيق والفلتر اللوني...") { saveFolder ->
    val processed =
      DocumentaryTimestampBurner.applyDocumentaryAndFilter(
        context = ctx,
        sourceUriString = rawVideoUriString,
        burnTimestamp = doc,
        documentaryBadge = documentaryBadge.value,
        colorFilter = filter,
        recordingStartedEpochMs = recordingStartedEpochMs,
        saveFolderUriString = saveFolder,
        onProgress = { p, m -> updateCaptureProgress(p, m) },
      )
    val finalUri = processed?.outputUriString ?: rawVideoUriString
    if (sceneId != null && sceneId > 0L) {
      studioRepository.recordSceneTake(sceneId, finalUri)
    }
    if (processed != null) {
      addRecentOutput(processed)
      logCaptureSuccess("DOCUMENTARY_CAM", "تصوير توثيقي بفلتر", processed.displayName, processed.sizeBytes)
      onAutoOutputReady(processed)
      statusMessage.value = "تم حفظ التصوير التوثيقي: ${processed.displayName}"
    } else {
      statusMessage.value = "تم حفظ التصوير الأصلي"
    }
  }
}

internal fun CaptureStudioViewModel.performMergeScriptTakesForEditor(
  onReadyForEditor: (PersistedAutomationOutput) -> Unit,
) {
  val takes = uiState.value.scenes.mapNotNull { it.recordedTakeUri.takeIf { u -> u.isNotBlank() } }
  if (takes.isEmpty() || isBusy.value) {
    statusMessage.value = "لا توجد لقطات مسجلة للمشاهد بعد"
    return
  }
  val scriptTitle = uiState.value.scripts.firstOrNull { it.id == uiState.value.selectedScriptId }?.title ?: "مشاهد الملقن"
  launchCaptureTask("جاري دمج مشاهد السكريبت...") { saveFolder ->
    val merged =
      DigitalClapperAndReactionEngine.concatenateSceneTakes(
        context = ctx,
        takeUriStrings = takes,
        title = scriptTitle,
        saveFolderUriString = saveFolder,
        onProgress = { p, m -> updateCaptureProgress(p, m) },
      )
    if (merged != null) {
      addRecentOutput(merged)
      logCaptureSuccess("TELEPROMPTER_MERGE", "دمج لقطات الملقن", merged.displayName, merged.sizeBytes)
      statusMessage.value = "تم دمج ${takes.size} مشاهد في ملف واحد"
      withContext(Dispatchers.Main) { onReadyForEditor(merged) }
    } else {
      statusMessage.value = "تعذر دمج المشاهد المسجلة"
    }
  }
}

internal fun CaptureStudioViewModel.performSetSelfieMediaSource(
  uriString: String,
  name: String,
  isVideo: Boolean,
) {
  selfieSourceUri.value = uriString
  selfieSourceName.value = name
  viewModelScope.launch(Dispatchers.IO) {
    val bmp =
      if (isVideo) {
        val ret = MediaMetadataRetriever()
        try {
          ret.setDataSource(ctx, uriString.toUri())
          ret.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Exception) {
          null
        } finally {
          runCatching { ret.release() }
        }
      } else {
        AutomationOutputStorage.decodeSampledBitmap(ctx, uriString.toUri(), 1080)
      }
    selfieSourceBitmap.value = bmp
    refreshSelfiePreviewInternal()
  }
}

internal suspend fun CaptureStudioViewModel.performRefreshSelfiePreviewInternal() {
  val src = selfieSourceBitmap.value ?: return
  val segmented = SelfieSegmentationEngine.segmentBitmapWithEffect(ctx, src, selfieConfig.value)
  selfiePreviewBitmap.value = segmented
}

internal fun CaptureStudioViewModel.performExportSegmentedStickerPng() {
  val uri = selfieSourceUri.value
  if (uri.isBlank() || isBusy.value) {
    statusMessage.value = "اختر صورة أولاً لتصدير الملصق الشفاف"
    return
  }
  launchCaptureTask("تشغيل عزل الخلفية بالذكاء المحلي...") { saveFolder ->
    val out =
      SelfieSegmentationEngine.exportSegmentedStickerPng(
        context = ctx,
        imageUriString = uri,
        config = selfieConfig.value,
        saveFolderUriString = saveFolder,
        onProgress = { p, m -> updateCaptureProgress(p, m) },
      )
    if (out != null) {
      addRecentOutput(out)
      logCaptureSuccess("SELFIE_STICKER", "ملصق PNG شفاف", out.displayName, out.sizeBytes)
      statusMessage.value = "تم تصدير الملصق الشفاف: ${out.displayName}"
    } else {
      statusMessage.value = "تعذر تصدير الملصق (اختر صورة أو التقط إطاراً)"
    }
  }
}

internal fun CaptureStudioViewModel.performExportSegmentedVideoMp4() {
  val uri = selfieSourceUri.value
  if (uri.isBlank() || isBusy.value) {
    statusMessage.value = "اختر فيديو أولاً لعزل خلفيته"
    return
  }
  launchCaptureTask("عزل خلفية الفيديو محلياً عبر ML Kit...") { saveFolder ->
    val out =
      SelfieSegmentationEngine.exportSegmentedVideoMp4(
        context = ctx,
        videoUriString = uri,
        config = selfieConfig.value,
        saveFolderUriString = saveFolder,
        onProgress = { p, m -> updateCaptureProgress(p, m) },
      )
    if (out != null) {
      addRecentOutput(out)
      logCaptureSuccess("SELFIE_VIDEO_BG", "عزل خلفية الفيديو", out.displayName, out.sizeBytes)
      statusMessage.value = "تم تصدير الفيديو المعزول: ${out.displayName}"
    } else {
      statusMessage.value = "تعذر عزل خلفية الفيديو (تأكد من اختيار ملف فيديو)"
    }
  }
}

internal fun CaptureStudioViewModel.launchCaptureTask(
  initialMsg: String,
  block: suspend (saveFolderUri: String?) -> Unit,
) {
  viewModelScope.launch(Dispatchers.IO) {
    isBusy.value = true
    progressPercent.value = 4
    progressMessage.value = initialMsg
    try {
      val folder = settingsRepository.settingsFlow.first().saveFolderUri
      block(folder)
    } catch (e: Exception) {
      statusMessage.value = "خطأ أثناء التنفيذ: ${e.localizedMessage ?: "تعذر الإكمال"}"
    } finally {
      isBusy.value = false
      progressPercent.value = 0
      progressMessage.value = ""
    }
  }
}

internal fun CaptureStudioViewModel.updateCaptureProgress(pct: Int, msg: String) {
  progressPercent.value = pct.coerceIn(0, 100)
  progressMessage.value = msg
}

internal suspend fun CaptureStudioViewModel.logCaptureSuccess(
  type: String,
  title: String,
  details: String,
  bytes: Long,
) {
  mediaDao.insertTaskLog(
    TaskLogEntity(
      taskType = type,
      title = title,
      details = details,
      status = "SUCCESS",
      bytesProcessed = bytes,
    )
  )
}
