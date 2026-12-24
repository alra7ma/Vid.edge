package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.ScheduleSend
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.editor.AspectRatioPreset
import com.example.editor.automation.BatchJobKind
import com.example.editor.automation.LosslessContainerFormat
import com.example.editor.automation.VideoSplitMode
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.AutomationStudioUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BatchPackagingAndLosslessTab(
  state: AutomationStudioUiState,
  onPickTargetVideo: () -> Unit,
  onPickFromLibrary: () -> Unit,
  onAddBatchVideos: () -> Unit,
  onToggleAspect: (AspectRatioPreset) -> Unit,
  onExportMultiAspectNow: () -> Unit,
  onPickIntro: () -> Unit,
  onPickOutro: () -> Unit,
  onSetSplitModeParam: (VideoSplitMode, Int) -> Unit,
  onSplitNow: () -> Unit,
  onPickReplaceAudio: () -> Unit,
  onRunRemux: (LosslessContainerFormat) -> Unit,
  onRunReplaceAudio: () -> Unit,
  onRunFixRotation: (Int) -> Unit,
  onRunFastStart: () -> Unit,
  onEnqueueBatch: (BatchJobKind) -> Unit,
) {
  var splitParamText by remember(state.splitParamValue) { mutableStateOf(state.splitParamValue.toString()) }

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    TargetVideoSelectorHeader(state, onPickTargetVideo, onPickFromLibrary, onAddBatchVideos)

    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "التصدير متعدد المقاسات دفعة واحدة (16:9 + 9:16 + 1:1)",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(AspectRatioPreset.RATIO_16_9, AspectRatioPreset.RATIO_9_16, AspectRatioPreset.RATIO_1_1, AspectRatioPreset.RATIO_4_5).forEach { r ->
            FilterChip(
              selected = r in state.multiAspectSelection,
              onClick = { onToggleAspect(r) },
              label = { LtrTechnicalText("${r.ratioTag} (${r.labelAr})") },
            )
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          Button(
            onClick = onExportMultiAspectNow,
            enabled = state.targetVideoProbe != null && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("multi_aspect_export_now"),
          ) {
            Icon(Icons.Default.AspectRatio, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("تصدير الآن")
          }
          OutlinedButton(
            onClick = { onEnqueueBatch(BatchJobKind.MULTI_ASPECT_EXPORT) },
            enabled = state.targetVideoProbe != null,
            modifier = Modifier.weight(1f),
          ) {
            Text("بالخلفية")
          }
        }
      }
    }

    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "ختم المقدمة والخاتمة الجماعي (Intro / Outro)",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(onClick = onPickIntro, modifier = Modifier.weight(1f)) {
            Text(if (state.introUri == null) "+ اختيار مقدمة" else "المقدمة جاهزة ✓")
          }
          OutlinedButton(onClick = onPickOutro, modifier = Modifier.weight(1f)) {
            Text(if (state.outroUri == null) "+ اختيار خاتمة" else "الخاتمة جاهزة ✓")
          }
        }
        Button(
          onClick = { onEnqueueBatch(BatchJobKind.INTRO_OUTRO_STAMP) },
          enabled = (state.targetVideoProbe != null || state.batchTargetUris.isNotEmpty()) && (!state.introUri.isNullOrBlank() || !state.outroUri.isNullOrBlank()),
          modifier = Modifier.fillMaxWidth().testTag("stamp_intro_outro_batch"),
        ) {
          Icon(Icons.Default.ScheduleSend, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("تطبيق الختم الجماعي عبر WorkManager")
        }
      }
    }

    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "مقسم الفيديو متعدد الأوضاع",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          VideoSplitMode.entries.forEach { mode ->
            FilterChip(
              selected = state.splitMode == mode,
              onClick = {
                val defParam =
                  when (mode) {
                    VideoSplitMode.STATUS_30S -> 30
                    VideoSplitMode.STATUS_60S -> 60
                    VideoSplitMode.BY_COUNT -> 3
                    VideoSplitMode.BY_SIZE_MB -> 15
                    VideoSplitMode.BY_DURATION_SEC -> 45
                    VideoSplitMode.BY_CHAPTERS -> 1
                  }
                onSetSplitModeParam(mode, defParam)
              },
              label = { Text(mode.labelAr) },
            )
          }
        }

        if (state.splitMode in listOf(VideoSplitMode.BY_COUNT, VideoSplitMode.BY_DURATION_SEC, VideoSplitMode.BY_SIZE_MB)) {
          val label =
            when (state.splitMode) {
              VideoSplitMode.BY_COUNT -> "عدد الأجزاء المطلوبة"
              VideoSplitMode.BY_SIZE_MB -> "الحد الأقصى لحجم الجزء (MB)"
              else -> "مدة كل جزء بالثواني"
            }
          OutlinedTextField(
            value = splitParamText,
            onValueChange = { txt ->
              splitParamText = txt
              txt.toIntOrNull()?.let { onSetSplitModeParam(state.splitMode, it) }
            },
            label = { Text(label) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }

        if (state.splitPreviewSegments.isNotEmpty()) {
          TechnicalBadge(text = "المعاينة: سينتج ${state.splitPreviewSegments.size} أجزاء متتابعة")
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          Button(
            onClick = onSplitNow,
            enabled = state.targetVideoProbe != null && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("split_video_now_button"),
          ) {
            Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("تقسيم فوري")
          }
          OutlinedButton(
            onClick = { onEnqueueBatch(BatchJobKind.BATCH_SPLIT) },
            enabled = state.targetVideoProbe != null,
            modifier = Modifier.weight(1f),
          ) {
            Text("تقسيم بالخلفية")
          }
        }
      }
    }

    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "أدوات Lossless بدون إعادة ترميز (MediaMuxer)",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        )

        Text("تغيير الحاوية فوراً (Remux):", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          LosslessContainerFormat.entries.forEach { fmt ->
            OutlinedButton(
              onClick = { onRunRemux(fmt) },
              enabled = state.targetVideoProbe != null && !state.isBusy,
              modifier = Modifier.weight(1f).testTag("remux_${fmt.extension}"),
            ) {
              Icon(Icons.Default.Transform, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              LtrTechnicalText(fmt.extension.uppercase())
            }
          }
        }

        Text("استبدال الصوت السريع (فيديو Lossless 100%):", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(onClick = onPickReplaceAudio, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(if (state.replacementAudioUri == null) "اختيار صوت" else "الصوت جاهز ✓")
          }
          Button(
            onClick = onRunReplaceAudio,
            enabled = state.targetVideoProbe != null && state.replacementAudioUri != null && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("lossless_replace_audio_button"),
          ) {
            Text("استبدال الصوت")
          }
        }

        Text("إصلاح التدوير بدون إعادة ترميز (Orientation Hint):", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          listOf(0, 90, 180, 270).forEach { deg ->
            OutlinedButton(
              onClick = { onRunFixRotation(deg) },
              enabled = state.targetVideoProbe != null && !state.isBusy,
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.Rotate90DegreesCw, contentDescription = null, modifier = Modifier.size(14.dp))
              LtrTechnicalText("${deg}°")
            }
          }
        }

        Text("تهيئة MP4 للبث الفوري (Fast-Start moov atom):", style = MaterialTheme.typography.labelLarge)
        val moov = state.moovStatus
        if (moov != null) {
          TechnicalBadge(
            text = moov.labelAr,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          Button(
            onClick = onRunFastStart,
            enabled = state.targetVideoProbe != null && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("fast_start_moov_button"),
          ) {
            Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("تهيئة Fast-Start")
          }
          OutlinedButton(
            onClick = { onEnqueueBatch(BatchJobKind.LOSSLESS_FAST_START) },
            enabled = state.targetVideoProbe != null || state.batchTargetUris.isNotEmpty(),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Fast-Start جماعي")
          }
        }
      }
    }
  }
}
