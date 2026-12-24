package com.example.ui.viewmodel

import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import com.example.data.local.db.entity.ProjectEntity
import com.example.domain.model.MediaAsset
import com.example.editor.ColorLabEngine
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.example.editor.TrackType
import com.example.editor.VideoFrameAnalyzerEngine
import com.example.editor.VideoTransformerEngine
import java.util.UUID
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun VideoEditorViewModel.performStartPlayheadPolling() {
  playheadJob?.cancel()
  playheadJob =
    viewModelScope.launch {
      while (isActive) {
        val player = exoPlayer ?: break
        val project = _uiState.value.project
        val mainSorted = project.clips.filter { it.trackType == TrackType.MAIN_VIDEO }.sortedBy { it.timelineStartMs }
        val clip = mainSorted.getOrNull(player.currentMediaItemIndex)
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

internal fun VideoEditorViewModel.performAddClipsFromUris(uris: List<Uri>, trackType: TrackType) {
  if (uris.isEmpty()) return
  viewModelScope.launch {
    var current = _uiState.value.project
    var firstAddedId: String? = null
    val clipsNeedingProxy = mutableListOf<TimelineClip>()

    for (uri in uris) {
      val clip = VideoEditorMediaHelper.extractClipFromUri(getApplication(), uri, trackType)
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
    if (clipsNeedingProxy.isNotEmpty()) timelineDelegate.generateProxiesInBackground(clipsNeedingProxy)
    postMessage("تمت إضافة ${uris.size} مقطع إلى ${trackType.labelAr}")
  }
}

internal fun VideoEditorViewModel.performAddMediaAsset(asset: MediaAsset, trackType: TrackType) {
  viewModelScope.launch {
    if (_uiState.value.project.projectId == 0L) preserveIncomingDraft = true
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
      timelineDelegate.generateProxiesInBackground(listOf(clip))
    }
    postMessage("تمت إضافة «${asset.displayName}» إلى الخط الزمني")
  }
}

internal fun VideoEditorViewModel.performRefreshLiveScopes() {
  val clip = _uiState.value.selectedClip ?: return
  val playhead = _uiState.value.playheadMs
  scopesJob?.cancel()
  scopesJob =
    viewModelScope.launch {
      delay(120L)
      val bmp = VideoEditorMediaHelper.extractFrameBitmapAtPlayhead(getApplication(), clip, playhead) ?: return@launch
      val scope = withContext(Dispatchers.Default) { ColorLabEngine.analyzeScopesFromBitmap(bmp) }
      bmp.recycle()
      _uiState.update { it.copy(videoScopeData = scope) }
    }
}

@OptIn(UnstableApi::class)
internal fun VideoEditorViewModel.performScheduleLiveEffectsSync() {
  liveEffectsJob?.cancel()
  liveEffectsJob =
    viewModelScope.launch {
      delay(80L)
      val player = exoPlayer ?: return@launch
      val st = _uiState.value
      val splitX = if (st.splitCompareEnabled) st.splitCompareX else -1f
      player.setVideoEffects(VideoTransformerEngine.buildLivePreviewEffects(st.project, st.selectedClip, splitX, getApplication()))
      if (st.showScopes) refreshLiveScopes()
    }
}

internal fun VideoEditorViewModel.performApplyStateInternal(
  next: TimelineProjectState,
  pushUndo: Boolean,
  scheduleSave: Boolean,
  preferredSelectedId: String?,
) {
  val cur = _uiState.value
  if (pushUndo) {
    undoStack.addLast(cur.project)
    if (undoStack.size > 40) undoStack.removeFirst()
    redoStack.clear()
  }
  val resolvedSelection =
    preferredSelectedId ?: cur.selectedClipId?.takeIf { id -> next.clips.any { it.id == id } } ?: next.clips.firstOrNull()?.id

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
  savedStateHandle["editor_selected_clip_id"] = resolvedSelection
  savedStateHandle["editor_project_id"] = next.projectId
  if (scheduleSave) performScheduleAutoSave(next)
}

internal fun VideoEditorViewModel.performScheduleAutoSave(project: TimelineProjectState) {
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
        _uiState.update { st -> st.copy(project = st.project.copy(projectId = finalId)) }
      }
    }
}

@OptIn(UnstableApi::class)
internal fun VideoEditorViewModel.performSyncPlayerQueue(project: TimelineProjectState) {
  val player = obtainPlayer()
  val mainClips = project.clips.filter { it.trackType == TrackType.MAIN_VIDEO }.sortedBy { it.timelineStartMs }
  val playableItems =
    mainClips
      .filter { !it.isFreezeFrame }
      .map { clip ->
        val previewUri = if (project.useProxyPreview && !clip.proxyUri.isNullOrBlank()) clip.proxyUri else clip.sourceUri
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
  player.setVideoEffects(VideoTransformerEngine.buildLivePreviewEffects(project, st.selectedClip, splitX, getApplication()))
  player.setMediaItems(playableItems, true)
  player.prepare()
  player.playWhenReady = wasPlaying
  if (st.showScopes) refreshLiveScopes()
}

internal fun VideoEditorViewModel.performRefreshMissingThumbnails(project: TimelineProjectState, forceIds: Set<String>) {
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
