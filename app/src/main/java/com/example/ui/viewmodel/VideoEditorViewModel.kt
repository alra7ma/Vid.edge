package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.dao.StudioDao
import com.example.data.local.db.entity.PersonalTemplateEntity
import com.example.data.local.db.entity.ProjectEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.MediaAsset
import com.example.editor.AspectRatioPreset
import com.example.editor.BeatGridConfig
import com.example.editor.ClipAttributes
import com.example.editor.EditMode
import com.example.editor.ColorLabEngine
import com.example.editor.EasingCurve
import com.example.editor.EditorPresetTemplatePayload
import com.example.editor.GuideOverlayMode
import com.example.editor.PortableProjectPackager
import com.example.editor.ProceduralBgType
import com.example.editor.RenderEstimate
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.example.editor.TrackType
import com.example.editor.TransformKeyframe
import com.example.editor.VideoExportResult
import com.example.editor.VideoFrameAnalyzerEngine
import com.example.editor.VideoScopeData
import com.example.editor.VideoTransformerEngine
import com.example.editor.gl.ProceduralCarrierGenerator
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

data class VideoEditorUiState(
  val project: TimelineProjectState = TimelineProjectState(),
  val selectedClipId: String? = null,
  val compoundSelectionIds: Set<String> = emptySet(),
  val playheadMs: Long = 0L,
  val totalDurationMs: Long = 0L,
  val isPlaying: Boolean = false,
  val zoomScale: Float = 1.0f,
  val clipThumbnails: Map<String, List<Bitmap>> = emptyMap(),
  val canUndo: Boolean = false,
  val canRedo: Boolean = false,
  val hasCopiedAttributes: Boolean = false,
  val isAnalyzing: Boolean = false,
  val isExporting: Boolean = false,
  val exportProgress: Int = 0,
  val exportStageLabel: String = "",
  val lastExportResult: VideoExportResult? = null,
  val renderEstimate: RenderEstimate = TimelineEngine.estimateRender(TimelineProjectState()),
  val personalTemplates: List<PersonalTemplateEntity> = emptyList(),
  val libraryMedia: List<MediaAsset> = emptyList(),
  val splitCompareEnabled: Boolean = false,
  val splitCompareX: Float = 0.5f,
  val eyedropperMode: Boolean = false,
  val showScopes: Boolean = false,
  val videoScopeData: VideoScopeData = VideoScopeData(),
  val statusMessage: String? = null,
) {
  val selectedClip: TimelineClip?
    get() = project.clips.firstOrNull { it.id == selectedClipId } ?: project.clips.firstOrNull()
}

@OptIn(UnstableApi::class)
class VideoEditorViewModel(
  application: Application,
  private val studioDao: StudioDao,
  private val mediaDao: MediaAndSystemDao,
  private val mediaRepository: MediaRepository,
  private val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {

  private val _uiState = MutableStateFlow(VideoEditorUiState())
  val uiState: StateFlow<VideoEditorUiState> = _uiState.asStateFlow()

  private val undoStack = ArrayDeque<TimelineProjectState>()
  private val redoStack = ArrayDeque<TimelineProjectState>()
  private var copiedAttributes: ClipAttributes? = null

  private var exoPlayer: ExoPlayer? = null
  private var autoSaveJob: Job? = null
  private var playheadJob: Job? = null
  private var liveEffectsJob: Job? = null
  private var scopesJob: Job? = null
  private var preserveIncomingDraft = false
  private var lastOpenedProjectId: Long = -1L

  init {
    viewModelScope.launch {
      studioDao.observeTemplates().collect { templates ->
        _uiState.update { it.copy(personalTemplates = templates) }
      }
    }
    viewModelScope.launch {
      mediaRepository.allMediaFlow.collect { media ->
        _uiState.update { it.copy(libraryMedia = media) }
      }
    }
  }

  fun obtainPlayer(): ExoPlayer {
    val existing = exoPlayer
    if (existing != null) return existing
    val created =
      ExoPlayer.Builder(getApplication()).build().apply {
        addListener(
          object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
              _uiState.update { it.copy(isPlaying = isPlaying) }
              if (isPlaying) startPlayheadPolling() else playheadJob?.cancel()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
              if (playbackState == Player.STATE_ENDED) {
                _uiState.update { it.copy(isPlaying = false, playheadMs = 0L) }
                seekTo(0, 0L)
                pause()
              }
            }
          }
        )
      }
    exoPlayer = created
    return created
  }

  private fun startPlayheadPolling() {
    playheadJob?.cancel()
    playheadJob =
      viewModelScope.launch {
        while (isActive) {
          val player = exoPlayer ?: break
          val project = _uiState.value.project
          val mainSorted = project.clips.filter { it.trackType == TrackType.MAIN_VIDEO }.sortedBy { it.timelineStartMs }
          val idx = player.currentMediaItemIndex
          val clip = mainSorted.getOrNull(idx)
          if (clip != null) {
            val localPos = (player.currentPosition - clip.trimStartMs).coerceAtLeast(0L)
            val scaledLocal =
              if (clip.isFreezeFrame) player.currentPosition
              else (localPos / TimelineEngine.averageSpeedFactor(clip.attributes)).roundToLong()
            val timelinePos = (clip.timelineStartMs + scaledLocal).coerceIn(0L, TimelineEngine.totalTimelineDurationMs(project))
            _uiState.update { it.copy(playheadMs = timelinePos) }
          }
          delay(80L)
        }
      }
  }

  fun openOrCreateProject(projectId: Long, initialTitle: String?) {
    viewModelScope.launch {
      if (projectId > 0L) {
        if (lastOpenedProjectId == projectId && _uiState.value.project.projectId == projectId) return@launch
        val entity = studioDao.getProjectById(projectId)
        if (entity != null) {
          val decoded =
            TimelineEngine.decodeState(entity.timelineJson)
              ?: TimelineProjectState(
                projectId = entity.id,
                title = entity.title,
                aspectRatio = parseAspectRatio(entity.aspectRatio),
                targetFps = entity.targetFps.coerceIn(24, 60),
                targetHeightPx = parseHeight(entity.targetResolution),
                hdrToSdr = entity.hdrToSdr,
                useProxyPreview = entity.proxyEnabled,
              )
          val hydrated = decoded.copy(projectId = entity.id, title = entity.title)
          undoStack.clear()
          redoStack.clear()
          lastOpenedProjectId = entity.id
          applyStateInternal(hydrated, pushUndo = false, scheduleSave = false)
          refreshMissingThumbnails(hydrated)
          syncPlayerQueue(hydrated)
          return@launch
        }
      }

      if (preserveIncomingDraft) {
        preserveIncomingDraft = false
        if (!initialTitle.isNullOrBlank()) {
          val renamed = _uiState.value.project.copy(title = initialTitle)
          applyStateInternal(renamed, pushUndo = false, scheduleSave = true)
        }
        return@launch
      }

      val fresh =
        TimelineProjectState(
          projectId = 0L,
          title = initialTitle?.takeIf { it.isNotBlank() } ?: "مشروع مونتاج جديد",
        )
      undoStack.clear()
      redoStack.clear()
      lastOpenedProjectId = 0L
      _uiState.update {
        it.copy(
          project = fresh,
          selectedClipId = null,
          compoundSelectionIds = emptySet(),
          playheadMs = 0L,
          totalDurationMs = 0L,
          lastExportResult = null,
          renderEstimate = TimelineEngine.estimateRender(fresh),
        )
      }
      syncPlayerQueue(fresh)
    }
  }

  fun addClipsFromUris(uris: List<Uri>, trackType: TrackType = TrackType.MAIN_VIDEO) {
    if (uris.isEmpty()) return
    viewModelScope.launch {
      var current = _uiState.value.project
      var firstAddedId: String? = null
      val clipsNeedingProxy = mutableListOf<TimelineClip>()

      for (uri in uris) {
        val clip = extractClipFromUri(uri, trackType)
        if (firstAddedId == null) firstAddedId = clip.id
        val insertAt = if (trackType == TrackType.MAIN_VIDEO) null else _uiState.value.playheadMs
        current = TimelineEngine.appendClip(current, clip, trackType = trackType, atTimelineMs = insertAt)
        if (trackType == TrackType.MAIN_VIDEO && clip.sourceHeight >= 1440 && current.useProxyPreview) {
          clipsNeedingProxy += clip
        }
      }

      applyStateInternal(current, pushUndo = true, scheduleSave = true, preferredSelectedId = firstAddedId)
      refreshMissingThumbnails(current)
      syncPlayerQueue(current)

      if (clipsNeedingProxy.isNotEmpty()) {
        generateProxiesInBackground(clipsNeedingProxy)
      }
      postMessage("تمت إضافة ${uris.size} مقطع إلى ${trackType.labelAr}")
    }
  }

  fun addMediaAsset(asset: MediaAsset, trackType: TrackType = TrackType.MAIN_VIDEO) {
    viewModelScope.launch {
      if (_uiState.value.project.projectId == 0L) {
        preserveIncomingDraft = true
      }
      val clip =
        TimelineClip(
          id = UUID.randomUUID().toString(),
          trackType = trackType,
          sourceUri = asset.uriString,
          displayName = asset.displayName,
          sourceDurationMs = asset.durationMs.coerceAtLeast(1000L),
          trimStartMs = 0L,
          trimEndMs = asset.durationMs.coerceAtLeast(1000L),
          sourceWidth = asset.width.coerceAtLeast(640),
          sourceHeight = asset.height.coerceAtLeast(360),
          sourceBitrateBps = asset.bitrateBps.coerceAtLeast(2_000_000L),
        )
      val current = _uiState.value.project
      val insertAt = if (trackType == TrackType.MAIN_VIDEO) null else _uiState.value.playheadMs
      val next = TimelineEngine.appendClip(current, clip, trackType = trackType, atTimelineMs = insertAt)
      applyStateInternal(next, pushUndo = true, scheduleSave = true, preferredSelectedId = clip.id)
      refreshMissingThumbnails(next)
      syncPlayerQueue(next)

      if (trackType == TrackType.MAIN_VIDEO && clip.sourceHeight >= 1440 && next.useProxyPreview) {
        generateProxiesInBackground(listOf(clip))
      }
      postMessage("تمت إضافة «${asset.displayName}» إلى الخط الزمني")
    }
  }

  private fun generateProxiesInBackground(clips: List<TimelineClip>) {
    viewModelScope.launch {
      for (clip in clips) {
        val proxyUri =
          VideoTransformerEngine.generate720pProxy(
            context = getApplication(),
            sourceUriString = clip.sourceUri,
            clipId = clip.id,
          )
        if (!proxyUri.isNullOrBlank()) {
          val cur = _uiState.value.project
          val updated =
            cur.copy(
              clips = cur.clips.map { c -> if (c.id == clip.id) c.copy(proxyUri = proxyUri) else c }
            )
          applyStateInternal(updated, pushUndo = false, scheduleSave = true)
          syncPlayerQueue(updated)
        }
      }
    }
  }

  fun selectClip(clipId: String) {
    _uiState.update { it.copy(selectedClipId = clipId) }
    scheduleLiveEffectsSync()
  }

  fun toggleCompoundMemberSelection(clipId: String) {
    _uiState.update { state ->
      val nextSet =
        if (clipId in state.compoundSelectionIds) state.compoundSelectionIds - clipId
        else state.compoundSelectionIds + clipId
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
    val next = TimelineEngine.ungroupCompoundClip(_uiState.value.project, groupId)
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    postMessage("تم فك المقطع المركب")
  }

  fun toggleEditMode() {
    val cur = _uiState.value.project
    val newMode = if (cur.editMode == EditMode.RIPPLE) EditMode.OVERWRITE else EditMode.RIPPLE
    var next = cur.copy(editMode = newMode)
    if (newMode == EditMode.RIPPLE) {
      next = TimelineEngine.reflowMainTrackRipple(next)
    }
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    postMessage("تم التحويل إلى وضع: ${newMode.labelAr}")
  }

  fun cycleGuideOverlay() {
    val cur = _uiState.value.project
    val values = GuideOverlayMode.entries
    val nextMode = values[(values.indexOf(cur.guideOverlay) + 1) % values.size]
    applyStateInternal(cur.copy(guideOverlay = nextMode), pushUndo = false, scheduleSave = true)
  }

  fun setBeatGrid(config: BeatGridConfig) {
    val cur = _uiState.value.project
    applyStateInternal(cur.copy(beatGrid = config), pushUndo = false, scheduleSave = true)
  }

  fun runAutoBeatCut() {
    val sel = _uiState.value.selectedClip ?: return
    val cur = _uiState.value.project
    val interval = cur.beatGrid.autoCutIntervalMs
    val next = TimelineEngine.autoCutByBeatOrInterval(cur, sel.id, interval)
    if (next == cur) {
      postMessage("مدة المقطع أقصر من فاصل القص الإيقاعي الحالي")
      return
    }
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    refreshMissingThumbnails(next)
    syncPlayerQueue(next)
    postMessage("تم تقسيم المقطع تلقائياً حسب الإيقاع (${cur.beatGrid.bpm} BPM)")
  }

  fun splitAtPlayhead() {
    val state = _uiState.value
    val playhead = state.playheadMs
    val target =
      state.selectedClip?.takeIf {
        playhead > it.timelineStartMs + 200L &&
          playhead < it.timelineStartMs + TimelineEngine.effectiveDurationMs(it) - 200L
      }
        ?: state.project.clips.firstOrNull {
          playhead > it.timelineStartMs + 200L &&
            playhead < it.timelineStartMs + TimelineEngine.effectiveDurationMs(it) - 200L
        }
        ?: run {
          postMessage("حرّك مؤشر الزمن داخل المقطع للتقسيم")
          return
        }
    val next = TimelineEngine.splitClipAtTimelineMs(state.project, target.id, playhead)
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    refreshMissingThumbnails(next)
    syncPlayerQueue(next)
  }

  fun trimSelectedClip(startMs: Long, endMs: Long) {
    val sel = _uiState.value.selectedClip ?: return
    val next = TimelineEngine.trimClip(_uiState.value.project, sel.id, startMs, endMs)
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    refreshMissingThumbnails(next, forceIds = setOf(sel.id))
    syncPlayerQueue(next)
  }

  fun middleCutSelectedClip(startLocalMs: Long, endLocalMs: Long) {
    val sel = _uiState.value.selectedClip ?: return
    val next =
      TimelineEngine.middleCutClip(
        _uiState.value.project,
        sel.id,
        sel.timelineStartMs + startLocalMs,
        sel.timelineStartMs + endLocalMs,
      )
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    refreshMissingThumbnails(next)
    syncPlayerQueue(next)
    postMessage("تم حذف الجزء الأوسط وضم الطرفين")
  }

  fun deleteSelectedClip() {
    val sel = _uiState.value.selectedClip ?: return
    val next = TimelineEngine.deleteClip(_uiState.value.project, sel.id)
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    syncPlayerQueue(next)
  }

  fun reorderSelectedClip(moveEarlier: Boolean) {
    val sel = _uiState.value.selectedClip ?: return
    val next = TimelineEngine.reorderMainClip(_uiState.value.project, sel.id, moveEarlier)
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    syncPlayerQueue(next)
  }

  fun insertFreezeFrameAtPlayhead(freezeDurationMs: Long = 2000L) {
    val state = _uiState.value
    val target = state.selectedClip ?: return
    if (target.isFreezeFrame) {
      postMessage("هذا المقطع عبارة عن لقطة مجمدة بالفعل")
      return
    }
    viewModelScope.launch {
      val eff = TimelineEngine.effectiveDurationMs(target).coerceAtLeast(250L)
      val localOffset = (state.playheadMs - target.timelineStartMs).coerceIn(0L, eff)
      val sourcePos =
        target.trimStartMs +
          ((target.trimEndMs - target.trimStartMs) * (localOffset.toDouble() / eff.toDouble())).roundToLong()

      val freezeUri =
        VideoFrameAnalyzerEngine.captureFreezeFrameToCache(
          context = getApplication(),
          uriString = target.activePlaybackUri,
          sourcePositionMs = sourcePos,
        )
      if (freezeUri.isNullOrBlank()) {
        postMessage("تعذّر التقاط اللقطة المجمدة عند هذا الموضع")
        return@launch
      }
      val next =
        TimelineEngine.insertFreezeFrame(
          state = _uiState.value.project,
          targetClipId = target.id,
          playheadMs = state.playheadMs,
          freezeImageUri = freezeUri,
          freezeDurationMs = freezeDurationMs,
        )
      applyStateInternal(next, pushUndo = true, scheduleSave = true)
      syncPlayerQueue(next)
      postMessage("تم إدراج لقطة مجمدة (${freezeDurationMs / 1000f} ثانية)")
    }
  }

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
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    syncPlayerQueue(next)
    postMessage(if (applyToAll) "تم تطبيق الخصائص على جميع المقاطع" else "تم لصق الخصائص على المقطع المحدد")
  }

  fun updateSelectedClipAttributes(transform: (ClipAttributes) -> ClipAttributes) {
    val sel = _uiState.value.selectedClip ?: return
    val oldAttr = sel.attributes
    val newAttr = transform(oldAttr)
    val cur = _uiState.value.project
    val updatedClips =
      cur.clips.map { clip ->
        if (clip.id == sel.id) clip.copy(attributes = newAttr) else clip
      }
    var next = cur.copy(clips = updatedClips)
    val structuralChange =
      oldAttr.speed != newAttr.speed ||
        oldAttr.speedRampPreset != newAttr.speedRampPreset ||
        oldAttr.speedKeyframes != newAttr.speedKeyframes ||
        oldAttr.isReversed != newAttr.isReversed ||
        oldAttr.isBoomerang != newAttr.isBoomerang ||
        oldAttr.isMuted != newAttr.isMuted
    if (structuralChange && next.editMode == EditMode.RIPPLE) {
      next = TimelineEngine.reflowMainTrackRipple(next)
    }
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    if (structuralChange) {
      syncPlayerQueue(next)
    } else {
      scheduleLiveEffectsSync()
    }
  }

  fun toggleEisStabilization(enabled: Boolean, strength: Float) {
    val sel = _uiState.value.selectedClip ?: return
    if (!enabled) {
      updateSelectedClipAttributes { it.copy(stabilizeEis = false, eisStrength = strength) }
      return
    }
    viewModelScope.launch {
      _uiState.update { it.copy(isAnalyzing = true) }
      val offsets =
        if (sel.motionOffsets.isNotEmpty()) sel.motionOffsets
        else VideoFrameAnalyzerEngine.analyzeClipMotionOffsets(getApplication(), sel, strength)

      val cur = _uiState.value.project
      val updated =
        cur.copy(
          clips =
            cur.clips.map { c ->
              if (c.id == sel.id) {
                c.copy(
                  motionOffsets = offsets,
                  attributes = c.attributes.copy(stabilizeEis = true, eisStrength = strength),
                )
              } else {
                c
              }
            }
        )
      _uiState.update { it.copy(isAnalyzing = false) }
      applyStateInternal(updated, pushUndo = true, scheduleSave = true)
      postMessage("تم تحليل حركة الكاميرا وتفعيل التثبيت البرمجي EIS")
    }
  }

  fun analyzeSceneCutsAndAutoTrimBlackBars(autoApplyBlackTrim: Boolean, autoCropBars: Boolean) {
    val sel = _uiState.value.selectedClip ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isAnalyzing = true) }
      val (sceneRes, cropRect) = VideoFrameAnalyzerEngine.analyzeVideoClip(getApplication(), sel)
      var next = _uiState.value.project
      val updatedClips =
        next.clips.map { c ->
          if (c.id == sel.id) {
            val newTrimStart =
              if (autoApplyBlackTrim && sceneRes.recommendedTrimStartMs > c.trimStartMs) sceneRes.recommendedTrimStartMs
              else c.trimStartMs
            val newTrimEnd =
              if (autoApplyBlackTrim && sceneRes.recommendedTrimEndMs < c.trimEndMs && sceneRes.recommendedTrimEndMs > newTrimStart + 300L)
                sceneRes.recommendedTrimEndMs
              else c.trimEndMs
            val newAttr =
              if (autoCropBars && !cropRect.isDefault) c.attributes.copy(cropRect = cropRect)
              else c.attributes
            c.copy(
              trimStartMs = newTrimStart,
              trimEndMs = newTrimEnd,
              detectedSceneCutsMs = sceneRes.sceneCutTimestampsMs,
              detectedBlackRangesMs = sceneRes.blackOrFrozenRangesMs,
              attributes = newAttr,
            )
          } else {
            c
          }
        }
      next = next.copy(clips = updatedClips)
      if (next.editMode == EditMode.RIPPLE) next = TimelineEngine.reflowMainTrackRipple(next)
      _uiState.update { it.copy(isAnalyzing = false) }
      applyStateInternal(next, pushUndo = true, scheduleSave = true)
      syncPlayerQueue(next)
      postMessage(
        "تم رصد ${sceneRes.sceneCutTimestampsMs.size} تغيير مشهد و ${sceneRes.blackOrFrozenRangesMs.size} نطاق أسود/متجمد"
      )
    }
  }

  fun splitAtDetectedSceneCuts() {
    val sel = _uiState.value.selectedClip ?: return
    if (sel.detectedSceneCutsMs.isEmpty()) return
    var cur = _uiState.value.project
    val sortedCuts = sel.detectedSceneCutsMs.sorted()
    for (srcCutMs in sortedCuts) {
      val matchingClip =
        cur.clips.firstOrNull {
          it.trackType == TrackType.MAIN_VIDEO && srcCutMs in (it.trimStartMs + 200L)..(it.trimEndMs - 200L)
        } ?: continue
      val frac =
        (srcCutMs - matchingClip.trimStartMs).toDouble() /
          (matchingClip.trimEndMs - matchingClip.trimStartMs).coerceAtLeast(1L).toDouble()
      val timelineMs =
        matchingClip.timelineStartMs +
          (TimelineEngine.effectiveDurationMs(matchingClip) * frac).roundToLong()
      cur = TimelineEngine.splitClipAtTimelineMs(cur, matchingClip.id, timelineMs)
    }
    applyStateInternal(cur, pushUndo = true, scheduleSave = true)
    refreshMissingThumbnails(cur)
    syncPlayerQueue(cur)
    postMessage("تم تقسيم المقطع تلقائياً عند نقاط تغيير المشاهد")
  }

  fun updateProjectOutputSettings(
    aspectRatio: AspectRatioPreset? = null,
    targetFps: Int? = null,
    targetHeightPx: Int? = null,
    hdrToSdr: Boolean? = null,
    useProxyPreview: Boolean? = null,
    exportOriginal4K: Boolean? = null,
    losslessFastTrim: Boolean? = null,
    title: String? = null,
  ) {
    val cur = _uiState.value.project
    val next =
      cur.copy(
        aspectRatio = aspectRatio ?: cur.aspectRatio,
        targetFps = targetFps ?: cur.targetFps,
        targetHeightPx = targetHeightPx ?: cur.targetHeightPx,
        hdrToSdr = hdrToSdr ?: cur.hdrToSdr,
        useProxyPreview = useProxyPreview ?: cur.useProxyPreview,
        exportOriginal4K = exportOriginal4K ?: cur.exportOriginal4K,
        losslessFastTrim = losslessFastTrim ?: cur.losslessFastTrim,
        title = title ?: cur.title,
      )
    applyStateInternal(next, pushUndo = false, scheduleSave = true)
    if (useProxyPreview != null && useProxyPreview != cur.useProxyPreview) {
      syncPlayerQueue(next)
    }
  }

  fun savePersonalTemplate(name: String, category: String) {
    val cur = _uiState.value.project
    val selAttr = _uiState.value.selectedClip?.attributes ?: ClipAttributes()
    val payload =
      EditorPresetTemplatePayload(
        aspectRatio = cur.aspectRatio,
        targetFps = cur.targetFps,
        targetHeightPx = cur.targetHeightPx,
        hdrToSdr = cur.hdrToSdr,
        beatGrid = cur.beatGrid,
        defaultAttributes = selAttr,
      )
    viewModelScope.launch {
      val cleanName = name.trim().ifEmpty { "قالب ${cur.aspectRatio.ratioTag} · ${cur.targetFps}fps" }
      studioDao.upsertTemplate(
        PersonalTemplateEntity(
          name = cleanName,
          category = category,
          presetJson = TimelineEngine.json.encodeToString(payload),
          targetFormat = "MP4",
          targetResolution = if (cur.targetHeightPx >= 2160) "4K" else "${cur.targetHeightPx}p",
          targetFps = cur.targetFps,
        )
      )
      postMessage("تم حفظ القالب الشخصي «$cleanName»")
    }
  }

  fun applyPersonalTemplate(template: PersonalTemplateEntity) {
    val next = TimelineEngine.applyPersonalTemplate(_uiState.value.project, template.presetJson)
    applyStateInternal(next, pushUndo = true, scheduleSave = true)
    syncPlayerQueue(next)
    viewModelScope.launch {
      studioDao.upsertTemplate(template.copy(usageCount = template.usageCount + 1))
    }
    postMessage("تم تطبيق القالب «${template.name}»")
  }

  fun deletePersonalTemplate(id: Long) {
    viewModelScope.launch {
      studioDao.deleteTemplate(id)
    }
  }

  fun exportPortableBundleToUri(targetUri: Uri) {
    viewModelScope.launch {
      val ok = PortableProjectPackager.exportProjectToSafUri(getApplication(), _uiState.value.project, targetUri)
      postMessage(if (ok) "تم تصدير حزمة المشروع المحمولة (.videhatak.zip)" else "تعذّر حفظ حزمة المشروع")
    }
  }

  fun importPortableBundleFromUri(sourceUri: Uri) {
    viewModelScope.launch {
      val bundle = PortableProjectPackager.importProjectFromSafUri(getApplication(), sourceUri)
      if (bundle == null) {
        postMessage("تعذّر قراءة حزمة المشروع المحددة")
        return@launch
      }
      val imported = bundle.project.copy(projectId = _uiState.value.project.projectId)
      applyStateInternal(imported, pushUndo = true, scheduleSave = true)
      refreshMissingThumbnails(imported)
      syncPlayerQueue(imported)
      postMessage("تم استيراد حزمة المشروع «${imported.title}» بنجاح")
    }
  }

  fun undo() {
    if (undoStack.isEmpty()) return
    val current = _uiState.value.project
    redoStack.addLast(current)
    val prev = undoStack.removeLast()
    applyStateInternal(prev, pushUndo = false, scheduleSave = true)
    syncPlayerQueue(prev)
  }

  fun redo() {
    if (redoStack.isEmpty()) return
    val current = _uiState.value.project
    undoStack.addLast(current)
    val next = redoStack.removeLast()
    applyStateInternal(next, pushUndo = false, scheduleSave = true)
    syncPlayerQueue(next)
  }

  fun exportProjectVideo() {
    if (_uiState.value.isExporting) return
    val project = _uiState.value.project
    if (project.clips.none { it.trackType == TrackType.MAIN_VIDEO }) {
      postMessage("أضف مقطع فيديو على الأقل قبل التصدير")
      return
    }
    viewModelScope.launch {
      val startMs = System.currentTimeMillis()
      _uiState.update {
        it.copy(
          isExporting = true,
          exportProgress = 2,
          exportStageLabel = "تهيئة التصدير...",
          lastExportResult = null,
        )
      }
      val saveFolder = settingsRepository.settingsFlow.first().saveFolderUri
      val res =
        VideoTransformerEngine.exportTimelineProject(
          context = getApplication(),
          project = project,
          saveFolderUriString = saveFolder,
        ) { pct, stage ->
          _uiState.update { it.copy(exportProgress = pct, exportStageLabel = stage) }
        }
      val elapsed = System.currentTimeMillis() - startMs
      if (res != null) {
        val currentProjectId = _uiState.value.project.projectId
        if (currentProjectId > 0L) {
          studioDao.getProjectById(currentProjectId)?.let { existing ->
            studioDao.upsertProject(existing.copy(status = "EXPORTED", updatedAt = System.currentTimeMillis()))
          }
        }
        mediaDao.insertTaskLog(
          TaskLogEntity(
            taskType = "EDIT_EXPORT",
            title = "تصدير مونتاج: ${res.displayName}",
            details = "${project.aspectRatio.ratioTag} · ${project.targetFps}fps · ${if (TimelineEngine.canLosslessFastTrim(project)) "قص سريع" else "Media3"}",
            status = "SUCCESS",
            bytesProcessed = res.sizeBytes,
            durationMs = elapsed,
          )
        )
        _uiState.update {
          it.copy(
            isExporting = false,
            exportProgress = 100,
            lastExportResult = res,
            statusMessage = "تم تصدير الفيديو بنجاح: ${res.displayName}",
          )
        }
      } else {
        mediaDao.insertTaskLog(
          TaskLogEntity(
            taskType = "EDIT_EXPORT",
            title = "فشل تصدير: ${project.title}",
            details = "تحقق من صلاحية ملفات المصدر في الخط الزمني",
            status = "FAILED",
            durationMs = elapsed,
          )
        )
        _uiState.update {
          it.copy(
            isExporting = false,
            exportProgress = 0,
            statusMessage = "تعذّر إكمال التصدير؛ تأكد من صلاحية مقاطع المصدر",
          )
        }
      }
    }
  }

  fun togglePlayPause() {
    val player = obtainPlayer()
    if (player.mediaItemCount == 0) {
      syncPlayerQueue(_uiState.value.project)
    }
    if (player.isPlaying) {
      player.pause()
    } else {
      player.play()
    }
  }

  fun seekTimelineTo(positionMs: Long) {
    val project = _uiState.value.project
    val snapped = TimelineEngine.snapToBeatGrid(positionMs, project.beatGrid)
    val clamped = snapped.coerceIn(0L, TimelineEngine.totalTimelineDurationMs(project))
    _uiState.update { it.copy(playheadMs = clamped) }

    val mainSorted = project.clips.filter { it.trackType == TrackType.MAIN_VIDEO }.sortedBy { it.timelineStartMs }
    val targetIdx =
      mainSorted.indexOfFirst {
        clamped >= it.timelineStartMs && clamped <= it.timelineStartMs + TimelineEngine.effectiveDurationMs(it)
      }
    if (targetIdx >= 0) {
      val clip = mainSorted[targetIdx]
      val local = (clamped - clip.timelineStartMs).coerceAtLeast(0L)
      val srcOffset =
        if (clip.isFreezeFrame) 0L
        else clip.trimStartMs + (local * TimelineEngine.averageSpeedFactor(clip.attributes)).roundToLong()
      obtainPlayer().seekTo(targetIdx, srcOffset.coerceIn(0L, clip.sourceDurationMs))
    }
    if (_uiState.value.showScopes) refreshLiveScopes()
  }

  fun updateZoomScale(scaleFactor: Float) {
    _uiState.update { st ->
      val next = (st.zoomScale * scaleFactor).coerceIn(0.45f, 3.6f)
      st.copy(zoomScale = next)
    }
  }

  // --- Phase 5: Color Lab, Scopes, Shaders, Keyframes & Procedural Backgrounds ---

  fun toggleSplitCompare() {
    _uiState.update { it.copy(splitCompareEnabled = !it.splitCompareEnabled) }
    scheduleLiveEffectsSync()
  }

  fun updateSplitCompareX(x: Float) {
    _uiState.update { it.copy(splitCompareX = x.coerceIn(0.05f, 0.95f)) }
    scheduleLiveEffectsSync()
  }

  fun toggleEyedropperMode() {
    _uiState.update {
      val next = !it.eyedropperMode
      it.copy(
        eyedropperMode = next,
        statusMessage = if (next) "اضغط على منطقة بيضاء/رمادية داخل الفيديو لموازنة اللون الأبيض تلقائياً" else null,
      )
    }
  }

  fun pickWhiteBalanceAt(normX: Float, normY: Float) {
    val clip = _uiState.value.selectedClip ?: return
    _uiState.update { it.copy(eyedropperMode = false) }
    viewModelScope.launch {
      val bmp = extractFrameBitmapAtPlayhead(clip) ?: run {
        postMessage("تعذّر أخذ عينة من الإطار الحالي")
        return@launch
      }
      val px = (normX.coerceIn(0f, 1f) * (bmp.width - 1)).roundToInt().coerceIn(0, bmp.width - 1)
      val py = (normY.coerceIn(0f, 1f) * (bmp.height - 1)).roundToInt().coerceIn(0, bmp.height - 1)
      val pixel = bmp.getPixel(px, py)
      bmp.recycle()
      updateSelectedClipAttributes { attr ->
        attr.copy(colorGrading = ColorLabEngine.computeWhiteBalanceFromPixel(pixel, attr.colorGrading))
      }
      postMessage("تم ضبط توازن اللون الأبيض بالقطّارة بنجاح")
    }
  }

  fun applyReinhardColorMatchFromUri(refImageUri: Uri) {
    val clip = _uiState.value.selectedClip ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isAnalyzing = true) }
      val refBmp = ColorLabEngine.loadBitmapSampleFromUri(getApplication(), refImageUri, maxDim = 160)
      val srcBmp = extractFrameBitmapAtPlayhead(clip)
      if (refBmp == null || srcBmp == null) {
        refBmp?.recycle()
        srcBmp?.recycle()
        _uiState.update { it.copy(isAnalyzing = false) }
        postMessage("تعذّر قراءة الصورة المرجعية أو إطار الفيديو")
        return@launch
      }
      val srcSmall = Bitmap.createScaledBitmap(srcBmp, 96, 54, true)
      val refSmall = Bitmap.createScaledBitmap(refBmp, 96, 54, true)
      val srcPx = IntArray(srcSmall.width * srcSmall.height)
      val refPx = IntArray(refSmall.width * refSmall.height)
      srcSmall.getPixels(srcPx, 0, srcSmall.width, 0, 0, srcSmall.width, srcSmall.height)
      refSmall.getPixels(refPx, 0, refSmall.width, 0, 0, refSmall.width, refSmall.height)
      if (srcSmall !== srcBmp) srcSmall.recycle()
      if (refSmall !== refBmp) refSmall.recycle()
      srcBmp.recycle()
      refBmp.recycle()

      updateSelectedClipAttributes { attr ->
        attr.copy(colorGrading = ColorLabEngine.computeReinhardColorMatch(srcPx, refPx, attr.colorGrading))
      }
      _uiState.update { it.copy(isAnalyzing = false) }
      postMessage("تمت مطابقة ألوان الصورة المرجعية عبر خوارزمية Reinhard بنجاح")
    }
  }

  fun importCubeLutFromUri(cubeUri: Uri) {
    val clip = _uiState.value.selectedClip ?: return
    viewModelScope.launch {
      val content =
        withContext(Dispatchers.IO) {
          runCatching {
            getApplication<Application>().contentResolver.openInputStream(cubeUri)?.bufferedReader()?.use {
              it.readText()
            }
          }.getOrNull()
        }
      if (content.isNullOrBlank()) {
        postMessage("تعذّر فتح ملف .cube")
        return@launch
      }
      val parsed = ColorLabEngine.parseCubeLut(content)
      if (parsed == null) {
        postMessage("صيغة ملف .cube غير صالحة أو حجمه غير مدعوم")
        return@launch
      }
      updateSelectedClipAttributes { attr ->
        attr.copy(
          colorGrading =
            attr.colorGrading.copy(
              activeLutId = null,
              customCubeLutText = content,
              customCubeLutName = parsed.title,
            )
        )
      }
      postMessage("تم تطبيق LUT 3D: «${parsed.title}» (${parsed.size}³)")
    }
  }

  fun toggleBroadcastZebra() {
    val cur = _uiState.value.project
    val next = cur.copy(broadcastZebraWarning = !cur.broadcastZebraWarning)
    applyStateInternal(next, pushUndo = false, scheduleSave = true)
    scheduleLiveEffectsSync()
    postMessage(
      if (next.broadcastZebraWarning) "تم تفعيل تنبيه Zebra للمناطق المحترقة والمظلمة"
      else "تم إيقاف تنبيه Zebra"
    )
  }

  fun toggleScopes() {
    val next = !_uiState.value.showScopes
    _uiState.update { it.copy(showScopes = next) }
    if (next) refreshLiveScopes()
  }

  fun addTransformKeyframeAtPlayhead(
    posX: Float,
    posY: Float,
    scale: Float,
    rotationDeg: Float,
    opacity: Float,
    easing: EasingCurve,
  ) {
    val clip = _uiState.value.selectedClip ?: return
    val eff = TimelineEngine.effectiveDurationMs(clip).coerceAtLeast(300L)
    val frac = ((_uiState.value.playheadMs - clip.timelineStartMs).toFloat() / eff.toFloat()).coerceIn(0f, 1f)
    val kf =
      TransformKeyframe(
        id = UUID.randomUUID().toString(),
        timeFraction = frac,
        posX = posX.coerceIn(-1f, 1f),
        posY = posY.coerceIn(-1f, 1f),
        scale = scale.coerceIn(0.2f, 3.0f),
        rotationDeg = rotationDeg.coerceIn(-180f, 180f),
        opacity = opacity.coerceIn(0f, 1f),
        easing = easing,
      )
    updateSelectedClipAttributes { attr ->
      val filtered = attr.transformKeyframes.filterNot { kotlin.math.abs(it.timeFraction - frac) < 0.03f }
      attr.copy(transformKeyframes = (filtered + kf).sortedBy { it.timeFraction })
    }
    postMessage("تم تثبيت نقطة مفتاحية (Keyframe) عند ${(frac * 100).roundToInt()}%")
  }

  fun removeTransformKeyframe(keyframeId: String) {
    updateSelectedClipAttributes { attr ->
      attr.copy(transformKeyframes = attr.transformKeyframes.filterNot { it.id == keyframeId })
    }
  }

  fun addProceduralBackgroundClip(
    type: ProceduralBgType,
    durationMs: Long = 3000L,
    trackType: TrackType = TrackType.MAIN_VIDEO,
  ) {
    if (type == ProceduralBgType.NONE) return
    viewModelScope.launch {
      _uiState.update { it.copy(isAnalyzing = true) }
      val carrierUri = ProceduralCarrierGenerator.ensureCarrierMp4(getApplication(), durationMs)
      _uiState.update { it.copy(isAnalyzing = false) }
      if (carrierUri.isNullOrBlank()) {
        postMessage("تعذّر توليد مقطع الخلفية البرمجية")
        return@launch
      }
      val clip =
        TimelineClip(
          id = UUID.randomUUID().toString(),
          trackType = trackType,
          sourceUri = carrierUri,
          displayName = type.labelAr,
          sourceDurationMs = durationMs,
          trimStartMs = 0L,
          trimEndMs = durationMs,
          isProceduralGenerator = true,
          sourceWidth = 1920,
          sourceHeight = 1080,
          attributes = ClipAttributes(proceduralBg = type),
        )
      val cur = _uiState.value.project
      val atMs = if (trackType == TrackType.MAIN_VIDEO) 0L else _uiState.value.playheadMs
      val next = TimelineEngine.appendClip(cur, clip, trackType = trackType, atTimelineMs = atMs)
      applyStateInternal(next, pushUndo = true, scheduleSave = true, preferredSelectedId = clip.id)
      syncPlayerQueue(next)
      postMessage("تم إدراج «${type.labelAr}» (${durationMs / 1000L} ثوانٍ)")
    }
  }

  private fun refreshLiveScopes() {
    val clip = _uiState.value.selectedClip ?: return
    scopesJob?.cancel()
    scopesJob =
      viewModelScope.launch {
        delay(120L)
        val bmp = extractFrameBitmapAtPlayhead(clip) ?: return@launch
        val scope =
          withContext(Dispatchers.Default) {
            ColorLabEngine.analyzeScopesFromBitmap(bmp)
          }
        bmp.recycle()
        _uiState.update { it.copy(videoScopeData = scope) }
      }
  }

  private fun scheduleLiveEffectsSync() {
    liveEffectsJob?.cancel()
    liveEffectsJob =
      viewModelScope.launch {
        delay(80L)
        applyLiveVideoEffects()
        if (_uiState.value.showScopes) refreshLiveScopes()
      }
  }

  private fun applyLiveVideoEffects() {
    val player = exoPlayer ?: return
    val st = _uiState.value
    val activeClip = st.selectedClip
    val splitX = if (st.splitCompareEnabled) st.splitCompareX else -1f
    val fx = VideoTransformerEngine.buildLivePreviewEffects(st.project, activeClip, splitX)
    player.setVideoEffects(fx)
  }

  private suspend fun extractFrameBitmapAtPlayhead(clip: TimelineClip): Bitmap? =
    withContext(Dispatchers.IO) {
      if (clip.isFreezeFrame) {
        return@withContext ColorLabEngine.loadBitmapSampleFromUri(getApplication(), clip.activePlaybackUri.toUri(), maxDim = 256)
      }
      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(getApplication(), clip.activePlaybackUri.toUri())
        val eff = TimelineEngine.effectiveDurationMs(clip).coerceAtLeast(300L)
        val local = (_uiState.value.playheadMs - clip.timelineStartMs).coerceIn(0L, eff)
        val srcPosMs =
          clip.trimStartMs +
            ((clip.trimEndMs - clip.trimStartMs) * (local.toDouble() / eff.toDouble())).roundToLong()
        retriever.getFrameAtTime(srcPosMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
      } catch (_: Exception) {
        null
      } finally {
        runCatching { retriever.release() }
      }
    }

  fun clearMessage() {
    _uiState.update { it.copy(statusMessage = null) }
  }

  private fun postMessage(msg: String) {
    _uiState.update { it.copy(statusMessage = msg) }
  }

  private fun applyStateInternal(
    next: TimelineProjectState,
    pushUndo: Boolean,
    scheduleSave: Boolean,
    preferredSelectedId: String? = null,
  ) {
    val cur = _uiState.value
    if (pushUndo) {
      undoStack.addLast(cur.project)
      if (undoStack.size > 40) undoStack.removeFirst()
      redoStack.clear()
    }

    val resolvedSelection =
      preferredSelectedId
        ?: cur.selectedClipId?.takeIf { id -> next.clips.any { it.id == id } }
        ?: next.clips.firstOrNull()?.id

    _uiState.update {
      it.copy(
        project = next,
        selectedClipId = resolvedSelection,
        totalDurationMs = TimelineEngine.totalTimelineDurationMs(next),
        canUndo = undoStack.isNotEmpty(),
        canRedo = redoStack.isNotEmpty(),
        renderEstimate = TimelineEngine.estimateRender(next),
      )
    }

    if (scheduleSave) {
      scheduleAutoSave(next)
    }
  }

  private fun scheduleAutoSave(project: TimelineProjectState) {
    autoSaveJob?.cancel()
    autoSaveJob =
      viewModelScope.launch {
        delay(450L)
        val totalDur = TimelineEngine.totalTimelineDurationMs(project)
        val encodedJson = TimelineEngine.encodeState(project)
        val resLabel = if (project.targetHeightPx >= 2160) "4K" else "${project.targetHeightPx}p"
        val existing = if (project.projectId > 0L) studioDao.getProjectById(project.projectId) else null
        val entity =
          ProjectEntity(
            id = existing?.id ?: 0L,
            title = project.title.ifBlank { "مشروع مونتاج جديد" },
            description = "${project.clips.size} مقاطع · ${project.aspectRatio.ratioTag}",
            status = existing?.status ?: "DRAFT",
            targetResolution = resLabel,
            aspectRatio = project.aspectRatio.ratioTag,
            sourceVideoUri = project.clips.firstOrNull { !it.isFreezeFrame }?.sourceUri,
            durationMs = totalDur,
            timelineJson = encodedJson,
            proxyEnabled = project.useProxyPreview,
            targetFps = project.targetFps,
            hdrToSdr = project.hdrToSdr,
            updatedAt = System.currentTimeMillis(),
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
          )
        val savedId = studioDao.upsertProject(entity)
        val finalId = if (entity.id > 0L) entity.id else savedId
        lastOpenedProjectId = finalId
        if (_uiState.value.project.projectId != finalId) {
          _uiState.update { st ->
            st.copy(project = st.project.copy(projectId = finalId))
          }
        }
      }
  }

  private fun syncPlayerQueue(project: TimelineProjectState) {
    val player = obtainPlayer()
    val mainClips = project.clips.filter { it.trackType == TrackType.MAIN_VIDEO }.sortedBy { it.timelineStartMs }
    val playableItems =
      mainClips
        .filter { !it.isFreezeFrame }
        .map { clip ->
          val previewUri =
            if (project.useProxyPreview && !clip.proxyUri.isNullOrBlank()) clip.proxyUri else clip.sourceUri
          MediaItem.Builder()
            .setUri(previewUri.toUri())
            .setClippingConfiguration(
              MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(clip.trimStartMs.coerceAtLeast(0L))
                .setEndPositionMs(clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 250L))
                .build()
            )
            .build()
        }
    val wasPlaying = player.isPlaying
    val st = _uiState.value
    val splitX = if (st.splitCompareEnabled) st.splitCompareX else -1f
    player.setVideoEffects(VideoTransformerEngine.buildLivePreviewEffects(project, st.selectedClip, splitX))
    player.setMediaItems(playableItems, true)
    player.prepare()
    player.playWhenReady = wasPlaying
    if (st.showScopes) refreshLiveScopes()
  }

  private fun refreshMissingThumbnails(project: TimelineProjectState, forceIds: Set<String> = emptySet()) {
    viewModelScope.launch {
      val currentMap = _uiState.value.clipThumbnails.toMutableMap()
      val mainClips = project.clips.filter { it.trackType == TrackType.MAIN_VIDEO && !it.isFreezeFrame }
      for (clip in mainClips) {
        if (clip.id !in currentMap || clip.id in forceIds) {
          val thumbs =
            VideoFrameAnalyzerEngine.extractTimelineThumbnails(
              context = getApplication(),
              uriString = clip.proxyUri ?: clip.sourceUri,
              startMs = clip.trimStartMs,
              endMs = clip.trimEndMs,
              count = 6,
            )
          if (thumbs.isNotEmpty()) {
            currentMap[clip.id] = thumbs
            _uiState.update { it.copy(clipThumbnails = currentMap.toMap()) }
          }
        }
      }
    }
  }

  private suspend fun extractClipFromUri(uri: Uri, trackType: TrackType): TimelineClip =
    withContext(Dispatchers.IO) {
      val cr = getApplication<Application>().contentResolver
      var displayName = uri.lastPathSegment ?: "مقطع"
      runCatching {
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
          if (c.moveToFirst()) {
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) displayName = c.getString(idx) ?: displayName
          }
        }
      }

      var durMs = 5000L
      var w = 1920
      var h = 1080
      var br = 8_000_000L
      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(getApplication(), uri)
        durMs =
          retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?: 5000L
        w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
        h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
        br = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 8_000_000L
      } catch (_: Exception) {
      } finally {
        runCatching { retriever.release() }
      }

      TimelineClip(
        id = UUID.randomUUID().toString(),
        trackType = trackType,
        sourceUri = uri.toString(),
        displayName = displayName,
        sourceDurationMs = durMs.coerceAtLeast(1000L),
        trimStartMs = 0L,
        trimEndMs = durMs.coerceAtLeast(1000L),
        sourceWidth = w,
        sourceHeight = h,
        sourceBitrateBps = br,
      )
    }

  private fun parseAspectRatio(tag: String): AspectRatioPreset =
    AspectRatioPreset.entries.firstOrNull { it.ratioTag.equals(tag, ignoreCase = true) }
      ?: AspectRatioPreset.RATIO_16_9

  private fun parseHeight(res: String): Int =
    when {
      res.contains("4K", ignoreCase = true) || res.contains("2160") -> 2160
      res.contains("1440") -> 1440
      res.contains("720") -> 720
      else -> 1080
    }

  override fun onCleared() {
    super.onCleared()
    autoSaveJob?.cancel()
    playheadJob?.cancel()
    exoPlayer?.release()
    exoPlayer = null
    _uiState.value.clipThumbnails.values.flatten().forEach { bmp ->
      runCatching { if (!bmp.isRecycled) bmp.recycle() }
    }
  }

  class Factory(
    private val app: Application,
    private val studioDao: StudioDao,
    private val mediaDao: MediaAndSystemDao,
    private val mediaRepository: MediaRepository,
    private val settingsRepository: SettingsRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return VideoEditorViewModel(app, studioDao, mediaDao, mediaRepository, settingsRepository) as T
    }
  }
}
