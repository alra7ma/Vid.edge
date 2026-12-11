package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.db.entity.PersonalTemplateEntity
import com.example.domain.util.Formatters
import com.example.editor.AspectRatioPreset
import com.example.editor.BeatGridConfig
import com.example.editor.ClipAttributes
import com.example.editor.JumpPunchInConfig
import com.example.editor.RenderEstimate
import com.example.editor.SpeedRampPreset
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.VideoEditorUiState
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrimAndBeatSheet(
  clip: TimelineClip,
  beatGrid: BeatGridConfig,
  onTrimApply: (Long, Long) -> Unit,
  onMiddleCut: (Long, Long) -> Unit,
  onUpdateBeatGrid: (BeatGridConfig) -> Unit,
  onRunAutoBeatCut: () -> Unit,
  onInsertFreezeFrame: (Long) -> Unit,
  onDismiss: () -> Unit,
) {
  var trimStartMs by remember(clip.id) { mutableFloatStateOf(clip.trimStartMs.toFloat()) }
  var trimEndMs by remember(clip.id) { mutableFloatStateOf(clip.trimEndMs.toFloat()) }
  val spanMs = (clip.trimEndMs - clip.trimStartMs).coerceAtLeast(500L)
  var midCutStart by remember(clip.id) { mutableFloatStateOf((spanMs * 0.3f)) }
  var midCutEnd by remember(clip.id) { mutableFloatStateOf((spanMs * 0.6f)) }
  var freezeSec by remember { mutableFloatStateOf(2.0f) }

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("القص الدقيق وشبكة الإيقاع والمجمدة", style = MaterialTheme.typography.headlineSmall)

      Text(
        text = "نطاق القص (${Formatters.formatDuration(trimStartMs.roundToLong())} ← ${Formatters.formatDuration(trimEndMs.roundToLong())})",
        style = MaterialTheme.typography.labelLarge,
      )
      Text("بداية المقطع", style = MaterialTheme.typography.bodySmall)
      Slider(
        value = trimStartMs,
        onValueChange = { trimStartMs = it.coerceAtMost(trimEndMs - 300f) },
        valueRange = 0f..(clip.sourceDurationMs.toFloat().coerceAtLeast(500f)),
      )
      Text("نهاية المقطع", style = MaterialTheme.typography.bodySmall)
      Slider(
        value = trimEndMs,
        onValueChange = { trimEndMs = it.coerceAtLeast(trimStartMs + 300f) },
        valueRange = 0f..(clip.sourceDurationMs.toFloat().coerceAtLeast(500f)),
      )
      Button(
        onClick = {
          onTrimApply(trimStartMs.roundToLong(), trimEndMs.roundToLong())
          onDismiss()
        },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("تثبيت القص (يحترم وضع Ripple/Overwrite)")
      }

      HorizontalDivider()

      Text(
        text = "حذف الجزء الوسطي (${Formatters.formatDuration(midCutStart.roundToLong())} ← ${Formatters.formatDuration(midCutEnd.roundToLong())})",
        style = MaterialTheme.typography.labelLarge,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Slider(
          value = midCutStart,
          onValueChange = { midCutStart = it.coerceAtMost(midCutEnd - 250f) },
          valueRange = 0f..spanMs.toFloat(),
          modifier = Modifier.weight(1f),
        )
        Slider(
          value = midCutEnd,
          onValueChange = { midCutEnd = it.coerceAtLeast(midCutStart + 250f) },
          valueRange = 0f..spanMs.toFloat(),
          modifier = Modifier.weight(1f),
        )
      }
      OutlinedButton(
        onClick = {
          onMiddleCut(midCutStart.roundToLong(), midCutEnd.roundToLong())
          onDismiss()
        },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("حذف الجزء الأوسط وضم الطرفين تلقائياً")
      }

      HorizontalDivider()

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("شبكة الإيقاع المغناطيسية (Beat Grid)", style = MaterialTheme.typography.titleSmall)
          Text("تلتصق علامات القص بالنبضة الموسيقية تلقائياً", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
          checked = beatGrid.enabled,
          onCheckedChange = { onUpdateBeatGrid(beatGrid.copy(enabled = it)) },
        )
      }
      Text("سرعة الإيقاع: ${beatGrid.bpm} BPM (كل ${beatGrid.beatsPerCut} نبضة = ${beatGrid.autoCutIntervalMs}ms)", style = MaterialTheme.typography.bodySmall)
      Slider(
        value = beatGrid.bpm.toFloat(),
        onValueChange = { onUpdateBeatGrid(beatGrid.copy(bpm = it.roundToInt(), enabled = true)) },
        valueRange = 60f..180f,
      )
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1, 2, 4, 8).forEach { beats ->
          FilterChip(
            selected = beatGrid.beatsPerCut == beats,
            onClick = { onUpdateBeatGrid(beatGrid.copy(beatsPerCut = beats, enabled = true)) },
            label = { Text("كل $beats نبضة") },
          )
        }
      }
      OutlinedButton(
        onClick = {
          onRunAutoBeatCut()
          onDismiss()
        },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("تطبيق مقص الإيقاع التلقائي على المقطع")
      }

      HorizontalDivider()

      Text("تجميد اللقطة عند مؤشر الزمن (${String.format("%.1f", freezeSec)} ثانية)", style = MaterialTheme.typography.labelLarge)
      Slider(value = freezeSec, onValueChange = { freezeSec = it }, valueRange = 0.5f..8.0f)
      OutlinedButton(
        onClick = {
          onInsertFreezeFrame((freezeSec * 1000f).roundToLong())
          onDismiss()
        },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("إدراج تجميد لقطة Freeze Frame الآن")
      }
      Spacer(Modifier.height(14.dp))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpeedAndMotionSheet(
  clip: TimelineClip,
  onUpdateAttributes: ((ClipAttributes) -> ClipAttributes) -> Unit,
  onDismiss: () -> Unit,
) {
  val attr = clip.attributes
  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("السرعة، منحنيات الزمن، والعكس", style = MaterialTheme.typography.headlineSmall)

      Text("السرعة الثابتة: ${String.format("%.2fx", attr.speed)}", style = MaterialTheme.typography.titleSmall)
      Slider(
        value = attr.speed,
        onValueChange = { v -> onUpdateAttributes { it.copy(speed = (v * 20).roundToInt() / 20f, speedRampPreset = SpeedRampPreset.CONSTANT) } },
        valueRange = 0.25f..8.0f,
      )
      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0.25f, 0.5f, 1.0f, 1.5f, 2.0f, 4.0f, 8.0f).forEach { sp ->
          FilterChip(
            selected = kotlin.math.abs(attr.speed - sp) < 0.03f && attr.speedRampPreset == SpeedRampPreset.CONSTANT,
            onClick = { onUpdateAttributes { it.copy(speed = sp, speedRampPreset = SpeedRampPreset.CONSTANT) } },
            label = { LtrTechnicalText("${sp}x") },
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("تنعيم الحركة البطيئة (Frame Blending)", style = MaterialTheme.typography.titleSmall)
          Text("مزج الإطارات لتقليل التقطيع في 0.25x–0.5x", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
          checked = attr.frameBlendingSlowMo,
          onCheckedChange = { enabled -> onUpdateAttributes { it.copy(frameBlendingSlowMo = enabled) } },
        )
      }

      HorizontalDivider()

      Text("منحنيات السرعة المتدرجة (Speed Ramping)", style = MaterialTheme.typography.titleSmall)
      SpeedCurvePreviewCanvas(attributes = attr, modifier = Modifier.fillMaxWidth().height(72.dp))
      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SpeedRampPreset.entries.forEach { preset ->
          FilterChip(
            selected = attr.speedRampPreset == preset,
            onClick = {
              onUpdateAttributes {
                it.copy(
                  speedRampPreset = preset,
                  speedKeyframes = TimelineEngine.keyframesForPreset(preset),
                )
              }
            },
            label = { Text(preset.labelAr) },
          )
        }
      }

      HorizontalDivider()

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("عكس الفيديو (Reverse)", style = MaterialTheme.typography.titleSmall)
        Switch(
          checked = attr.isReversed,
          onCheckedChange = { rev -> onUpdateAttributes { it.copy(isReversed = rev, isBoomerang = if (rev) false else it.isBoomerang) } },
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("حلقة Boomerang (أمام + عكس)", style = MaterialTheme.typography.titleSmall)
        Switch(
          checked = attr.isBoomerang,
          onCheckedChange = { boom -> onUpdateAttributes { it.copy(isBoomerang = boom, isReversed = if (boom) false else it.isReversed) } },
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("كتم صوت هذا المقطع", style = MaterialTheme.typography.titleSmall)
        Switch(
          checked = attr.isMuted,
          onCheckedChange = { muted -> onUpdateAttributes { it.copy(isMuted = muted) } },
        )
      }
      Spacer(Modifier.height(14.dp))
    }
  }
}

@Composable
private fun SpeedCurvePreviewCanvas(attributes: ClipAttributes, modifier: Modifier = Modifier) {
  val lineColor = MaterialTheme.colorScheme.primary
  Canvas(modifier = modifier.padding(vertical = 4.dp)) {
    drawLine(Color(0x3394A3B8), Offset(0f, size.height * 0.72f), Offset(size.width, size.height * 0.72f), strokeWidth = 1f)
    val path = Path()
    val steps = 32
    for (i in 0..steps) {
      val f = i.toFloat() / steps.toFloat()
      val sp = TimelineEngine.evaluateSpeedAtFraction(attributes, f)
      val x = size.width * f
      val normY = (1f - ((sp - 0.25f) / 3.5f).coerceIn(0f, 1f))
      val y = normY * (size.height - 12f) + 6f
      if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, color = lineColor, style = Stroke(width = 3.5f))
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FramingAndStabilizeSheet(
  project: TimelineProjectState,
  clip: TimelineClip,
  isAnalyzing: Boolean,
  onSetAspectRatio: (AspectRatioPreset) -> Unit,
  onUpdateAttributes: ((ClipAttributes) -> ClipAttributes) -> Unit,
  onToggleEis: (Boolean, Float) -> Unit,
  onAnalyzeScenesAndBars: (autoTrimBlack: Boolean, autoCropBars: Boolean) -> Unit,
  onSplitAtDetectedScenes: () -> Unit,
  onDismiss: () -> Unit,
) {
  val attr = clip.attributes
  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("الأبعاد، التثبيت، الكاميرا، وكاشف المشاهد", style = MaterialTheme.typography.headlineSmall)

      Text("نسبة العرض (Aspect Ratio)", style = MaterialTheme.typography.titleSmall)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AspectRatioPreset.entries.forEach { preset ->
          FilterChip(
            selected = project.aspectRatio == preset,
            onClick = { onSetAspectRatio(preset) },
            label = { Text("${preset.ratioTag} · ${preset.labelAr}") },
          )
        }
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
          onClick = { onUpdateAttributes { it.copy(rotationDegrees = (it.rotationDegrees + 90f) % 360f) } },
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Default.Rotate90DegreesCw, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("تدوير 90°")
        }
        FilterChip(
          selected = attr.flipHorizontal,
          onClick = { onUpdateAttributes { it.copy(flipHorizontal = !it.flipHorizontal) } },
          label = { Text("قلب أفقي") },
        )
        FilterChip(
          selected = attr.flipVertical,
          onClick = { onUpdateAttributes { it.copy(flipVertical = !it.flipVertical) } },
          label = { Text("قلب عمودي") },
        )
      }

      HorizontalDivider()

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("تثبيت الاهتزاز البرمجي (Software EIS)", style = MaterialTheme.typography.titleSmall)
          Text("تقدير إزاحة الإطارات وتنعيم مسار الكاميرا بعد التصوير", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
          checked = attr.stabilizeEis,
          onCheckedChange = { enabled -> onToggleEis(enabled, attr.eisStrength) },
        )
      }
      if (attr.stabilizeEis) {
        Text("قوة التثبيت: ${(attr.eisStrength * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
        Slider(
          value = attr.eisStrength,
          onValueChange = { onUpdateAttributes { cur -> cur.copy(eisStrength = it) } },
          valueRange = 0.25f..1.0f,
        )
      }

      HorizontalDivider()

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("حركة الكاميرا (Ken Burns Pan & Zoom)", style = MaterialTheme.typography.titleSmall)
          Text("تقريب وتحريك ناعم عبر المقطع", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
          checked = attr.kenBurns.enabled,
          onCheckedChange = { en -> onUpdateAttributes { it.copy(kenBurns = it.kenBurns.copy(enabled = en)) } },
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("التقريب السريع للشروحات (Jump Punch-In)", style = MaterialTheme.typography.titleSmall)
          Text("تقريب فوري بنسبة 1.38x لإبراز التفاصيل", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
          checked = attr.jumpPunchIn.enabled,
          onCheckedChange = { en -> onUpdateAttributes { it.copy(jumpPunchIn = JumpPunchInConfig(enabled = en)) } },
        )
      }

      HorizontalDivider()

      Text("الفحص الذكي وقص الأشرطة السوداء", style = MaterialTheme.typography.titleSmall)
      if (isAnalyzing) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      }
      if (clip.detectedSceneCutsMs.isNotEmpty() || clip.detectedBlackRangesMs.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          TechnicalBadge(text = "مشاهد مرصودة: ${clip.detectedSceneCutsMs.size}")
          TechnicalBadge(text = "لقطات سوداء/متجمدة: ${clip.detectedBlackRangesMs.size}")
        }
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
          onClick = { onAnalyzeScenesAndBars(true, true) },
          modifier = Modifier.weight(1f),
          enabled = !isAnalyzing,
        ) {
          Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("فحص + تنظيف تلقائي", maxLines = 1)
        }
        OutlinedButton(
          onClick = { onAnalyzeScenesAndBars(false, true) },
          modifier = Modifier.weight(1f),
          enabled = !isAnalyzing,
        ) {
          Icon(Icons.Default.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("قص الأشرطة السوداء", maxLines = 1)
        }
      }
      if (clip.detectedSceneCutsMs.isNotEmpty()) {
        OutlinedButton(
          onClick = {
            onSplitAtDetectedScenes()
            onDismiss()
          },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("تقسيم المقطع عند نقاط تغيّر المشاهد (${clip.detectedSceneCutsMs.size})")
        }
      }
      Spacer(Modifier.height(14.dp))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TemplatesAndExportSheet(
  state: VideoEditorUiState,
  onUpdateOutput: (targetFps: Int?, targetHeight: Int?, hdrToSdr: Boolean?, useProxy: Boolean?, export4K: Boolean?, lossless: Boolean?, title: String?) -> Unit,
  onSaveTemplate: (name: String, category: String) -> Unit,
  onApplyTemplate: (PersonalTemplateEntity) -> Unit,
  onDeleteTemplate: (Long) -> Unit,
  onExportBundleZip: () -> Unit,
  onImportBundleZip: () -> Unit,
  onStartExport: () -> Unit,
  onPlayExportedVideo: (String, String) -> Unit,
  onDismiss: () -> Unit,
) {
  var titleInput by remember(state.project.title) { mutableStateOf(state.project.title) }
  var templateName by remember { mutableStateOf("") }

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("التصدير، البروكسي 4K، القوالب، والحزم المحمولة", style = MaterialTheme.typography.headlineSmall)

      OutlinedTextField(
        value = titleInput,
        onValueChange = {
          titleInput = it
          onUpdateOutput(null, null, null, null, null, null, it)
        },
        label = { Text("اسم المشروع (يحفظ تلقائياً في Room)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )

      Text("معدل الإطارات (FPS)", style = MaterialTheme.typography.titleSmall)
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(24, 30, 60).forEach { fps ->
          FilterChip(
            selected = state.project.targetFps == fps,
            onClick = { onUpdateOutput(fps, null, null, null, null, null, null) },
            label = { LtrTechnicalText("$fps FPS") },
          )
        }
      }

      Text("جودة التصدير المستهدفة", style = MaterialTheme.typography.titleSmall)
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(720 to "720p", 1080 to "1080p FHD", 2160 to "4K UHD").forEach { (h, label) ->
          FilterChip(
            selected = state.project.targetHeightPx == h,
            onClick = { onUpdateOutput(null, h, null, null, null, null, null) },
            label = { LtrTechnicalText(label) },
          )
        }
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
          Text("معاينة بروكسي 720p السلس", style = MaterialTheme.typography.titleSmall)
          Text("تحرير سلس لمقاطع 4K ثم التصدير بالأصلية", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = state.project.useProxyPreview, onCheckedChange = { onUpdateOutput(null, null, null, it, null, null, null) })
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("التصدير بالجودة الأصلية 4K عند الإتاحة", style = MaterialTheme.typography.titleSmall)
        Switch(checked = state.project.exportOriginal4K, onCheckedChange = { onUpdateOutput(null, null, null, null, it, null, null) })
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("تصحيح ألوان HDR إلى SDR تلقائياً", style = MaterialTheme.typography.titleSmall)
        Switch(checked = state.project.hdrToSdr, onCheckedChange = { onUpdateOutput(null, null, it, null, null, null, null) })
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
          Text("وضع القص السريع بدون إعادة ترميز", style = MaterialTheme.typography.titleSmall)
          Text("نسخ عينات MediaMuxer مباشرة عند عدم وجود مؤثرات بصرية", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = state.project.losslessFastTrim, onCheckedChange = { onUpdateOutput(null, null, null, null, null, it, null) })
      }

      val est: RenderEstimate = state.renderEstimate
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
      ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("مُقدّر التصدير المباشر (Render Estimator)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
          Text(est.modeLabelAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TechnicalBadge(text = "المدة: ${Formatters.formatDuration(est.estimatedDurationMs)}")
            TechnicalBadge(text = "الحجم المتوقع: ${Formatters.formatBytes(est.estimatedSizeBytes)}")
            TechnicalBadge(text = "~${est.estimatedRenderSeconds} ث")
          }
        }
      }

      if (state.isExporting) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          LinearProgressIndicator(progress = { state.exportProgress / 100f }, modifier = Modifier.fillMaxWidth())
          Text("${state.exportStageLabel} (${state.exportProgress}%)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
      }

      state.lastExportResult?.let { exported ->
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("تم التصدير: ${exported.displayName}", style = MaterialTheme.typography.titleSmall)
              Text(Formatters.formatBytes(exported.sizeBytes), style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { onPlayExportedVideo(exported.outputUriString, exported.displayName) }) {
              Text("تشغيل")
            }
          }
        }
      }

      Button(
        onClick = onStartExport,
        enabled = !state.isExporting,
        modifier = Modifier.fillMaxWidth().testTag("editor_confirm_export_btn"),
      ) {
        Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (state.isExporting) "جارٍ التصدير..." else "تصدير الفيديو النهائي")
      }

      HorizontalDivider()

      Text("القوالب الشخصية المحفوظة", style = MaterialTheme.typography.titleSmall)
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
          value = templateName,
          onValueChange = { templateName = it },
          label = { Text("اسم القالب") },
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
        Button(
          onClick = {
            onSaveTemplate(templateName, "مونتاج سريع")
            templateName = ""
          }
        ) {
          Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(4.dp))
          Text("حفظ")
        }
      }
      state.personalTemplates.forEach { tpl ->
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
          modifier = Modifier.fillMaxWidth().clickable { onApplyTemplate(tpl) },
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(tpl.name, style = MaterialTheme.typography.titleSmall)
              Text("${tpl.targetResolution} · ${tpl.targetFps}fps · استخدام ${tpl.usageCount}", style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { onDeleteTemplate(tpl.id) }) {
              Icon(Icons.Default.DeleteOutline, contentDescription = "حذف القالب", tint = MaterialTheme.colorScheme.error)
            }
          }
        }
      }

      HorizontalDivider()

      Text("حزمة المشروع المحمولة (.videhatak.zip)", style = MaterialTheme.typography.titleSmall)
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onExportBundleZip, modifier = Modifier.weight(1f)) {
          Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("تصدير حزمة .zip", maxLines = 1)
        }
        OutlinedButton(onClick = onImportBundleZip, modifier = Modifier.weight(1f)) {
          Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("استيراد حزمة", maxLines = 1)
        }
      }
      Spacer(Modifier.height(14.dp))
    }
  }
}
