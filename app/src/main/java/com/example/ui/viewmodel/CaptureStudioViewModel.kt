package com.example.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.capture.AudioInputDeviceUi
import com.example.capture.AudioRoutingAndTriggerMonitor
import com.example.capture.CameraColorFilter
import com.example.capture.CameraTelemetrySnapshot
import com.example.capture.DigitalClapperAndReactionEngine
import com.example.capture.ReactionLayoutMode
import com.example.capture.ScreenRecordAudioMode
import com.example.capture.ScreenRecordResolution
import com.example.capture.ScreenRecorderConfig
import com.example.capture.ScreenRecorderForegroundService
import com.example.capture.ScreenRecorderState
import com.example.capture.SelfieSegmentationConfig
import com.example.capture.SlateConfig
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.entity.TeleprompterSceneEntity
import com.example.data.local.db.entity.TeleprompterScriptEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.StudioRepository
import com.example.domain.model.MediaAsset
import com.example.editor.automation.PersistedAutomationOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CaptureStudioUiState(
  val libraryMedia: List<MediaAsset> = emptyList(),
  val screenRecorderConfig: ScreenRecorderConfig = ScreenRecorderConfig(),
  val screenRecorderState: ScreenRecorderState = ScreenRecorderState(),
  val reactionSourceUri: String = "",
  val reactionSourceName: String = "",
  val reactionRecordedCamUri: String = "",
  val reactionLayoutMode: ReactionLayoutMode = ReactionLayoutMode.TOP_RIGHT_PIP,
  val slateConfig: SlateConfig = SlateConfig(),
  val scripts: List<TeleprompterScriptEntity> = emptyList(),
  val selectedScriptId: Long = 0L,
  val scenes: List<TeleprompterSceneEntity> = emptyList(),
  val selectedSceneId: Long = 0L,
  val documentaryMode: Boolean = false,
  val documentaryBadge: String = "DOCUMENTARY CAM",
  val selectedColorFilter: CameraColorFilter = CameraColorFilter.NONE,
  val audioInputs: List<AudioInputDeviceUi> = emptyList(),
  val selectedAudioInputId: Int? = null,
  val telemetry: CameraTelemetrySnapshot = CameraTelemetrySnapshot(),
  val selfieConfig: SelfieSegmentationConfig = SelfieSegmentationConfig(),
  val selfieSourceUri: String = "",
  val selfieSourceName: String = "",
  val selfieSourceBitmap: Bitmap? = null,
  val selfiePreviewBitmap: Bitmap? = null,
  val isBusy: Boolean = false,
  val progressPercent: Int = 0,
  val progressMessage: String = "",
  val statusMessage: String? = null,
  val recentOutputs: List<PersistedAutomationOutput> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class CaptureStudioViewModel(
  application: Application,
  internal val studioRepository: StudioRepository,
  private val mediaRepository: MediaRepository,
  internal val settingsRepository: SettingsRepository,
  internal val mediaDao: MediaAndSystemDao,
) : AndroidViewModel(application) {

  internal val ctx get() = getApplication<Application>()

  internal val screenRecorderConfig = MutableStateFlow(ScreenRecorderConfig())
  internal val reactionSourceUri = MutableStateFlow("")
  private val reactionSourceName = MutableStateFlow("")
  internal val reactionRecordedCamUri = MutableStateFlow("")
  internal val reactionLayoutMode = MutableStateFlow(ReactionLayoutMode.TOP_RIGHT_PIP)
  private val slateConfig = MutableStateFlow(SlateConfig())

  internal val selectedScriptId = MutableStateFlow(0L)
  private val selectedSceneId = MutableStateFlow(0L)

  internal val documentaryMode = MutableStateFlow(false)
  internal val documentaryBadge = MutableStateFlow("DOCUMENTARY CAM")
  internal val selectedColorFilter = MutableStateFlow(CameraColorFilter.NONE)
  private val audioInputs = MutableStateFlow<List<AudioInputDeviceUi>>(emptyList())
  private val selectedAudioInputId = MutableStateFlow<Int?>(null)
  private val telemetry = MutableStateFlow(CameraTelemetrySnapshot())

  internal val selfieConfig = MutableStateFlow(SelfieSegmentationConfig())
  internal val selfieSourceUri = MutableStateFlow("")
  internal val selfieSourceName = MutableStateFlow("")
  internal val selfieSourceBitmap = MutableStateFlow<Bitmap?>(null)
  internal val selfiePreviewBitmap = MutableStateFlow<Bitmap?>(null)

  internal val isBusy = MutableStateFlow(false)
  internal val progressPercent = MutableStateFlow(0)
  internal val progressMessage = MutableStateFlow("")
  internal val statusMessage = MutableStateFlow<String?>(null)
  private val recentOutputs = MutableStateFlow<List<PersistedAutomationOutput>>(emptyList())

  private var lastLoggedRecorderUri: String = ""

  private val scenesFlow =
    combine(studioRepository.scriptsFlow, selectedScriptId) { scripts, sid ->
      scripts.firstOrNull { it.id == sid }?.id ?: scripts.firstOrNull()?.id ?: 0L
    }.flatMapLatest { id ->
      if (id <= 0L) flowOf(emptyList()) else studioRepository.observeScenesForScript(id)
    }

  private val recorderPart =
    combine(
      mediaRepository.allMediaFlow,
      screenRecorderConfig,
      ScreenRecorderForegroundService.state,
      reactionSourceUri,
      reactionSourceName,
    ) { media, cfg, recState, rUri, rName ->
      if (recState.lastOutputUri.isNotBlank() && recState.lastOutputUri != lastLoggedRecorderUri) {
        lastLoggedRecorderUri = recState.lastOutputUri
        addRecentOutput(
          PersistedAutomationOutput(
            outputUriString = recState.lastOutputUri,
            displayName = recState.lastOutputName.ifBlank { "ScreenRec.mp4" },
            sizeBytes = recState.lastOutputBytes,
            mimeType = "video/mp4",
          )
        )
      }
      RecorderPart(media, cfg, recState, rUri, rName)
    }

  private val scriptPart =
    combine(
      studioRepository.scriptsFlow,
      selectedScriptId,
      scenesFlow,
      selectedSceneId,
      reactionRecordedCamUri,
    ) { scripts, sid, scenes, scId, camUri ->
      val activeScriptId = scripts.firstOrNull { it.id == sid }?.id ?: scripts.firstOrNull()?.id ?: 0L
      val activeSceneId = scenes.firstOrNull { it.id == scId }?.id ?: scenes.firstOrNull()?.id ?: 0L
      ScriptPart(scripts, activeScriptId, scenes, activeSceneId, camUri)
    }

  private val cameraCfgPart =
    combine(reactionLayoutMode, slateConfig, documentaryMode, documentaryBadge, selectedColorFilter) { rLayout, slate, docMode, docBadge, filter ->
      CameraCfgPart(rLayout, slate, docMode, docBadge, filter)
    }

  private val audioTelemetryPart =
    combine(audioInputs, selectedAudioInputId, telemetry, selfieConfig, selfieSourceUri) { inputs, selIn, tel, sCfg, sUri ->
      AudioTelPart(inputs, selIn, tel, sCfg, sUri)
    }

  private val selfieBusyPart =
    combine(selfieSourceName, selfieSourceBitmap, selfiePreviewBitmap, isBusy, progressPercent) { sName, sSrcBmp, sPrevBmp, busy, pct ->
      SelfieBusyPart(sName, sSrcBmp, sPrevBmp, busy, pct)
    }

  private val statusPart =
    combine(progressMessage, statusMessage, recentOutputs) { pMsg, sMsg, outs ->
      StatusPart(pMsg, sMsg, outs)
    }

  val uiState: StateFlow<CaptureStudioUiState> =
    combine(recorderPart, scriptPart, cameraCfgPart, audioTelemetryPart, selfieBusyPart, statusPart) { arr ->
      val r = arr[0] as RecorderPart
      val sc = arr[1] as ScriptPart
      val cc = arr[2] as CameraCfgPart
      val at = arr[3] as AudioTelPart
      val sb = arr[4] as SelfieBusyPart
      val st = arr[5] as StatusPart
      CaptureStudioUiState(
        libraryMedia = r.media,
        screenRecorderConfig = r.cfg,
        screenRecorderState = r.recState,
        reactionSourceUri = r.rUri,
        reactionSourceName = r.rName,
        reactionRecordedCamUri = sc.camUri,
        reactionLayoutMode = cc.rLayout,
        slateConfig = cc.slate,
        scripts = sc.scripts,
        selectedScriptId = sc.activeScriptId,
        scenes = sc.scenes,
        selectedSceneId = sc.activeSceneId,
        documentaryMode = cc.docMode,
        documentaryBadge = cc.docBadge,
        selectedColorFilter = cc.filter,
        audioInputs = at.inputs,
        selectedAudioInputId = at.selIn,
        telemetry = at.tel,
        selfieConfig = at.sCfg,
        selfieSourceUri = at.sUri,
        selfieSourceName = sb.sName,
        selfieSourceBitmap = sb.sSrcBmp,
        selfiePreviewBitmap = sb.sPrevBmp,
        isBusy = sb.busy,
        progressPercent = sb.pct,
        progressMessage = st.pMsg,
        statusMessage = st.sMsg,
        recentOutputs = st.outs,
      )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, CaptureStudioUiState())

  init {
    refreshAudioInputs()
    performSeedDefaultScriptIfEmpty()
  }

  fun clearStatusMessage() { statusMessage.value = null }
  fun setStatusMessage(msg: String) { statusMessage.value = msg }
  fun updateTelemetry(snapshot: CameraTelemetrySnapshot) { telemetry.value = snapshot }
  fun refreshAudioInputs() { audioInputs.value = AudioRoutingAndTriggerMonitor.listInputDevices(ctx) }

  fun selectAudioInput(deviceId: Int?) {
    selectedAudioInputId.value = deviceId
    if (deviceId != null) {
      val ok = AudioRoutingAndTriggerMonitor.selectInputDevice(ctx, deviceId)
      val name = audioInputs.value.firstOrNull { it.id == deviceId }?.name ?: "مدخل صوتي"
      statusMessage.value = if (ok) "تم توجيه الميكروفون: $name" else "تعذر تبديل مدخل الصوت"
    }
  }

  fun updateScreenRecordResolution(res: ScreenRecordResolution) { screenRecorderConfig.value = screenRecorderConfig.value.copy(resolution = res) }
  fun updateScreenRecordFps(fps: Int) { screenRecorderConfig.value = screenRecorderConfig.value.copy(fps = fps.coerceIn(24, 60)) }
  fun updateScreenRecordAudioMode(mode: ScreenRecordAudioMode) { screenRecorderConfig.value = screenRecorderConfig.value.copy(audioMode = mode) }
  fun updateScreenRecordFloating(enabled: Boolean) { screenRecorderConfig.value = screenRecorderConfig.value.copy(showFloatingOverlay = enabled) }
  fun startScreenRecordingFromResult(resultCode: Int, data: Intent) = performStartScreenRecordingFromResult(resultCode, data)
  fun toggleScreenRecordPause() { ScreenRecorderForegroundService.togglePauseResume(ctx) }
  fun stopScreenRecord() { ScreenRecorderForegroundService.stopRecording(ctx) }

  fun setReactionSource(uriString: String, name: String) { reactionSourceUri.value = uriString; reactionSourceName.value = name }
  fun setReactionLayout(mode: ReactionLayoutMode) { reactionLayoutMode.value = mode }
  fun setReactionRecordedCamUri(uriString: String) {
    reactionRecordedCamUri.value = uriString
    statusMessage.value = "تم تسجيل كاميرا ردة الفعل — جاهز للدمج مع الفيديو"
  }
  fun updateSlateConfig(transform: (SlateConfig) -> SlateConfig) { slateConfig.value = transform(slateConfig.value) }
  fun triggerClapperSlateSnap() {
    DigitalClapperAndReactionEngine.play1kHzSyncClapBeep()
    slateConfig.value = slateConfig.value.copy(takeNumber = slateConfig.value.takeNumber + 1)
  }
  fun mergeReactionVideo() = performMergeReactionVideo()

  fun selectScript(scriptId: Long) { selectedScriptId.value = scriptId }
  fun selectScene(sceneId: Long) { selectedSceneId.value = sceneId }
  fun updateDocumentaryMode(enabled: Boolean) { documentaryMode.value = enabled }
  fun updateDocumentaryBadge(badge: String) { documentaryBadge.value = badge }
  fun selectColorFilter(filter: CameraColorFilter) { selectedColorFilter.value = filter }

  fun createScript(title: String) {
    viewModelScope.launch(Dispatchers.IO) {
      val clean = title.trim().ifEmpty { "سكريبت جديد" }
      val id = studioRepository.saveScript(TeleprompterScriptEntity(title = clean))
      studioRepository.saveScene(
        TeleprompterSceneEntity(
          scriptId = id,
          sceneOrder = 1,
          heading = "المشهد 1",
          bodyText = "اكتب نص التلقين هنا أو استخدم الإملاء الصوتي بالعربي...",
          estimatedSeconds = 20,
        )
      )
      selectedScriptId.value = id
      statusMessage.value = "تم إنشاء السكريبت: $clean"
    }
  }

  fun updateScriptSettings(script: TeleprompterScriptEntity) { viewModelScope.launch(Dispatchers.IO) { studioRepository.saveScript(script) } }

  fun deleteScript(scriptId: Long) {
    viewModelScope.launch(Dispatchers.IO) {
      studioRepository.deleteScript(scriptId)
      if (selectedScriptId.value == scriptId) selectedScriptId.value = 0L
      statusMessage.value = "تم حذف السكريبت"
    }
  }

  fun addScene(scriptId: Long, heading: String, body: String, estSeconds: Int) {
    viewModelScope.launch(Dispatchers.IO) {
      val order = studioRepository.observeScenesForScript(scriptId).first().size + 1
      val id =
        studioRepository.saveScene(
          TeleprompterSceneEntity(
            scriptId = scriptId,
            sceneOrder = order,
            heading = heading.trim().ifEmpty { "المشهد $order" },
            bodyText = body.trim().ifEmpty { "نص المشهد..." },
            estimatedSeconds = estSeconds.coerceIn(5, 600),
          )
        )
      selectedSceneId.value = id
      statusMessage.value = "تمت إضافة المشهد بنجاح"
    }
  }

  fun updateScene(scene: TeleprompterSceneEntity) {
    viewModelScope.launch(Dispatchers.IO) {
      studioRepository.saveScene(scene)
      statusMessage.value = "تم تحديث نص المشهد"
    }
  }

  fun deleteScene(sceneId: Long) {
    viewModelScope.launch(Dispatchers.IO) {
      studioRepository.deleteScene(sceneId)
      if (selectedSceneId.value == sceneId) selectedSceneId.value = 0L
    }
  }

  fun onTeleprompterTakeRecorded(
    rawVideoUriString: String,
    sceneId: Long?,
    recordingStartedEpochMs: Long,
    onAutoOutputReady: (PersistedAutomationOutput) -> Unit = {},
  ) = performOnTeleprompterTakeRecorded(rawVideoUriString, sceneId, recordingStartedEpochMs, onAutoOutputReady)

  fun mergeScriptTakesForEditor(onReadyForEditor: (PersistedAutomationOutput) -> Unit) =
    performMergeScriptTakesForEditor(onReadyForEditor)

  fun setSelfieMediaSource(uriString: String, name: String, isVideo: Boolean) =
    performSetSelfieMediaSource(uriString, name, isVideo)

  fun updateSelfieConfig(transform: (SelfieSegmentationConfig) -> SelfieSegmentationConfig) {
    selfieConfig.value = transform(selfieConfig.value)
    viewModelScope.launch(Dispatchers.IO) { refreshSelfiePreviewInternal() }
  }

  internal suspend fun refreshSelfiePreviewInternal() = performRefreshSelfiePreviewInternal()
  fun exportSegmentedStickerPng() = performExportSegmentedStickerPng()
  fun exportSegmentedVideoMp4() = performExportSegmentedVideoMp4()

  internal fun addRecentOutput(item: PersistedAutomationOutput) {
    recentOutputs.value = (listOf(item) + recentOutputs.value).distinctBy { it.outputUriString }.take(14)
  }

  private data class RecorderPart(val media: List<MediaAsset>, val cfg: ScreenRecorderConfig, val recState: ScreenRecorderState, val rUri: String, val rName: String)
  private data class ScriptPart(val scripts: List<TeleprompterScriptEntity>, val activeScriptId: Long, val scenes: List<TeleprompterSceneEntity>, val activeSceneId: Long, val camUri: String)
  private data class CameraCfgPart(val rLayout: ReactionLayoutMode, val slate: SlateConfig, val docMode: Boolean, val docBadge: String, val filter: CameraColorFilter)
  private data class AudioTelPart(val inputs: List<AudioInputDeviceUi>, val selIn: Int?, val tel: CameraTelemetrySnapshot, val sCfg: SelfieSegmentationConfig, val sUri: String)
  private data class SelfieBusyPart(val sName: String, val sSrcBmp: Bitmap?, val sPrevBmp: Bitmap?, val busy: Boolean, val pct: Int)
  private data class StatusPart(val pMsg: String, val sMsg: String?, val outs: List<PersistedAutomationOutput>)

  class Factory(
    private val application: Application,
    private val studioRepository: StudioRepository,
    private val mediaRepository: MediaRepository,
    private val settingsRepository: SettingsRepository,
    private val mediaDao: MediaAndSystemDao,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      CaptureStudioViewModel(application, studioRepository, mediaRepository, settingsRepository, mediaDao) as T
  }
}
