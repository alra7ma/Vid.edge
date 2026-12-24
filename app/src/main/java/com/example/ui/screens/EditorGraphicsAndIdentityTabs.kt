package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.util.Formatters
import com.example.editor.MotionTemplateLayer
import com.example.editor.MotionTemplateType
import com.example.editor.OverlayCorner
import com.example.editor.PathBrushStyle
import com.example.editor.QrOverlayConfig
import com.example.editor.TimecodeStampConfig
import com.example.editor.TimecodeStampStyle
import com.example.editor.TimelineProjectState
import com.example.editor.WatermarkConfig
import java.util.UUID

internal fun LazyListScope.motionTemplatesTabItems(
  project: TimelineProjectState,
  playheadMs: Long,
  tplType: MotionTemplateType,
  onTplTypeChange: (MotionTemplateType) -> Unit,
  tplTitle: String,
  onTplTitleChange: (String) -> Unit,
  tplSub: String,
  onTplSubChange: (String) -> Unit,
  tplAccent: Long,
  onTplAccentChange: (Long) -> Unit,
  paletteColors: List<Long>,
  onAddMotionTemplate: (MotionTemplateLayer) -> Unit,
  onRemoveMotionTemplate: (String) -> Unit,
) {
  item {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("اختر نوع القالب المتحرك:", style = MaterialTheme.typography.labelLarge)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          items(MotionTemplateType.entries) { t ->
            FilterChip(selected = tplType == t, onClick = { onTplTypeChange(t) }, label = { Text(t.labelAr) })
          }
        }
        OutlinedTextField(
          value = tplTitle,
          onValueChange = onTplTitleChange,
          label = { Text("العنوان الرئيسي") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = tplSub,
          onValueChange = onTplSubChange,
          label = { Text("النص الفرعي / الوصف") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          Text("لون الهوية:", style = MaterialTheme.typography.labelSmall)
          paletteColors.forEach { argb ->
            Box(
              modifier =
                Modifier.size(26.dp)
                  .clip(CircleShape)
                  .background(Color(argb))
                  .clickable { onTplAccentChange(argb) },
            )
          }
        }
        Button(
          onClick = {
            onAddMotionTemplate(
              MotionTemplateLayer(
                id = UUID.randomUUID().toString(),
                type = tplType,
                primaryTitle = tplTitle.ifBlank { tplType.labelAr },
                secondarySubtitle = tplSub,
                accentColorArgb = tplAccent,
                startMs = playheadMs,
                durationMs = 3800L,
              )
            )
          },
          modifier = Modifier.fillMaxWidth().testTag("add_motion_template_btn"),
        ) {
          Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("إدراج القالب في المشهد")
        }
      }
    }
  }

  items(project.motionTemplates, key = { it.id }) { tpl ->
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("${tpl.type.labelAr}: ${tpl.primaryTitle}", fontWeight = FontWeight.Bold)
          Text("يبدأ عند ${Formatters.formatDuration(tpl.startMs)}", style = MaterialTheme.typography.labelSmall, color = Color(0xFFE5B95C))
        }
        IconButton(onClick = { onRemoveMotionTemplate(tpl.id) }) {
          Icon(Icons.Default.DeleteOutline, contentDescription = "حذف القالب", tint = Color(0xFFFB7185))
        }
      }
    }
  }
}

internal fun LazyListScope.drawQrIdentityTabItems(
  project: TimelineProjectState,
  brushStyle: PathBrushStyle,
  onBrushStyleChange: (PathBrushStyle) -> Unit,
  brushColor: Long,
  onBrushColorChange: (Long) -> Unit,
  paletteColors: List<Long>,
  onStartInteractiveDraw: (PathBrushStyle, Long) -> Unit,
  onRemovePathDrawing: (String) -> Unit,
  onUpdateQrOverlay: (QrOverlayConfig) -> Unit,
  onUpdateTimecode: (TimecodeStampConfig) -> Unit,
  onUpdateWatermark: (WatermarkConfig) -> Unit,
  onDismiss: () -> Unit,
) {
  item {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Default.Brush, contentDescription = null, tint = Color(0xFFE5B95C))
          Text("الرسم التوضيحي والأسهم المتحركة (Path Reveal)", style = MaterialTheme.typography.titleSmall)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          items(PathBrushStyle.entries) { st ->
            FilterChip(selected = brushStyle == st, onClick = { onBrushStyleChange(st) }, label = { Text(st.labelAr) })
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          paletteColors.forEach { argb ->
            Box(
              modifier = Modifier.size(26.dp).clip(CircleShape).background(Color(argb)).clickable { onBrushColorChange(argb) },
            )
          }
        }
        Button(
          onClick = {
            onStartInteractiveDraw(brushStyle, brushColor)
            onDismiss()
          },
          modifier = Modifier.fillMaxWidth().testTag("start_interactive_draw_btn"),
        ) {
          Text("ارسم بإصبعك فوق الفيديو الآن")
        }
      }
    }
  }

  items(project.pathDrawings, key = { it.id }) { draw ->
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("${draw.title} (${draw.points.size} نقطة)", modifier = Modifier.weight(1f))
        IconButton(onClick = { onRemovePathDrawing(draw.id) }) {
          Icon(Icons.Default.DeleteOutline, contentDescription = "حذف الرسم", tint = Color(0xFFFB7185))
        }
      }
    }
  }

  item {
    val qr = project.qrOverlay
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.QrCode2, contentDescription = null, tint = Color(0xFF38BDF8))
            Text("رمز QR ديناميكي داخل الفيديو", style = MaterialTheme.typography.titleSmall)
          }
          Switch(checked = qr.enabled, onCheckedChange = { onUpdateQrOverlay(qr.copy(enabled = it)) })
        }
        OutlinedTextField(
          value = qr.contentUrl,
          onValueChange = { onUpdateQrOverlay(qr.copy(contentUrl = it)) },
          label = { Text("الرابط أو النص") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = qr.caption,
          onValueChange = { onUpdateQrOverlay(qr.copy(caption = it)) },
          label = { Text("وصف مختصر أسفل الرمز") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          items(OverlayCorner.entries) { c ->
            FilterChip(selected = qr.corner == c, onClick = { onUpdateQrOverlay(qr.copy(corner = c)) }, label = { Text(c.labelAr) })
          }
        }
      }
    }
  }

  item {
    val tc = project.timecodeStamp
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Timer, contentDescription = null, tint = Color(0xFF34D399))
            Text("طابع الوقت / التاريخ (Timecode)", style = MaterialTheme.typography.titleSmall)
          }
          Switch(checked = tc.enabled, onCheckedChange = { onUpdateTimecode(tc.copy(enabled = it)) })
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          items(TimecodeStampStyle.entries) { st ->
            FilterChip(selected = tc.style == st, onClick = { onUpdateTimecode(tc.copy(style = st)) }, label = { Text(st.labelAr) })
          }
        }
      }
    }
  }

  item {
    val wm = project.watermark
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("علامة مائية (ثابتة أو مرتدة ضد السرقة)", style = MaterialTheme.typography.titleSmall)
          Switch(
            checked = wm.enabled,
            onCheckedChange = { onUpdateWatermark(wm.copy(enabled = it)) },
            modifier = Modifier.testTag("watermark_enable_switch"),
          )
        }
        OutlinedTextField(
          value = wm.text,
          onValueChange = { onUpdateWatermark(wm.copy(text = it)) },
          label = { Text("نص العلامة المائية") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("حركة مرتدة مستمرة (Anti-Piracy Bounce)", style = MaterialTheme.typography.bodySmall)
          Switch(
            checked = wm.isBouncing,
            onCheckedChange = { onUpdateWatermark(wm.copy(isBouncing = it)) },
            modifier = Modifier.testTag("watermark_bounce_switch"),
          )
        }
        Text("الشفافية: ${(wm.opacity * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
        Slider(
          value = wm.opacity,
          onValueChange = { onUpdateWatermark(wm.copy(opacity = it)) },
          valueRange = 0.15f..1.0f,
        )
      }
    }
  }
}
