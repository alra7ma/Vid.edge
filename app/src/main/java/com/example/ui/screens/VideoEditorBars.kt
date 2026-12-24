package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.editor.EditMode
import com.example.editor.TrackType
import com.example.ui.viewmodel.VideoEditorUiState
import com.example.ui.viewmodel.VideoEditorViewModel

@Composable
internal fun EditorTopHeaderBar(
  state: VideoEditorUiState,
  onBack: () -> Unit,
  onUndo: () -> Unit,
  onRedo: () -> Unit,
  onOpenExport: () -> Unit,
) {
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
        onClick = onUndo,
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
        onClick = onRedo,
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
        onClick = onOpenExport,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = Modifier.testTag("editor_export_sheet_btn"),
      ) {
        Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("تصدير", style = MaterialTheme.typography.labelMedium)
      }
    }
  }
}

@Composable
internal fun EditorQuickControlsStrip(
  state: VideoEditorUiState,
  viewModel: VideoEditorViewModel,
  onOpenAddMedia: (TrackType) -> Unit,
  onShowCompoundDialog: () -> Unit,
) {
  LazyRow(
    modifier = Modifier.fillMaxWidth().background(Color(0xFF0D131F)).padding(horizontal = 10.dp, vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    item {
      Surface(
        color = if (state.project.editMode == EditMode.RIPPLE) Color(0xFF3A2D10) else Color(0xFF1E293B),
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
        modifier = Modifier.clickable { onOpenAddMedia(TrackType.MAIN_VIDEO) },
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
          modifier = Modifier.clickable(onClick = onShowCompoundDialog),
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
}

@Composable
internal fun EditorToolRibbon(
  state: VideoEditorUiState,
  viewModel: VideoEditorViewModel,
  onSelectSheet: (ActiveEditorSheet) -> Unit,
  onShowPasteAllDialog: () -> Unit,
) {
  LazyRow(
    modifier = Modifier.fillMaxWidth().background(Color(0xFF0D131F)).padding(horizontal = 10.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    item {
      EditorToolButton("الرؤية والتتبع", Icons.Default.FaceRetouchingNatural, Color(0xFF34D399)) {
        if (state.selectedClip != null) onSelectSheet(ActiveEditorSheet.VISION_MOTION)
      }
    }
    item {
      EditorToolButton("نصوص وقوالب", Icons.Default.Title, Color(0xFFE5B95C)) {
        onSelectSheet(ActiveEditorSheet.TEXT_GRAPHICS)
      }
    }
    item {
      EditorToolButton("ترجمة ومزامنة", Icons.Default.Subtitles, Color(0xFF38BDF8)) {
        onSelectSheet(ActiveEditorSheet.SUBTITLES_SYNC)
      }
    }
    item {
      EditorToolButton("صوت وتعليق", Icons.Default.GraphicEq, Color(0xFFE5B95C)) {
        onSelectSheet(ActiveEditorSheet.AUDIO_VOICEOVER)
      }
    }
    item {
      EditorToolButton("مختبر الألوان", Icons.Default.Palette, Color(0xFFE5B95C)) {
        if (state.selectedClip != null) onSelectSheet(ActiveEditorSheet.COLOR_LAB)
      }
    }
    item {
      EditorToolButton("الـ Shaders", Icons.Default.AutoAwesome, Color(0xFF38BDF8)) {
        if (state.selectedClip != null) onSelectSheet(ActiveEditorSheet.SHADERS_FX)
      }
    }
    item {
      EditorToolButton("المفاتيح والكروما", Icons.Default.Animation, Color(0xFF34D399)) {
        if (state.selectedClip != null) onSelectSheet(ActiveEditorSheet.KEYFRAMES_MASKS)
      }
    }
    item {
      EditorToolButton("خلفيات 3-2-1", Icons.Default.Layers, Color(0xFFE5B95C)) {
        onSelectSheet(ActiveEditorSheet.PROCEDURAL_BG)
      }
    }
    item {
      EditorToolButton("تقسيم", Icons.Default.ContentCut, Color(0xFFE5B95C)) {
        viewModel.splitAtPlayhead()
      }
    }
    item {
      EditorToolButton("قص وإيقاع", Icons.Default.Tune, Color(0xFF38BDF8)) {
        if (state.selectedClip != null) onSelectSheet(ActiveEditorSheet.TRIM_BEAT)
      }
    }
    item {
      EditorToolButton("السرعة والعكس", Icons.Default.Speed, Color(0xFF34D399)) {
        if (state.selectedClip != null) onSelectSheet(ActiveEditorSheet.SPEED_MOTION)
      }
    }
    item {
      EditorToolButton("الأبعاد والتثبيت", Icons.Default.Crop, Color(0xFFE5B95C)) {
        if (state.selectedClip != null) onSelectSheet(ActiveEditorSheet.FRAMING_EIS)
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
          onShowPasteAllDialog()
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
