package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.entity.TaskLogEntity
import com.example.domain.util.GlobalActionDebouncer
import com.example.domain.util.StoragePreflightGuard
import com.example.editor.audio.AndroidAudioCodecBridge
import com.example.editor.automation.AutomationMathAndAnalysisEngine
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.BatchAutomationWorker
import com.example.editor.automation.BatchJobKind
import com.example.editor.automation.BatchJobPayload
import com.example.editor.automation.HighlightAndFolderReelEngine
import com.example.editor.automation.MoovPlacementStatus
import com.example.editor.automation.Mp4FastStartRelocator
import com.example.editor.automation.PersistedAutomationOutput
import com.example.editor.automation.SmartCompressionAndPackagingEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal fun AutomationStudioViewModel.performSetSlideshowAudioAndAnalyzeBeats(uri: Uri) {
  slideshowConfig.value = slideshowConfig.value.copy(audioUriString = uri.toString())
  viewModelScope.launch {
    isBusy.value = true
    progressPercent.value = 20
    progressMessage.value = "تحليل قمم الإيقاع في الصوت..."
    val pcm = AndroidAudioCodecBridge.decodeUriToStereoPcm(ctx, uri, 44100, maxSeconds = 120)
    if (pcm != null) {
      val analysis = AutomationMathAndAnalysisEngine.detectAudioBeatPeaks(pcm)
      beatAnalysis.value = analysis
      val slides = slideshowSlides.value
      if (slides.isNotEmpty()) {
        val synced =
          AutomationMathAndAnalysisEngine.computeBeatSyncedSlideDurations(
            slideCount = slides.size,
            beatsMs = analysis.beatTimestampsMs,
            fallbackSlideMs = slideshowConfig.value.template.defaultSlideMs,
          )
        slideshowSlides.value = slides.mapIndexed { idx, s -> s.copy(durationMs = synced.getOrElse(idx) { s.durationMs }) }
      }
      statusMessage.value = "تم كشف ${analysis.beatTimestampsMs.size} نبضة إيقاع (${analysis.estimatedBpm} BPM)"
    } else {
      statusMessage.value = "تعذر تحليل الصوت المختار"
    }
    isBusy.value = false
    progressPercent.value = 0
  }
}

internal fun AutomationStudioViewModel.performLoadFolderForHighlightReel(treeUri: Uri, folderName: String) {
  if (isBusy.value) return
  viewModelScope.launch {
    isBusy.value = true
    progressPercent.value = 10
    progressMessage.value = "فحص مجلد $folderName..."
    scannedFolderName.value = folderName
    val videos = HighlightAndFolderReelEngine.scanFolderForVideos(ctx, treeUri)
    if (videos.isNotEmpty()) {
      val candidates =
        HighlightAndFolderReelEngine.analyzeHighlightCandidates(
          context = ctx,
          videoUris = videos,
          segmentMs = highlightConfig.value.clipSegmentMs,
          targetTotalSec = highlightConfig.value.targetDurationSec,
        ) { p, m -> progressPercent.value = p; progressMessage.value = m }
      highlightCandidates.value = candidates
      statusMessage.value = "تم اختيار ${candidates.size} لقطات مميزة من أصل ${videos.size} فيديو"
    } else {
      highlightCandidates.value = emptyList()
      statusMessage.value = "لا توجد فيديوهات داخل المجلد المحدد"
    }
    isBusy.value = false
    progressPercent.value = 0
  }
}

internal fun AutomationStudioViewModel.performAnalyzeLibraryAsHighlightFolder() {
  val media = uiState.value.libraryMedia
  if (media.isEmpty() || isBusy.value) {
    statusMessage.value = "المكتبة فارغة — استورد فيديوهات أو اختر مجلد SAF"
    return
  }
  viewModelScope.launch {
    isBusy.value = true
    scannedFolderName.value = "مكتبة الاستوديو (${media.size} فيديو)"
    val pairs = media.take(18).map { it.uriString to it.displayName }
    val candidates =
      HighlightAndFolderReelEngine.analyzeHighlightCandidates(
        context = ctx,
        videoUris = pairs,
        segmentMs = highlightConfig.value.clipSegmentMs,
        targetTotalSec = highlightConfig.value.targetDurationSec,
      ) { p, m -> progressPercent.value = p; progressMessage.value = m }
    highlightCandidates.value = candidates
    isBusy.value = false
    progressPercent.value = 0
    statusMessage.value = "تم تحليل واقتناص ${candidates.size} أبرز لقطات"
  }
}

internal fun AutomationStudioViewModel.performStartTimeLapseTimer(onRequestShutterCapture: () -> Unit) {
  if (isTimeLapseTimerRunning.value) return
  isTimeLapseTimerRunning.value = true
  timeLapseJob =
    viewModelScope.launch {
      val cfg = timeLapseConfig.value
      val intervalMs = (cfg.intervalSec.coerceIn(0.4f, 30f) * 1000f).toLong()
      while (isTimeLapseTimerRunning.value && captureFrames.value.size < cfg.maxFrames) {
        onRequestShutterCapture()
        delay(intervalMs)
      }
      isTimeLapseTimerRunning.value = false
    }
}

internal fun AutomationStudioViewModel.performSelectTargetVideoUri(uriString: String) {
  viewModelScope.launch {
    val probe = AutomationOutputStorage.probeMediaUri(ctx, uriString)
    targetVideoProbe.value = probe
    val tmp = AutomationOutputStorage.copyUriToTempFile(ctx, uriString, "moov_chk", "mp4")
    if (tmp != null) {
      moovStatus.value = Mp4FastStartRelocator.inspectMoovPlacement(tmp)
      tmp.delete()
    } else {
      moovStatus.value = null
    }
  }
}

internal fun AutomationStudioViewModel.performRunLosslessFastStart() {
  val target = targetVideoProbe.value ?: return
  if (isBusy.value) return
  viewModelScope.launch {
    isBusy.value = true
    progressPercent.value = 10
    val settings = settingsRepository.settingsFlow.first()
    val (res, st) =
      SmartCompressionAndPackagingEngine.losslessApplyFastStart(ctx, target.uriString, settings.saveFolderUri) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    moovStatus.value = if (res != null) MoovPlacementStatus.ALREADY_FAST_START else st
    if (res != null) {
      recentOutputs.value = listOf(res) + recentOutputs.value
      logAutomationTask("تهيئة Fast-Start moov", "${res.displayName} (${st.labelAr})", res.sizeBytes, "SUCCESS")
      statusMessage.value = "تم تجهيز ${res.displayName} للبث الفوري"
    } else {
      statusMessage.value = "تعذر تطبيق Fast-Start: ${st.labelAr}"
    }
    isBusy.value = false
    progressPercent.value = 0
  }
}

internal fun AutomationStudioViewModel.performEnqueueBatchWorker(kind: BatchJobKind) {
  if (!GlobalActionDebouncer.instance.allow("batch_enqueue_${kind.name}")) return
  val uris = batchTargetUris.value.ifEmpty { targetVideoProbe.value?.let { listOf(it.uriString) } ?: emptyList() }
  if (uris.isEmpty()) {
    statusMessage.value = "اختر فيديو واحداً أو أكثر للمعالجة الجماعية أولاً"
    return
  }
  if (kind == BatchJobKind.INTRO_OUTRO_STAMP && introUri.value.isNullOrBlank() && outroUri.value.isNullOrBlank()) {
    statusMessage.value = "اختر فيديو المقدمة أو الخاتمة أولاً"
    return
  }
  val estInputBytes =
    uris.sumOf { StoragePreflightGuard.estimateMediaUriBytes(ctx, it) }.coerceAtLeast(25L * 1024L * 1024L)
  val space = StoragePreflightGuard.checkStorageForTask(ctx, estInputBytes)
  if (!space.hasEnoughSpace) {
    statusMessage.value = space.messageAr
    return
  }
  viewModelScope.launch {
    val settings = settingsRepository.settingsFlow.first()
    val payload =
      BatchJobPayload(
        kind = kind,
        title = kind.labelAr,
        sourceUris = uris,
        introUri = introUri.value,
        outroUri = outroUri.value,
        compressionConfig = compressionConfig.value,
        splitMode = splitMode.value,
        splitParamValue = splitParamValue.value,
        aspectRatios = multiAspectSelection.value.toList(),
        saveFolderUri = settings.saveFolderUri,
      )
    BatchAutomationWorker.enqueue(
      context = ctx,
      payload = payload,
      requiresCharging = settings.requireChargingForHeavyExports,
    )
    statusMessage.value =
      if (settings.requireChargingForHeavyExports) {
        "تمت جدولة «${kind.labelAr}» وستبدأ تلقائياً عند توصيل الشاحن (${uris.size} ملف)"
      } else {
        "تمت جدولة «${kind.labelAr}» في WorkManager (${uris.size} ملف)"
      }
  }
}

internal fun AutomationStudioViewModel.runAutomationTrackedJob(
  taskTitle: String,
  block: suspend (saveFolderUri: String?) -> PersistedAutomationOutput?,
) {
  if (isBusy.value || !GlobalActionDebouncer.instance.allow("auto_job_$taskTitle")) return
  val space = StoragePreflightGuard.checkStorageForTask(ctx, 25L * 1024L * 1024L)
  if (!space.hasEnoughSpace) { statusMessage.value = space.messageAr; return }
  viewModelScope.launch {
    val t0 = System.currentTimeMillis()
    isBusy.value = true; progressPercent.value = 4; progressMessage.value = "بدء $taskTitle..."
    val settings = settingsRepository.settingsFlow.first()
    val res = runCatching { block(settings.saveFolderUri) }.getOrNull()
    if (res != null) {
      recentOutputs.value = listOf(res) + recentOutputs.value
      logAutomationTask(taskTitle, res.displayName, res.sizeBytes, "SUCCESS", System.currentTimeMillis() - t0)
      statusMessage.value = "تم الحفظ: ${res.displayName}"
    } else {
      logAutomationTask(taskTitle, "فشلت العملية", 0L, "FAILED", System.currentTimeMillis() - t0)
      statusMessage.value = "تعذر إتمام $taskTitle"
    }
    isBusy.value = false; progressPercent.value = 0; progressMessage.value = ""
  }
}

internal fun AutomationStudioViewModel.runAutomationMultiOutputJob(
  taskTitle: String,
  block: suspend (saveFolderUri: String?) -> List<PersistedAutomationOutput>,
) {
  if (isBusy.value || !GlobalActionDebouncer.instance.allow("auto_multi_$taskTitle")) return
  val space = StoragePreflightGuard.checkStorageForTask(ctx, 40L * 1024L * 1024L)
  if (!space.hasEnoughSpace) { statusMessage.value = space.messageAr; return }
  viewModelScope.launch {
    val t0 = System.currentTimeMillis()
    isBusy.value = true; progressPercent.value = 4; progressMessage.value = "بدء $taskTitle..."
    val settings = settingsRepository.settingsFlow.first()
    val list = runCatching { block(settings.saveFolderUri) }.getOrDefault(emptyList())
    if (list.isNotEmpty()) {
      recentOutputs.value = list + recentOutputs.value
      logAutomationTask(taskTitle, "تم إنتاج ${list.size} ملفات", list.sumOf { it.sizeBytes }, "SUCCESS", System.currentTimeMillis() - t0)
      statusMessage.value = "اكتمل $taskTitle (${list.size} ملف)"
    } else {
      logAutomationTask(taskTitle, "فشلت العملية", 0L, "FAILED", System.currentTimeMillis() - t0)
      statusMessage.value = "تعذر إتمام $taskTitle"
    }
    isBusy.value = false; progressPercent.value = 0; progressMessage.value = ""
  }
}

internal suspend fun AutomationStudioViewModel.logAutomationTask(
  title: String,
  details: String,
  bytes: Long,
  status: String,
  durationMs: Long = 0L,
) {
  mediaDao.insertTaskLog(
    TaskLogEntity(
      taskType = "AUTOMATION_STUDIO",
      title = title,
      details = details,
      status = status,
      bytesProcessed = bytes,
      durationMs = durationMs,
    )
  )
}
