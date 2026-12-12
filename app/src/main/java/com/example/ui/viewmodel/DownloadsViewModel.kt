package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.dao.StudioDao
import com.example.data.local.db.entity.ClipboardUrlHistoryEntity
import com.example.data.local.db.entity.DownloadRecordEntity
import com.example.data.local.db.entity.PlaylistSubscriptionEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AppSettings
import com.example.download.DashLocalMuxerEngine
import com.example.download.DownloadNetworkClientFactory
import com.example.download.DownloadNetworkConfig
import com.example.download.DownloadWorkCoordinator
import com.example.download.ExtractedMediaDetails
import com.example.download.SniffedMediaItem
import com.example.download.YoutubeDlExtractorService
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DownloadsUiState(
  val settings: AppSettings = AppSettings(),
  val urlInput: String = "",
  val activeCookie: String = "",
  val isExtracting: Boolean = false,
  val extractedDetails: ExtractedMediaDetails? = null,
  val downloads: List<DownloadRecordEntity> = emptyList(),
  val clipboardHistory: List<ClipboardUrlHistoryEntity> = emptyList(),
  val subscriptions: List<PlaylistSubscriptionEntity> = emptyList(),
  val liveRecordingActive: Boolean = false,
  val liveRecordingUrl: String = "",
  val liveRecordingLog: String = "",
  val isCheckingSubscriptions: Boolean = false,
  val statusMessage: String? = null,
)

class DownloadsViewModel(
  application: Application,
  private val studioDao: StudioDao,
  private val mediaDao: MediaAndSystemDao,
  private val mediaRepository: MediaRepository,
  private val settingsRepository: SettingsRepository,
  private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : AndroidViewModel(application) {

  private val urlInput = MutableStateFlow(savedStateHandle.get<String>("dl_url_input") ?: "")
  private val activeCookie = MutableStateFlow(savedStateHandle.get<String>("dl_active_cookie") ?: "")
  private val isExtracting = MutableStateFlow(false)
  private val extractedDetails = MutableStateFlow<ExtractedMediaDetails?>(null)
  private val liveRecordingActive = MutableStateFlow(false)
  private val liveRecordingUrl = MutableStateFlow("")
  private val liveRecordingLog = MutableStateFlow("")
  private val isCheckingSubs = MutableStateFlow(false)
  private val statusMessage = MutableStateFlow<String?>(null)

  private var liveProcessId: String = ""

  val uiState: StateFlow<DownloadsUiState> =
    combine(
        settingsRepository.settingsFlow,
        studioDao.observeDownloadRecords(),
        studioDao.observeClipboardHistory(),
        studioDao.observePlaylistSubscriptions(),
        combine(
          combine(urlInput, activeCookie, isExtracting) { u, c, ext -> Triple(u, c, ext) },
          extractedDetails,
          combine(liveRecordingActive, liveRecordingUrl, liveRecordingLog) { a, u, l -> Triple(a, u, l) },
          combine(isCheckingSubs, statusMessage) { c, m -> c to m },
        ) { uce, details, live, subMsg ->
          AuxDownloadState(uce, details, live, subMsg)
        },
      ) { settings, downloads, history, subs, aux ->
        DownloadsUiState(
          settings = settings,
          urlInput = aux.uce.first,
          activeCookie = aux.uce.second,
          isExtracting = aux.uce.third,
          extractedDetails = aux.details,
          downloads = downloads,
          clipboardHistory = history,
          subscriptions = subs,
          liveRecordingActive = aux.live.first,
          liveRecordingUrl = aux.live.second,
          liveRecordingLog = aux.live.third,
          isCheckingSubscriptions = aux.subMsg.first,
          statusMessage = aux.subMsg.second,
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DownloadsUiState(),
      )

  fun updateUrlInput(text: String, sourceType: String = "CLIPBOARD") {
    urlInput.value = text
    savedStateHandle["dl_url_input"] = text
    if (text.startsWith("http://") || text.startsWith("https://")) {
      viewModelScope.launch {
        studioDao.upsertClipboardHistory(
          ClipboardUrlHistoryEntity(url = text.trim(), label = text.trim().take(48), sourceType = sourceType)
        )
      }
    }
  }

  fun onIncomingSharedText(sharedText: String) {
    val links = DownloadNetworkClientFactory.extractLinksFromDescription(sharedText)
    val url = links.firstOrNull() ?: sharedText.trim()
    if (url.startsWith("http://") || url.startsWith("https://")) {
      urlInput.value = url
      savedStateHandle["dl_url_input"] = url
      viewModelScope.launch {
        studioDao.upsertClipboardHistory(
          ClipboardUrlHistoryEntity(url = url, label = "مشاركة خارجية", sourceType = "SHARE_SHEET")
        )
      }
      extractMetadata(url)
    }
  }

  fun extractMetadata(rawUrl: String = urlInput.value, cookie: String = activeCookie.value) {
    val clean = rawUrl.trim()
    if (!clean.startsWith("http://") && !clean.startsWith("https://") && !clean.startsWith("rtsp://")) {
      statusMessage.value = "يرجى إدخال رابط يبدأ بـ http أو https أو rtsp"
      return
    }
    if (!com.example.domain.util.NetworkAndMediaSafety.isInternetConnected(getApplication())) {
      statusMessage.value = "لا يوجد اتصال بالإنترنت حالياً؛ تأكد من الشبكة ثم أعد المحاولة"
      return
    }
    if (!com.example.domain.util.GlobalActionDebouncer.instance.allow("dl_extract_$clean")) {
      return
    }
    urlInput.value = clean
    savedStateHandle["dl_url_input"] = clean
    if (cookie.isNotBlank()) {
      activeCookie.value = cookie
      savedStateHandle["dl_active_cookie"] = cookie
    }

    viewModelScope.launch {
      isExtracting.value = true
      studioDao.upsertClipboardHistory(
        ClipboardUrlHistoryEntity(url = clean, label = clean.take(48), sourceType = "CLIPBOARD")
      )
      val settings = settingsRepository.settingsFlow.first()
      val config = DownloadNetworkConfig.fromSettings(settings, cookie)
      val details =
        runCatching {
          YoutubeDlExtractorService.fetchMediaDetails(getApplication(), clean, config)
        }.getOrNull()
      extractedDetails.value = details
      isExtracting.value = false
      statusMessage.value =
        if (details != null) {
          val unshortNote =
            if (details.expandedUrl != clean) " (تم فك الرابط المختصر)" else ""
          "تم تحليل: ${details.title}$unshortNote"
        } else {
          "تعذر جلب تفاصيل الرابط — تحقق من اتصالك أو صلاحية الرابط"
        }
    }
  }

  fun enqueueExtractedDownload(
    formatId: String = "",
    qualityLabel: String = "1080p",
    isAudioOnly: Boolean = false,
    audioFormat: String = "M4A",
    editorReadyMode: Boolean = false,
    downloadAllSubtitles: Boolean = false,
    splitChapters: Boolean = false,
    clipRangeSpec: String = "",
    forceAllowDuplicate: Boolean = false,
  ) {
    val details = extractedDetails.value
    val targetUrl = details?.expandedUrl ?: urlInput.value.trim()
    if (targetUrl.isBlank()) {
      statusMessage.value = "أدخل رابط التحميل أولاً"
      return
    }
    if (!com.example.domain.util.GlobalActionDebouncer.instance.allow("dl_enqueue_$targetUrl")) {
      return
    }
    val estBytes =
      details?.formats?.firstOrNull { it.formatId == formatId || it.resolution == qualityLabel }?.sizeBytes
        ?.takeIf { it > 0L } ?: (if (isAudioOnly) 15L * 1024L * 1024L else 80L * 1024L * 1024L)
    val spaceCheck =
      com.example.domain.util.StoragePreflightGuard.checkStorageForTask(getApplication(), estBytes)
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

  fun enqueueSniffedMedia(item: SniffedMediaItem) {
    viewModelScope.launch {
      val settings = settingsRepository.settingsFlow.first()
      studioDao.upsertClipboardHistory(
        ClipboardUrlHistoryEntity(
          url = item.url,
          label = "${item.mediaKind} · ${item.titleHint}",
          sourceType = "SNIFFER",
        )
      )
      val dup = studioDao.findCompletedDuplicateDownload(item.url, item.url)
      if (dup != null) {
        statusMessage.value = "الوسيط المقتنص محمل مسبقاً: ${dup.outputFileName}"
        return@launch
      }

      val isAudio = item.mediaKind == "AUDIO"
      val id =
        studioDao.insertDownloadRecord(
          DownloadRecordEntity(
            sourceUrl = item.url,
            canonicalUrl = item.url,
            title = item.titleHint.ifBlank { "مقطع مقتنص (${item.mediaKind})" },
            platform = item.mediaKind,
            qualityLabel = settings.preferredQuality,
            format = if (isAudio) "M4A" else "MP4",
            isAudioOnly = isAudio,
            editorReadyMode = settings.editorReadyFormatDefault,
            customCookieHeader = item.cookieHeader,
            status = "QUEUED",
          )
        )
      val workId = DownloadWorkCoordinator.enqueueDownload(getApplication(), id, settings)
      studioDao.updateDownloadWorkId(id, workId.toString())
      statusMessage.value = "تمت إضافة الرابط المقتنص للطابور مع ملفات Cookies"
    }
  }

  fun importBatchTxt(uri: Uri) {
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

  fun startLiveStreamRecording(streamUrl: String, title: String, cookie: String = "") {
    val clean = streamUrl.trim()
    if (clean.isBlank()) {
      statusMessage.value = "أدخل رابط البث المباشر HLS أو RTSP"
      return
    }
    if (!com.example.domain.util.NetworkAndMediaSafety.isInternetConnected(getApplication())) {
      statusMessage.value = "لا يوجد اتصال بالإنترنت لتسجيل البث المباشر"
      return
    }
    if (liveRecordingActive.value) {
      statusMessage.value = "يوجد تسجيل بث مباشر قيد التشغيل بالفعل"
      return
    }
    if (!com.example.domain.util.GlobalActionDebouncer.instance.allow("dl_live_rec_$clean")) {
      return
    }
    val spaceCheck =
      com.example.domain.util.StoragePreflightGuard.checkStorageForTask(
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

  fun stopLiveStreamRecording() {
    YoutubeDlExtractorService.cancelProcess(liveProcessId)
    liveRecordingLog.value = "جاري إنهاء وحفظ البث..."
  }

  fun cancelDownload(record: DownloadRecordEntity) {
    DownloadWorkCoordinator.cancelDownload(getApplication(), record)
    viewModelScope.launch { studioDao.updateDownloadStatus(record.id, "CANCELLED") }
  }

  fun retryDownload(record: DownloadRecordEntity) {
    if (!com.example.domain.util.NetworkAndMediaSafety.isInternetConnected(getApplication())) {
      statusMessage.value = "لا يوجد اتصال بالإنترنت لإعادة المحاولة"
      return
    }
    if (!com.example.domain.util.GlobalActionDebouncer.instance.allow("dl_retry_${record.id}")) {
      return
    }
    val spaceCheck =
      com.example.domain.util.StoragePreflightGuard.checkStorageForTask(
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

  fun deleteDownloadRecord(id: Long) {
    viewModelScope.launch { studioDao.deleteDownloadRecord(id) }
  }

  fun deleteClipboardHistoryItem(id: Long) {
    viewModelScope.launch { studioDao.deleteClipboardHistory(id) }
  }

  fun clearClipboardHistory() {
    viewModelScope.launch { studioDao.clearClipboardHistory() }
  }

  fun subscribeCurrentPlaylist(autoDownloadOnWifi: Boolean = true) {
    val details = extractedDetails.value
    val targetUrl = details?.expandedUrl ?: urlInput.value.trim()
    if (targetUrl.isBlank()) return
    viewModelScope.launch {
      val settings = settingsRepository.settingsFlow.first()
      val idsCsv = details?.playlistEntries?.joinToString(",") { it.id }.orEmpty()
      studioDao.upsertPlaylistSubscription(
        PlaylistSubscriptionEntity(
          playlistUrl = targetUrl,
          title = details?.playlistTitle?.ifBlank { details.title } ?: "قناة / قائمة متابعة",
          channelName = details?.uploader.orEmpty(),
          autoDownload = autoDownloadOnWifi,
          wifiOnly = true,
          preferredQuality = settings.preferredQuality,
          itemCount = details?.playlistEntries?.size ?: 0,
          lastKnownEntryIdsCsv = idsCsv,
        )
      )
      statusMessage.value = "تمت إضافة القناة/القائمة إلى المتابعة التلقائية"
    }
  }

  fun addSubscriptionUrl(url: String, title: String, autoDownload: Boolean) {
    val clean = url.trim()
    if (!clean.startsWith("http")) return
    viewModelScope.launch {
      val settings = settingsRepository.settingsFlow.first()
      studioDao.upsertPlaylistSubscription(
        PlaylistSubscriptionEntity(
          playlistUrl = clean,
          title = title.trim().ifBlank { clean.take(40) },
          autoDownload = autoDownload,
          wifiOnly = true,
          preferredQuality = settings.preferredQuality,
        )
      )
      statusMessage.value = "تمت إضافة الاشتراك للمتابعة المحلية"
    }
  }

  fun toggleSubscriptionAutoDownload(sub: PlaylistSubscriptionEntity) {
    viewModelScope.launch {
      studioDao.upsertPlaylistSubscription(sub.copy(autoDownload = !sub.autoDownload))
    }
  }

  fun checkSubscriptionNow(sub: PlaylistSubscriptionEntity) {
    if (isCheckingSubs.value) return
    if (!com.example.domain.util.NetworkAndMediaSafety.isInternetConnected(getApplication())) {
      statusMessage.value = "لا يوجد اتصال بالإنترنت لفحص القائمة"
      return
    }
    if (!com.example.domain.util.GlobalActionDebouncer.instance.allow("dl_sub_check_${sub.id}")) {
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

  fun deleteSubscription(id: Long) {
    viewModelScope.launch { studioDao.deletePlaylistSubscription(id) }
  }

  fun saveNetworkSettings(
    wifiOnly: Boolean,
    editorReadyDefault: Boolean,
    maxConcurrent: Int,
    speedLimitKbps: Int,
    proxyHost: String,
    proxyPort: Int,
    dnsOverHttps: Boolean,
    userAgent: String,
    referer: String,
    filenameTemplate: String,
    organizeByFolderMode: String,
    scheduleEnabled: Boolean,
    scheduleHour: Int,
    scheduleMinute: Int,
  ) {
    viewModelScope.launch {
      settingsRepository.updateDownloadNetworkSettings(
        wifiOnly,
        editorReadyDefault,
        maxConcurrent,
        speedLimitKbps,
        proxyHost,
        proxyPort,
        dnsOverHttps,
        userAgent,
        referer,
        filenameTemplate,
        organizeByFolderMode,
        scheduleEnabled,
        scheduleHour,
        scheduleMinute,
      )
      statusMessage.value = "تم حفظ إعدادات الشبكة والتسمية وتنظيم المجلدات"
    }
  }

  fun notifyMessage(msg: String) {
    statusMessage.value = msg
  }

  fun clearMessage() {
    statusMessage.value = null
  }

  private data class AuxDownloadState(
    val uce: Triple<String, String, Boolean>,
    val details: ExtractedMediaDetails?,
    val live: Triple<Boolean, String, String>,
    val subMsg: Pair<Boolean, String?>,
  )

  class Factory(
    private val application: Application,
    private val studioDao: StudioDao,
    private val mediaDao: MediaAndSystemDao,
    private val mediaRepository: MediaRepository,
    private val settingsRepository: SettingsRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
      return DownloadsViewModel(
        application,
        studioDao,
        mediaDao,
        mediaRepository,
        settingsRepository,
        extras.createSavedStateHandle(),
      ) as T
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return DownloadsViewModel(
        application,
        studioDao,
        mediaDao,
        mediaRepository,
        settingsRepository,
      ) as T
    }
  }
}
