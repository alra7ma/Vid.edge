package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BurstMode
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Html
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.example.domain.util.Formatters
import com.example.editor.automation.AutomationOutputStorage
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.VideoDoctorUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoDoctorOcrAndReportsTab(
  state: VideoDoctorUiState,
  onUpdateTimestamp: (Long) -> Unit,
  onRunOcr: () -> Unit,
  onCopyOcr: (String) -> Unit,
  onIntervalChange: (Float) -> Unit,
  onExportFrames: (Boolean) -> Unit,
  onContactGridChange: (Int, Int) -> Unit,
  onExportContactSheet: () -> Unit,
  onExportSpriteSheet: () -> Unit,
  onExportPdf: () -> Unit,
  onExportHtml5: () -> Unit,
) {
  val health = state.healthReport
  val ctx = LocalContext.current

  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    // 1. Timestamp Frame Preview & Google ML Kit OCR
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("استخراج النصوص من الإطار (ML Kit OCR)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
          TechnicalBadge(AutomationOutputStorage.formatClock(state.inspectTimestampMs))
        }

        val frame = state.previewFrameBitmap
        if (frame != null) {
          val aspect = (frame.width.toFloat() / frame.height.coerceAtLeast(1).toFloat()).coerceIn(0.55f, 2.2f)
          Image(
            bitmap = frame.asImageBitmap(),
            contentDescription = "إطار المعاينة",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(aspect).clip(RoundedCornerShape(12.dp)),
          )
        }

        if (health != null && health.durationMs > 0L) {
          Slider(
            value = state.inspectTimestampMs.toFloat(),
            onValueChange = { onUpdateTimestamp(it.toLong()) },
            valueRange = 0f..health.durationMs.toFloat().coerceAtLeast(1f),
            modifier = Modifier.testTag("doctor_ocr_timestamp_slider"),
          )
        }

        Button(
          onClick = onRunOcr,
          enabled = health != null && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("doctor_run_ocr_btn"),
        ) {
          Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("استخراج النص من هذا الإطار (OCR)")
        }

        val ocr = state.ocrResult
        if (ocr != null) {
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TechnicalBadge("${ocr.blocks.size} كتلة نصية")
                if (ocr.fullText.isNotBlank()) {
                  OutlinedButton(onClick = { onCopyOcr(ocr.fullText) }, modifier = Modifier.testTag("doctor_copy_ocr_btn")) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("نسخ النص")
                  }
                }
              }
              Text(
                text = ocr.fullText.ifBlank { "لم يتم التعرف على نص واضح في هذا التوقيت." },
                style = MaterialTheme.typography.bodyMedium,
              )
            }
          }
        }
      }
    }

    // 2. Sequential Frame Exporter
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("تصدير إطارات متتابعة كل X ثانية", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
          TechnicalBadge("كل ${"%.1f".format(state.frameIntervalSec)}ث")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(1f, 2f, 5f, 10f).forEach { sec ->
            FilterChip(
              selected = state.frameIntervalSec == sec,
              onClick = { onIntervalChange(sec) },
              label = { LtrTechnicalText("${sec.toInt()}s") },
            )
          }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
            onClick = { onExportFrames(false) },
            enabled = health != null && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("doctor_export_frames_jpg_btn"),
          ) {
            Icon(Icons.Default.BurstMode, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("تصدير JPG")
          }
          OutlinedButton(
            onClick = { onExportFrames(true) },
            enabled = health != null && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("doctor_export_frames_png_btn"),
          ) {
            Text("تصدير PNG")
          }
        }
        state.lastFrameBundle?.let { b ->
          Text("تم حفظ ${b.exportedCount} لقطة في ${b.folderDisplayName} (${Formatters.formatBytes(b.totalSizeBytes)})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
      }
    }

    // 3. Contact Sheet & Sprite Sheet + WebVTT Flipbook
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ورقة المعاينة (Contact Sheet) و Sprite Sheet + WebVTT", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(3 to 3, 4 to 3, 4 to 4, 5 to 4).forEach { (c, r) ->
            FilterChip(
              selected = state.contactCols == c && state.contactRows == r,
              onClick = { onContactGridChange(c, r) },
              label = { LtrTechnicalText("${c}x${r}") },
            )
          }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
            onClick = onExportContactSheet,
            enabled = health != null && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("doctor_export_contact_btn"),
          ) {
            Icon(Icons.Default.GridView, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Contact Sheet", maxLines = 1)
          }
          OutlinedButton(
            onClick = onExportSpriteSheet,
            enabled = health != null && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("doctor_export_sprite_btn"),
          ) {
            Icon(Icons.Default.ViewCarousel, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Sprite + VTT", maxLines = 1)
          }
        }

        val sprite = state.spriteResult
        if (sprite != null) {
          SpriteFlipbookPreview(
            spriteUri = sprite.imageUriString,
            cols = sprite.cols,
            rows = sprite.rows,
            tileW = sprite.tileWidthPx,
            tileH = sprite.tileHeightPx,
            context = ctx,
          )
        }
      }
    }

    // 4. Summary PDF & Self-Contained HTML5 Album
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("التقارير والألبوم التفاعلي", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
            onClick = onExportPdf,
            enabled = health != null && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("doctor_export_pdf_btn"),
          ) {
            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("تقرير PDF")
          }
          OutlinedButton(
            onClick = onExportHtml5,
            enabled = health != null && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("doctor_export_html5_btn"),
          ) {
            Icon(Icons.Default.Html, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("ألبوم HTML5")
          }
        }
      }
    }
  }
}

@Composable
private fun SpriteFlipbookPreview(
  spriteUri: String,
  cols: Int,
  rows: Int,
  tileW: Int,
  tileH: Int,
  context: android.content.Context,
) {
  var sheetBitmap by remember(spriteUri) { mutableStateOf<Bitmap?>(null) }
  var tileIdx by remember { mutableIntStateOf(0) }
  var playing by remember { mutableStateOf(true) }
  val total = (cols * rows).coerceAtLeast(1)

  LaunchedEffect(spriteUri) {
    sheetBitmap =
      withContext(Dispatchers.IO) {
        runCatching {
          context.contentResolver.openInputStream(spriteUri.toUri())?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
      }
  }
  DisposableEffect(spriteUri) {
    onDispose {
      sheetBitmap?.recycle()
      sheetBitmap = null
    }
  }

  LaunchedEffect(playing, total) {
    while (playing) {
      delay(280L)
      tileIdx = (tileIdx + 1) % total
    }
  }

  val bmp = sheetBitmap ?: return
  val imgBmp = remember(bmp) { bmp.asImageBitmap() }
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
      Text("معاينة Flipbook تفاعلية", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
      OutlinedButton(onClick = { playing = !playing }) {
        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
        Text(if (playing) "إيقاف" else "تشغيل")
      }
    }
    Canvas(
      modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(10.dp)),
    ) {
      val col = tileIdx % cols
      val row = tileIdx / cols
      drawImage(
        image = imgBmp,
        srcOffset = IntOffset(col * tileW, row * tileH),
        srcSize = IntSize(tileW.coerceAtMost(imgBmp.width), tileH.coerceAtMost(imgBmp.height)),
        dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)),
      )
    }
    Slider(
      value = tileIdx.toFloat(),
      onValueChange = { playing = false; tileIdx = it.toInt().coerceIn(0, total - 1) },
      valueRange = 0f..(total - 1).coerceAtLeast(1).toFloat(),
    )
  }
}
