package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FaceRetouchingNatural
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.util.Formatters
import com.example.editor.EditMode
import com.example.editor.TimelineEngine
import com.example.editor.TrackType
import com.example.security.ExportSafetyLevel
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.VideoEditorViewModel

private enum class ActiveEditorSheet {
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
    // 1. Top Studio Header Bar
    Row(
      modifier = Modifier.fillMaxWidth().background(Color(0xFF111827)).padding(horizontal = 6.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("editor_back_btn")) {
          Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = Color.White)
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = state.project.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "${state.project.clips.size} مقاطع · ${state.project.guideOverlay.labelAr}",
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF94A3B8),
            maxLines = 1,
          )
        }
      }

      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        IconButton(
          onClick = viewModel::undo,
          enabled = state.canUndo,
          modifier = Modifier.size(48.dp).testTag("editor_undo_btn"),
        ) {
          Icon(
            Icons.AutoMirrored.Filled.Undo,
            contentDescription = "تراجع",
            tint = if (state.canUndo) Color.White else Color(0xFF64748B),
            modifier = Modifier.size(20.dp),
          )
        }
        IconButton(
          onClick = viewModel::redo,
          enabled = state.canRedo,
          modifier = Modifier.size(48.dp).testTag("editor_redo_btn"),
        ) {
          Icon(
            Icons.AutoMirrored.Filled.Redo,
            contentDescription = "إعادة",
            tint = if (state.canRedo) Color.White else Color(0xFF64748B),
            modifier = Modifier.size(20.dp),
          )
        }
        Button(
          onClick = { activeSheet = ActiveEditorSheet.TEMPLATES_EXPORT },
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
          modifier = Modifier.testTag("editor_export_sheet_btn"),
        ) {
          Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("تصدير", style = MaterialTheme.typography.labelMedium)
        }
      }
    }

    // 2. Mode & Quick Controls Strip (Ripple/Overwrite, Safe Zone Grid, Copy/Paste, Compound)
    LazyRow(
      modifier = Modifier.fillMaxWidth().background(Color(0xFF0D131F)).padding(horizontal = 10.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      item {
        Surface(
          color =
            if (state.project.editMode == EditMode.RIPPLE) Color(0xFF3A2D10)
            else Color(0xFF1E293B),
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, Color(0xFFE5B95C).copy(alpha = 0.5f)),
          modifier = Modifier.clickable(onClick = viewModel::toggleEditMode).testTag("editor_edit_mode_chip"),
        ) {
          Text(
            text = state.project.editMode.labelAr,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = Color(0xFFE5B95C),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          )
        }
      }
      item {
        Surface(
          color = Color(0xFF172033),
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.clickable(onClick = viewModel::cycleGuideOverlay).testTag("editor_guide_chip"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(Icons.Default.GridOn, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(14.dp))
            Text(state.project.guideOverlay.labelAr, style = MaterialTheme.typography.labelSmall, color = Color.White)
          }
        }
      }
      item {
        Surface(
          color = if (state.showScopes) Color(0xFF0E344A) else Color(0xFF172033),
          shape = RoundedCornerShape(10.dp),
          border = if (state.showScopes) BorderStroke(1.dp, Color(0xFF38BDF8)) else null,
          modifier = Modifier.clickable(onClick = viewModel::toggleScopes).testTag("editor_scopes_chip"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(Icons.Default.BarChart, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(14.dp))
            Text("Scopes", style = MaterialTheme.typography.labelSmall, color = Color.White)
          }
        }
      }
      item {
        Surface(
          color = if (state.project.broadcastZebraWarning) Color(0xFF5A1622) else Color(0xFF172033),
          shape = RoundedCornerShape(10.dp),
          border = if (state.project.broadcastZebraWarning) BorderStroke(1.dp, Color(0xFFFB7185)) else null,
          modifier = Modifier.clickable(onClick = viewModel::toggleBroadcastZebra).testTag("editor_zebra_chip"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFFB7185), modifier = Modifier.size(14.dp))
            Text("Zebra", style = MaterialTheme.typography.labelSmall, color = Color.White)
          }
        }
      }
      item {
        Surface(
          color = if (state.splitCompareEnabled) Color(0xFF3A2D10) else Color(0xFF172033),
          shape = RoundedCornerShape(10.dp),
          border = if (state.splitCompareEnabled) BorderStroke(1.dp, Color(0xFFE5B95C)) else null,
          modifier = Modifier.clickable(onClick = viewModel::toggleSplitCompare).testTag("editor_compare_chip"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(Icons.Default.Compare, contentDescription = null, tint = Color(0xFFE5B95C), modifier = Modifier.size(14.dp))
            Text("قبل/بعد", style = MaterialTheme.typography.labelSmall, color = Color.White)
          }
        }
      }
      item {
        Surface(
          color = Color(0xFF172033),
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.clickable { openAddMediaDialog(TrackType.MAIN_VIDEO) },
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(14.dp))
            Text("إضافة فيديو", style = MaterialTheme.typography.labelSmall, color = Color.White)
          }
        }
      }
      item {
        Surface(
          color = if (state.drawingMode) Color(0xFF3A2D10) else Color(0xFF172033),
          shape = RoundedCornerShape(10.dp),
          border = if (state.drawingMode) BorderStroke(1.dp, Color(0xFFE5B95C)) else null,
          modifier = Modifier.clickable { viewModel.toggleDrawingMode() }.testTag("editor_draw_chip"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(Icons.Default.Brush, contentDescription = null, tint = Color(0xFFE5B95C), modifier = Modifier.size(14.dp))
            Text("رسم حر", style = MaterialTheme.typography.labelSmall, color = Color.White)
          }
        }
      }
      if (state.compoundSelectionIds.size >= 2) {
        item {
          Surface(
            color = Color(0xFF0A3829),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.clickable { showCompoundDialog = true },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(Icons.Default.Layers, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(14.dp))
              Text("دمج كمقطع مركب (${state.compoundSelectionIds.size})", style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
          }
        }
      }
    }

    // 3. Live Video Preview Viewport + Guides + Eyedropper & Split Compare + Interactive Freehand Drawing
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

    // 4. Multi-Track Pinch-to-Zoom Timeline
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

    // Selected Clip Quick Info & Compound Tip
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

    // 5. Bottom Editor Tool Ribbon
    LazyRow(
      modifier = Modifier.fillMaxWidth().background(Color(0xFF0D131F)).padding(horizontal = 10.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      item {
        EditorToolButton("الرؤية والتتبع", Icons.Default.FaceRetouchingNatural, Color(0xFF34D399)) {
          if (state.selectedClip != null) activeSheet = ActiveEditorSheet.VISION_MOTION
        }
      }
      item {
        EditorToolButton("نصوص وقوالب", Icons.Default.Title, Color(0xFFE5B95C)) {
          activeSheet = ActiveEditorSheet.TEXT_GRAPHICS
        }
      }
      item {
        EditorToolButton("ترجمة ومزامنة", Icons.Default.Subtitles, Color(0xFF38BDF8)) {
          activeSheet = ActiveEditorSheet.SUBTITLES_SYNC
        }
      }
      item {
        EditorToolButton("صوت وتعليق", Icons.Default.GraphicEq, Color(0xFFE5B95C)) {
          activeSheet = ActiveEditorSheet.AUDIO_VOICEOVER
        }
      }
      item {
        EditorToolButton("مختبر الألوان", Icons.Default.Palette, Color(0xFFE5B95C)) {
          if (state.selectedClip != null) activeSheet = ActiveEditorSheet.COLOR_LAB
        }
      }
      item {
        EditorToolButton("الـ Shaders", Icons.Default.AutoAwesome, Color(0xFF38BDF8)) {
          if (state.selectedClip != null) activeSheet = ActiveEditorSheet.SHADERS_FX
        }
      }
      item {
        EditorToolButton("المفاتيح والكروما", Icons.Default.Animation, Color(0xFF34D399)) {
          if (state.selectedClip != null) activeSheet = ActiveEditorSheet.KEYFRAMES_MASKS
        }
      }
      item {
        EditorToolButton("خلفيات 3-2-1", Icons.Default.Layers, Color(0xFFE5B95C)) {
          activeSheet = ActiveEditorSheet.PROCEDURAL_BG
        }
      }
      item {
        EditorToolButton("تقسيم", Icons.Default.ContentCut, Color(0xFFE5B95C)) {
          viewModel.splitAtPlayhead()
        }
      }
      item {
        EditorToolButton("قص وإيقاع", Icons.Default.Tune, Color(0xFF38BDF8)) {
          if (state.selectedClip != null) activeSheet = ActiveEditorSheet.TRIM_BEAT
        }
      }
      item {
        EditorToolButton("السرعة والعكس", Icons.Default.Speed, Color(0xFF34D399)) {
          if (state.selectedClip != null) activeSheet = ActiveEditorSheet.SPEED_MOTION
        }
      }
      item {
        EditorToolButton("الأبعاد والتثبيت", Icons.Default.Crop, Color(0xFFE5B95C)) {
          if (state.selectedClip != null) activeSheet = ActiveEditorSheet.FRAMING_EIS
        }
      }
      item {
        EditorToolButton("تجميد لقطة", Icons.Default.CameraAlt, Color(0xFF38BDF8)) {
          viewModel.insertFreezeFrameAtPlayhead()
        }
      }
      item {
        EditorToolButton("قص تلقائي", Icons.Default.AutoFixHigh, Color(0xFF34D399)) {
          viewModel.runAutoBeatCut()
        }
      }
      item {
        EditorToolButton("نسخ الخصائص", Icons.Default.ContentCopy, Color(0xFFCBD5E1)) {
          viewModel.copySelectedAttributes()
        }
      }
      if (state.hasCopiedAttributes) {
        item {
          EditorToolButton("لصق الخصائص", Icons.Default.ContentPaste, Color(0xFFE5B95C)) {
            showPasteAllDialog = true
          }
        }
      }
      item {
        EditorToolButton("تقديم الترتيب", Icons.Default.SwapHoriz, Color(0xFFCBD5E1)) {
          viewModel.reorderSelectedClip(moveEarlier = true)
        }
      }
      item {
        EditorToolButton("حذف المقطع", Icons.Default.DeleteOutline, Color(0xFFFB7185)) {
          viewModel.deleteSelectedClip()
        }
      }
    }
  }

  // Sheets
  val activeClip = state.selectedClip
  when (activeSheet) {
    ActiveEditorSheet.VISION_MOTION -> {
      if (activeClip != null) {
        EditorVisionAndMotionSheet(
          project = state.project,
          clip = activeClip,
          isAnalyzing = state.isAnalyzing,
          smilingCandidates = state.smilingFrameCandidates,
          onScanFacesAndBlur = viewModel::scanFacesAndToggleBlur,
          onToggleFaceBlur = viewModel::toggleFaceBlurEnabled,
          onToggleFaceExclusion = viewModel::toggleFaceExclusion,
          onScanObjects = viewModel::scanAndTrackObjects,
          onUpdateObjectBinding = viewModel::updateTrackedObjectBinding,
          onEnableAutoReframe = viewModel::enableSmartAutoReframe916,
          onDisableAutoReframe = viewModel::disableSmartAutoReframe,
          onFindBestSmilingFrames = viewModel::findBestSmilingFrames,
          onInsertSmilingFreezeFrame = viewModel::insertSmilingCandidateAsFreezeFrame,
          onAddManualBlur = viewModel::addManualBlurAtPlayhead,
          onAddManualBlurKeyframe = viewModel::addManualBlurKeyframe,
          onRemoveManualBlur = viewModel::removeManualBlurRegion,
          onDismiss = { activeSheet = ActiveEditorSheet.NONE },
        )
      }
    }
    ActiveEditorSheet.TEXT_GRAPHICS -> {
      EditorTextAndGraphicsSheet(
        project = state.project,
        playheadMs = state.playheadMs,
        activeBrushStyle = state.activeBrushStyle,
        activeDrawingColorArgb = state.activeDrawingColorArgb,
        onAddTextLayer = viewModel::addTextLayer,
        onRemoveTextLayer = viewModel::removeTextLayer,
        onAddMotionTemplate = viewModel::addMotionTemplate,
        onRemoveMotionTemplate = viewModel::removeMotionTemplate,
        onStartInteractiveDraw = { style, color -> viewModel.toggleDrawingMode(style, color) },
        onRemovePathDrawing = viewModel::removePathDrawing,
        onUpdateQrOverlay = viewModel::updateQrOverlay,
        onUpdateTimecode = viewModel::updateTimecodeStamp,
        onUpdateWatermark = viewModel::updateWatermark,
        onDismiss = { activeSheet = ActiveEditorSheet.NONE },
      )
    }
    ActiveEditorSheet.SUBTITLES_SYNC -> {
      EditorSubtitlesAndSyncSheet(
        project = state.project,
        playheadMs = state.playheadMs,
        isAnalyzing = state.isAnalyzing,
        lastSyncResult = state.lastAudioSyncResult,
        youtubeChaptersText = state.youtubeChaptersText,
        onImportSrt = viewModel::importSrtFromUri,
        onExportSrt = viewModel::exportSrtToUri,
        onAddSubtitleAtPlayhead = { txt -> viewModel.addSubtitleCueAtPlayhead(txt) },
        onUpdateSubtitleCue = viewModel::updateSubtitleCue,
        onDeleteSubtitleCue = viewModel::deleteSubtitleCue,
        onAutoBreakLines = viewModel::autoBreakSubtitleLines,
        onFixOverlaps = viewModel::fixSubtitleOverlaps,
        onUpdateSubtitleStyle = viewModel::updateSubtitleStyle,
        onSynchronizeClipAudio = viewModel::synchronizeSecondaryClipAudio,
        onAddChapterAtPlayhead = viewModel::addChapterAtPlayhead,
        onRemoveChapter = viewModel::removeChapter,
        onToggleChapterBar = viewModel::toggleChapterProgressBar,
        onDismiss = { activeSheet = ActiveEditorSheet.NONE },
      )
    }
    ActiveEditorSheet.TRIM_BEAT -> {
      if (activeClip != null) {
        TrimAndBeatSheet(
          clip = activeClip,
          beatGrid = state.project.beatGrid,
          onTrimApply = viewModel::trimSelectedClip,
          onMiddleCut = viewModel::middleCutSelectedClip,
          onUpdateBeatGrid = viewModel::setBeatGrid,
          onRunAutoBeatCut = viewModel::runAutoBeatCut,
          onInsertFreezeFrame = viewModel::insertFreezeFrameAtPlayhead,
          onDismiss = { activeSheet = ActiveEditorSheet.NONE },
        )
      }
    }
    ActiveEditorSheet.SPEED_MOTION -> {
      if (activeClip != null) {
        SpeedAndMotionSheet(
          clip = activeClip,
          onUpdateAttributes = viewModel::updateSelectedClipAttributes,
          onDismiss = { activeSheet = ActiveEditorSheet.NONE },
        )
      }
    }
    ActiveEditorSheet.FRAMING_EIS -> {
      if (activeClip != null) {
        FramingAndStabilizeSheet(
          project = state.project,
          clip = activeClip,
          isAnalyzing = state.isAnalyzing,
          onSetAspectRatio = { ratio -> viewModel.updateProjectOutputSettings(aspectRatio = ratio) },
          onUpdateAttributes = viewModel::updateSelectedClipAttributes,
          onToggleEis = viewModel::toggleEisStabilization,
          onAnalyzeScenesAndBars = viewModel::analyzeSceneCutsAndAutoTrimBlackBars,
          onSplitAtDetectedScenes = viewModel::splitAtDetectedSceneCuts,
          onDismiss = { activeSheet = ActiveEditorSheet.NONE },
        )
      }
    }
    ActiveEditorSheet.COLOR_LAB -> {
      if (activeClip != null) {
        ColorLabSheet(
          clip = activeClip,
          splitCompareEnabled = state.splitCompareEnabled,
          splitCompareX = state.splitCompareX,
          broadcastZebra = state.project.broadcastZebraWarning,
          onToggleSplitCompare = viewModel::toggleSplitCompare,
          onSplitCompareXChange = viewModel::updateSplitCompareX,
          onToggleZebra = viewModel::toggleBroadcastZebra,
          onEnterEyedropper = viewModel::toggleEyedropperMode,
          onPickReferenceImage = viewModel::applyReinhardColorMatchFromUri,
          onImportCubeLut = viewModel::importCubeLutFromUri,
          onUpdateAttributes = viewModel::updateSelectedClipAttributes,
          onDismiss = { activeSheet = ActiveEditorSheet.NONE },
        )
      }
    }
    ActiveEditorSheet.SHADERS_FX -> {
      if (activeClip != null) {
        ShadersFxSheet(
          clip = activeClip,
          onUpdateAttributes = viewModel::updateSelectedClipAttributes,
          onDismiss = { activeSheet = ActiveEditorSheet.NONE },
        )
      }
    }
    ActiveEditorSheet.KEYFRAMES_MASKS -> {
      if (activeClip != null) {
        KeyframesMasksAndChromaSheet(
          clip = activeClip,
          onAddKeyframe = viewModel::addTransformKeyframeAtPlayhead,
          onRemoveKeyframe = viewModel::removeTransformKeyframe,
          onUpdateAttributes = viewModel::updateSelectedClipAttributes,
          onDismiss = { activeSheet = ActiveEditorSheet.NONE },
        )
      }
    }
    ActiveEditorSheet.PROCEDURAL_BG -> {
      ProceduralBackgroundsSheet(
        isGenerating = state.isAnalyzing,
        onAddBackgroundClip = viewModel::addProceduralBackgroundClip,
        onDismiss = { activeSheet = ActiveEditorSheet.NONE },
      )
    }
    ActiveEditorSheet.AUDIO_VOICEOVER -> {
      EditorAudioAndVoiceoverSheet(
        playheadMs = state.playheadMs,
        isRecordingVoiceover = state.isRecordingVoiceover,
        voiceoverMeterDb = state.voiceoverMeterDb,
        voiceoverElapsedMs = state.voiceoverElapsedMs,
        isAnalyzing = state.isAnalyzing,
        onToggleSyncedVoiceover = viewModel::toggleSyncedVoiceoverRecording,
        onInsertSfx = viewModel::insertBuiltInSfxToTimeline,
        onInsertSoundscape = viewModel::insertProceduralSoundscapeToTimeline,
        onSynthesizeTts = viewModel::synthesizeTtsToTimeline,
        onMasterAudio = viewModel::applyTimelineAudioMastering,
        onOpenFullAudioStudio = {
          activeSheet = ActiveEditorSheet.NONE
          onOpenAudioStudio()
        },
        onDismiss = { activeSheet = ActiveEditorSheet.NONE },
      )
    }
    ActiveEditorSheet.TEMPLATES_EXPORT -> {
      TemplatesAndExportSheet(
        state = state,
        onUpdateOutput = { fps, h, hdr, proxy, exp4k, lossless, title ->
          viewModel.updateProjectOutputSettings(
            targetFps = fps,
            targetHeightPx = h,
            hdrToSdr = hdr,
            useProxyPreview = proxy,
            exportOriginal4K = exp4k,
            losslessFastTrim = lossless,
            title = title,
          )
        },
        onSaveTemplate = viewModel::savePersonalTemplate,
        onApplyTemplate = viewModel::applyPersonalTemplate,
        onDeleteTemplate = viewModel::deletePersonalTemplate,
        onExportBundleZip = {
          bundleExporter.launch("${state.project.title.ifBlank { "project" }}.videhatak.zip")
        },
        onImportBundleZip = {
          bundleImporter.launch(arrayOf("application/zip", "application/json", "*/*"))
        },
        onStartExport = { viewModel.exportProjectVideo() },
        onPlayExportedVideo = { uri, title ->
          activeSheet = ActiveEditorSheet.NONE
          onPlayExportedVideo(uri, title)
        },
        onDismiss = { activeSheet = ActiveEditorSheet.NONE },
      )
    }
    ActiveEditorSheet.NONE -> Unit
  }

  // Add Media Dialog (From Smart Library or System Photo Picker)
  if (showMediaSourceDialog) {
    AlertDialog(
      onDismissRequest = { showMediaSourceDialog = false },
      title = { Text("إضافة مقطع إلى ${pendingAddTrack.labelAr}") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Button(
            onClick = {
              showMediaSourceDialog = false
              videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("اختيار من الهاتف (Photo Picker)")
          }
          if (state.libraryMedia.isNotEmpty()) {
            Text("أو اختر من مكتبة فيديوهاتك:", style = MaterialTheme.typography.labelLarge)
            LazyColumn(modifier = Modifier.height(220.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              items(state.libraryMedia.take(20), key = { it.id }) { asset ->
                Card(
                  colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                  modifier = Modifier.fillMaxWidth().clickable {
                    viewModel.addMediaAsset(asset, pendingAddTrack)
                    showMediaSourceDialog = false
                  },
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(asset.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TechnicalBadge(text = "${asset.resolutionLabel} · ${Formatters.formatDuration(asset.durationMs)}")
                  }
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showMediaSourceDialog = false }) { Text("إغلاق") }
      },
    )
  }

  if (showCompoundDialog) {
    var compTitle by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showCompoundDialog = false },
      title = { Text("إنشاء مقطع مركب (Compound Clip)") },
      text = {
        OutlinedTextField(
          value = compTitle,
          onValueChange = { compTitle = it },
          label = { Text("اسم المقطع المركب") },
          placeholder = { Text("مثال: مقدمة الشرح") },
          singleLine = true,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            viewModel.groupSelectedCompoundClip(compTitle)
            showCompoundDialog = false
          }
        ) { Text("تجميع") }
      },
      dismissButton = {
        TextButton(onClick = { showCompoundDialog = false }) { Text("إلغاء") }
      },
    )
  }

  if (showPasteAllDialog) {
    AlertDialog(
      onDismissRequest = { showPasteAllDialog = false },
      title = { Text("لصق الخصائص المنسوخة") },
      text = { Text("هل تريد تطبيق السرعة والأبعاد والتدوير والتثبيت على المقطع المحدد أم على كل مقاطع المشروع؟") },
      confirmButton = {
        Button(
          onClick = {
            viewModel.pasteAttributesToSelected(applyToAll = true)
            showPasteAllDialog = false
          }
        ) { Text("لصق على الكل") }
      },
      dismissButton = {
        Row {
          OutlinedButton(
            onClick = {
              viewModel.pasteAttributesToSelected(applyToAll = false)
              showPasteAllDialog = false
            }
          ) { Text("المحدد فقط") }
          TextButton(onClick = { showPasteAllDialog = false }) { Text("إلغاء") }
        }
      },
    )
  }

  state.exportGuardDecision?.let { guard ->
    val isBlocked = guard.level == ExportSafetyLevel.BLOCKED_REQUIRES_CHARGING
    AlertDialog(
      onDismissRequest = viewModel::dismissExportGuard,
      title = { Text(guard.headlineAr) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(guard.detailAr, style = MaterialTheme.typography.bodyMedium)
          Text(
            text =
              "البطارية: ${guard.snapshot.batteryPercent}% · الحالة: ${
                if (guard.snapshot.isCharging) "قيد الشحن" else "غير متصل بالشاحن"
              } · الحرارة: ${guard.snapshot.thermalStatusLabelAr}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      },
      confirmButton = {
        if (!isBlocked) {
          Button(
            onClick = viewModel::confirmExportDespiteGuard,
            modifier = Modifier.testTag("export_guard_continue_btn"),
          ) {
            Text("متابعة التصدير رغم التحذير")
          }
        } else {
          Button(
            onClick = viewModel::dismissExportGuard,
            modifier = Modifier.testTag("export_guard_ok_btn"),
          ) {
            Text("حسناً")
          }
        }
      },
      dismissButton = {
        if (!isBlocked) {
          TextButton(onClick = viewModel::dismissExportGuard) { Text("إلغاء") }
        }
      },
    )
  }
}

@Composable
private fun EditorToolButton(
  label: String,
  icon: ImageVector,
  tint: Color,
  onClick: () -> Unit,
) {
  Surface(
    color = Color(0xFF172033),
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(1.dp, Color(0xFF2B3954)),
    modifier = Modifier.clickable(onClick = onClick),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
      Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
    }
  }
}
