package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.capture.SelfieBgMode
import com.example.ui.viewmodel.CaptureStudioUiState
import com.example.ui.viewmodel.CaptureStudioViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelfieSegmentationTab(
  viewModel: CaptureStudioViewModel,
  state: CaptureStudioUiState,
  onPickLibraryVideo: () -> Unit,
) {
  val cfg = state.selfieConfig

  val pickImageLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        viewModel.setSelfieMediaSource(uri.toString(), "صورة من الهاتف", isVideo = false)
      }
    }

  val pickVideoLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        viewModel.setSelfieMediaSource(uri.toString(), "فيديو من الهاتف", isVideo = true)
      }
    }

  val pickBgImageLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        viewModel.updateSelfieConfig { it.copy(bgMode = SelfieBgMode.CUSTOM_IMAGE, customBgImageUri = uri.toString()) }
      }
    }

  val swatchColors = remember {
    listOf(
      Color(0xFF0E172A),
      Color(0xFF14532D),
      Color(0xFF1E3A8A),
      Color(0xFF581C87),
      Color(0xFFFFFFFF),
    )
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("عزل الخلفية محلياً بدون إنترنت (ML Kit)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          }

          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = { pickImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
              modifier = Modifier.weight(1f).testTag("selfie_pick_image_button"),
            ) {
              Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("اختر صورة")
            }
            OutlinedButton(
              onClick = { pickVideoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
              modifier = Modifier.weight(1f).testTag("selfie_pick_video_button"),
            ) {
              Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("اختر فيديو")
            }
            OutlinedButton(
              onClick = onPickLibraryVideo,
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("المكتبة")
            }
          }

          if (state.selfieSourceName.isNotBlank()) {
            Text(
              text = "الملف المحدد: ${state.selfieSourceName}",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
          }

          Text("وضع الخلفية", style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SelfieBgMode.entries.forEach { mode ->
              FilterChip(
                selected = cfg.bgMode == mode,
                onClick = { viewModel.updateSelfieConfig { it.copy(bgMode = mode) } },
                label = { Text(mode.labelAr) },
              )
            }
          }

          if (cfg.bgMode == SelfieBgMode.BLUR) {
            Text("شدة الضبابية: ${cfg.blurRadiusPx} px", style = MaterialTheme.typography.labelMedium)
            Slider(
              value = cfg.blurRadiusPx.toFloat(),
              onValueChange = { r -> viewModel.updateSelfieConfig { it.copy(blurRadiusPx = r.toInt()) } },
              valueRange = 4f..32f,
            )
          }

          if (cfg.bgMode == SelfieBgMode.SOLID_COLOR) {
            Text("لون الخلفية", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
              swatchColors.forEach { c ->
                val selected = cfg.solidColorArgb == c.toArgb()
                Box(
                  modifier =
                    Modifier
                      .size(38.dp)
                      .clip(CircleShape)
                      .background(c)
                      .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
                      .clickable { viewModel.updateSelfieConfig { it.copy(solidColorArgb = c.toArgb()) } }
                )
              }
            }
          }

          if (cfg.bgMode == SelfieBgMode.CUSTOM_IMAGE) {
            OutlinedButton(
              onClick = { pickBgImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Icon(Icons.Default.Image, contentDescription = null)
              Spacer(Modifier.width(6.dp))
              Text(if (cfg.customBgImageUri.isBlank()) "تحديد صورة الخلفية المخصصة" else "تغيير صورة الخلفية")
            }
          }

          val prev = state.selfiePreviewBitmap
          val src = state.selfieSourceBitmap
          if (prev != null && src != null) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("الأصل", style = MaterialTheme.typography.labelSmall)
                Image(
                  bitmap = src.asImageBitmap(),
                  contentDescription = "الصورة الأصلية",
                  contentScale = ContentScale.Crop,
                  modifier = Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(12.dp)),
                )
              }
              Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("بعد العزل AI", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Box(
                  modifier =
                    Modifier
                      .fillMaxWidth()
                      .height(170.dp)
                      .clip(RoundedCornerShape(12.dp))
                      .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                  Image(
                    bitmap = prev.asImageBitmap(),
                    contentDescription = "معاينة عزل الخلفية",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                  )
                }
              }
            }
          } else {
            Text(
              "اختر صورة شخص أو مقطع فيديو لمعاينة عزل الخلفية فوراً دون اتصال بالإنترنت.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
              onClick = { viewModel.exportSegmentedStickerPng() },
              enabled = !state.isBusy && state.selfieSourceUri.isNotBlank(),
              modifier = Modifier.weight(1f).height(48.dp).testTag("export_sticker_png_button"),
            ) {
              Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("ملصق PNG شفاف", maxLines = 1)
            }
            Button(
              onClick = { viewModel.exportSegmentedVideoMp4() },
              enabled = !state.isBusy && state.selfieSourceUri.isNotBlank(),
              modifier = Modifier.weight(1f).height(48.dp).testTag("export_segmented_video_button"),
            ) {
              Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("عزل خلفية الفيديو", maxLines = 1)
            }
          }
        }
      }
    }
  }
}
