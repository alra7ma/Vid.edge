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
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.ScheduleSend
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.util.Formatters
import com.example.editor.AspectRatioPreset
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.BatchJobKind
import com.example.editor.automation.CompressionConfig
import com.example.editor.automation.CompressionPlatformPreset
import com.example.editor.automation.LosslessContainerFormat
import com.example.editor.automation.VideoCodecChoice
import com.example.editor.automation.VideoSplitMode
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.AutomationStudioUiState
import kotlin.math.roundToInt

@Composable
internal fun TargetVideoSelectorHeader(
  state: AutomationStudioUiState,
  onPickTargetVideo: () -> Unit,
  onPickFromLibrary: () -> Unit,
  onAddBatchVideos: () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "الفيديو المستهدف للمعالجة",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        )
        if (state.batchTargetUris.isNotEmpty()) {
          TechnicalBadge(text = "دفعة: ${state.batchTargetUris.size} ملف")
        }
      }
      val probe = state.targetVideoProbe
      if (probe != null) {
        Text(probe.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        LtrTechnicalText(
          text = "${probe.width}x${probe.height} • ${AutomationOutputStorage.formatClock(probe.durationMs)} • ${Formatters.formatBytes(probe.sizeBytes)} • ${probe.rotationDegrees}°",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
      } else {
        Text(
          text = "لم يتم اختيار فيديو بعد — اختر من الهاتف أو مكتبة فيديوهاتك",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = onPickTargetVideo, modifier = Modifier.weight(1f).testTag("pick_target_video")) {
          Icon(Icons.Default.VideoFile, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("من الهاتف")
        }
        OutlinedButton(onClick = onPickFromLibrary, modifier = Modifier.weight(1f).testTag("pick_library_video")) {
          Text("من المكتبة")
        }
        OutlinedButton(onClick = onAddBatchVideos, modifier = Modifier.weight(1f).testTag("pick_batch_videos")) {
          Icon(Icons.Default.LibraryAdd, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("+ دفعة")
        }
      }
      if (state.activeBatchWorkCount > 0 || state.lastBatchWorkStatus.isNotBlank()) {
        TechnicalBadge(
          text = "WorkManager (${state.activeBatchWorkCount} نشط): ${state.lastBatchWorkStatus}",
          containerColor = MaterialTheme.colorScheme.secondaryContainer,
          contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartCompressorTab(
  state: AutomationStudioUiState,
  onPickTargetVideo: () -> Unit,
  onPickFromLibrary: () -> Unit,
  onAddBatchVideos: () -> Unit,
  onClearBatch: () -> Unit,
  onUpdateConfig: ((CompressionConfig) -> CompressionConfig) -> Unit,
  onOneTapMb: (Double) -> Unit,
  onRunSingleCompress: () -> Unit,
  onRunBatchWorkManager: (BatchJobKind) -> Unit,
) {
  val cfg = state.compressionConfig
  var customMbInput by remember(cfg.targetFileSizeMb) {
    mutableStateOf(cfg.targetFileSizeMb?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: "")
  }

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    TargetVideoSelectorHeader(state, onPickTargetVideo, onPickFromLibrary, onAddBatchVideos)

    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "ضاغط الفيديو الذكي (H.264 / HEVC)",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        )

        Text("ترميز الضغط", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          VideoCodecChoice.entries.forEach { codec ->
            FilterChip(
              selected = cfg.codec == codec,
              onClick = { onUpdateConfig { it.copy(codec = codec) } },
              label = { Text(codec.labelAr) },
            )
          }
        }

        Text("قوالب المنصات الجاهزة", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          CompressionPlatformPreset.entries.forEach { preset ->
            FilterChip(
              selected = cfg.preset == preset,
              onClick = {
                onUpdateConfig {
                  it.copy(
                    preset = preset,
                    codec = preset.codec,
                    targetHeightPx = preset.targetHeightPx,
                    videoBitrateKbps = preset.videoBitrateKbps,
                    audioBitrateKbps = preset.audioBitrateKbps,
                    targetFileSizeMb = preset.maxSizeMbHint,
                  )
                }
              },
              label = { Text(preset.labelAr) },
            )
          }
        }

        Text("أزرار الضغط الفوري لحجم محدد (One-Tap)", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          listOf(10.0, 25.0, 100.0).forEach { mb ->
            OutlinedButton(
              onClick = { onOneTapMb(mb) },
              modifier = Modifier.weight(1f).testTag("one_tap_${mb.toInt()}mb"),
            ) {
              LtrTechnicalText("${mb.toInt()} MB")
            }
          }
        }

        OutlinedTextField(
          value = customMbInput,
          onValueChange = { txt ->
            customMbInput = txt
            val parsed = txt.trim().toDoubleOrNull()
            onUpdateConfig { it.copy(targetFileSizeMb = parsed?.takeIf { v -> v > 0.2 }) }
          },
          label = { Text("حجم ملف مستهدف مخصص (MB) — اتركه فارغاً للتحكم اليدوي") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("custom_target_mb_input"),
        )

        Text("الدقة المستهدفة: ${cfg.targetHeightPx}p", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(2160, 1080, 720, 480, 360).forEach { h ->
            FilterChip(
              selected = cfg.targetHeightPx == h,
              onClick = { onUpdateConfig { it.copy(preset = CompressionPlatformPreset.CUSTOM, targetHeightPx = h) } },
              label = { LtrTechnicalText("${h}p") },
            )
          }
        }

        if (cfg.targetFileSizeMb == null) {
          Text("معدل البت (Bitrate): ${cfg.videoBitrateKbps} kbps", style = MaterialTheme.typography.bodySmall)
          Slider(
            value = cfg.videoBitrateKbps.toFloat(),
            onValueChange = { v -> onUpdateConfig { it.copy(preset = CompressionPlatformPreset.CUSTOM, videoBitrateKbps = (v / 100f).roundToInt() * 100) } },
            valueRange = 400f..14000f,
          )
        }

        val plan = state.compressionPlan
        if (plan != null) {
          Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text("التقدير الذكي قبل الضغط:", style = MaterialTheme.typography.labelLarge)
              LtrTechnicalText(
                text = "الدقة: ${plan.effectiveHeightPx}p • Bitrate: ${plan.videoBitrateBps / 1000} kbps • الحجم المتوقع: ${Formatters.formatBytes(plan.estimatedSizeBytes)} (${plan.estimatedSavingPercent}% توفير)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
              )
              if (!plan.warningMessage.isNullOrBlank()) {
                Text(plan.warningMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
              }
            }
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          Button(
            onClick = onRunSingleCompress,
            enabled = state.targetVideoProbe != null && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("compress_single_button"),
          ) {
            Icon(Icons.Default.Compress, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("ضغط الآن")
          }
          OutlinedButton(
            onClick = { onRunBatchWorkManager(BatchJobKind.BATCH_COMPRESS) },
            enabled = (state.targetVideoProbe != null || state.batchTargetUris.isNotEmpty()),
            modifier = Modifier.weight(1f).testTag("compress_batch_worker_button"),
          ) {
            Icon(Icons.Default.ScheduleSend, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("ضغط جماعي بالخلفية")
          }
        }
        if (state.batchTargetUris.isNotEmpty()) {
          OutlinedButton(onClick = onClearBatch, modifier = Modifier.fillMaxWidth()) {
            Text("تفريغ قائمة الدفعة (${state.batchTargetUris.size} ملفات)")
          }
        }
      }
    }
  }
}
