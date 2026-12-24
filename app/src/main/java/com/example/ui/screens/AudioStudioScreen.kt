package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.AudioStudioUiState
import com.example.ui.viewmodel.AudioStudioViewModel
import java.util.Locale

@Composable
fun AudioStudioScreen(
  viewModel: AudioStudioViewModel,
  onPlayVideo: (String, String) -> Unit,
  onSendAudioToEditor: (String, String) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  var selectedTab by remember { mutableIntStateOf(0) }
  var showLibraryDialog by remember { mutableStateOf(false) }

  val videoExtractPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) viewModel.loadMediaFromUri(uri)
    }
  val audioFilePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) viewModel.loadMediaFromUri(uri)
    }
  val mergeFilePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      uris.forEach { viewModel.addToMergeQueue(it) }
    }
  val secondaryMusicPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) viewModel.loadSecondaryMusicUri(uri)
    }
  val coverArtPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        viewModel.updateId3Metadata { it.copy(coverArtUri = uri.toString()) }
      }
    }

  val micPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) viewModel.toggleRecording()
    }

  val handleRecordClick: () -> Unit = {
    if (state.isRecording) {
      viewModel.toggleRecording()
    } else {
      val hasPerm =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
          PackageManager.PERMISSION_GRANTED
      if (hasPerm) viewModel.toggleRecording()
      else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
  }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(modifier = Modifier.fillMaxSize().widthIn(max = 760.dp)) {
      // Top Bar
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
          IconButton(onClick = onBack, modifier = Modifier.testTag("audio_studio_back_btn")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "استوديو هندسة الصوت والإنتاج",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = state.sourceTitle,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        if (state.canRestoreOriginal) {
          IconButton(onClick = viewModel::resetToOriginalAudio, modifier = Modifier.testTag("audio_reset_btn")) {
            Icon(Icons.Default.Restore, contentDescription = "استعادة الأصل")
          }
        }
      }

      if (state.isBusy) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
          Text(state.progressLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
          Spacer(Modifier.height(4.dp))
          LinearProgressIndicator(
            progress = { (state.progressPercent / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }

      state.statusMessage?.let { msg ->
        Surface(
          color = MaterialTheme.colorScheme.secondaryContainer,
          modifier = Modifier.fillMaxWidth().clickable(onClick = viewModel::clearStatusMessage),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(msg, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f), maxLines = 2)
            Text("إخفاء", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
          }
        }
      }

      // Live Spectrum + Energy Waveform + Source Picker Strip
      AudioSpectrumAndWaveformCard(
        state = state,
        onTogglePlay = viewModel::togglePlayPause,
        onSeek = viewModel::seekToMs,
        onExtractVideo = {
          videoExtractPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        },
        onPickAudioFile = { audioFilePicker.launch(arrayOf("audio/*", "video/*")) },
        onPickFromLibrary = { showLibraryDialog = true },
        onSendToEditor = {
          val exp = state.lastExportResult
          if (exp != null) {
            onSendAudioToEditor(exp.outputUriString, exp.displayName)
          }
        },
      )

      ScrollableTabRow(
        selectedTabIndex = selectedTab,
        edgePadding = 12.dp,
        containerColor = MaterialTheme.colorScheme.surface,
      ) {
        Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("المحول والقص") })
        Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("الـ DSP والماسترينج") })
        Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("المسجل والـ TTS وSFX") })
        Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("الموسيقى وAudiogram") })
      }

      HorizontalDivider()

      LazyColumn(
        modifier = Modifier.fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        when (selectedTab) {
          0 -> {
            item {
              AudioConvertAndCutTab(
                state = state,
                onSelectFormat = { viewModel.setExportConfig(format = it) },
                onSelectBitrate = { viewModel.setExportConfig(bitrateKbps = it) },
                onSelectSampleRate = { viewModel.setExportConfig(sampleRateHz = it) },
                onCutterRangeChange = viewModel::updateCutterRange,
                onApplyCut = viewModel::applyCutRange,
                onCutRingtone30s = viewModel::cutRingtone30s,
                onAddMergeFiles = { mergeFilePicker.launch(arrayOf("audio/*", "video/*")) },
                onAddCurrentToMerge = viewModel::addActiveBufferToMergeQueue,
                onRemoveMergeItem = viewModel::removeFromMergeQueue,
                onMerge200msCrossfade = viewModel::mergeQueueWithAutoCrossfade,
                onSilenceJumpCut = viewModel::applySilenceJumpCutNow,
                onUpdateId3 = viewModel::updateId3Metadata,
                onPickCoverArt = {
                  coverArtPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onExportAudio = viewModel::exportCurrentAudio,
                onSendExportToEditor = onSendAudioToEditor,
              )
            }
          }
          1 -> {
            item {
              AudioDspMasteringTab(
                state = state,
                onUpdateDsp = viewModel::updateDspConfig,
                onApplyChain = viewModel::applyFullDspChain,
                onOneTapPodcastMaster = viewModel::applyOneTapPodcastMaster,
                onPickSecondaryMusic = { secondaryMusicPicker.launch(arrayOf("audio/*", "video/*")) },
                onApplyAutoDucking = viewModel::applyAutoDuckingMix,
              )
            }
          }
          2 -> {
            item {
              AudioRecorderAndTtsTab(
                state = state,
                onToggleRecord = handleRecordClick,
                onToggleLiveHumClean = viewModel::setLiveCleanHumOnRecord,
                onUpdateTts = viewModel::updateTtsConfig,
                onSpeakTts = viewModel::speakTtsPreview,
                onSynthTtsToStudio = viewModel::synthesizeTtsToStudio,
                onGenerateSfx = viewModel::generateBuiltInSfx,
              )
            }
          }
          3 -> {
            item {
              AudioCreativeProductionTab(
                state = state,
                onUpdateParams = viewModel::updateCreativeParams,
                onExtendLoop = viewModel::extendCurrentLoop,
                onGenerateSoundscape = viewModel::generateProceduralSoundscape,
                onPickSecondaryMusic = { secondaryMusicPicker.launch(arrayOf("audio/*", "video/*")) },
                onMixBumper = viewModel::mixBumperOutroIntro,
                onUpdateAudiogram = viewModel::updateAudiogramConfig,
                onPickCoverArt = {
                  coverArtPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onExportAudiogram = viewModel::exportAudiogramVideo,
                onPlayAudiogram = { uri -> onPlayVideo(uri, state.audiogramStyle.title) },
              )
            }
          }
        }
      }
    }
  }

  if (showLibraryDialog) {
    AlertDialog(
      onDismissRequest = { showLibraryDialog = false },
      title = { Text("استخراج الصوت من مكتبة فيديوهاتك") },
      text = {
        if (state.libraryMedia.isEmpty()) {
          Text("لا توجد فيديوهات مفهرسة حالياً. يمكنك استيراد فيديو من الجهاز.")
        } else {
          LazyColumn(modifier = Modifier.height(260.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.libraryMedia.take(25), key = { it.id }) { asset ->
              Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth().clickable {
                  showLibraryDialog = false
                  viewModel.loadMediaFromUri(asset.uriString.toUri(), asset.displayName)
                },
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(10.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(asset.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                  TechnicalBadge(text = Formatters.formatDuration(asset.durationMs))
                }
              }
            }
          }
        }
      },
      confirmButton = { TextButton(onClick = { showLibraryDialog = false }) { Text("إغلاق") } },
    )
  }
}

