package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.dao.StudioDao
import com.example.data.local.db.entity.PersonalTemplateEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.MediaAsset
import com.example.editor.AspectRatioPreset
import com.example.editor.BeatGridConfig
import com.example.editor.ClipAttributes
import com.example.editor.EasingCurve
import com.example.editor.EditMode
import com.example.editor.EditorSubtitleCue
import com.example.editor.GuideOverlayMode
import com.example.editor.MotionTemplateLayer
import com.example.editor.NormalizedPoint
import com.example.editor.ObjectAttachMode
import com.example.editor.PathBrushStyle
import com.example.editor.PathDrawLayer
import com.example.editor.ProceduralBgType
import com.example.editor.QrOverlayConfig
import com.example.editor.SmilingFrameCandidate
import com.example.editor.SubtitleBurnInConfig
import com.example.editor.SubtitleEditorEngine
import com.example.editor.TextLayerConfig
import com.example.editor.TimecodeStampConfig
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.example.editor.TrackType
import com.example.editor.VideoChapter
import com.example.editor.WatermarkConfig
import com.example.editor.audio.AndroidTtsSynthesisBridge
import com.example.editor.audio.BuiltInSfxType
import com.example.editor.audio.LiveStudioAudioRecorder
import com.example.editor.audio.LufsTargetPreset
import com.example.editor.audio.SoundscapePreset
import java.util.UUID
import kotlin.math.roundToLong
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class VideoEditorViewModel(
  application: Application,
  internal val studioDao: StudioDao,
  mediaDao: MediaAndSystemDao,
  private val mediaRepository: MediaRepository,
  settingsRepository: SettingsRepository,
  internal val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : AndroidViewModel(application) {

  internal val _uiState = MutableStateFlow(VideoEditorUiState())
  val uiState: StateFlow<VideoEditorUiState> = _uiState.asStateFlow()

  internal val undoStack = ArrayDeque<TimelineProjectState>()
  internal val redoStack = ArrayDeque<TimelineProjectState>()
  private var copiedAttributes: ClipAttributes? = null

  internal var exoPlayer: ExoPlayer? = null
  internal var autoSaveJob: Job? = null
  internal var playheadJob: Job? = null
  internal var liveEffectsJob: Job? = null
  internal var scopesJob: Job? = null
  internal var preserveIncomingDraft = false
  internal var lastOpenedProjectId: Long = -1L
  private val voiceoverRecorder = LiveStudioAudioRecorder()
  private val ttsBridge = AndroidTtsSynthesisBridge(application)

  internal val timelineDelegate =
    EditorTimelineAndExportDelegate(
      app = application, scope = viewModelScope, studioDao = studioDao, mediaDao = mediaDao,
      settingsRepository = settingsRepository, savedStateHandle = savedStateHandle, state = _uiState,
      clearHistory = { undoStack.clear(); redoStack.clear() },
      getLastOpenedProjectId = { lastOpenedProjectId }, setLastOpenedProjectId = { lastOpenedProjectId = it },
      consumePreserveIncomingDraft = { val was = preserveIncomingDraft; preserveIncomingDraft = false; was },
      applyState = ::applyStateInternal, refreshMissingThumbnails = ::refreshMissingThumbnails,
      syncPlayerQueue = ::syncPlayerQueue, updateSelectedClipAttributes = ::updateSelectedClipAttributes, postMessage = ::postMessage,
    )

  private val colorVisionDelegate =
    EditorColorVisionDelegate(
      app = application, scope = viewModelScope, state = _uiState,
      applyState = ::applyStateInternal, syncPlayer = ::syncPlayerQueue,
      updateClipAttributes = ::updateSelectedClipAttributes, postMessage = ::postMessage,
    )

  private val audioSubtitlesDelegate =
    EditorAudioSubtitlesDelegate(
      app = application, scope = viewModelScope, state = _uiState,
      voiceoverRecorder = voiceoverRecorder, ttsBridge = ttsBridge, getPlayer = { exoPlayer },
      applyState = ::applyStateInternal, updateOverlays = ::updateProjectOverlays, postMessage = ::postMessage,
    )

  init {
    viewModelScope.launch { studioDao.observeTemplates().collect { t -> _uiState.update { it.copy(personalTemplates = t) } } }
    viewModelScope.launch { mediaRepository.allMediaFlow.collect { m -> _uiState.update { it.copy(libraryMedia = m) } } }
    viewModelScope.launch { voiceoverRecorder.liveMeterDb.collect { db -> if (_uiState.value.isRecordingVoiceover) _uiState.update { it.copy(voiceoverMeterDb = db) } } }
    viewModelScope.launch { voiceoverRecorder.elapsedMs.collect { ms -> if (_uiState.value.isRecordingVoiceover) _uiState.update { it.copy(voiceoverElapsedMs = ms) } } }
  }

  fun obtainPlayer(): ExoPlayer {
    exoPlayer?.let { return it }
    return ExoPlayer.Builder(getApplication()).build().apply {
      addListener(
        object : Player.Listener {
          override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) performStartPlayheadPolling() else playheadJob?.cancel()
          }
          override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
              _uiState.update { it.copy(isPlaying = false, playheadMs = 0L) }
              seekTo(0, 0L); pause()
            }
          }
        }
      )
      exoPlayer = this
    }
  }

  fun openOrCreateProject(projectId: Long, initialTitle: String?, seedMediaUri: String? = null) = timelineDelegate.openOrCreateProject(projectId, initialTitle, seedMediaUri)
  fun addClipsFromUris(uris: List<Uri>, trackType: TrackType = TrackType.MAIN_VIDEO) = performAddClipsFromUris(uris, trackType)
  fun addMediaAsset(asset: MediaAsset, trackType: TrackType = TrackType.MAIN_VIDEO) = performAddMediaAsset(asset, trackType)

  fun selectClip(clipId: String) {
    savedStateHandle["editor_selected_clip_id"] = clipId
    _uiState.update { it.copy(selectedClipId = clipId) }
    scheduleLiveEffectsSync()
  }

  fun toggleCompoundMemberSelection(clipId: String) {
    _uiState.update { state ->
      val nextSet = if (clipId in state.compoundSelectionIds) state.compoundSelectionIds - clipId else state.compoundSelectionIds + clipId
      state.copy(compoundSelectionIds = nextSet, selectedClipId = clipId)
    }
  }

  fun groupSelectedCompoundClip(title: String) {
    val ids = _uiState.value.compoundSelectionIds.toList()
    if (ids.size < 2) return
    val next = TimelineEngine.groupCompoundClip(_uiState.value.project, ids, title)
    _uiState.update { it.copy(compoundSelectionIds = emptySet()) }
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    postMessage("تم تجميع ${ids.size} مقاطع في مقطع مركب واحد")
  }

  fun ungroupCompoundClip(groupId: String) {
    applyStateInternal(TimelineEngine.ungroupCompoundClip(_uiState.value.project, groupId), pushUndo = true, scheduleSave = true)
    postMessage("تم فك المقطع المركب")
  }

  fun toggleEditMode() {
    val cur = _uiState.value.project
    val newMode = if (cur.editMode == EditMode.RIPPLE) EditMode.OVERWRITE else EditMode.RIPPLE
    val next = cur.copy(editMode = newMode).let { if (newMode == EditMode.RIPPLE) TimelineEngine.reflowMainTrackRipple(it) else it }
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    postMessage("تم التحويل إلى وضع: ${newMode.labelAr}")
  }

  fun cycleGuideOverlay() {
    val cur = _uiState.value.project
    val values = GuideOverlayMode.entries
    applyStateInternal(cur.copy(guideOverlay = values[(values.indexOf(cur.guideOverlay) + 1) % values.size]), pushUndo = false, scheduleSave = true)
  }

  fun setBeatGrid(config: BeatGridConfig) = applyStateInternal(_uiState.value.project.copy(beatGrid = config), pushUndo = false, scheduleSave = true)

  fun runAutoBeatCut() {
    val sel = _uiState.value.selectedClip ?: return
    val cur = _uiState.value.project
    val next = TimelineEngine.autoCutByBeatOrInterval(cur, sel.id, cur.beatGrid.autoCutIntervalMs)
    if (next == cur) { postMessage("مدة المقطع أقصر من فاصل القص الإيقاعي الحالي"); return }
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    refreshMissingThumbnails(next); syncPlayerQueue(next)
    postMessage("تم تقسيم المقطع تلقائياً حسب الإيقاع (${cur.beatGrid.bpm} BPM)")
  }

  fun splitAtPlayhead() {
    val state = _uiState.value
    val playhead = state.playheadMs
    val target =
      state.selectedClip?.takeIf { playhead > it.timelineStartMs + 200L && playhead < it.timelineStartMs + TimelineEngine.effectiveDurationMs(it) - 200L }
        ?: state.project.clips.firstOrNull { playhead > it.timelineStartMs + 200L && playhead < it.timelineStartMs + TimelineEngine.effectiveDurationMs(it) - 200L }
        ?: run { postMessage("حرّك مؤشر الزمن داخل المقطع للتقسيم"); return }
    val next = TimelineEngine.splitClipAtTimelineMs(state.project, target.id, playhead)
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    refreshMissingThumbnails(next); syncPlayerQueue(next)
  }

  fun trimSelectedClip(startMs: Long, endMs: Long) {
    val sel = _uiState.value.selectedClip ?: return
    val next = TimelineEngine.trimClip(_uiState.value.project, sel.id, startMs, endMs)
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    refreshMissingThumbnails(next, forceIds = setOf(sel.id)); syncPlayerQueue(next)
  }

  fun middleCutSelectedClip(startLocalMs: Long, endLocalMs: Long) {
    val sel = _uiState.value.selectedClip ?: return
    val next = TimelineEngine.middleCutClip(_uiState.value.project, sel.id, sel.timelineStartMs + startLocalMs, sel.timelineStartMs + endLocalMs)
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    refreshMissingThumbnails(next); syncPlayerQueue(next)
    postMessage("تم حذف الجزء الأوسط وضم الطرفين")
  }

  fun deleteSelectedClip() {
    val sel = _uiState.value.selectedClip ?: return
    val next = TimelineEngine.deleteClip(_uiState.value.project, sel.id)
    applyStateInternal(next, pushUndo = true, scheduleSave = true); syncPlayerQueue(next)
  }

  fun reorderSelectedClip(moveEarlier: Boolean) {
    val sel = _uiState.value.selectedClip ?: return
    val next = TimelineEngine.reorderMainClip(_uiState.value.project, sel.id, moveEarlier)
    applyStateInternal(next, pushUndo = true, scheduleSave = true); syncPlayerQueue(next)
  }

  fun insertFreezeFrameAtPlayhead(freezeDurationMs: Long = 2000L) = timelineDelegate.insertFreezeFrameAtPlayhead(freezeDurationMs)

  fun copySelectedAttributes() {
    val sel = _uiState.value.selectedClip ?: return
    copiedAttributes = sel.attributes
    _uiState.update { it.copy(hasCopiedAttributes = true) }
    postMessage("تم نسخ خصائص المقطع")
  }

  fun pasteAttributesToSelected(applyToAll: Boolean) {
    val attrs = copiedAttributes ?: return
    val sel = _uiState.value.selectedClip ?: return
    val next = TimelineEngine.pasteAttributes(_uiState.value.project, sel.id, attrs, applyToAll)
    applyStateInternal(next, pushUndo = true, scheduleSave = true); syncPlayerQueue(next)
    postMessage(if (applyToAll) "تم تطبيق الخصائص على جميع المقاطع" else "تم لصق الخصائص على المقطع المحدد")
  }

  fun updateSelectedClipAttributes(transform: (ClipAttributes) -> ClipAttributes) {
    val sel = _uiState.value.selectedClip ?: return
    val oldAttr = sel.attributes
    val newAttr = transform(oldAttr)
    val cur = _uiState.value.project
    var next = cur.copy(clips = cur.clips.map { clip -> if (clip.id == sel.id) clip.copy(attributes = newAttr) else clip })
    val structuralChange =
      oldAttr.speed != newAttr.speed || oldAttr.speedRampPreset != newAttr.speedRampPreset ||
        oldAttr.speedKeyframes != newAttr.speedKeyframes || oldAttr.isReversed != newAttr.isReversed ||
        oldAttr.isBoomerang != newAttr.isBoomerang || oldAttr.isMuted != newAttr.isMuted
    if (structuralChange && next.editMode == EditMode.RIPPLE) next = TimelineEngine.reflowMainTrackRipple(next)
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    if (structuralChange) syncPlayerQueue(next) else scheduleLiveEffectsSync()
  }

  fun toggleEisStabilization(enabled: Boolean, strength: Float) = timelineDelegate.toggleEisStabilization(enabled, strength)
  fun analyzeSceneCutsAndAutoTrimBlackBars(autoApplyBlackTrim: Boolean, autoCropBars: Boolean) = timelineDelegate.analyzeSceneCutsAndAutoTrimBlackBars(autoApplyBlackTrim, autoCropBars)
  fun splitAtDetectedSceneCuts() = timelineDelegate.splitAtDetectedSceneCuts()

  fun updateProjectOutputSettings(aspectRatio: AspectRatioPreset? = null, targetFps: Int? = null, targetHeightPx: Int? = null, hdrToSdr: Boolean? = null, useProxyPreview: Boolean? = null, exportOriginal4K: Boolean? = null, losslessFastTrim: Boolean? = null, title: String? = null) {
    val cur = _uiState.value.project
    val next = cur.copy(
      aspectRatio = aspectRatio ?: cur.aspectRatio, targetFps = targetFps ?: cur.targetFps, targetHeightPx = targetHeightPx ?: cur.targetHeightPx,
      hdrToSdr = hdrToSdr ?: cur.hdrToSdr, useProxyPreview = useProxyPreview ?: cur.useProxyPreview, exportOriginal4K = exportOriginal4K ?: cur.exportOriginal4K,
      losslessFastTrim = losslessFastTrim ?: cur.losslessFastTrim, title = title ?: cur.title,
    )
    applyStateInternal(next, pushUndo = false, scheduleSave = true)
    if (useProxyPreview != null && useProxyPreview != cur.useProxyPreview) syncPlayerQueue(next)
  }

  fun savePersonalTemplate(name: String, category: String) = timelineDelegate.savePersonalTemplate(name, category)
  fun applyPersonalTemplate(template: PersonalTemplateEntity) = timelineDelegate.applyPersonalTemplate(template)
  fun deletePersonalTemplate(id: Long) { viewModelScope.launch { studioDao.deleteTemplate(id) } }
  fun exportPortableBundleToUri(targetUri: Uri) = timelineDelegate.exportPortableBundleToUri(targetUri)
  fun importPortableBundleFromUri(sourceUri: Uri) = timelineDelegate.importPortableBundleFromUri(sourceUri)

  fun undo() {
    if (undoStack.isEmpty()) return
    redoStack.addLast(_uiState.value.project)
    val prev = undoStack.removeLast()
    applyStateInternal(prev, pushUndo = false, scheduleSave = true); syncPlayerQueue(prev)
  }

  fun redo() {
    if (redoStack.isEmpty()) return
    undoStack.addLast(_uiState.value.project)
    val next = redoStack.removeLast()
    applyStateInternal(next, pushUndo = false, scheduleSave = true); syncPlayerQueue(next)
  }

  fun exportProjectVideo(bypassGuard: Boolean = false) = timelineDelegate.exportProjectVideo(bypassGuard)
  fun confirmExportDespiteGuard() { _uiState.update { it.copy(exportGuardDecision = null) }; exportProjectVideo(bypassGuard = true) }
  fun dismissExportGuard() { _uiState.update { it.copy(exportGuardDecision = null) } }

  fun togglePlayPause() {
    val player = obtainPlayer()
    if (player.mediaItemCount == 0) syncPlayerQueue(_uiState.value.project)
    if (player.isPlaying) player.pause() else player.play()
  }

  fun seekTimelineTo(positionMs: Long) {
    val project = _uiState.value.project
    val clamped = TimelineEngine.snapToBeatGrid(positionMs, project.beatGrid).coerceIn(0L, TimelineEngine.totalTimelineDurationMs(project))
    _uiState.update { it.copy(playheadMs = clamped) }
    val mainSorted = project.clips.filter { it.trackType == TrackType.MAIN_VIDEO }.sortedBy { it.timelineStartMs }
    val targetIdx = mainSorted.indexOfFirst { clamped >= it.timelineStartMs && clamped <= it.timelineStartMs + TimelineEngine.effectiveDurationMs(it) }
    if (targetIdx >= 0) {
      val clip = mainSorted[targetIdx]
      val local = (clamped - clip.timelineStartMs).coerceAtLeast(0L)
      val srcOffset = if (clip.isFreezeFrame) 0L else clip.trimStartMs + (local * TimelineEngine.averageSpeedFactor(clip.attributes)).roundToLong()
      obtainPlayer().seekTo(targetIdx, srcOffset.coerceIn(0L, clip.sourceDurationMs))
    }
    if (_uiState.value.showScopes) refreshLiveScopes()
  }

  fun updateZoomScale(scaleFactor: Float) { _uiState.update { st -> st.copy(zoomScale = (st.zoomScale * scaleFactor).coerceIn(0.45f, 3.6f)) } }
  fun toggleSplitCompare() { _uiState.update { it.copy(splitCompareEnabled = !it.splitCompareEnabled) }; scheduleLiveEffectsSync() }
  fun updateSplitCompareX(x: Float) { _uiState.update { it.copy(splitCompareX = x.coerceIn(0.05f, 0.95f)) }; scheduleLiveEffectsSync() }
  fun toggleEyedropperMode() {
    _uiState.update {
      val next = !it.eyedropperMode
      it.copy(eyedropperMode = next, statusMessage = if (next) "اضغط على منطقة بيضاء/رمادية داخل الفيديو لموازنة اللون الأبيض تلقائياً" else null)
    }
  }
  fun pickWhiteBalanceAt(normX: Float, normY: Float) = colorVisionDelegate.pickWhiteBalanceAt(normX, normY)
  fun applyReinhardColorMatchFromUri(refImageUri: Uri) = colorVisionDelegate.applyReinhardColorMatchFromUri(refImageUri)
  fun importCubeLutFromUri(cubeUri: Uri) = colorVisionDelegate.importCubeLutFromUri(cubeUri)
  fun toggleBroadcastZebra() {
    val next = _uiState.value.project.copy(broadcastZebraWarning = !_uiState.value.project.broadcastZebraWarning)
    applyStateInternal(next, pushUndo = false, scheduleSave = true); scheduleLiveEffectsSync()
    postMessage(if (next.broadcastZebraWarning) "تم تفعيل تنبيه Zebra للمناطق المحترقة والمظلمة" else "تم إيقاف تنبيه Zebra")
  }
  fun toggleScopes() {
    val next = !_uiState.value.showScopes
    _uiState.update { it.copy(showScopes = next) }
    if (next) refreshLiveScopes()
  }

  fun addTransformKeyframeAtPlayhead(posX: Float, posY: Float, scale: Float, rotationDeg: Float, opacity: Float, easing: EasingCurve) = colorVisionDelegate.addTransformKeyframeAtPlayhead(posX, posY, scale, rotationDeg, opacity, easing)
  fun removeTransformKeyframe(keyframeId: String) = colorVisionDelegate.removeTransformKeyframe(keyframeId)
  fun addProceduralBackgroundClip(type: ProceduralBgType, durationMs: Long = 3000L, trackType: TrackType = TrackType.MAIN_VIDEO) = colorVisionDelegate.addProceduralBackgroundClip(type, durationMs, trackType)

  internal fun updateProjectOverlays(pushUndo: Boolean = true, transform: (TimelineProjectState) -> TimelineProjectState) {
    applyStateInternal(transform(_uiState.value.project), pushUndo = pushUndo, scheduleSave = true)
    scheduleLiveEffectsSync()
  }

  fun scanFacesAndToggleBlur(enableBlur: Boolean = true) = colorVisionDelegate.scanFacesAndToggleBlur(enableBlur)
  fun toggleFaceBlurEnabled(enabled: Boolean, intensity: Float) = colorVisionDelegate.toggleFaceBlurEnabled(enabled, intensity)
  fun toggleFaceExclusion(clusterId: Int) = colorVisionDelegate.toggleFaceExclusion(clusterId)
  fun scanAndTrackObjects() = colorVisionDelegate.scanAndTrackObjects()
  fun updateTrackedObjectBinding(trackingId: Int, mode: ObjectAttachMode, customLabel: String) = colorVisionDelegate.updateTrackedObjectBinding(trackingId, mode, customLabel)
  fun enableSmartAutoReframe916() = colorVisionDelegate.enableSmartAutoReframe916()
  fun disableSmartAutoReframe() = colorVisionDelegate.disableSmartAutoReframe()
  fun findBestSmilingFrames() = colorVisionDelegate.findBestSmilingFrames()
  fun insertSmilingCandidateAsFreezeFrame(candidate: SmilingFrameCandidate) = colorVisionDelegate.insertSmilingCandidateAsFreezeFrame(candidate)
  fun addManualBlurAtPlayhead(centerX: Float, centerY: Float, widthNorm: Float, heightNorm: Float) = colorVisionDelegate.addManualBlurAtPlayhead(centerX, centerY, widthNorm, heightNorm)
  fun addManualBlurKeyframe(regionId: String, centerX: Float, centerY: Float, widthNorm: Float, heightNorm: Float) = colorVisionDelegate.addManualBlurKeyframe(regionId, centerX, centerY, widthNorm, heightNorm)
  fun removeManualBlurRegion(regionId: String) = colorVisionDelegate.removeManualBlurRegion(regionId)

  fun addTextLayer(layer: TextLayerConfig) {
    if (layer.useVideoMatte) {
      updateSelectedClipAttributes { attr -> attr.copy(textMatteLayer = layer) }
      updateProjectOverlays { prj -> prj.copy(textLayers = prj.textLayers.filterNot { it.id == layer.id } + layer) }
      postMessage("تم تفعيل قالب الفيديو داخل حروف النص (Text Matte)")
    } else {
      updateProjectOverlays { prj -> prj.copy(textLayers = prj.textLayers + layer) }
      postMessage("تمت إضافة طبقة نص عربي احترافي")
    }
  }
  fun removeTextLayer(id: String) {
    if (_uiState.value.selectedClip?.attributes?.textMatteLayer?.id == id) updateSelectedClipAttributes { it.copy(textMatteLayer = null) }
    updateProjectOverlays { prj -> prj.copy(textLayers = prj.textLayers.filterNot { it.id == id }) }
  }
  fun addMotionTemplate(tpl: MotionTemplateLayer) { updateProjectOverlays { prj -> prj.copy(motionTemplates = prj.motionTemplates + tpl) }; postMessage("تمت إضافة قالب: ${tpl.type.labelAr}") }
  fun removeMotionTemplate(id: String) { updateProjectOverlays { prj -> prj.copy(motionTemplates = prj.motionTemplates.filterNot { it.id == id }) } }

  fun toggleDrawingMode(brushStyle: PathBrushStyle? = null, colorArgb: Long? = null) {
    _uiState.update { st ->
      val nextDraw = if (brushStyle == null && colorArgb == null) !st.drawingMode else true
      st.copy(drawingMode = nextDraw, eyedropperMode = false, activeBrushStyle = brushStyle ?: st.activeBrushStyle, activeDrawingColorArgb = colorArgb ?: st.activeDrawingColorArgb, statusMessage = if (nextDraw) "ارسم بإصبعك مباشرة فوق الفيديو ثم حرّر للحفظ كطبقة متحركة" else null)
    }
  }
  fun commitDrawnPath(points: List<NormalizedPoint>) {
    if (points.size < 2) return
    val st = _uiState.value
    val layer = PathDrawLayer(
      id = UUID.randomUUID().toString(),
      title = "${st.activeBrushStyle.labelAr} #${st.project.pathDrawings.size + 1}",
      points = points,
      colorArgb = st.activeDrawingColorArgb,
      brushStyle = st.activeBrushStyle,
      startMs = st.playheadMs,
      endMs = (st.playheadMs + 4500L).coerceAtLeast(st.playheadMs + 1000L),
      animateReveal = true,
    )
    _uiState.update { it.copy(drawingMode = false) }
    updateProjectOverlays { prj -> prj.copy(pathDrawings = prj.pathDrawings + layer) }
    postMessage("تم حفظ الرسم التوضيحي بحركة كشف المسار")
  }
  fun removePathDrawing(id: String) { updateProjectOverlays { prj -> prj.copy(pathDrawings = prj.pathDrawings.filterNot { it.id == id }) } }
  fun updateQrOverlay(config: QrOverlayConfig) = updateProjectOverlays(pushUndo = false) { it.copy(qrOverlay = config) }
  fun updateTimecodeStamp(config: TimecodeStampConfig) = updateProjectOverlays(pushUndo = false) { it.copy(timecodeStamp = config) }
  fun updateWatermark(config: WatermarkConfig) = updateProjectOverlays(pushUndo = false) { it.copy(watermark = config) }

  fun addChapterAtPlayhead(title: String) {
    val clean = title.trim().ifEmpty { "فصل جديد" }
    val ch = VideoChapter(UUID.randomUUID().toString(), _uiState.value.playheadMs, clean)
    updateProjectOverlays { prj -> prj.copy(chapters = (prj.chapters + ch).sortedBy { it.startMs }, chapterProgressBar = prj.chapterProgressBar.copy(enabled = true)) }
    postMessage("تمت إضافة فصل «$clean»")
  }
  fun removeChapter(id: String) = updateProjectOverlays { prj -> prj.copy(chapters = prj.chapters.filterNot { it.id == id }) }
  fun toggleChapterProgressBar(enabled: Boolean) = updateProjectOverlays(pushUndo = false) { prj -> prj.copy(chapterProgressBar = prj.chapterProgressBar.copy(enabled = enabled)) }

  fun synchronizeSecondaryClipAudio(targetClipId: String) = audioSubtitlesDelegate.synchronizeSecondaryClipAudio(targetClipId)
  fun importSrtFromUri(uri: Uri) = audioSubtitlesDelegate.importSrtFromUri(uri)
  fun exportSrtToUri(uri: Uri) = audioSubtitlesDelegate.exportSrtToUri(uri)
  fun addSubtitleCueAtPlayhead(text: String, durationMs: Long = 2600L) {
    val clean = text.trim()
    if (clean.isEmpty()) return
    val start = _uiState.value.playheadMs
    val cue = EditorSubtitleCue(UUID.randomUUID().toString(), start, start + durationMs.coerceAtLeast(600L), clean)
    updateProjectOverlays { prj -> prj.copy(subtitles = (prj.subtitles + cue).sortedBy { it.startMs }) }
    postMessage("تمت إضافة جملة ترجمة عند ${SubtitleEditorEngine.formatSrtTime(start)}")
  }
  fun updateSubtitleCue(cue: EditorSubtitleCue) { updateProjectOverlays { prj -> prj.copy(subtitles = prj.subtitles.map { if (it.id == cue.id) cue else it }.sortedBy { it.startMs }) } }
  fun deleteSubtitleCue(id: String) = updateProjectOverlays { prj -> prj.copy(subtitles = prj.subtitles.filterNot { it.id == id }) }
  fun autoBreakSubtitleLines() { updateProjectOverlays { prj -> prj.copy(subtitles = SubtitleEditorEngine.autoBreakLongLines(prj.subtitles)) }; postMessage("تم تقسيم السطور الطويلة في الترجمة تلقائياً") }
  fun fixSubtitleOverlaps() { updateProjectOverlays { prj -> prj.copy(subtitles = SubtitleEditorEngine.fixOverlappingCues(prj.subtitles)) }; postMessage("تم إصلاح تداخل أوقات الترجمة وضمان تسلسلها") }
  fun updateSubtitleStyle(transform: (SubtitleBurnInConfig) -> SubtitleBurnInConfig) { updateProjectOverlays(pushUndo = false) { prj -> prj.copy(subtitleStyle = transform(prj.subtitleStyle)) } }

  fun addExternalAudioToDraft(uriString: String, displayName: String) {
    if (_uiState.value.project.projectId == 0L) preserveIncomingDraft = true
    addClipsFromUris(listOf(uriString.toUri()), TrackType.AUDIO)
    postMessage("تمت إضافة «$displayName» إلى مسار الصوت بالمحرر")
  }
  fun toggleSyncedVoiceoverRecording(cleanHum: Boolean = true) = audioSubtitlesDelegate.toggleSyncedVoiceoverRecording(cleanHum)
  fun insertBuiltInSfxToTimeline(type: BuiltInSfxType) = audioSubtitlesDelegate.insertBuiltInSfxToTimeline(type)
  fun insertProceduralSoundscapeToTimeline(preset: SoundscapePreset, durationSec: Int = 15) = audioSubtitlesDelegate.insertProceduralSoundscapeToTimeline(preset, durationSec)
  fun synthesizeTtsToTimeline(text: String, languageTag: String = "ar") = audioSubtitlesDelegate.synthesizeTtsToTimeline(text, languageTag)
  fun applyTimelineAudioMastering(lufsPreset: LufsTargetPreset = LufsTargetPreset.YOUTUBE, cleanHumAndNoise: Boolean = true, autoDuckMusicUnderMain: Boolean = false) = audioSubtitlesDelegate.applyTimelineAudioMastering(lufsPreset, cleanHumAndNoise, autoDuckMusicUnderMain)

  internal fun refreshLiveScopes() = performRefreshLiveScopes()
  internal fun scheduleLiveEffectsSync() = performScheduleLiveEffectsSync()
  internal fun postMessage(msg: String) { _uiState.update { it.copy(statusMessage = msg) } }
  fun clearMessage() { _uiState.update { it.copy(statusMessage = null) } }
  internal fun applyStateInternal(next: TimelineProjectState, pushUndo: Boolean, scheduleSave: Boolean, preferredSelectedId: String? = null) = performApplyStateInternal(next, pushUndo, scheduleSave, preferredSelectedId)
  internal fun syncPlayerQueue(project: TimelineProjectState) = performSyncPlayerQueue(project)
  internal fun refreshMissingThumbnails(project: TimelineProjectState, forceIds: Set<String> = emptySet()) = performRefreshMissingThumbnails(project, forceIds)

  override fun onCleared() {
    super.onCleared()
    autoSaveJob?.cancel(); playheadJob?.cancel(); liveEffectsJob?.cancel(); scopesJob?.cancel()
    audioSubtitlesDelegate.cancel(); voiceoverRecorder.stopRecording(); ttsBridge.release()
    exoPlayer?.release(); exoPlayer = null
    _uiState.update { it.copy(clipThumbnails = emptyMap()) }
  }

  class Factory(
    private val app: Application,
    private val studioDao: StudioDao,
    private val mediaDao: MediaAndSystemDao,
    private val mediaRepository: MediaRepository,
    private val settingsRepository: SettingsRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T = VideoEditorViewModel(app, studioDao, mediaDao, mediaRepository, settingsRepository, extras.createSavedStateHandle()) as T
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = VideoEditorViewModel(app, studioDao, mediaDao, mediaRepository, settingsRepository) as T
  }
}
