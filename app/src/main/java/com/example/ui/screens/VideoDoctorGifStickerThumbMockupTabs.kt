package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.GifBox
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.doctor.AdvancedGifConfig
import com.example.editor.doctor.AnimatedWebpStickerConfig
import com.example.editor.doctor.DeviceBezelStyle
import com.example.editor.doctor.DeviceMockupConfig
import com.example.editor.doctor.SplitAudioSourceMode
import com.example.editor.doctor.SplitScreenLayoutMode
import com.example.editor.doctor.SplitScreenVideoConfig
import com.example.editor.doctor.StickerPlatformPreset
import com.example.editor.doctor.StickerShapeMask
import com.example.editor.doctor.ThumbnailFontFamily
import com.example.editor.doctor.ThumbnailStudioConfig
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.VideoDoctorUiState
import kotlin.math.roundToLong

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoDoctorGifAndStickerTab(
  state: VideoDoctorUiState,
  onUpdateGif: ((AdvancedGifConfig) -> AdvancedGifConfig) -> Unit,
  onExportGif: () -> Unit,
  onUpdateSticker: ((AnimatedWebpStickerConfig) -> AnimatedWebpStickerConfig) -> Unit,
  onExportSticker: () -> Unit,
) {
  val health = state.healthReport
  val maxDur = (health?.durationMs ?: 10_000L).coerceAtLeast(1000L).toFloat()

  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    // 1. Advanced GIF Editor
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("محرر GIF المتقدم (Median-Cut + Floyd-Steinberg Dither)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        OutlinedTextField(
          value = state.gifConfig.title,
          onValueChange = { v -> onUpdateGif { it.copy(title = v) } },
          label = { Text("اسم ملف GIF") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("نطاق القص", style = MaterialTheme.typography.labelLarge)
          TechnicalBadge("${AutomationOutputStorage.formatClock(state.gifConfig.startMs)} → ${AutomationOutputStorage.formatClock(state.gifConfig.endMs)}")
        }
        Slider(
          value = state.gifConfig.startMs.toFloat().coerceAtMost(maxDur),
          onValueChange = { s -> onUpdateGif { it.copy(startMs = s.roundToLong(), endMs = maxOf(s.roundToLong() + 600L, it.endMs)) } },
          valueRange = 0f..maxDur,
        )
        Slider(
          value = state.gifConfig.endMs.toFloat().coerceIn(0f, maxDur),
          onValueChange = { e -> onUpdateGif { it.copy(endMs = e.roundToLong().coerceAtLeast(it.startMs + 600L)) } },
          valueRange = 0f..maxDur,
        )

        Text("السرعة", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(0.5f, 1.0f, 1.5f, 2.0f).forEach { spd ->
            FilterChip(
              selected = state.gifConfig.speedMultiplier == spd,
              onClick = { onUpdateGif { it.copy(speedMultiplier = spd) } },
              label = { LtrTechnicalText("${spd}x") },
            )
          }
        }

        Text("معدل الإطارات (FPS) والعرض", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(8, 12, 18, 24).forEach { fps ->
            FilterChip(
              selected = state.gifConfig.fps == fps,
              onClick = { onUpdateGif { it.copy(fps = fps) } },
              label = { LtrTechnicalText("$fps fps") },
            )
          }
          listOf(320, 420, 540).forEach { w ->
            FilterChip(
              selected = state.gifConfig.widthPx == w,
              onClick = { onUpdateGif { it.copy(widthPx = w) } },
              label = { LtrTechnicalText("${w}px") },
            )
          }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("تشغيل عكسي (Reverse)", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = state.gifConfig.reversePlayback, onCheckedChange = { c -> onUpdateGif { it.copy(reversePlayback = c) } })
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("تنعيم ألوان Floyd-Steinberg Dither", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = state.gifConfig.enableFloydSteinbergDither, onCheckedChange = { c -> onUpdateGif { it.copy(enableFloydSteinbergDither = c) } })
        }

        Button(
          onClick = onExportGif,
          enabled = health != null && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("doctor_export_gif_btn"),
        ) {
          Icon(Icons.Default.GifBox, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("تصدير GIF متقدم")
        }
      }
    }

    // 2. Animated WebP Stickers 512x512 (WhatsApp & Telegram)
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ملصقات متحركة 512×512 Animated WebP (واتساب / تيليجرام)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          StickerPlatformPreset.entries.forEach { preset ->
            FilterChip(
              selected = state.stickerConfig.platform == preset,
              onClick = { onUpdateSticker { it.copy(platform = preset) } },
              label = { Text(preset.labelAr) },
            )
          }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          StickerShapeMask.entries.forEach { mask ->
            FilterChip(
              selected = state.stickerConfig.mask == mask,
              onClick = { onUpdateSticker { it.copy(mask = mask) } },
              label = { Text(mask.labelAr) },
            )
          }
        }

        OutlinedTextField(
          value = state.stickerConfig.captionText,
          onValueChange = { c -> onUpdateSticker { it.copy(captionText = c) } },
          label = { Text("نص عربي على الملصق (اختياري)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("عكس حركة الملصق (Reverse)", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = state.stickerConfig.reversePlayback, onCheckedChange = { c -> onUpdateSticker { it.copy(reversePlayback = c) } })
        }

        Button(
          onClick = onExportSticker,
          enabled = health != null && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("doctor_export_webp_sticker_btn"),
        ) {
          Icon(Icons.Default.StickyNote2, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("تصدير ملصق 512×512 WebP")
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoDoctorThumbMockupWallpaperTab(
  state: VideoDoctorUiState,
  onUpdateThumb: ((ThumbnailStudioConfig) -> ThumbnailStudioConfig) -> Unit,
  onPickBestSmile: () -> Unit,
  onExportThumb: () -> Unit,
  onPickSecondVideo: () -> Unit,
  onUpdateSplitScreen: ((SplitScreenVideoConfig) -> SplitScreenVideoConfig) -> Unit,
  onExportSplitScreen: () -> Unit,
  onUpdateMockup: ((DeviceMockupConfig) -> DeviceMockupConfig) -> Unit,
  onExportMockup: () -> Unit,
  onApplyWallpaper: (muted: Boolean, scaleCrop: Boolean) -> Unit,
) {
  val health = state.healthReport
  var wpMuted by remember(state.liveWallpaperMuted) { mutableStateOf(state.liveWallpaperMuted) }
  var wpCrop by remember(state.liveWallpaperScaleCrop) { mutableStateOf(state.liveWallpaperScaleCrop) }

  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    // 1. 16:9 Thumbnail Studio
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("استوديو المصغرات الاحترافي 16:9", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))

        val thumbBmp = state.thumbPreviewBitmap
        if (thumbBmp != null) {
          Image(
            bitmap = thumbBmp.asImageBitmap(),
            contentDescription = "معاينة الصورة المصغرة 16:9",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)),
          )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          OutlinedButton(
            onClick = onPickBestSmile,
            enabled = health != null && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("doctor_best_smile_btn"),
          ) {
            Icon(Icons.Default.EmojiEmotions, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("أفضل لقطة مبتسمة", maxLines = 1)
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ألوان Palette:", style = MaterialTheme.typography.labelSmall)
            Box(
              modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Color(state.thumbConfig.primaryColorArgb))
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
            )
            Box(
              modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Color(state.thumbConfig.accentColorArgb))
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
            )
          }
        }

        OutlinedTextField(
          value = state.thumbConfig.headline,
          onValueChange = { h -> onUpdateThumb { it.copy(headline = h) } },
          label = { Text("العنوان العريض على الغلاف") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("doctor_thumb_headline_input"),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = state.thumbConfig.badgeText,
            onValueChange = { b -> onUpdateThumb { it.copy(badgeText = b) } },
            label = { Text("الشارة") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = state.thumbConfig.stickerEmoji,
            onValueChange = { e -> onUpdateThumb { it.copy(stickerEmoji = e) } },
            label = { Text("إيموجي/ملصق") },
            singleLine = true,
            modifier = Modifier.weight(0.6f),
          )
        }
        OutlinedTextField(
          value = state.thumbConfig.qrContent,
          onValueChange = { q -> onUpdateThumb { it.copy(qrContent = q) } },
          label = { Text("رابط/نص QR على الغلاف (اختياري)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          ThumbnailFontFamily.entries.forEach { font ->
            FilterChip(
              selected = state.thumbConfig.fontFamily == font,
              onClick = { onUpdateThumb { it.copy(fontFamily = font) } },
              label = { Text(font.labelAr) },
            )
          }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("تصدير بجودة 1080p (1920×1080)", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = state.thumbConfig.export1080p, onCheckedChange = { c -> onUpdateThumb { it.copy(export1080p = c) } })
        }

        Button(
          onClick = onExportThumb,
          enabled = health != null && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("doctor_export_thumb_btn"),
        ) {
          Icon(Icons.Default.PhotoSizeSelectLarge, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("حفظ المصغرة 16:9")
        }
      }
    }

    // 2. Split Screen Dual Video
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("فيديو الشاشة المقسمة (Split Screen Dual Video)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        OutlinedButton(
          onClick = onPickSecondVideo,
          modifier = Modifier.fillMaxWidth().testTag("doctor_split_pick_second_btn"),
        ) {
          Text(if (state.compareDisplayName.isBlank()) "اختر الفيديو الثاني (ب)" else "الفيديو الثاني: ${state.compareDisplayName}", maxLines = 1)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          SplitScreenLayoutMode.entries.forEach { mode ->
            FilterChip(
              selected = state.splitScreenConfig.layout == mode,
              onClick = { onUpdateSplitScreen { it.copy(layout = mode) } },
              label = { Text(mode.labelAr) },
            )
          }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          SplitAudioSourceMode.entries.forEach { aMode ->
            FilterChip(
              selected = state.splitScreenConfig.audioMode == aMode,
              onClick = { onUpdateSplitScreen { it.copy(audioMode = aMode) } },
              label = { Text(aMode.labelAr) },
            )
          }
        }
        Button(
          onClick = onExportSplitScreen,
          enabled = health != null && state.compareUriString.isNotBlank() && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("doctor_export_split_screen_btn"),
        ) {
          Icon(Icons.Default.Splitscreen, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("تصدير الشاشة المقسمة MP4")
        }
      }
    }

    // 3. Device Mockup Frame MP4
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("تغليف الفيديو بإطار هاتف أنيق (Device Mockup Frame)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          DeviceBezelStyle.entries.forEach { style ->
            FilterChip(
              selected = state.deviceMockupConfig.bezelStyle == style,
              onClick = { onUpdateMockup { it.copy(bezelStyle = style) } },
              label = { Text(style.labelAr) },
            )
          }
        }
        OutlinedTextField(
          value = state.deviceMockupConfig.titleOverlay,
          onValueChange = { t -> onUpdateMockup { it.copy(titleOverlay = t) } },
          label = { Text("عنوان أعلى إطار الهاتف") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("إظهار Dynamic Island", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = state.deviceMockupConfig.showDynamicIsland, onCheckedChange = { c -> onUpdateMockup { it.copy(showDynamicIsland = c) } })
        }
        Button(
          onClick = onExportMockup,
          enabled = health != null && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("doctor_export_mockup_btn"),
        ) {
          Icon(Icons.Default.Smartphone, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("تصدير إطار الهاتف الأنيق MP4")
        }
      }
    }

    // 4. Android Video Live Wallpaper Service
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("خلفية الفيديو الحية للهاتف (Video Live Wallpaper)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Text(
          "يتوقف التشغيل تلقائياً عند إطفاء الشاشة أو الخروج من الشاشة الرئيسية لحفظ البطارية.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("كتم الصوت في الخلفية الحية", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = wpMuted, onCheckedChange = { wpMuted = it })
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("ملء الشاشة مع قص متناسب (Center-Crop)", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = wpCrop, onCheckedChange = { wpCrop = it })
        }
        if (state.liveWallpaperUri.isNotBlank()) {
          TechnicalBadge("الخلفية المحفوظة حالياً مفعّلة")
        }
        Button(
          onClick = { onApplyWallpaper(wpMuted, wpCrop) },
          enabled = health != null && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("doctor_apply_wallpaper_btn"),
        ) {
          Icon(Icons.Default.Wallpaper, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("تعيين الفيديو الحالي كخلفية حية للهاتف")
        }
      }
    }
  }
}
