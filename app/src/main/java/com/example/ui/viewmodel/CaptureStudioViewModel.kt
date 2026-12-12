package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.capture.AudioInputDeviceUi
import com.example.capture.AudioRoutingAndTriggerMonitor
import com.example.capture.CameraColorFilter
import com.example.capture.CameraTelemetrySnapshot
import com.example.capture.DigitalClapperAndReactionEngine
import com.example.capture.DocumentaryTimestampBurner
import com.example.capture.ReactionLayoutMode
import com.example.capture.ScreenRecordAudioMode
import com.example.capture.ScreenRecordResolution
import com.example.capture.ScreenRecorderConfig
import com.example.capture.ScreenRecorderForegroundService
import com.example.capture.ScreenRecorderState
import com.example.capture.SelfieBgMode
import com.example.capture.SelfieSegmentationConfig
import com.example.capture.SelfieSegmentationEngine
import com.example.capture.SlateConfig
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.local.db.entity.TeleprompterSceneEntity
import com.example.data.local.db.entity.TeleprompterScriptEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.StudioRepository
import com.example.domain.model.MediaAsset
import com.example.editor.automation.AutomationOutputStorage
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
import kotlinx.coroutines.withContext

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
  private val studioRepository: StudioRepository,
  private val mediaRepository: MediaRepository,
  private val settingsRepository: SettingsRepository,
  private val mediaDao: MediaAndSystemDao,
) : AndroidViewModel(application) {

  private val ctx get() = getApplication<Application>()

  private val screenRecorderConfig = MutableStateFlow(ScreenRecorderConfig())
  private val reactionSourceUri = MutableStateFlow("")
  private val reactionSourceName = MutableStateFlow("")
  private val reactionRecordedCamUri = MutableStateFlow("")
  private val reactionLayoutMode = MutableStateFlow(ReactionLayoutMode.TOP_RIGHT_PIP)
  private val slateConfig = MutableStateFlow(SlateConfig())

  private val selectedScriptId = MutableStateFlow(0L)
  private val selectedSceneId = MutableStateFlow(0L)

  private val documentaryMode = MutableStateFlow(false)
  private val documentaryBadge = MutableStateFlow("DOCUMENTARY CAM")
  private val selectedColorFilter = MutableStateFlow(CameraColorFilter.NONE)
  private val audioInputs = MutableStateFlow<List<AudioInputDeviceUi>>(emptyList())
  private val selectedAudioInputId = MutableStateFlow<Int?>(null)
  private val telemetry = MutableStateFlow(CameraTelemetrySnapshot())

  private val selfieConfig = MutableStateFlow(SelfieSegmentationConfig())
  private val selfieSourceUri = MutableStateFlow("")
  private val selfieSourceName = MutableStateFlow("")
  private val selfieSourceBitmap = MutableStateFlow<Bitmap?>(null)
  private val selfiePreviewBitmap = MutableStateFlow<Bitmap?>(null)

  private val isBusy = MutableStateFlow(false)
  private val progressPercent = MutableStateFlow(0)
  private val progressMessage = MutableStateFlow("")
  private val statusMessage = MutableStateFlow<String?>(null)
  private val recentOutputs = MutableStateFlow<List<PersistedAutomationOutput>>(emptyList())

  private var lastLoggedRecorderUri: String = ""

  private val scenesFlow =
    combine(studioRepository.scriptsFlow, selectedScriptId) { scripts, sid ->
      val activeId = scripts.firstOrNull { it.id == sid }?.id ?: scripts.firstOrNull()?.id ?: 0L
      activeId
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
    combine(
      reactionLayoutMode,
      slateConfig,
      documentaryMode,
      documentaryBadge,
      selectedColorFilter,
    ) { rLayout, slate, docMode, docBadge, filter ->
      CameraCfgPart(rLayout, slate, docMode, docBadge, filter)
    }

  private val audioTelemetryPart =
    combine(
      audioInputs,
      selectedAudioInputId,
      telemetry,
      selfieConfig,
      selfieSourceUri,
    ) { inputs, selIn, tel, sCfg, sUri ->
      AudioTelPart(inputs, selIn, tel, sCfg, sUri)
    }

  private val selfieBusyPart =
    combine(
      selfieSourceName,
      selfieSourceBitmap,
      selfiePreviewBitmap,
      isBusy,
      progressPercent,
    ) { sName, sSrcBmp, sPrevBmp, busy, pct ->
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
    seedDefaultScriptIfEmpty()
  }

  private fun seedDefaultScriptIfEmpty() {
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

  fun clearStatusMessage() {
    statusMessage.value = null
  }

  fun setStatusMessage(msg: String) {
    statusMessage.value = msg
  }

  fun updateTelemetry(snapshot: CameraTelemetrySnapshot) {
    telemetry.value = snapshot
  }

  fun refreshAudioInputs() {
    audioInputs.value = AudioRoutingAndTriggerMonitor.listInputDevices(ctx)
  }

  fun selectAudioInput(deviceId: Int?) {
    selectedAudioInputId.value = deviceId
    if (deviceId != null) {
      val ok = AudioRoutingAndTriggerMonitor.selectInputDevice(ctx, deviceId)
      val name = audioInputs.value.firstOrNull { it.id == deviceId }?.name ?: "مدخل صوتي"
      statusMessage.value = if (ok) "تم توجيه الميكروفون: $name" else "تعذر تبديل مدخل الصوت"
    }
  }

  // ---------------- Screen Recorder ----------------

  fun updateScreenRecordResolution(res: ScreenRecordResolution) {
    screenRecorderConfig.value = screenRecorderConfig.value.copy(resolution = res)
  }

  fun updateScreenRecordFps(fps: Int) {
    screenRecorderConfig.value = screenRecorderConfig.value.copy(fps = fps.coerceIn(24, 60))
  }

  fun updateScreenRecordAudioMode(mode: ScreenRecordAudioMode) {
    screenRecorderConfig.value = screenRecorderConfig.value.copy(audioMode = mode)
  }

  fun updateScreenRecordFloating(enabled: Boolean) {
    screenRecorderConfig.value = screenRecorderConfig.value.copy(showFloatingOverlay = enabled)
  }

  fun startScreenRecordingFromResult(resultCode: Int, data: android.content.Intent) {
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

  fun toggleScreenRecordPause() {
    ScreenRecorderForegroundService.togglePauseResume(ctx)
  }

  fun stopScreenRecord() {
    ScreenRecorderForegroundService.stopRecording(ctx)
  }

  // ---------------- Reaction & Clapperboard ----------------

  fun setReactionSource(uriString: String, name: String) {
    reactionSourceUri.value = uriString
    reactionSourceName.value = name
  }

  fun setReactionLayout(mode: ReactionLayoutMode) {
    reactionLayoutMode.value = mode
  }

  fun setReactionRecordedCamUri(uriString: String) {
    reactionRecordedCamUri.value = uriString
    statusMessage.value = "تم تسجيل كاميرا ردة الفعل — جاهز للدمج مع الفيديو"
  }

  fun updateSlateConfig(transform: (SlateConfig) -> SlateConfig) {
    slateConfig.value = transform(slateConfig.value)
  }

  fun triggerClapperSlateSnap() {
    DigitalClapperAndReactionEngine.play1kHzSyncClapBeep()
    val nextTake = slateConfig.value.takeNumber + 1
    slateConfig.value = slateConfig.value.copy(takeNumber = nextTake)
  }

  fun mergeReactionVideo() {
    val src = reactionSourceUri.value
    val cam = reactionRecordedCamUri.value
    if (src.isBlank() || cam.isBlank() || isBusy.value) {
      statusMessage.value = "يرجى اختيار الفيديو الأساسي وتسجيل كاميرا ردة الفعل أولاً"
      return
    }
    launchTask("جاري دمج فيديو ردة الفعل...") { saveFolder ->
      val out =
        DigitalClapperAndReactionEngine.mergeReactionVideo(
          context = ctx,
          sourceVideoUri = src,
          reactionCamUri = cam,
          layoutMode = reactionLayoutMode.value,
          saveFolderUriString = saveFolder,
          onProgress = { p, m -> updateProgress(p, m) },
        )
      if (out != null) {
        addRecentOutput(out)
        logSuccess("REACTION_VIDEO", "دمج فيديو ردة الفعل", out.displayName, out.sizeBytes)
        statusMessage.value = "تم دمج فيديو ردة الفعل: ${out.displayName}"
      } else {
        statusMessage.value = "تعذر دمج فيديو ردة الفعل"
      }
    }
  }

  // ---------------- Teleprompter Scripts, Multi-Take & Documentary Mode ----------------

  fun selectScript(scriptId: Long) {
    selectedScriptId.value = scriptId
  }

  fun selectScene(sceneId: Long) {
    selectedSceneId.value = sceneId
  }

  fun updateDocumentaryMode(enabled: Boolean) {
    documentaryMode.value = enabled
  }

  fun updateDocumentaryBadge(badge: String) {
    documentaryBadge.value = badge
  }

  fun selectColorFilter(filter: CameraColorFilter) {
    selectedColorFilter.value = filter
  }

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

  fun updateScriptSettings(script: TeleprompterScriptEntity) {
    viewModelScope.launch(Dispatchers.IO) {
      studioRepository.saveScript(script)
    }
  }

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

    launchTask("تطبيق طابع التوثيق والفلتر اللوني...") { saveFolder ->
      val processed =
        DocumentaryTimestampBurner.applyDocumentaryAndFilter(
          context = ctx,
          sourceUriString = rawVideoUriString,
          burnTimestamp = doc,
          documentaryBadge = documentaryBadge.value,
          colorFilter = filter,
          recordingStartedEpochMs = recordingStartedEpochMs,
          saveFolderUriString = saveFolder,
          onProgress = { p, m -> updateProgress(p, m) },
        )
      val finalUri = processed?.outputUriString ?: rawVideoUriString
      if (sceneId != null && sceneId > 0L) {
        studioRepository.recordSceneTake(sceneId, finalUri)
      }
      if (processed != null) {
        addRecentOutput(processed)
        logSuccess("DOCUMENTARY_CAM", "تصوير توثيقي بفلتر", processed.displayName, processed.sizeBytes)
        onAutoOutputReady(processed)
        statusMessage.value = "تم حفظ التصوير التوثيقي: ${processed.displayName}"
      } else {
        statusMessage.value = "تم حفظ التصوير الأصلي"
      }
    }
  }

  fun mergeScriptTakesForEditor(onReadyForEditor: (PersistedAutomationOutput) -> Unit) {
    val takes = uiState.value.scenes.mapNotNull { it.recordedTakeUri.takeIf { u -> u.isNotBlank() } }
    if (takes.isEmpty() || isBusy.value) {
      statusMessage.value = "لا توجد لقطات مسجلة للمشاهد بعد"
      return
    }
    val scriptTitle = uiState.value.scripts.firstOrNull { it.id == uiState.value.selectedScriptId }?.title ?: "مشاهد الملقن"
    launchTask("جاري دمج مشاهد السكريبت...") { saveFolder ->
      val merged =
        DigitalClapperAndReactionEngine.concatenateSceneTakes(
          context = ctx,
          takeUriStrings = takes,
          title = scriptTitle,
          saveFolderUriString = saveFolder,
          onProgress = { p, m -> updateProgress(p, m) },
        )
      if (merged != null) {
        addRecentOutput(merged)
        logSuccess("TELEPROMPTER_MERGE", "دمج لقطات الملقن", merged.displayName, merged.sizeBytes)
        statusMessage.value = "تم دمج ${takes.size} مشاهد في ملف واحد"
        withContext(Dispatchers.Main) { onReadyForEditor(merged) }
      } else {
        statusMessage.value = "تعذر دمج المشاهد المسجلة"
      }
    }
  }

  // ---------------- Offline Selfie Segmentation (ML Kit) ----------------

  fun setSelfieMediaSource(uriString: String, name: String, isVideo: Boolean) {
    selfieSourceUri.value = uriString
    selfieSourceName.value = name
    viewModelScope.launch(Dispatchers.IO) {
      val bmp =
        if (isVideo) {
          val ret = android.media.MediaMetadataRetriever()
          try {
            ret.setDataSource(ctx, uriString.toUri())
            ret.getFrameAtTime(1_000_000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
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

  fun updateSelfieConfig(transform: (SelfieSegmentationConfig) -> SelfieSegmentationConfig) {
    selfieConfig.value = transform(selfieConfig.value)
    viewModelScope.launch(Dispatchers.IO) { refreshSelfiePreviewInternal() }
  }

  private suspend fun refreshSelfiePreviewInternal() {
    val src = selfieSourceBitmap.value ?: return
    val segmented = SelfieSegmentationEngine.segmentBitmapWithEffect(ctx, src, selfieConfig.value)
    selfiePreviewBitmap.value = segmented
  }

  fun exportSegmentedStickerPng() {
    val uri = selfieSourceUri.value
    if (uri.isBlank() || isBusy.value) {
      statusMessage.value = "اختر صورة أولاً لتصدير الملصق الشفاف"
      return
    }
    launchTask("تشغيل عزل الخلفية بالذكاء المحلي...") { saveFolder ->
      val out =
        SelfieSegmentationEngine.exportSegmentedStickerPng(
          context = ctx,
          imageUriString = uri,
          config = selfieConfig.value,
          saveFolderUriString = saveFolder,
          onProgress = { p, m -> updateProgress(p, m) },
        )
      if (out != null) {
        addRecentOutput(out)
        logSuccess("SELFIE_STICKER", "ملصق PNG شفاف", out.displayName, out.sizeBytes)
        statusMessage.value = "تم تصدير الملصق الشفاف: ${out.displayName}"
      } else {
        statusMessage.value = "تعذر تصدير الملصق (اختر صورة أو التقط إطاراً)"
      }
    }
  }

  fun exportSegmentedVideoMp4() {
    val uri = selfieSourceUri.value
    if (uri.isBlank() || isBusy.value) {
      statusMessage.value = "اختر فيديو أولاً لعزل خلفيته"
      return
    }
    launchTask("عزل خلفية الفيديو محلياً عبر ML Kit...") { saveFolder ->
      val out =
        SelfieSegmentationEngine.exportSegmentedVideoMp4(
          context = ctx,
          videoUriString = uri,
          config = selfieConfig.value,
          saveFolderUriString = saveFolder,
          onProgress = { p, m -> updateProgress(p, m) },
        )
      if (out != null) {
        addRecentOutput(out)
        logSuccess("SELFIE_VIDEO_BG", "عزل خلفية الفيديو", out.displayName, out.sizeBytes)
        statusMessage.value = "تم تصدير الفيديو المعزول: ${out.displayName}"
      } else {
        statusMessage.value = "تعذر عزل خلفية الفيديو (تأكد من اختيار ملف فيديو)"
      }
    }
  }

  private fun launchTask(initialMsg: String, block: suspend (saveFolderUri: String?) -> Unit) {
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

  private fun updateProgress(pct: Int, msg: String) {
    progressPercent.value = pct.coerceIn(0, 100)
    progressMessage.value = msg
  }

  private fun addRecentOutput(item: PersistedAutomationOutput) {
    recentOutputs.value = (listOf(item) + recentOutputs.value).distinctBy { it.outputUriString }.take(14)
  }

  private suspend fun logSuccess(type: String, title: String, details: String, bytes: Long) {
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

  private data class RecorderPart(
    val media: List<MediaAsset>,
    val cfg: ScreenRecorderConfig,
    val recState: ScreenRecorderState,
    val rUri: String,
    val rName: String,
  )

  private data class ScriptPart(
    val scripts: List<TeleprompterScriptEntity>,
    val activeScriptId: Long,
    val scenes: List<TeleprompterSceneEntity>,
    val activeSceneId: Long,
    val camUri: String,
  )

  private data class CameraCfgPart(
    val rLayout: ReactionLayoutMode,
    val slate: SlateConfig,
    val docMode: Boolean,
    val docBadge: String,
    val filter: CameraColorFilter,
  )

  private data class AudioTelPart(
    val inputs: List<AudioInputDeviceUi>,
    val selIn: Int?,
    val tel: CameraTelemetrySnapshot,
    val sCfg: SelfieSegmentationConfig,
    val sUri: String,
  )

  private data class SelfieBusyPart(
    val sName: String,
    val sSrcBmp: Bitmap?,
    val sPrevBmp: Bitmap?,
    val busy: Boolean,
    val pct: Int,
  )

  private data class StatusPart(
    val pMsg: String,
    val sMsg: String?,
    val outs: List<PersistedAutomationOutput>,
  )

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
