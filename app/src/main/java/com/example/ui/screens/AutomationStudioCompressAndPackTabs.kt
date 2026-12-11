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
private fun TargetVideoSelectorHeader(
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

    // 1. MULTI-ASPECT BATCH EXPORT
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

    // 2. BATCH INTRO / OUTRO STAMPING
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

    // 3. MULTI-MODE VIDEO SPLITTER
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

    // 4. LOSSLESS MEDIAMUXER TOOLS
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
