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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.editor.AspectRatioPreset
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.CollageAnimationStyle
import com.example.editor.automation.CollageConfig
import com.example.editor.automation.CollageGridLayout
import com.example.editor.automation.GeneratorWidgetStyle
import com.example.editor.automation.HighlightReelConfig
import com.example.editor.automation.OverlayGeneratorConfig
import com.example.editor.automation.PromoConfig
import com.example.editor.automation.PromoTemplateStyle
import com.example.editor.automation.SlideshowConfig
import com.example.editor.automation.SlideshowReelTemplate
import com.example.editor.automation.SlideshowTransition
import com.example.editor.automation.TextToVideoConfig
import com.example.editor.automation.TextToVideoTheme
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.AutomationStudioUiState
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SlideshowAndCollageTab(
  state: AutomationStudioUiState,
  onPickSlideshowPhotos: () -> Unit,
  onPickSlideshowAudio: () -> Unit,
  onMoveSlide: (Int, Int) -> Unit,
  onRemoveSlide: (String) -> Unit,
  onUpdateSlide: (id: String, caption: String, durationMs: Long) -> Unit,
  onUpdateSlideshowConfig: ((SlideshowConfig) -> SlideshowConfig) -> Unit,
  onExportSlideshow: () -> Unit,
  onPickCollagePhotos: () -> Unit,
  onClearCollage: () -> Unit,
  onUpdateCollageConfig: ((CollageConfig) -> CollageConfig) -> Unit,
  onExportCollage: () -> Unit,
) {
  val sCfg = state.slideshowConfig
  val cCfg = state.collageConfig

  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    // 1. SLIDESHOW MAKER + BEAT SYNC
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "صانع الفيديو من الصور (Slideshow)",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          )
          TechnicalBadge(text = "${state.slideshowSlides.size} صورة")
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          Button(onClick = onPickSlideshowPhotos, modifier = Modifier.weight(1f).testTag("pick_slideshow_photos")) {
            Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("اختيار صور")
          }
          OutlinedButton(onClick = onPickSlideshowAudio, modifier = Modifier.weight(1f).testTag("pick_slideshow_audio")) {
            Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("صوت + كشف الإيقاع")
          }
        }

        val beat = state.beatAnalysis
        if (beat != null) {
          TechnicalBadge(
            text = "إيقاع مكتشف: ${beat.estimatedBpm} BPM • ${beat.beatTimestampsMs.size} نبضة متزامنة",
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
          )
        }

        Text("قالب الريلز والأبعاد", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          SlideshowReelTemplate.entries.forEach { tpl ->
            FilterChip(
              selected = sCfg.template == tpl,
              onClick = { onUpdateSlideshowConfig { it.copy(template = tpl, transition = tpl.defaultTransition) } },
              label = { Text(tpl.labelAr) },
            )
          }
        }

        Text("حركة الانتقال بين الصور", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          SlideshowTransition.entries.forEach { tr ->
            FilterChip(
              selected = sCfg.transition == tr,
              onClick = { onUpdateSlideshowConfig { it.copy(transition = tr) } },
              label = { Text(tr.labelAr) },
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("مزامنة القطع مع قمم الإيقاع (Beat Sync)", style = MaterialTheme.typography.bodySmall)
          Switch(
            checked = sCfg.beatSyncEnabled,
            onCheckedChange = { b -> onUpdateSlideshowConfig { it.copy(beatSyncEnabled = b) } },
          )
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("حركة تقريب كين بيرنز الناعمة", style = MaterialTheme.typography.bodySmall)
          Switch(
            checked = sCfg.kenBurnsMotion,
            onCheckedChange = { k -> onUpdateSlideshowConfig { it.copy(kenBurnsMotion = k) } },
          )
        }

        if (state.slideshowSlides.isNotEmpty()) {
          HorizontalDivider()
          state.slideshowSlides.forEachIndexed { idx, slide ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              AsyncImage(
                model = slide.imageUriString,
                contentDescription = "صورة ${idx + 1}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(54.dp).clip(RoundedCornerShape(10.dp)),
              )
              Column(modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                  value = slide.caption,
                  onValueChange = { cap -> onUpdateSlide(slide.id, cap, slide.durationMs) },
                  label = { Text("نص على الصورة ${idx + 1}") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
                Text(
                  text = "المدة: ${(slide.durationMs / 1000f)} ثانية",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                  value = slide.durationMs / 1000f,
                  onValueChange = { sec -> onUpdateSlide(slide.id, slide.caption, (sec * 1000f).roundToLong()) },
                  valueRange = 0.8f..8.0f,
                )
              }
              Column {
                IconButton(onClick = { onMoveSlide(idx, -1) }, enabled = idx > 0) {
                  Icon(Icons.Default.ArrowUpward, contentDescription = "لأعلى")
                }
                IconButton(onClick = { onMoveSlide(idx, 1) }, enabled = idx < state.slideshowSlides.lastIndex) {
                  Icon(Icons.Default.ArrowDownward, contentDescription = "لأسفل")
                }
                IconButton(onClick = { onRemoveSlide(slide.id) }) {
                  Icon(Icons.Default.Close, contentDescription = "إزالة", tint = MaterialTheme.colorScheme.error)
                }
              }
            }
          }
        }

        Button(
          onClick = onExportSlideshow,
          enabled = state.slideshowSlides.isNotEmpty() && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("export_slideshow_button"),
        ) {
          Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("إنتاج فيديو عرض الصور MP4")
        }
      }
    }

    // 2. PHOTO COLLAGE VIDEO GRID
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "شبكة تجميع الصور المتحركة (Collage Grid)",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          )
          TechnicalBadge(text = "${state.collageImageUris.size}/${cCfg.layout.cellCount}")
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(onClick = onPickCollagePhotos, modifier = Modifier.weight(1f).testTag("pick_collage_photos")) {
            Icon(Icons.Default.GridView, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("إضافة صور للشبكة")
          }
          if (state.collageImageUris.isNotEmpty()) {
            OutlinedButton(onClick = onClearCollage) { Text("مسح") }
          }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          CollageGridLayout.entries.forEach { layout ->
            FilterChip(
              selected = cCfg.layout == layout,
              onClick = { onUpdateCollageConfig { it.copy(layout = layout) } },
              label = { Text(layout.labelAr) },
            )
          }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          CollageAnimationStyle.entries.forEach { anim ->
            FilterChip(
              selected = cCfg.animationStyle == anim,
              onClick = { onUpdateCollageConfig { it.copy(animationStyle = anim) } },
              label = { Text(anim.labelAr) },
            )
          }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(AspectRatioPreset.RATIO_9_16, AspectRatioPreset.RATIO_16_9, AspectRatioPreset.RATIO_1_1).forEach { r ->
            FilterChip(
              selected = cCfg.aspectRatio == r,
              onClick = { onUpdateCollageConfig { it.copy(aspectRatio = r) } },
              label = { LtrTechnicalText(r.ratioTag) },
            )
          }
        }

        Button(
          onClick = onExportCollage,
          enabled = state.collageImageUris.isNotEmpty() && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("export_collage_button"),
        ) {
          Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("إنتاج فيديو الشبكة المتحركة")
        }
      }
    }
  }
}
