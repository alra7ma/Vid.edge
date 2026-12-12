package com.example.ui.screens

import android.net.Uri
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ShutterSpeed
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.documentfile.provider.DocumentFile
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.util.Formatters
import com.example.editor.automation.AutomationOutputStorage
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.AutomationStudioViewModel

@Composable
fun AutomationStudioScreen(
  viewModel: AutomationStudioViewModel,
  initialTab: Int = 0,
  onPlayVideo: (String, String) -> Unit,
  onSendVideoToEditor: (String, String) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  var selectedTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 5)) }
  var showLibraryVideoDialog by rememberSaveable { mutableStateOf(false) }

  LaunchedEffect(state.statusMessage) {
    // Message shown via inline banner & cleared on next action or tap
  }

  val slideshowPhotosPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(40)) { uris ->
      if (uris.isNotEmpty()) viewModel.addSlideshowImages(uris)
    }
  val slideshowAudioPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) viewModel.setSlideshowAudioAndAnalyzeBeats(uri)
    }
  val collagePhotosPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { uris ->
      if (uris.isNotEmpty()) viewModel.setCollageImages(uris)
    }
  val highlightFolderPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri != null) {
        val name = DocumentFile.fromTreeUri(context, uri)?.name ?: "مجلد الفيديوهات"
        viewModel.loadFolderForHighlightReel(uri, name)
      }
    }
  val highlightAudioPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) viewModel.updateHighlightConfig { it.copy(audioUriString = uri.toString()) }
    }
  val stopMotionImportPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(60)) { uris ->
      if (uris.isNotEmpty()) viewModel.addImportedFrames(uris)
    }
  val promoAudioPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) viewModel.updatePromoConfig { it.copy(audioUriString = uri.toString()) }
    }
  val targetVideoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) viewModel.selectTargetVideoUri(uri.toString())
    }
  val batchVideosPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(25)) { uris ->
      if (uris.isNotEmpty()) viewModel.addBatchTargetVideos(uris)
    }
  val introPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      viewModel.setIntroUri(uri)
    }
  val outroPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      viewModel.setOutroUri(uri)
    }
  val replaceAudioPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      viewModel.setReplacementAudioUri(uri)
    }

  val tabs = remember {
    listOf(
      "عرض الصور والشبكة" to Icons.Default.PhotoLibrary,
      "ملخص المجلد" to Icons.Default.FolderSpecial,
      "تايم لابس وستوب موشن" to Icons.Default.ShutterSpeed,
      "النص والبرومو والعداد" to Icons.Default.TextFields,
      "الضاغط الذكي" to Icons.Default.Compress,
      "التغليف والتقسيم الجماعي" to Icons.Default.Layers,
    )
  }

  Column(modifier = modifier.fillMaxSize()) {
    Surface(
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 2.dp,
    ) {
      Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("automation_back_button")) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
            }
            Column {
              Text(
                text = "استوديو الأتمتة والضغط",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
              )
              Text(
                text = "صناعة المحتوى الآلية • H.265 • التصدير المتعدد • التغليف السريع",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          TechnicalBadge(text = "PHASE 8/14")
        }

        if (state.isBusy) {
          Spacer(Modifier.height(8.dp))
          LinearProgressIndicator(
            progress = { (state.progressPercent / 100f).coerceIn(0.05f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp),
          )
          Spacer(Modifier.height(4.dp))
          Text(
            text = "${state.progressMessage} (${state.progressPercent}%)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
        }

        val bannerMsg = state.statusMessage
        if (!bannerMsg.isNullOrBlank()) {
          Spacer(Modifier.height(8.dp))
          Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().clickable { viewModel.clearMessage() },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = bannerMsg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
              )
              Icon(
                Icons.Default.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
              )
            }
          }
        }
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
          modifier = Modifier.testTag("automation_tab_$idx"),
        )
      }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = 760.dp),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        if (state.recentOutputs.isNotEmpty()) {
          item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(
                text = "المخرجات الجاهزة (${state.recentOutputs.size})",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              )
              LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.recentOutputs, key = { it.outputUriString }) { out ->
                  Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.width(240.dp),
                  ) {
                    Column(
                      modifier = Modifier.padding(12.dp),
                      verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                      Text(
                        text = out.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      LtrTechnicalText(
                        text = "${Formatters.formatBytes(out.sizeBytes)} • ${out.mimeType}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                          onClick = { onPlayVideo(out.outputUriString, out.displayName) },
                          modifier = Modifier.weight(1f),
                          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                          Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                          Spacer(Modifier.width(4.dp))
                          Text("تشغيل", maxLines = 1)
                        }
                        if (out.mimeType == "video/mp4") {
                          OutlinedButton(
                            onClick = { onSendVideoToEditor(out.outputUriString, out.displayName) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                          ) {
                            Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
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
        }

        when (selectedTab) {
          0 -> item {
            SlideshowAndCollageTab(
              state = state,
              onPickSlideshowPhotos = {
                slideshowPhotosPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
              },
              onPickSlideshowAudio = { slideshowAudioPicker.launch(arrayOf("audio/*")) },
              onMoveSlide = viewModel::moveSlideshowItem,
              onRemoveSlide = viewModel::removeSlideshowItem,
              onUpdateSlide = viewModel::updateSlideCaptionAndDuration,
              onUpdateSlideshowConfig = viewModel::updateSlideshowConfig,
              onExportSlideshow = viewModel::exportSlideshowVideo,
              onPickCollagePhotos = {
                collagePhotosPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
              },
              onClearCollage = viewModel::clearCollageImages,
              onUpdateCollageConfig = viewModel::updateCollageConfig,
              onExportCollage = viewModel::exportCollageVideo,
            )
          }
          1 -> item {
            FolderHighlightReelTab(
              state = state,
              onPickFolder = { highlightFolderPicker.launch(null) },
              onAnalyzeLibrary = viewModel::analyzeLibraryAsHighlightFolder,
              onPickMusic = { highlightAudioPicker.launch(arrayOf("audio/*")) },
              onUpdateConfig = viewModel::updateHighlightConfig,
              onExportHighlightReel = viewModel::exportHighlightReel,
            )
          }
          2 -> item {
            CameraXTimeLapseCaptureTab(
              state = state,
              onUpdateConfig = viewModel::updateTimeLapseConfig,
              onFrameCaptured = viewModel::addCapturedFrameUri,
              onImportFrames = {
                stopMotionImportPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
              },
              onUndoFrame = viewModel::undoLastCapturedFrame,
              onClearFrames = viewModel::clearCapturedFrames,
              onStartTimer = viewModel::startTimeLapseTimer,
              onStopTimer = viewModel::stopTimeLapseTimer,
              onCompileVideo = viewModel::compileCapturedFramesVideo,
            )
          }
          3 -> item {
            TextPromoAndGeneratorsTab(
              state = state,
              onUpdateTextConfig = viewModel::updateTextToVideoConfig,
              onExportTextToVideo = viewModel::exportTextToVideoReels,
              onUpdatePromoConfig = viewModel::updatePromoConfig,
              onPickPromoAudio = { promoAudioPicker.launch(arrayOf("audio/*")) },
              onExportPromo = viewModel::exportFastPromoVideo,
              onUpdateGenConfig = viewModel::updateGeneratorConfig,
              onExportGenerator = viewModel::exportProgressOrCountdownVideo,
            )
          }
          4 -> item {
            SmartCompressorTab(
              state = state,
              onPickTargetVideo = {
                targetVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
              },
              onPickFromLibrary = { showLibraryVideoDialog = true },
              onAddBatchVideos = {
                batchVideosPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
              },
              onClearBatch = viewModel::clearBatchTargets,
              onUpdateConfig = viewModel::updateCompressionConfig,
              onOneTapMb = viewModel::applyOneTapCompressionSize,
              onRunSingleCompress = viewModel::runSmartCompressSingle,
              onRunBatchWorkManager = { viewModel.enqueueBatchWorker(it) },
            )
          }
          5 -> item {
            BatchPackagingAndLosslessTab(
              state = state,
              onPickTargetVideo = {
                targetVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
              },
              onPickFromLibrary = { showLibraryVideoDialog = true },
              onAddBatchVideos = {
                batchVideosPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
              },
              onToggleAspect = viewModel::toggleMultiAspectRatio,
              onExportMultiAspectNow = viewModel::runMultiAspectExportNow,
              onPickIntro = { introPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
              onPickOutro = { outroPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
              onSetSplitModeParam = viewModel::setSplitModeAndParam,
              onSplitNow = { viewModel.runSplitVideoNow() },
              onPickReplaceAudio = { replaceAudioPicker.launch(arrayOf("audio/*")) },
              onRunRemux = viewModel::runLosslessRemux,
              onRunReplaceAudio = viewModel::runLosslessAudioReplace,
              onRunFixRotation = viewModel::runLosslessFixRotation,
              onRunFastStart = viewModel::runLosslessFastStart,
              onEnqueueBatch = viewModel::enqueueBatchWorker,
            )
          }
        }
      }
    }
  }

  if (showLibraryVideoDialog) {
    AlertDialog(
      onDismissRequest = { showLibraryVideoDialog = false },
      title = { Text("اختر فيديو من مكتبة فيديوهاتك") },
      text = {
        if (state.libraryMedia.isEmpty()) {
          Text("المكتبة فارغة. استورد فيديوهات من المعرض أو اختر من الهاتف.")
        } else {
          LazyColumn(
            modifier = Modifier.height(280.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            items(state.libraryMedia, key = { it.id }) { item ->
              Card(
                modifier = Modifier.fillMaxWidth().clickable {
                  viewModel.selectTargetVideoUri(item.uriString)
                  showLibraryVideoDialog = false
                },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              ) {
                Column(modifier = Modifier.padding(10.dp)) {
                  Text(item.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  LtrTechnicalText(
                    text = "${item.resolutionLabel} • ${AutomationOutputStorage.formatClock(item.durationMs)} • ${Formatters.formatBytes(item.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showLibraryVideoDialog = false }) { Text("إغلاق") }
      },
    )
  }
}
