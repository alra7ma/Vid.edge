package com.example.ui.viewmodel

import android.app.Application
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.dao.StudioDao
import com.example.data.local.db.entity.AutomationRecipeEntity
import com.example.data.local.db.entity.DownloadRecordEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.automation.AutomationPipelineEngine
import com.example.domain.model.MediaAsset
import com.example.network.DlnaDevice
import com.example.network.DlnaMediaCaster
import com.example.network.QrCodeGenerator
import com.example.network.WifiPortalStatus
import com.example.network.WifiShareForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ConnectivityAndTasksUiState(
  val wifiStatus: WifiPortalStatus = WifiPortalStatus(),
  val qrBitmap: ImageBitmap? = null,
  val sharedMedia: List<MediaAsset> = emptyList(),
  val downloadQueue: List<DownloadRecordEntity> = emptyList(),
  val taskLogs: List<TaskLogEntity> = emptyList(),
  val recipes: List<AutomationRecipeEntity> = emptyList(),
  val dlnaDevices: List<DlnaDevice> = emptyList(),
  val selectedDlnaDevice: DlnaDevice? = null,
  val isDiscoveringDlna: Boolean = false,
  val isRunningPipeline: Boolean = false,
  val message: String? = null,
)

class ConnectivityAndTasksViewModel(
  application: Application,
  private val mediaRepository: MediaRepository,
  private val studioDao: StudioDao,
  private val mediaDao: MediaAndSystemDao,
  private val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {

  private val pipelineEngine =
    AutomationPipelineEngine(mediaRepository, studioDao, mediaDao, settingsRepository)

  private val dlnaDevices = MutableStateFlow<List<DlnaDevice>>(emptyList())
  private val selectedDlnaDevice = MutableStateFlow<DlnaDevice?>(null)
  private val isDiscoveringDlna = MutableStateFlow(false)
  private val isRunningPipeline = MutableStateFlow(false)
  private val message = MutableStateFlow<String?>(null)

  val uiState: StateFlow<ConnectivityAndTasksUiState> =
    combine(
        WifiShareForegroundService.status,
        mediaRepository.allMediaFlow,
        studioDao.observeDownloadRecords(),
        mediaDao.observeTaskLogs(),
        combine(
          studioDao.observeAutomationRecipes(),
          dlnaDevices,
          selectedDlnaDevice,
          isDiscoveringDlna,
          combine(isRunningPipeline, message) { running, msg -> running to msg },
        ) { recipes, tvs, selectedTv, discovering, runPair ->
          AuxState(recipes, tvs, selectedTv, discovering, runPair.first, runPair.second)
        },
      ) { wifiStatus, media, downloads, tasks, aux ->
        val qrTarget = wifiStatus.portalAccessUrl.ifBlank { wifiStatus.serverUrl }
        val qr =
          if (wifiStatus.isRunning && qrTarget.isNotBlank()) {
            QrCodeGenerator.generateQrBitmap(qrTarget, sizePx = 420)
          } else null

        ConnectivityAndTasksUiState(
          wifiStatus = wifiStatus,
          qrBitmap = qr,
          sharedMedia = media,
          downloadQueue = downloads,
          taskLogs = tasks,
          recipes = aux.recipes,
          dlnaDevices = aux.dlnaDevices,
          selectedDlnaDevice = aux.selectedTv,
          isDiscoveringDlna = aux.isDiscovering,
          isRunningPipeline = aux.isRunningPipeline,
          message = aux.message,
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ConnectivityAndTasksUiState(),
      )

  init {
    viewModelScope.launch { pipelineEngine.seedDefaultRecipesIfEmpty() }
  }

  fun toggleWifiPortal() {
    val ctx = getApplication<Application>()
    if (WifiShareForegroundService.status.value.isRunning) {
      WifiShareForegroundService.stop(ctx)
      message.value = "تم إيقاف بوابة المشاركة اللاسلكية"
    } else {
      WifiShareForegroundService.start(ctx)
      message.value = "تم تشغيل خادم Wi-Fi المحلي"
    }
  }

  fun addRemoteDownloadUrl(url: String, title: String, quality: String) {
    val cleanUrl = url.trim()
    if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
      message.value = "يرجى إدخال رابط http أو https صحيح"
      return
    }
    viewModelScope.launch {
      studioDao.insertDownloadRecord(
        DownloadRecordEntity(
          sourceUrl = cleanUrl,
          title = title.trim().ifEmpty { cleanUrl.take(40) },
          platform = "MANUAL_QUEUE",
          qualityLabel = quality,
          format = "MP4",
          status = "QUEUED",
        )
      )
      mediaDao.insertTaskLog(
        TaskLogEntity(
          taskType = "DOWNLOAD_QUEUE",
          title = "إضافة رابط إلى طابور التنزيل",
          details = "${title.ifBlank { cleanUrl }} ($quality)",
          status = "SUCCESS",
        )
      )
      message.value = "تمت إضافة الرابط إلى طابور التنزيل"
    }
  }

  fun removeDownloadRecord(id: Long) {
    viewModelScope.launch { studioDao.deleteDownloadRecord(id) }
  }

  fun discoverSmartTvs() {
    if (isDiscoveringDlna.value) return
    viewModelScope.launch {
      isDiscoveringDlna.value = true
      val found = DlnaMediaCaster.discoverSmartTvs(getApplication())
      dlnaDevices.value = found
      if (selectedDlnaDevice.value == null && found.isNotEmpty()) {
        selectedDlnaDevice.value = found.first()
      }
      isDiscoveringDlna.value = false
      mediaDao.insertTaskLog(
        TaskLogEntity(
          taskType = "DLNA",
          title = "بحث SSDP عن شاشات التلفاز",
          details = "تم العثور على ${found.size} جهاز متوافق",
          status = if (found.isNotEmpty()) "SUCCESS" else "WARNING",
        )
      )
      message.value =
        if (found.isNotEmpty()) "تم اكتشاف ${found.size} شاشة تلفاز ذكية"
        else "لم يتم العثور على شاشات DLNA على نفس شبكة Wi-Fi"
    }
  }

  fun selectDlnaDevice(device: DlnaDevice) {
    selectedDlnaDevice.value = device
  }

  fun castAssetToSelectedTv(asset: MediaAsset) {
    val tv = selectedDlnaDevice.value
    if (tv == null) {
      message.value = "اختر شاشة تلفاز أولاً"
      return
    }
    val ctx = getApplication<Application>()
    if (!WifiShareForegroundService.status.value.isRunning) {
      WifiShareForegroundService.start(ctx)
    }
    viewModelScope.launch {
      // Wait briefly for server port if just started
      var attempts = 0
      while (!WifiShareForegroundService.status.value.isRunning && attempts < 15) {
        kotlinx.coroutines.delay(100L)
        attempts++
      }
      val status = WifiShareForegroundService.status.value
      val baseUrl = status.serverUrl
      if (baseUrl.isBlank()) {
        message.value = "تعذر تشغيل خادم البث المحلي"
        return@launch
      }
      val tokenSuffix = if (status.token.isNotBlank()) "?token=${status.token}" else ""
      val streamUrl = "$baseUrl/media/${asset.id}$tokenSuffix"
      val ok = DlnaMediaCaster.castVideoUrl(tv, streamUrl, asset.displayName)
      mediaDao.insertTaskLog(
        TaskLogEntity(
          taskType = "DLNA",
          title = "بث فيديو لشاشة ${tv.friendlyName}",
          details = asset.displayName,
          status = if (ok) "SUCCESS" else "FAILED",
        )
      )
      message.value =
        if (ok) "بدأ البث على ${tv.friendlyName}"
        else "تعذر بدء البث على الشاشة المختارة"
    }
  }

  fun controlTvPlayback(action: String) {
    val tv = selectedDlnaDevice.value ?: return
    viewModelScope.launch {
      val ok = DlnaMediaCaster.sendTransportCommand(tv, action)
      message.value =
        if (ok) "تم إرسال أمر $action إلى ${tv.friendlyName}"
        else "تعذر إرسال الأمر إلى التلفاز"
    }
  }

  fun runPipelineRecipe(recipe: AutomationRecipeEntity) {
    if (isRunningPipeline.value) return
    viewModelScope.launch {
      isRunningPipeline.value = true
      val res = pipelineEngine.runRecipe(recipe)
      isRunningPipeline.value = false
      message.value = "${res.recipeName}: ${res.summaryAr}"
    }
  }

  fun createCustomRecipe(name: String, stepIds: List<String>) {
    if (name.isBlank() || stepIds.isEmpty()) return
    viewModelScope.launch {
      studioDao.upsertRecipe(
        AutomationRecipeEntity(
          name = name.trim(),
          triggerType = "MANUAL_BATCH",
          actionsJson = stepIds.joinToString(","),
        )
      )
      message.value = "تم حفظ وصفة الأتمتة الجديدة"
    }
  }

  fun deleteRecipe(id: Long) {
    viewModelScope.launch { studioDao.deleteRecipe(id) }
  }

  fun clearTaskHistory() {
    viewModelScope.launch { mediaDao.clearTaskLogs() }
  }

  fun clearMessage() {
    message.value = null
  }

  private data class AuxState(
    val recipes: List<AutomationRecipeEntity>,
    val dlnaDevices: List<DlnaDevice>,
    val selectedTv: DlnaDevice?,
    val isDiscovering: Boolean,
    val isRunningPipeline: Boolean,
    val message: String?,
  )

  class Factory(
    private val application: Application,
    private val mediaRepository: MediaRepository,
    private val studioDao: StudioDao,
    private val mediaDao: MediaAndSystemDao,
    private val settingsRepository: SettingsRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return ConnectivityAndTasksViewModel(
        application,
        mediaRepository,
        studioDao,
        mediaDao,
        settingsRepository,
      ) as T
    }
  }
}
