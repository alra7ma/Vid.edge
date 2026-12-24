package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.entity.ClipboardUrlHistoryEntity
import com.example.data.local.db.entity.DownloadRecordEntity
import com.example.data.local.db.entity.PlaylistSubscriptionEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.domain.util.GlobalActionDebouncer
import com.example.domain.util.NetworkAndMediaSafety
import com.example.domain.util.StoragePreflightGuard
import com.example.download.DashLocalMuxerEngine
import com.example.download.DownloadNetworkClientFactory
import com.example.download.DownloadNetworkConfig
import com.example.download.DownloadWorkCoordinator
import com.example.download.YoutubeDlExtractorService
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun DownloadsViewModel.performEnqueueExtractedDownload(
  formatId: String,
  qualityLabel: String,
  isAudioOnly: Boolean,
  audioFormat: String,
  editorReadyMode: Boolean,
  downloadAllSubtitles: Boolean,
  splitChapters: Boolean,
  clipRangeSpec: String,
  forceAllowDuplicate: Boolean,
) {
  val details = extractedDetails.value
  val targetUrl = details?.expandedUrl ?: urlInput.value.trim()
  if (targetUrl.isBlank()) {
    statusMessage.value = "أدخل رابط التحميل أولاً"
    return
  }
  if (!GlobalActionDebouncer.instance.allow("dl_enqueue_$targetUrl")) {
    return
  }
  val estBytes =
    details?.formats?.firstOrNull { it.formatId == formatId || it.resolution == qualityLabel }?.sizeBytes
      ?.takeIf { it > 0L } ?: (if (isAudioOnly) 15L * 1024L * 1024L else 80L * 1024L * 1024L)
  val spaceCheck = StoragePreflightGuard.checkStorageForTask(getApplication(), estBytes)
  if (!spaceCheck.hasEnoughSpace) {
    statusMessage.value = spaceCheck.messageAr
    return
  }

  viewModelScope.launch {
    val settings = settingsRepository.settingsFlow.first()
    if (details != null && details.isPlaylist && details.playlistEntries.isNotEmpty()) {
      var added = 0
      details.playlistEntries.forEach { entry ->
        val dup =
          if (!forceAllowDuplicate) studioDao.findCompletedDuplicateDownload(entry.url, entry.url)
          else null
        if (dup == null) {
          val id =
            studioDao.insertDownloadRecord(
              DownloadRecordEntity(
                sourceUrl = entry.url,
                canonicalUrl = entry.url,
                title = entry.title,
                platform = details.platform,
                qualityLabel = qualityLabel,
                format = if (isAudioOnly) audioFormat else "MP4",
                thumbnailUrl = details.thumbnailUrl,
                durationMs = entry.durationSec * 1000L,
                isAudioOnly = isAudioOnly,
                audioFormat = audioFormat,
                editorReadyMode = editorReadyMode,
                downloadAllSubtitles = downloadAllSubtitles,
                seriesIndex = entry.index,
                playlistTitle = details.playlistTitle,
                customCookieHeader = activeCookie.value,
                status = "QUEUED",
              )
            )
          val workId = DownloadWorkCoordinator.enqueueDownload(getApplication(), id, settings, forceAllowDuplicate)
          studioDao.updateDownloadWorkId(id, workId.toString())
          added++
        }
      }
      statusMessage.value =
        "تمت جدولة $added حلقة من قائمة \"${details.playlistTitle}\" بترقيم تلقائي"
      return@launch
    }

    if (!forceAllowDuplicate) {
      val dup = studioDao.findCompletedDuplicateDownload(targetUrl, details?.originalUrl ?: targetUrl)
      if (dup != null) {
        statusMessage.value = "هذا الرابط تم تنزيله مسبقاً: ${dup.outputFileName}"
        return@launch
      }
    }

    val id =
      studioDao.insertDownloadRecord(
        DownloadRecordEntity(
          sourceUrl = details?.originalUrl ?: targetUrl,
          canonicalUrl = targetUrl,
          title = details?.title ?: targetUrl.take(44),
          platform = details?.platform ?: YoutubeDlExtractorService.inferPlatformName(targetUrl),
          qualityLabel = qualityLabel,
          format = if (isAudioOnly) audioFormat else "MP4",
          thumbnailUrl = details?.thumbnailUrl.orEmpty(),
          durationMs = (details?.durationSec ?: 0L) * 1000L,
          isAudioOnly = isAudioOnly,
          audioFormat = audioFormat,
          editorReadyMode = editorReadyMode,
          downloadAllSubtitles = downloadAllSubtitles,
          splitChapters = splitChapters,
          clipRangeSpec = clipRangeSpec.trim(),
          selectedFormatId = formatId,
          customCookieHeader = activeCookie.value,
          status = "QUEUED",
        )
      )
    val workId = DownloadWorkCoordinator.enqueueDownload(getApplication(), id, settings, forceAllowDuplicate)
    studioDao.updateDownloadWorkId(id, workId.toString())
    statusMessage.value =
      if (settings.scheduledDownloadEnabled) "تمت جدولة التنزيل للساعة المحددة"
      else "بدأ التحميل في الخلفية"
  }
}

internal fun DownloadsViewModel.performImportBatchTxt(uri: Uri) {
  viewModelScope.launch {
    val ctx = getApplication<Application>()
    val text =
      withContext(Dispatchers.IO) {
        runCatching { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() }
          .getOrNull()
      }.orEmpty()
    val urls = DownloadNetworkClientFactory.parseBatchUrlsFromText(text)
    if (urls.isEmpty()) {
      statusMessage.value = "لم يتم العثور على روابط صالحة داخل الملف النصي"
      return@launch
    }
    val settings = settingsRepository.settingsFlow.first()
    var count = 0
    urls.forEachIndexed { idx, u ->
      studioDao.upsertClipboardHistory(
        ClipboardUrlHistoryEntity(url = u, label = "دفعة TXT #${idx + 1}", sourceType = "TXT_BATCH")
      )
      val dup = studioDao.findCompletedDuplicateDownload(u, u)
      if (dup == null) {
        val id =
          studioDao.insertDownloadRecord(
            DownloadRecordEntity(
              sourceUrl = u,
              canonicalUrl = u,
              title = "رابط دفعة #${idx + 1}",
              platform = YoutubeDlExtractorService.inferPlatformName(u),
              qualityLabel = settings.preferredQuality,
              editorReadyMode = settings.editorReadyFormatDefault,
              seriesIndex = idx + 1,
              status = "QUEUED",
            )
          )
        val workId = DownloadWorkCoordinator.enqueueDownload(ctx, id, settings)
        studioDao.updateDownloadWorkId(id, workId.toString())
        count++
      }
    }
    statusMessage.value = "تم استيراد ${urls.size} رابط وجدولة $count تنزيل جديد"
  }
}

internal fun DownloadsViewModel.performStartLiveStreamRecording(
  streamUrl: String,
  title: String,
  cookie: String,
) {
  val clean = streamUrl.trim()
  if (clean.isBlank()) {
    statusMessage.value = "أدخل رابط البث المباشر HLS أو RTSP"
    return
  }
  if (!NetworkAndMediaSafety.isInternetConnected(getApplication())) {
    statusMessage.value = "لا يوجد اتصال بالإنترنت لتسجيل البث المباشر"
    return
  }
  if (liveRecordingActive.value) {
    statusMessage.value = "يوجد تسجيل بث مباشر قيد التشغيل بالفعل"
    return
  }
  if (!GlobalActionDebouncer.instance.allow("dl_live_rec_$clean")) {
    return
  }
  val spaceCheck =
    StoragePreflightGuard.checkStorageForTask(
      getApplication(),
      estimatedRequiredBytes = 120L * 1024L * 1024L,
    )
  if (!spaceCheck.hasEnoughSpace) {
    statusMessage.value = spaceCheck.messageAr
    return
  }

  viewModelScope.launch {
    val ctx = getApplication<Application>()
    val settings = settingsRepository.settingsFlow.first()
    val config = DownloadNetworkConfig.fromSettings(settings, cookie)
    liveRecordingActive.value = true
    liveRecordingUrl.value = clean
    liveRecordingLog.value = "جاري الاتصال بالبث المباشر..."
    liveProcessId = "live_rec_${System.currentTimeMillis()}"

    val safeTitle =
      DashLocalMuxerEngine.sanitizeFileComponent(title.ifBlank { "live_recording" })
    val tempOut = File(ctx.cacheDir, "${safeTitle}_${System.currentTimeMillis()}.mp4")

    val ok =
      YoutubeDlExtractorService.recordLiveStream(
        context = ctx,
        streamUrl = clean,
        outputFile = tempOut,
        processId = liveProcessId,
        config = config,
      ) { logLine ->
        liveRecordingLog.value = logLine.take(90)
      }

    liveRecordingActive.value = false
    if (ok && tempOut.exists() && tempOut.length() > 0L) {
      val persisted =
        DashLocalMuxerEngine.persistFileToDownloadsFolder(
          context = ctx,
          sourceFile = tempOut,
          targetFileName = "${safeTitle}.mp4",
          mimeType = "video/mp4",
          subfolderName = "Live",
          saveFolderUriString = settings.saveFolderUri,
        )
      tempOut.delete()
      mediaRepository.importPickedVideos(listOf(Uri.parse(persisted.uriString)))
      studioDao.insertDownloadRecord(
        DownloadRecordEntity(
          sourceUrl = clean,
          canonicalUrl = clean,
          title = safeTitle,
          platform = "Live Stream",
          qualityLabel = "Live",
          format = "MP4",
          bytesDownloaded = persisted.sizeBytes,
          totalBytes = persisted.sizeBytes,
          progressPercent = 100,
          status = "COMPLETED",
          outputUri = persisted.uriString,
          outputFileName = persisted.displayName,
        )
      )
      mediaDao.insertTaskLog(
        TaskLogEntity(
          taskType = "LIVE_REC",
          title = "حفظ تسجيل بث مباشر: $safeTitle",
          details = persisted.displayName,
          status = "SUCCESS",
          bytesProcessed = persisted.sizeBytes,
        )
      )
      statusMessage.value = "تم حفظ تسجيل البث المباشر: ${persisted.displayName}"
    } else {
      tempOut.delete()
      statusMessage.value = "توقف التسجيل أو تعذر الاتصال بالبث المباشر"
    }
  }
}

internal fun DownloadsViewModel.performRetryDownload(record: DownloadRecordEntity) {
  if (!NetworkAndMediaSafety.isInternetConnected(getApplication())) {
    statusMessage.value = "لا يوجد اتصال بالإنترنت لإعادة المحاولة"
    return
  }
  if (!GlobalActionDebouncer.instance.allow("dl_retry_${record.id}")) {
    return
  }
  val spaceCheck =
    StoragePreflightGuard.checkStorageForTask(
      getApplication(),
      estimatedRequiredBytes = record.totalBytes.coerceAtLeast(50L * 1024L * 1024L),
    )
  if (!spaceCheck.hasEnoughSpace) {
    statusMessage.value = spaceCheck.messageAr
    return
  }
  viewModelScope.launch {
    val settings = settingsRepository.settingsFlow.first()
    studioDao.updateDownloadProgress(record.id, "QUEUED", 0, 0L, record.totalBytes, 0L)
    val workId =
      DownloadWorkCoordinator.enqueueDownload(getApplication(), record.id, settings, forceAllowDuplicate = true)
    studioDao.updateDownloadWorkId(record.id, workId.toString())
    statusMessage.value = "إعادة محاولة تنزيل: ${record.title}"
  }
}

internal fun DownloadsViewModel.performCheckSubscriptionNow(sub: PlaylistSubscriptionEntity) {
  if (isCheckingSubs.value) return
  if (!NetworkAndMediaSafety.isInternetConnected(getApplication())) {
    statusMessage.value = "لا يوجد اتصال بالإنترنت لفحص القائمة"
    return
  }
  if (!GlobalActionDebouncer.instance.allow("dl_sub_check_${sub.id}")) {
    return
  }
  viewModelScope.launch {
    isCheckingSubs.value = true
    val settings = settingsRepository.settingsFlow.first()
    val added =
      runCatching {
        DownloadWorkCoordinator.checkSubscriptionForNewVideos(getApplication(), sub, settings)
      }.getOrDefault(0)
    isCheckingSubs.value = false
    statusMessage.value =
      if (added > 0) "تم العثور على $added حلقات جديدة وجدولتها للتحميل"
      else "تم فحص ${sub.title} — لا توجد حلقات جديدة غير محملة"
  }
}
