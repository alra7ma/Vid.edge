package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.domain.util.Formatters
import com.example.editor.doctor.SplitComparisonStyle
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.VideoDoctorUiState
import kotlin.math.roundToLong

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoDoctorCompareSyncPublishTab(
  state: VideoDoctorUiState,
  syncVideoPlayer: ExoPlayer,
  onPickCompareVideo: () -> Unit,
  onRunDiff: () -> Unit,
  onSelectSplitStyle: (SplitComparisonStyle) -> Unit,
  onExportBeforeAfter: () -> Unit,
  onSetSyncOffset: (Long) -> Unit,
  onToggleSyncPreview: () -> Unit,
  onApplySyncLossless: () -> Unit,
  onUpdatePublishFields: (String, String) -> Unit,
  onGeneratePublishKit: () -> Unit,
) {
  var sliderFrac by remember { mutableFloatStateOf(0.5f) }
  var showHeatmap by remember { mutableStateOf(false) }

  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    // 1. Visual Frame Diff, PSNR/SSIM & Animated Before/After Exporter
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("مقارنة الجودة (PSNR/SSIM) وكاشف الاختلاف البصري", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = onPickCompareVideo,
            modifier = Modifier.weight(1f).testTag("doctor_pick_compare_tab_btn"),
          ) {
            Text(if (state.compareDisplayName.isBlank()) "اختر الفيديو ب" else "تغيير الفيديو ب", maxLines = 1)
          }
          Button(
            onClick = onRunDiff,
            enabled = state.healthReport != null && state.compareUriString.isNotBlank() && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("doctor_run_diff_btn"),
          ) {
            Icon(Icons.Default.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("حساب الفروقات", maxLines = 1)
          }
        }

        val diff = state.visualDiffResult
        if (diff != null) {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TechnicalBadge("PSNR: ${"%.1f".format(diff.metrics.psnrDb)} dB")
            TechnicalBadge("SSIM: ${"%.3f".format(diff.metrics.ssimScore)}")
            TechnicalBadge("MAE: ${"%.1f".format(diff.metrics.meanAbsError)}")
            TechnicalBadge("التغير: ${"%.1f".format(diff.metrics.changedPixelPercent)}%")
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
              selected = !showHeatmap,
              onClick = { showHeatmap = false },
              label = { Text("مقارنة قبل/بعد") },
            )
            FilterChip(
              selected = showHeatmap,
              onClick = { showHeatmap = true },
              label = { Text("خريطة الفروقات الحرارية") },
            )
          }

          val aspect = (diff.frameA.width.toFloat() / diff.frameA.height.coerceAtLeast(1).toFloat()).coerceIn(0.6f, 2.2f)
          val dividerColor = MaterialTheme.colorScheme.primary
          if (showHeatmap) {
            Image(
              bitmap = diff.diffHeatmap.asImageBitmap(),
              contentDescription = "خريطة الفروقات البصرية",
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxWidth().aspectRatio(aspect).clip(RoundedCornerShape(12.dp)),
            )
          } else {
            Box(modifier = Modifier.fillMaxWidth().aspectRatio(aspect).clip(RoundedCornerShape(12.dp))) {
              Image(
                bitmap = diff.frameB.asImageBitmap(),
                contentDescription = "الفيديو ب",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
              )
              Image(
                bitmap = diff.frameA.asImageBitmap(),
                contentDescription = "الفيديو أ",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                  .fillMaxSize()
                  .drawWithContent {
                    clipRect(right = size.width * sliderFrac) {
                      this@drawWithContent.drawContent()
                    }
                  },
              )
              Canvas(modifier = Modifier.fillMaxSize()) {
                val x = size.width * sliderFrac
                drawLine(dividerColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 4f)
                drawCircle(dividerColor, radius = 14f, center = Offset(x, size.height / 2f))
              }
            }
            Slider(
              value = sliderFrac,
              onValueChange = { sliderFrac = it },
              modifier = Modifier.testTag("doctor_diff_split_slider"),
            )
          }

          HorizontalDivider()
          Text("صانع فيديو المقارنة المتحرك (Before/After MP4)", style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SplitComparisonStyle.entries.forEach { style ->
              FilterChip(
                selected = state.splitComparisonStyle == style,
                onClick = { onSelectSplitStyle(style) },
                label = { Text(style.labelAr) },
              )
            }
          }
          Button(
            onClick = onExportBeforeAfter,
            enabled = !state.isBusy,
            modifier = Modifier.fillMaxWidth().testTag("doctor_export_before_after_btn"),
          ) {
            Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("تصدير فيديو المقارنة المتحرك MP4")
          }
        }
      }
    }

    // 2. Live Audio Sync Fine-Tuner (-2000ms .. +2000ms)
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("ضبط تزامن الصوت الحي (ms)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
          TechnicalBadge(text = "${if (state.audioSyncOffsetMs >= 0) "+" else ""}${state.audioSyncOffsetMs} ms")
        }

        if (state.healthReport != null) {
          AndroidView(
            factory = { ctx ->
              PlayerView(ctx).apply {
                player = syncVideoPlayer
                useController = false
              }
            },
            update = { view ->
              if (view.player !== syncVideoPlayer) view.player = syncVideoPlayer
            },
            modifier = Modifier.fillMaxWidth().height(175.dp).clip(RoundedCornerShape(12.dp)),
          )

          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
              onClick = onToggleSyncPreview,
              modifier = Modifier.weight(1f).testTag("doctor_sync_play_toggle"),
            ) {
              Icon(if (state.isSyncPreviewPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text(if (state.isSyncPreviewPlaying) "إيقاف المعاينة" else "معاينة حية")
            }
            OutlinedButton(onClick = { onSetSyncOffset(state.audioSyncOffsetMs - 50L) }) {
              LtrTechnicalText("-50ms")
            }
            OutlinedButton(onClick = { onSetSyncOffset(0L) }) {
              LtrTechnicalText("0ms")
            }
            OutlinedButton(onClick = { onSetSyncOffset(state.audioSyncOffsetMs + 50L) }) {
              LtrTechnicalText("+50ms")
            }
          }

          Slider(
            value = state.audioSyncOffsetMs.toFloat(),
            onValueChange = { onSetSyncOffset(it.roundToLong()) },
            valueRange = -2000f..2000f,
            modifier = Modifier.testTag("doctor_sync_offset_slider"),
          )

          Button(
            onClick = onApplySyncLossless,
            enabled = !state.isBusy,
            modifier = Modifier.fillMaxWidth().testTag("doctor_apply_sync_lossless_btn"),
          ) {
            Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("حفظ المزامنة النهائية بدون إعادة ترميز")
          }
        } else {
          Text("اختر فيديو أولاً لتشغيل معاينة المزامنة الحية بالمللي ثانية.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }

    // 3. Social Publish Kit Generator
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("مولّد حزمة النشر الكاملة (Publish Kit)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Text(
          "يجمع الفيديو + الغلاف + ملف الفصول chapters.txt + ملف الترجمة subtitles.srt في مجلد واحد جاهز للنشر.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = state.publishKitTitle,
          onValueChange = { onUpdatePublishFields(it, state.publishKitSrtText) },
          label = { Text("عنوان حزمة النشر") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("doctor_publish_title_input"),
        )
        OutlinedTextField(
          value = state.publishKitSrtText,
          onValueChange = { onUpdatePublishFields(state.publishKitTitle, it) },
          label = { Text("نص .srt اختياري (يُولّد تلقائياً عند تركه فارغاً)") },
          minLines = 2,
          maxLines = 4,
          modifier = Modifier.fillMaxWidth(),
        )
        Button(
          onClick = onGeneratePublishKit,
          enabled = state.healthReport != null && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("doctor_generate_publish_kit_btn"),
        ) {
          Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("توليد حزمة النشر الكاملة")
        }

        val kit = state.lastPublishKit
        if (kit != null) {
          Text("تم الحفظ في مجلد: ${kit.kitFolderName} (${Formatters.formatBytes(kit.totalSizeBytes)})", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
      }
    }
  }
}
