package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.MediaAsset
import com.example.domain.util.Formatters
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.CaptureStudioViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureStudioScreen(
  viewModel: CaptureStudioViewModel,
  initialTab: Int = 0,
  onPlayVideo: (uri: String, title: String) -> Unit,
  onSendVideoToEditor: (uri: String, title: String) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  var selectedTab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
  var libraryPickerPurpose by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(state.statusMessage) {
    val msg = state.statusMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    viewModel.clearStatusMessage()
  }

  val tabs = remember {
    listOf(
      "كاميرا المُلَقّن" to Icons.Default.RecordVoiceOver,
      "مسجل الشاشة" to Icons.Default.ScreenShare,
      "ردة الفعل واللوح" to Icons.Default.MovieCreation,
      "عزل الخلفية AI" to Icons.Default.AutoFixHigh,
    )
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets.safeDrawing,
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("استوديو التصوير والتسجيل", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
              "المُلَقّن • مسجل الشاشة • ردة الفعل • عزل الخلفية AI",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("capture_back_button")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
      )
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(modifier = Modifier.fillMaxSize().widthIn(max = 780.dp)) {
        PrimaryScrollableTabRow(
          selectedTabIndex = selectedTab,
          edgePadding = 12.dp,
          containerColor = MaterialTheme.colorScheme.surface,
        ) {
          tabs.forEachIndexed { idx, (label, icon) ->
            Tab(
              selected = selectedTab == idx,
              onClick = { selectedTab = idx },
              text = { Text(label, maxLines = 1) },
              icon = { Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp)) },
              modifier = Modifier.testTag("capture_tab_$idx"),
            )
          }
        }

        if (state.isBusy) {
          Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(state.progressMessage.ifBlank { "جاري التنفيذ..." }, style = MaterialTheme.typography.labelLarge)
                Text("${state.progressPercent}%", style = MaterialTheme.typography.labelLarge)
              }
              LinearProgressIndicator(progress = { state.progressPercent / 100f }, modifier = Modifier.fillMaxWidth())
            }
          }
        }

        if (state.recentOutputs.isNotEmpty()) {
          LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            items(state.recentOutputs, key = { it.outputUriString }) { item ->
              Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Icon(
                    if (item.mimeType.startsWith("video")) Icons.Default.Videocam else Icons.Default.FiberManualRecord,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                  )
                  Column(modifier = Modifier.width(120.dp)) {
                    Text(item.displayName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TechnicalBadge(text = Formatters.formatBytes(item.sizeBytes))
                  }
                  if (item.mimeType.startsWith("video")) {
                    IconButton(onClick = { onPlayVideo(item.outputUriString, item.displayName) }, modifier = Modifier.size(48.dp)) {
                      Icon(Icons.Default.PlayArrow, contentDescription = "تشغيل")
                    }
                    IconButton(onClick = { onSendVideoToEditor(item.outputUriString, item.displayName) }, modifier = Modifier.size(48.dp)) {
                      Icon(Icons.Default.Edit, contentDescription = "إرسال للمحرر", tint = MaterialTheme.colorScheme.primary)
                    }
                  }
                }
              }
            }
          }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
          when (selectedTab) {
            0 -> TeleprompterCameraTab(viewModel = viewModel, state = state, onSendVideoToEditor = onSendVideoToEditor)
            1 -> ScreenRecorderTab(viewModel = viewModel, state = state, onPlayVideo = onPlayVideo, onSendVideoToEditor = onSendVideoToEditor)
            2 ->
              ReactionAndSlateTab(
                viewModel = viewModel,
                state = state,
                onPickLibraryReactionVideo = { libraryPickerPurpose = "REACTION" },
              )
            3 ->
              SelfieSegmentationTab(
                viewModel = viewModel,
                state = state,
                onPickLibraryVideo = { libraryPickerPurpose = "SELFIE_VIDEO" },
              )
          }
        }
      }
    }
  }

  libraryPickerPurpose?.let { purpose ->
    CaptureLibraryPickerDialog(
      media = state.libraryMedia,
      onDismiss = { libraryPickerPurpose = null },
      onPick = { asset ->
        if (purpose == "REACTION") {
          viewModel.setReactionSource(asset.uriString, asset.displayName)
        } else if (purpose == "SELFIE_VIDEO") {
          viewModel.setSelfieMediaSource(asset.uriString, asset.displayName, isVideo = true)
        }
        libraryPickerPurpose = null
      },
    )
  }
}

@Composable
private fun CaptureLibraryPickerDialog(
  media: List<MediaAsset>,
  onDismiss: () -> Unit,
  onPick: (MediaAsset) -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("اختر فيديو من المكتبة") },
    text = {
      if (media.isEmpty()) {
        Text("لا توجد فيديوهات مفهرسة في المعرض الذكي حالياً. يمكنك استخدام زر اختيار ملف من الهاتف.")
      } else {
        LazyColumn(modifier = Modifier.height(280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          items(media, key = { it.id }) { asset ->
            Card(
              modifier = Modifier.fillMaxWidth().clickable { onPick(asset) },
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            ) {
              Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(asset.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  Text(
                    "${asset.width}x${asset.height} • ${Formatters.formatDuration(asset.durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("إغلاق") }
    },
  )
}
