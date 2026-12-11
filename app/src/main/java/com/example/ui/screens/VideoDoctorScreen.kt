package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.GifBox
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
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
import com.example.domain.util.Formatters
import com.example.editor.automation.AutomationOutputStorage
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.VideoDoctorUiState
import com.example.ui.viewmodel.VideoDoctorViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoDoctorScreen(
  viewModel: VideoDoctorViewModel,
  initialTab: Int = 0,
  onPlayVideo: (String, String) -> Unit,
  onSendVideoToEditor: (String, String) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  var selectedTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 4)) }
  var showLibraryDialog by remember { mutableStateOf(false) }
  var pickingSecondaryCompare by remember { mutableStateOf(false) }

  LaunchedEffect(state.statusMessage) {
    val msg = state.statusMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    viewModel.clearStatusMessage()
  }

  val videoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        if (pickingSecondaryCompare) viewModel.selectCompareVideo(uri.toString())
        else viewModel.selectPrimaryVideo(uri.toString())
      }
    }

  val tabs =
    listOf(
      "الفحص والمنصات" to Icons.Default.HealthAndSafety,
      "المقارنة والنشر" to Icons.Default.Compare,
      "OCR والتقارير" to Icons.Default.DocumentScanner,
      "GIF والملصقات" to Icons.Default.GifBox,
      "المصغرات والخلفية" to Icons.Default.Smartphone,
    )

  Scaffold(
    modifier = modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets.safeDrawing,
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("طبيب الفيديو واستوديو الامتثال", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            Text("الفحص • المنصات • OCR • WebP/GIF • المصغرات • الخلفية", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("doctor_back_button")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      )
    },
  ) { innerPadding ->
    Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      if (state.isBusy || state.progressPercent > 0) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
            text = state.progressMessage.ifBlank { "جاري المعالجة..." },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
          LinearProgressIndicator(
            progress = { (state.progressPercent / 100f).coerceIn(0.05f, 1f) },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }

      ScrollableTabRow(
        selectedTabIndex = selectedTab,
        edgePadding = 12.dp,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ) {
        tabs.forEachIndexed { idx, (label, icon) ->
          Tab(
            selected = selectedTab == idx,
            onClick = { selectedTab = idx },
            text = { Text(label, maxLines = 1) },
            icon = { Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp)) },
            modifier = Modifier.testTag("doctor_tab_$idx"),
          )
        }
      }

      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
          modifier = Modifier.fillMaxSize().widthIn(max = 760.dp),
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          item {
            DoctorTargetVideoBanner(
              state = state,
              onPickPrimary = {
                pickingSecondaryCompare = false
                videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
              },
              onPickFromLibrary = {
                pickingSecondaryCompare = false
                showLibraryDialog = true
              },
              onPickCompare = {
                pickingSecondaryCompare = true
                videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
              },
            )
          }

          if (state.recentOutputs.isNotEmpty()) {
            item {
              DoctorRecentOutputsStrip(
                outputs = state.recentOutputs,
                onPlay = onPlayVideo,
                onSendToEditor = onSendVideoToEditor,
              )
            }
          }

          when (selectedTab) {
            0 -> item {
              VideoDoctorHealthAndComplianceTab(
                state = state,
                onSelectPlatform = viewModel::selectPlatform,
                onToggleSafeZone = viewModel::toggleSafeZoneOverlay,
                onRepairContainer = viewModel::repairContainerNow,
                onAutoFixPlatform = viewModel::autoFixPlatformCompliance,
                onStripMetadata = viewModel::stripMetadataNow,
              )
            }
            1 -> item {
              VideoDoctorCompareSyncPublishTab(
                state = state,
                syncVideoPlayer = viewModel.obtainSyncVideoPlayer(),
                onPickCompareVideo = {
                  pickingSecondaryCompare = true
                  videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                },
                onRunDiff = viewModel::runVisualDiffNow,
                onSelectSplitStyle = viewModel::setSplitComparisonStyle,
                onExportBeforeAfter = viewModel::exportBeforeAfterSplitVideo,
                onSetSyncOffset = viewModel::setAudioSyncOffsetMs,
                onToggleSyncPreview = viewModel::toggleLiveAudioSyncPreview,
                onApplySyncLossless = viewModel::applyAudioSyncOffsetLossless,
                onUpdatePublishFields = viewModel::updatePublishKitFields,
                onGeneratePublishKit = viewModel::generateSocialPublishKit,
              )
            }
            2 -> item {
              VideoDoctorOcrAndReportsTab(
                state = state,
                onUpdateTimestamp = viewModel::updateInspectTimestamp,
                onRunOcr = viewModel::runFrameOcrNow,
                onCopyOcr = viewModel::copyTextToClipboard,
                onIntervalChange = viewModel::setFrameIntervalSec,
                onExportFrames = viewModel::exportSequentialFramesNow,
                onContactGridChange = viewModel::setContactGrid,
                onExportContactSheet = viewModel::exportContactSheetNow,
                onExportSpriteSheet = viewModel::exportSpriteSheetNow,
                onExportPdf = viewModel::exportPdfSummaryNow,
                onExportHtml5 = viewModel::exportHtml5AlbumNow,
              )
            }
            3 -> item {
              VideoDoctorGifAndStickerTab(
                state = state,
                onUpdateGif = viewModel::updateGifConfig,
                onExportGif = viewModel::exportAdvancedGifNow,
                onUpdateSticker = viewModel::updateStickerConfig,
                onExportSticker = viewModel::exportWebpStickerNow,
              )
            }
            4 -> item {
              VideoDoctorThumbMockupWallpaperTab(
                state = state,
                onUpdateThumb = viewModel::updateThumbConfig,
                onPickBestSmile = viewModel::pickBestSmilingFrameForThumbnail,
                onExportThumb = viewModel::exportThumbnail16x9Now,
                onPickSecondVideo = {
                  pickingSecondaryCompare = true
                  videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                },
                onUpdateSplitScreen = viewModel::updateSplitScreenConfig,
                onExportSplitScreen = viewModel::exportSplitScreenNow,
                onUpdateMockup = viewModel::updateDeviceMockupConfig,
                onExportMockup = viewModel::exportDeviceMockupNow,
                onApplyWallpaper = viewModel::applyVideoAsLiveWallpaper,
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
      title = { Text("اختر فيديو من مكتبة فيديوهاتك") },
      text = {
        if (state.libraryMedia.isEmpty()) {
          Text("المكتبة فارغة — استورد فيديو من الهاتف أولاً.")
        } else {
          LazyColumn(modifier = Modifier.height(280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.libraryMedia, key = { it.id }) { asset ->
              Card(
                modifier = Modifier.fillMaxWidth().clickable {
                  viewModel.selectPrimaryVideo(asset.uriString)
                  showLibraryDialog = false
                },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              ) {
                Column(modifier = Modifier.padding(10.dp)) {
                  Text(asset.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  LtrTechnicalText(
                    text = "${asset.resolutionLabel} • ${AutomationOutputStorage.formatClock(asset.durationMs)} • ${Formatters.formatBytes(asset.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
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

@Composable
private fun DoctorTargetVideoBanner(
  state: VideoDoctorUiState,
  onPickPrimary: () -> Unit,
  onPickFromLibrary: () -> Unit,
  onPickCompare: () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("الفيديو قيد الفحص والإنتاج", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
      val h = state.healthReport
      if (h != null) {
        Text(h.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        LtrTechnicalText(
          text = "${h.effectiveWidth}x${h.effectiveHeight} • ${h.fps.toInt()}fps • ${h.videoCodecMime} • ${Formatters.formatBytes(h.sizeBytes)}",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
      } else {
        Text("اختر فيديو من الهاتف أو المكتبة لبدء الفحص والامتثال والـ OCR والملصقات", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = onPickPrimary, modifier = Modifier.weight(1f).testTag("doctor_pick_video")) {
          Icon(Icons.Default.VideoFile, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("من الهاتف")
        }
        OutlinedButton(onClick = onPickFromLibrary, modifier = Modifier.weight(1f).testTag("doctor_pick_library")) {
          Text("من المكتبة")
        }
        OutlinedButton(onClick = onPickCompare, modifier = Modifier.weight(1f).testTag("doctor_pick_compare")) {
          Icon(Icons.Default.LibraryAdd, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text(if (state.compareDisplayName.isBlank()) "فيديو ب" else "تغيير ب")
        }
      }
      if (state.compareDisplayName.isNotBlank()) {
        TechnicalBadge(text = "الفيديو ب للمقارنة/الشاشة المقسمة: ${state.compareDisplayName}")
      }
    }
  }
}

@Composable
private fun DoctorRecentOutputsStrip(
  outputs: List<com.example.editor.automation.PersistedAutomationOutput>,
  onPlay: (String, String) -> Unit,
  onSendToEditor: (String, String) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("المخرجات الحديثة (${outputs.size})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      items(outputs, key = { it.outputUriString + it.displayName }) { out ->
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
          modifier = Modifier.width(235.dp),
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(out.displayName, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            LtrTechnicalText("${Formatters.formatBytes(out.sizeBytes)} • ${out.mimeType}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (out.mimeType.startsWith("video/")) {
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { onPlay(out.outputUriString, out.displayName) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) {
                  Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                  Text("تشغيل", maxLines = 1)
                }
                OutlinedButton(onClick = { onSendToEditor(out.outputUriString, out.displayName) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) {
                  Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(15.dp))
                  Text("تعديل", maxLines = 1)
                }
              }
            }
          }
        }
      }
    }
  }
}
