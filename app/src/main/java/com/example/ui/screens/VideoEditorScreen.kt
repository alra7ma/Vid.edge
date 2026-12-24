package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.util.Formatters
import com.example.editor.TimelineEngine
import com.example.editor.TrackType
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.VideoEditorViewModel

internal enum class ActiveEditorSheet {
  NONE,
  VISION_MOTION,
  TEXT_GRAPHICS,
  SUBTITLES_SYNC,
  TRIM_BEAT,
  SPEED_MOTION,
  FRAMING_EIS,
  COLOR_LAB,
  SHADERS_FX,
  KEYFRAMES_MASKS,
  PROCEDURAL_BG,
  AUDIO_VOICEOVER,
  TEMPLATES_EXPORT,
}

@Composable
fun VideoEditorScreen(
  viewModel: VideoEditorViewModel,
  projectId: Long,
  initialTitle: String?,
  seedMediaUri: String? = null,
  onPlayExportedVideo: (String, String) -> Unit,
  onOpenAudioStudio: () -> Unit = {},
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val player = remember(viewModel) { viewModel.obtainPlayer() }

  var activeSheet by remember { mutableStateOf(ActiveEditorSheet.NONE) }
  var pendingAddTrack by remember { mutableStateOf(TrackType.MAIN_VIDEO) }
  var showMediaSourceDialog by remember { mutableStateOf(false) }
  var showCompoundDialog by remember { mutableStateOf(false) }
  var showPasteAllDialog by remember { mutableStateOf(false) }

  LaunchedEffect(projectId, initialTitle, seedMediaUri) {
    viewModel.openOrCreateProject(projectId, initialTitle, seedMediaUri)
  }

  val videoPicker =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 12)
    ) { uris ->
      if (uris.isNotEmpty()) {
        viewModel.addClipsFromUris(uris, pendingAddTrack)
      }
    }

  val audioPicker =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
      if (uris.isNotEmpty()) {
        viewModel.addClipsFromUris(uris, TrackType.AUDIO)
      }
    }

  val bundleExporter =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
      if (uri != null) viewModel.exportPortableBundleToUri(uri)
    }

  val bundleImporter =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
      if (uri != null) viewModel.importPortableBundleFromUri(uri)
    }

  val openAddMediaDialog: (TrackType) -> Unit = { track ->
    pendingAddTrack = track
    if (track == TrackType.AUDIO) {
      audioPicker.launch(arrayOf("audio/*"))
    } else {
      showMediaSourceDialog = true
    }
  }

  Column(
    modifier = modifier.fillMaxSize().background(Color(0xFF090D16)),
  ) {
    EditorTopHeaderBar(
      state = state,
      onBack = onBack,
      onUndo = viewModel::undo,
      onRedo = viewModel::redo,
      onOpenExport = { activeSheet = ActiveEditorSheet.TEMPLATES_EXPORT },
    )

    EditorQuickControlsStrip(
      state = state,
      viewModel = viewModel,
      onOpenAddMedia = openAddMediaDialog,
      onShowCompoundDialog = { showCompoundDialog = true },
    )

    val isProxyActive =
      state.project.useProxyPreview &&
        state.project.clips.any { !it.proxyUri.isNullOrBlank() }

    EditorPreviewViewport(
      player = player,
      project = state.project,
      playheadMs = state.playheadMs,
      totalDurationMs = state.totalDurationMs,
      isPlaying = state.isPlaying,
      isProxyActive = isProxyActive,
      eyedropperMode = state.eyedropperMode,
      drawingMode = state.drawingMode,
      activeDrawingColorArgb = state.activeDrawingColorArgb,
      splitCompareEnabled = state.splitCompareEnabled,
      splitCompareX = state.splitCompareX,
      onTogglePlay = viewModel::togglePlayPause,
      onSeekRelativeMs = { delta -> viewModel.seekTimelineTo(state.playheadMs + delta) },
      onAddClipClick = { openAddMediaDialog(TrackType.MAIN_VIDEO) },
      onEyedropperPick = viewModel::pickWhiteBalanceAt,
      onCommitDrawnPath = viewModel::commitDrawnPath,
      onSplitCompareXChange = viewModel::updateSplitCompareX,
    )

    if (state.showScopes) {
      VideoScopesMonitorPanel(scopeData = state.videoScopeData)
    }

    state.statusMessage?.let { msg ->
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .background(Color(0xFF172033))
            .clickable(onClick = viewModel::clearMessage)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = msg,
          style = MaterialTheme.typography.labelSmall,
          color = Color(0xFFE5B95C),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        Text("إخفاء", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
      }
    }

    HorizontalDivider(color = Color(0xFF1E293B))

    MultiTrackTimelinePanel(
      project = state.project,
      selectedClipId = state.selectedClip?.id,
      compoundSelectionIds = state.compoundSelectionIds,
      playheadMs = state.playheadMs,
      totalDurationMs = state.totalDurationMs,
      zoomScale = state.zoomScale,
      clipThumbnails = state.clipThumbnails,
      onZoomChange = viewModel::updateZoomScale,
      onSeekTimelineTo = viewModel::seekTimelineTo,
      onSelectClip = viewModel::selectClip,
      onToggleCompoundSelect = viewModel::toggleCompoundMemberSelection,
      onAddMainClip = { openAddMediaDialog(TrackType.MAIN_VIDEO) },
      onAddOverlayClip = { openAddMediaDialog(TrackType.OVERLAY_VIDEO) },
      onAddAudioClip = { openAddMediaDialog(TrackType.AUDIO) },
      modifier = Modifier.weight(1f),
    )

    state.selectedClip?.let { sel ->
      Row(
        modifier = Modifier.fillMaxWidth().background(Color(0xFF111827)).padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "المحدد: ${sel.displayName}",
          style = MaterialTheme.typography.labelSmall,
          color = Color(0xFFE5B95C),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          if (sel.compoundGroupId != null) {
            TechnicalBadge(
              text = "فك المركب",
              containerColor = Color(0xFF0E344A),
              contentColor = Color(0xFF38BDF8),
              modifier = Modifier.clickable { viewModel.ungroupCompoundClip(sel.compoundGroupId) },
            )
          }
          TechnicalBadge(
            text = "${Formatters.formatDuration(TimelineEngine.effectiveDurationMs(sel))}",
            containerColor = Color(0xFF1E293B),
            contentColor = Color.White,
          )
        }
      }
    }

    HorizontalDivider(color = Color(0xFF1E293B))

    EditorToolRibbon(
      state = state,
      viewModel = viewModel,
      onSelectSheet = { activeSheet = it },
      onShowPasteAllDialog = { showPasteAllDialog = true },
    )
  }

  VideoEditorSheetsHost(
    activeSheet = activeSheet,
    state = state,
    viewModel = viewModel,
    onDismiss = { activeSheet = ActiveEditorSheet.NONE },
    onOpenAudioStudio = onOpenAudioStudio,
    onLaunchBundleExport = {
      bundleExporter.launch("${state.project.title.ifBlank { "project" }}.videhatak.zip")
    },
    onLaunchBundleImport = {
      bundleImporter.launch(arrayOf("application/zip", "application/json", "*/*"))
    },
    onPlayExportedVideo = onPlayExportedVideo,
  )

  VideoEditorDialogsHost(
    state = state,
    pendingAddTrack = pendingAddTrack,
    showMediaSourceDialog = showMediaSourceDialog,
    onDismissMediaDialog = { showMediaSourceDialog = false },
    onPickVideos = {
      videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    },
    showCompoundDialog = showCompoundDialog,
    onDismissCompoundDialog = { showCompoundDialog = false },
    showPasteAllDialog = showPasteAllDialog,
    onDismissPasteAllDialog = { showPasteAllDialog = false },
    viewModel = viewModel,
  )
}
