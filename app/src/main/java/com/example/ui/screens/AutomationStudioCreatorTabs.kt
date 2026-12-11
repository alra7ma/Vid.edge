package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FolderHighlightReelTab(
  state: AutomationStudioUiState,
  onPickFolder: () -> Unit,
  onAnalyzeLibrary: () -> Unit,
  onPickMusic: () -> Unit,
  onUpdateConfig: ((HighlightReelConfig) -> HighlightReelConfig) -> Unit,
  onExportHighlightReel: () -> Unit,
) {
  val cfg = state.highlightConfig
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text(
        text = "صانع الملخص التلقائي من مجلد كامل",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
      )
      Text(
        text = "يمسح مجلد فيديوهات SAF بالكامل، يحلل الإطارات لاقتناص اللقطات الأكثر حيوية وحدةً وحركة، ويجمعها في ريلز متزامن مع الموسيقى.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Button(onClick = onPickFolder, modifier = Modifier.weight(1f).testTag("pick_highlight_folder")) {
          Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("اختيار مجلد SAF")
        }
        OutlinedButton(onClick = onAnalyzeLibrary, modifier = Modifier.weight(1f).testTag("analyze_library_highlights")) {
          Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("من المكتبة")
        }
      }

      if (state.scannedFolderName.isNotBlank()) {
        TechnicalBadge(
          text = "المصدر: ${state.scannedFolderName} • تم اختيار ${state.highlightCandidates.size} لقطات",
          containerColor = MaterialTheme.colorScheme.secondaryContainer,
          contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
      }

      Text("المدة المستهدفة للملخص: ${cfg.targetDurationSec} ثانية", style = MaterialTheme.typography.bodySmall)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(15, 20, 30, 45, 60).forEach { sec ->
          FilterChip(
            selected = cfg.targetDurationSec == sec,
            onClick = { onUpdateConfig { it.copy(targetDurationSec = sec) } },
            label = { LtrTechnicalText("${sec}s") },
          )
        }
      }
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(AspectRatioPreset.RATIO_9_16, AspectRatioPreset.RATIO_16_9, AspectRatioPreset.RATIO_1_1).forEach { r ->
          FilterChip(
            selected = cfg.aspectRatio == r,
            onClick = { onUpdateConfig { it.copy(aspectRatio = r) } },
            label = { LtrTechnicalText(r.ratioTag) },
          )
        }
      }

      OutlinedButton(onClick = onPickMusic, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (cfg.audioUriString.isBlank()) "إرفاق موسيقى للمزامنة الإيقاعية (اختياري)" else "تم إرفاق مسار موسيقي ✓")
      }

      state.highlightCandidates.forEachIndexed { idx, clip ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("${idx + 1}. ${clip.displayName}", maxLines = 1, overflow = TextOverflow.Ellipsis)
              LtrTechnicalText(
                text = "${AutomationOutputStorage.formatClock(clip.highlightStartMs)} -> ${AutomationOutputStorage.formatClock(clip.highlightEndMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            TechnicalBadge(text = "Score ${(clip.visualScore * 100).roundToInt()}")
          }
        }
      }

      Button(
        onClick = onExportHighlightReel,
        enabled = state.highlightCandidates.isNotEmpty() && !state.isBusy,
        modifier = Modifier.fillMaxWidth().testTag("export_highlight_reel_button"),
      ) {
        Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("إنتاج الملخص التلقائي MP4")
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TextPromoAndGeneratorsTab(
  state: AutomationStudioUiState,
  onUpdateTextConfig: ((TextToVideoConfig) -> TextToVideoConfig) -> Unit,
  onExportTextToVideo: () -> Unit,
  onUpdatePromoConfig: ((PromoConfig) -> PromoConfig) -> Unit,
  onPickPromoAudio: () -> Unit,
  onExportPromo: () -> Unit,
  onUpdateGenConfig: ((OverlayGeneratorConfig) -> OverlayGeneratorConfig) -> Unit,
  onExportGenerator: () -> Unit,
) {
  val tCfg = state.textToVideoConfig
  val pCfg = state.promoConfig
  val gCfg = state.generatorConfig

  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    // 1. TEXT-TO-VIDEO REELS + TTS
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
            text = "محول النصوص والمقالات إلى فيديو ريلز آلي",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          )
          TechnicalBadge(text = "${state.previewTextSlides.size} شرائح")
        }

        OutlinedTextField(
          value = tCfg.scriptText,
          onValueChange = { txt -> onUpdateTextConfig { it.copy(scriptText = txt) } },
          label = { Text("الصق المقال أو السكريبت هنا") },
          minLines = 3,
          maxLines = 6,
          modifier = Modifier.fillMaxWidth().testTag("text_to_video_input"),
        )

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          TextToVideoTheme.entries.forEach { theme ->
            FilterChip(
              selected = tCfg.theme == theme,
              onClick = { onUpdateTextConfig { it.copy(theme = theme) } },
              label = { Text(theme.labelAr) },
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("تعليق صوتي تلقائي متزامن عبر TTS", style = MaterialTheme.typography.bodySmall)
          Switch(
            checked = tCfg.enableTtsNarration,
            onCheckedChange = { b -> onUpdateTextConfig { it.copy(enableTtsNarration = b) } },
          )
        }

        Button(
          onClick = onExportTextToVideo,
          enabled = tCfg.scriptText.isNotBlank() && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("export_text_to_video_button"),
        ) {
          Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("إنشاء فيديو المقال + الصوت المتزامن")
        }
      }
    }

    // 2. FAST PROMO MAKER
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "صانع الملخص التشويقي السريع (Fast Promo)",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          PromoTemplateStyle.entries.forEach { st ->
            FilterChip(
              selected = pCfg.style == st,
              onClick = { onUpdatePromoConfig { it.copy(style = st) } },
              label = { Text(st.labelAr) },
            )
          }
        }
        OutlinedTextField(
          value = pCfg.badgeText,
          onValueChange = { v -> onUpdatePromoConfig { it.copy(badgeText = v) } },
          label = { Text("شارة العرض") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = pCfg.headline,
          onValueChange = { v -> onUpdatePromoConfig { it.copy(headline = v) } },
          label = { Text("العنوان الرئيسي الجاذب") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = pCfg.feature1,
          onValueChange = { v -> onUpdatePromoConfig { it.copy(feature1 = v) } },
          label = { Text("الميزة 1") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = pCfg.ctaText,
          onValueChange = { v -> onUpdatePromoConfig { it.copy(ctaText = v) } },
          label = { Text("دعوة الإجراء (CTA)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(onClick = onPickPromoAudio, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(if (pCfg.audioUriString.isBlank()) "موسيقى" else "تم الإرفاق ✓")
          }
          Button(
            onClick = onExportPromo,
            enabled = !state.isBusy,
            modifier = Modifier.weight(1f).testTag("export_promo_button"),
          ) {
            Icon(Icons.Default.Campaign, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("إنتاج البرومو")
          }
        }
      }
    }

    // 3. PROGRESS BAR & COUNTDOWN GENERATOR
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "مولد أشرطة التقدم والعدادات التنازلية",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          GeneratorWidgetStyle.entries.forEach { st ->
            FilterChip(
              selected = gCfg.style == st,
              onClick = { onUpdateGenConfig { it.copy(style = st) } },
              label = { Text(st.labelAr) },
            )
          }
        }
        OutlinedTextField(
          value = gCfg.labelText,
          onValueChange = { txt -> onUpdateGenConfig { it.copy(labelText = txt) } },
          label = { Text("نص العداد") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(5, 10, 15, 30, 60).forEach { sec ->
            FilterChip(
              selected = gCfg.durationSec == sec,
              onClick = { onUpdateGenConfig { it.copy(durationSec = sec) } },
              label = { LtrTechnicalText("${sec}s") },
            )
          }
        }
        Button(
          onClick = onExportGenerator,
          enabled = !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("export_countdown_button"),
        ) {
          Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("توليد فيديو العداد / شريط التقدم")
        }
      }
    }
  }
}
