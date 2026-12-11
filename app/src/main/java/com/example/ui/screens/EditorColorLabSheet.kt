package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.editor.ClipAttributes
import com.example.editor.ColorGradingConfig
import com.example.editor.ColorLabEngine
import com.example.editor.ColorWheelTint
import com.example.editor.DuotoneConfig
import com.example.editor.TimelineClip
import com.example.ui.components.TechnicalBadge
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ColorLabSheet(
  clip: TimelineClip,
  splitCompareEnabled: Boolean,
  splitCompareX: Float,
  broadcastZebra: Boolean,
  onToggleSplitCompare: () -> Unit,
  onSplitCompareXChange: (Float) -> Unit,
  onToggleZebra: () -> Unit,
  onEnterEyedropper: () -> Unit,
  onPickReferenceImage: (Uri) -> Unit,
  onImportCubeLut: (Uri) -> Unit,
  onUpdateAttributes: ((ClipAttributes) -> ClipAttributes) -> Unit,
  onDismiss: () -> Unit,
) {
  val cg = clip.attributes.colorGrading
  var tabIdx by remember { mutableIntStateOf(0) }

  val refImagePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) onPickReferenceImage(uri)
    }

  val cubeFilePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) onImportCubeLut(uri)
    }

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("مختبر الألوان الاحترافي", style = MaterialTheme.typography.headlineSmall)
        TextButton(
          onClick = {
            onUpdateAttributes { it.copy(colorGrading = ColorGradingConfig()) }
          }
        ) {
          Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("إعادة ضبط")
        }
      }

      // Live Compare & Broadcast Zebra Strip
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
          selected = splitCompareEnabled,
          onClick = onToggleSplitCompare,
          leadingIcon = { Icon(Icons.Default.Compare, contentDescription = null, modifier = Modifier.size(16.dp)) },
          label = { Text("مقارنة Before/After") },
        )
        FilterChip(
          selected = broadcastZebra,
          onClick = onToggleZebra,
          leadingIcon = { Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(16.dp)) },
          label = { Text("تنبيه Zebra") },
        )
      }
      if (splitCompareEnabled) {
        Text("موضع خط المقارنة: ${(splitCompareX * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
        Slider(value = splitCompareX, onValueChange = onSplitCompareXChange, valueRange = 0.05f..0.95f)
      }

      TabRow(selectedTabIndex = tabIdx) {
        Tab(selected = tabIdx == 0, onClick = { tabIdx = 0 }, text = { Text("أساسي ووضوح") })
        Tab(selected = tabIdx == 1, onClick = { tabIdx = 1 }, text = { Text("عجلات 3-Way") })
        Tab(selected = tabIdx == 2, onClick = { tabIdx = 2 }, text = { Text("LUT ومطابقة") })
      }

      when (tabIdx) {
        0 -> {
          GradingSlider("السطوع (Brightness)", cg.brightness, -0.45f..0.45f) { v ->
            onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(brightness = v)) }
          }
          GradingSlider("التباين (Contrast)", cg.contrast, 0.45f..1.75f) { v ->
            onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(contrast = v)) }
          }
          GradingSlider("التشبع (Saturation)", cg.saturation, 0f..2.0f) { v ->
            onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(saturation = v)) }
          }
          GradingSlider("الحرارة (Temperature)", cg.temperature, -1f..1f) { v ->
            onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(temperature = v)) }
          }
          GradingSlider("الصبغة (Tint)", cg.tint, -1f..1f) { v ->
            onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(tint = v)) }
          }
          GradingSlider("الوضوح والحدة (Clarity)", cg.clarity, 0f..1f) { v ->
            onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(clarity = v)) }
          }
          GradingSlider("تظليل الحواف (Vignette)", cg.vignette, 0f..1f) { v ->
            onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(vignette = v)) }
          }
        }
        1 -> {
          Text(
            text = "حرّك النقطة داخل كل عجلة لتلوين الظلال والدرجات الوسطى والإضاءات بدقة سينمائية:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ThreeWayWheelControl("الظلال\nShadows", cg.shadowsTint) { nextTint ->
              onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(shadowsTint = nextTint)) }
            }
            ThreeWayWheelControl("الوسطى\nMidtones", cg.midtonesTint) { nextTint ->
              onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(midtonesTint = nextTint)) }
            }
            ThreeWayWheelControl("الإضاءات\nHighlights", cg.highlightsTint) { nextTint ->
              onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(highlightsTint = nextTint)) }
            }
          }
        }
        2 -> {
          // Eyedropper WB + Reinhard Color Match
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = {
                onEnterEyedropper()
                onDismiss()
              },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.Colorize, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("قطّارة توازن الأبيض", maxLines = 1)
            }
            OutlinedButton(
              onClick = {
                refImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
              },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("مطابقة صورة Reinhard", maxLines = 1)
            }
          }

          HorizontalDivider()

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("فلاتر 3D LUT القياسية (.cube)", style = MaterialTheme.typography.titleSmall)
            OutlinedButton(onClick = { cubeFilePicker.launch(arrayOf("*/*")) }) {
              Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("استيراد .cube")
            }
          }
          if (!cg.customCubeLutName.isNullOrBlank()) {
            TechnicalBadge(text = "LUT مخصص نشط: ${cg.customCubeLutName}")
          }
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
              selected = cg.activeLutId == null && cg.customCubeLutText == null,
              onClick = {
                onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(activeLutId = null, customCubeLutText = null, customCubeLutName = null)) }
              },
              label = { Text("بدون LUT") },
            )
            ColorLabEngine.builtInLutPresets.forEach { lut ->
              FilterChip(
                selected = cg.activeLutId == lut.id,
                onClick = {
                  onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(activeLutId = lut.id, customCubeLutText = null, customCubeLutName = null)) }
                },
                label = { Text(lut.nameAr) },
              )
            }
          }

          HorizontalDivider()

          // Selective Color Splash
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text("العزل اللوني الانتقائي (Color Splash)", style = MaterialTheme.typography.titleSmall)
              Text("إبقاء درجة لونية واحدة وتحويل البقية لأبيض وأسود", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
              checked = cg.colorSplash.enabled,
              onCheckedChange = { en ->
                onUpdateAttributes { attr -> attr.copy(colorGrading = attr.colorGrading.copy(colorSplash = attr.colorGrading.colorSplash.copy(enabled = en))) }
              },
            )
          }
          if (cg.colorSplash.enabled) {
            Box(
              modifier =
                Modifier.fillMaxWidth()
                  .height(14.dp)
                  .clip(RoundedCornerShape(8.dp))
                  .background(
                    Brush.horizontalGradient(
                      listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                    )
                  )
            )
            GradingSlider("درجة اللون المحتفظ بها (${cg.colorSplash.targetHueDeg.roundToInt()}°)", cg.colorSplash.targetHueDeg, 0f..360f) { v ->
              onUpdateAttributes { attr -> attr.copy(colorGrading = attr.colorGrading.copy(colorSplash = attr.colorGrading.colorSplash.copy(targetHueDeg = v))) }
            }
            GradingSlider("نطاق التسامح اللوني", cg.colorSplash.hueRangeDeg, 12f..85f) { v ->
              onUpdateAttributes { attr -> attr.copy(colorGrading = attr.colorGrading.copy(colorSplash = attr.colorGrading.colorSplash.copy(hueRangeDeg = v))) }
            }
          }

          HorizontalDivider()

          // Duotone
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("التلوين الثنائي (Duotone)", style = MaterialTheme.typography.titleSmall)
            Switch(
              checked = cg.duotone.enabled,
              onCheckedChange = { en ->
                onUpdateAttributes { attr -> attr.copy(colorGrading = attr.colorGrading.copy(duotone = attr.colorGrading.duotone.copy(enabled = en))) }
              },
            )
          }
          if (cg.duotone.enabled) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              listOf(
                Triple("نيلي وذهبي", DuotoneConfig(true, 0.06f, 0.14f, 0.34f, 0.96f, 0.74f, 0.32f), Color(0xFFE5B95C)),
                Triple("بنفسجي وسماوي", DuotoneConfig(true, 0.18f, 0.04f, 0.36f, 0.22f, 0.88f, 0.96f), Color(0xFF38BDF8)),
                Triple("قرمزي وعاجي", DuotoneConfig(true, 0.34f, 0.04f, 0.12f, 0.98f, 0.92f, 0.82f), Color(0xFFFB7185)),
                Triple("زمردي وليموني", DuotoneConfig(true, 0.03f, 0.24f, 0.16f, 0.78f, 0.98f, 0.36f), Color(0xFF34D399)),
              ).forEach { (title, cfg, swatch) ->
                FilterChip(
                  selected = kotlin.math.abs(cg.duotone.shadowR - cfg.shadowR) < 0.02f,
                  onClick = {
                    onUpdateAttributes { it.copy(colorGrading = it.colorGrading.copy(duotone = cfg)) }
                  },
                  leadingIcon = { Icon(Icons.Default.FilterVintage, contentDescription = null, tint = swatch, modifier = Modifier.size(16.dp)) },
                  label = { Text(title) },
                )
              }
            }
          }
        }
      }

      Spacer(Modifier.height(14.dp))
    }
  }
}

@Composable
private fun GradingSlider(
  label: String,
  value: Float,
  range: ClosedFloatingPointRange<Float>,
  onValueChange: (Float) -> Unit,
) {
  Column {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      Text(label, style = MaterialTheme.typography.bodySmall)
      Text(String.format("%.2f", value), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }
    Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onValueChange, valueRange = range)
  }
}

@Composable
private fun ThreeWayWheelControl(
  title: String,
  tint: ColorWheelTint,
  onChange: (ColorWheelTint) -> Unit,
) {
  Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Box(
      modifier =
        Modifier.size(86.dp)
          .clip(CircleShape)
          .background(
            Brush.sweepGradient(
              listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
            )
          )
          .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
          .pointerInput(Unit) {
            detectDragGestures { change, _ ->
              change.consume()
              val nx = ((change.position.x / size.width) - 0.5f) * 2f
              val ny = ((change.position.y / size.height) - 0.5f) * 2f
              onChange(
                ColorWheelTint(
                  redOffset = (nx * 0.25f).coerceIn(-0.35f, 0.35f),
                  greenOffset = (-ny * 0.22f).coerceIn(-0.35f, 0.35f),
                  blueOffset = (-nx * 0.25f).coerceIn(-0.35f, 0.35f),
                )
              )
            }
          }
          .pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { onChange(ColorWheelTint()) })
          },
      contentAlignment = Alignment.Center,
    ) {
      Canvas(modifier = Modifier.size(86.dp)) {
        val cx = size.width * 0.5f + (tint.redOffset / 0.35f) * (size.width * 0.35f)
        val cy = size.height * 0.5f - (tint.greenOffset / 0.35f) * (size.height * 0.35f)
        drawCircle(Color(0x99000000), radius = size.width * 0.42f)
        drawCircle(Color.White, radius = 6.dp.toPx(), center = Offset(cx, cy))
      }
    }
    Text(title, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
  }
}
