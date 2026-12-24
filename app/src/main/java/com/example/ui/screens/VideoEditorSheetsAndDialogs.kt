package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.util.Formatters
import com.example.editor.TrackType
import com.example.security.ExportSafetyLevel
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.VideoEditorUiState
import com.example.ui.viewmodel.VideoEditorViewModel

@Composable
internal fun VideoEditorSheetsHost(
  activeSheet: ActiveEditorSheet,
  state: VideoEditorUiState,
  viewModel: VideoEditorViewModel,
  onDismiss: () -> Unit,
  onOpenAudioStudio: () -> Unit,
  onLaunchBundleExport: () -> Unit,
  onLaunchBundleImport: () -> Unit,
  onPlayExportedVideo: (String, String) -> Unit,
) {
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
          onDismiss = onDismiss,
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
        onDismiss = onDismiss,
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
        onDismiss = onDismiss,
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
          onDismiss = onDismiss,
        )
      }
    }
    ActiveEditorSheet.SPEED_MOTION -> {
      if (activeClip != null) {
        SpeedAndMotionSheet(
          clip = activeClip,
          onUpdateAttributes = viewModel::updateSelectedClipAttributes,
          onDismiss = onDismiss,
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
          onDismiss = onDismiss,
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
          onDismiss = onDismiss,
        )
      }
    }
    ActiveEditorSheet.SHADERS_FX -> {
      if (activeClip != null) {
        ShadersFxSheet(
          clip = activeClip,
          onUpdateAttributes = viewModel::updateSelectedClipAttributes,
          onDismiss = onDismiss,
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
          onDismiss = onDismiss,
        )
      }
    }
    ActiveEditorSheet.PROCEDURAL_BG -> {
      ProceduralBackgroundsSheet(
        isGenerating = state.isAnalyzing,
        onAddBackgroundClip = viewModel::addProceduralBackgroundClip,
        onDismiss = onDismiss,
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
          onDismiss()
          onOpenAudioStudio()
        },
        onDismiss = onDismiss,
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
        onExportBundleZip = onLaunchBundleExport,
        onImportBundleZip = onLaunchBundleImport,
        onStartExport = { viewModel.exportProjectVideo() },
        onPlayExportedVideo = { uri, title ->
          onDismiss()
          onPlayExportedVideo(uri, title)
        },
        onDismiss = onDismiss,
      )
    }
    ActiveEditorSheet.NONE -> Unit
  }
}

@Composable
internal fun VideoEditorDialogsHost(
  state: VideoEditorUiState,
  pendingAddTrack: TrackType,
  showMediaSourceDialog: Boolean,
  onDismissMediaDialog: () -> Unit,
  onPickVideos: () -> Unit,
  showCompoundDialog: Boolean,
  onDismissCompoundDialog: () -> Unit,
  showPasteAllDialog: Boolean,
  onDismissPasteAllDialog: () -> Unit,
  viewModel: VideoEditorViewModel,
) {
  if (showMediaSourceDialog) {
    AlertDialog(
      onDismissRequest = onDismissMediaDialog,
      title = { Text("إضافة مقطع إلى ${pendingAddTrack.labelAr}") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Button(
            onClick = {
              onDismissMediaDialog()
              onPickVideos()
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
                    onDismissMediaDialog()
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
        TextButton(onClick = onDismissMediaDialog) { Text("إغلاق") }
      },
    )
  }

  if (showCompoundDialog) {
    var compTitle by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = onDismissCompoundDialog,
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
            onDismissCompoundDialog()
          }
        ) { Text("تجميع") }
      },
      dismissButton = {
        TextButton(onClick = onDismissCompoundDialog) { Text("إلغاء") }
      },
    )
  }

  if (showPasteAllDialog) {
    AlertDialog(
      onDismissRequest = onDismissPasteAllDialog,
      title = { Text("لصق الخصائص المنسوخة") },
      text = { Text("هل تريد تطبيق السرعة والأبعاد والتدوير والتثبيت على المقطع المحدد أم على كل مقاطع المشروع؟") },
      confirmButton = {
        Button(
          onClick = {
            viewModel.pasteAttributesToSelected(applyToAll = true)
            onDismissPasteAllDialog()
          }
        ) { Text("لصق على الكل") }
      },
      dismissButton = {
        Row {
          OutlinedButton(
            onClick = {
              viewModel.pasteAttributesToSelected(applyToAll = false)
              onDismissPasteAllDialog()
            }
          ) { Text("المحدد فقط") }
          TextButton(onClick = onDismissPasteAllDialog) { Text("إلغاء") }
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
