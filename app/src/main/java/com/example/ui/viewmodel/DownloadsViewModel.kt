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
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AppSettings
import com.example.domain.util.GlobalActionDebouncer
import com.example.domain.util.NetworkAndMediaSafety
import com.example.download.DownloadNetworkClientFactory
import com.example.download.DownloadNetworkConfig
import com.example.download.DownloadWorkCoordinator
import com.example.download.ExtractedMediaDetails
import com.example.download.SniffedMediaItem
import com.example.download.YoutubeDlExtractorService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DownloadsUiState(
  val settings: AppSettings = AppSettings(),
  val urlInput: String = "",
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
  internal val studioDao: StudioDao,
  internal val mediaDao: MediaAndSystemDao,
  internal val mediaRepository: MediaRepository,
  internal val settingsRepository: SettingsRepository,
  private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : AndroidViewModel(application) {

  internal val urlInput = MutableStateFlow(savedStateHandle.get<String>("dl_url_input") ?: "")
  internal val activeCookie = MutableStateFlow(savedStateHandle.get<String>("dl_active_cookie") ?: "")
  internal val isExtracting = MutableStateFlow(false)
  internal val extractedDetails = MutableStateFlow<ExtractedMediaDetails?>(null)
  internal val liveRecordingActive = MutableStateFlow(false)
  internal val liveRecordingUrl = MutableStateFlow("")
  internal val liveRecordingLog = MutableStateFlow("")
  internal val isCheckingSubs = MutableStateFlow(false)
  internal val statusMessage = MutableStateFlow<String?>(null)

  internal var liveProcessId: String = ""

  val uiState: StateFlow<DownloadsUiState> =
    combine(
        settingsRepository.settingsFlow,
        studioDao.observeDownloadRecords(),
        studioDao.observeClipboardHistory(),
        studioDao.observePlaylistSubscriptions(),
        combine(
          combine(urlInput, isExtracting) { u, ext -> u to ext },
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
          isExtracting = aux.uce.second,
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
    if (!NetworkAndMediaSafety.isInternetConnected(getApplication())) {
      statusMessage.value = "لا يوجد اتصال بالإنترنت حالياً؛ تأكد من الشبكة ثم أعد المحاولة"
      return
    }
    if (!GlobalActionDebouncer.instance.allow("dl_extract_$clean")) {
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
  ) =
    performEnqueueExtractedDownload(
      formatId = formatId,
      qualityLabel = qualityLabel,
      isAudioOnly = isAudioOnly,
      audioFormat = audioFormat,
      editorReadyMode = editorReadyMode,
      downloadAllSubtitles = downloadAllSubtitles,
      splitChapters = splitChapters,
      clipRangeSpec = clipRangeSpec,
      forceAllowDuplicate = forceAllowDuplicate,
    )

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

  fun importBatchTxt(uri: Uri) = performImportBatchTxt(uri)

  fun startLiveStreamRecording(streamUrl: String, title: String, cookie: String = "") =
    performStartLiveStreamRecording(streamUrl, title, cookie)

  fun stopLiveStreamRecording() {
    YoutubeDlExtractorService.cancelProcess(liveProcessId)
    liveRecordingLog.value = "جاري إنهاء وحفظ البث..."
  }

  fun cancelDownload(record: DownloadRecordEntity) {
    DownloadWorkCoordinator.cancelDownload(getApplication(), record)
    viewModelScope.launch { studioDao.updateDownloadStatus(record.id, "CANCELLED") }
  }

  fun retryDownload(record: DownloadRecordEntity) = performRetryDownload(record)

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

  fun checkSubscriptionNow(sub: PlaylistSubscriptionEntity) = performCheckSubscriptionNow(sub)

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

  fun clearMessage() {
    statusMessage.value = null
  }

  private data class AuxDownloadState(
    val uce: Pair<String, Boolean>,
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
