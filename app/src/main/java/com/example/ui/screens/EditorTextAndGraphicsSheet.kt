package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Title
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.util.Formatters
import com.example.editor.EditorFontChoice
import com.example.editor.MotionTemplateLayer
import com.example.editor.MotionTemplateType
import com.example.editor.OverlayCorner
import com.example.editor.PathBrushStyle
import com.example.editor.QrOverlayConfig
import com.example.editor.TextAnimationType
import com.example.editor.TextLayerConfig
import com.example.editor.TimecodeStampConfig
import com.example.editor.TimecodeStampStyle
import com.example.editor.TimelineProjectState
import com.example.editor.WatermarkConfig
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorTextAndGraphicsSheet(
  project: TimelineProjectState,
  playheadMs: Long,
  activeBrushStyle: PathBrushStyle,
  activeDrawingColorArgb: Long,
  onAddTextLayer: (TextLayerConfig) -> Unit,
  onRemoveTextLayer: (String) -> Unit,
  onAddMotionTemplate: (MotionTemplateLayer) -> Unit,
  onRemoveMotionTemplate: (String) -> Unit,
  onStartInteractiveDraw: (PathBrushStyle, Long) -> Unit,
  onRemovePathDrawing: (String) -> Unit,
  onUpdateQrOverlay: (QrOverlayConfig) -> Unit,
  onUpdateTimecode: (TimecodeStampConfig) -> Unit,
  onUpdateWatermark: (WatermarkConfig) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var tabIdx by remember { mutableIntStateOf(0) }

  // Text form state
  var textInput by remember { mutableStateOf("أهلاً بكم في فيديوهاتك") }
  var selectedFont by remember { mutableStateOf(EditorFontChoice.CAIRO) }
  var selectedAnim by remember { mutableStateOf(TextAnimationType.FADE) }
  var fontSize by remember { mutableFloatStateOf(40f) }
  var textColor by remember { mutableLongStateOf(0xFFFFFFFF) }
  var enableGlow by remember { mutableStateOf(false) }
  var useVideoMatte by remember { mutableStateOf(false) }

  // Motion Template state
  var tplType by remember { mutableStateOf(MotionTemplateType.LOWER_THIRD) }
  var tplTitle by remember { mutableStateOf("أحمد العتيبي") }
  var tplSub by remember { mutableStateOf("صانع محتوى تقني ومونتاج") }
  var tplAccent by remember { mutableLongStateOf(0xFFE5B95C) }

  // Brush state
  var brushStyle by remember { mutableStateOf(activeBrushStyle) }
  var brushColor by remember { mutableLongStateOf(activeDrawingColorArgb) }

  val paletteColors = listOf(0xFFFFFFFFL, 0xFFE5B95CL, 0xFF38BDF8L, 0xFF34D399L, 0xFFFB7185L)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = Color(0xFF0F172A),
    contentColor = Color.White,
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column {
          Text("النصوص العربية، القوالب، والرسومات", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
          Text("خطوط مدمجة، قناع الفيديو، QR، علامة مائية، ورسم حر", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
        }
        TextButton(onClick = onDismiss) { Text("تم") }
      }

      TabRow(selectedTabIndex = tabIdx, containerColor = Color(0xFF111827), contentColor = Color(0xFFE5B95C)) {
        Tab(selected = tabIdx == 0, onClick = { tabIdx = 0 }, text = { Text("نصوص وقناع") })
        Tab(selected = tabIdx == 1, onClick = { tabIdx = 1 }, text = { Text("قوالب الحركة") })
        Tab(selected = tabIdx == 2, onClick = { tabIdx = 2 }, text = { Text("رسم · QR · هوية") })
      }

      LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().height(440.dp),
      ) {
        when (tabIdx) {
          0 -> {
            item {
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  OutlinedTextField(
                    value = textInput,
                    onValueChange = { textInput = it },
                    label = { Text("النص العربي") },
                    modifier = Modifier.fillMaxWidth().testTag("text_layer_input"),
                  )

                  Text("الخط العربي المدمج:", style = MaterialTheme.typography.labelLarge)
                  LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(EditorFontChoice.entries) { f ->
                      FilterChip(selected = selectedFont == f, onClick = { selectedFont = f }, label = { Text(f.labelAr) })
                    }
                  }

                  Text("حركة الظهور:", style = MaterialTheme.typography.labelLarge)
                  LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(TextAnimationType.entries) { a ->
                      FilterChip(selected = selectedAnim == a, onClick = { selectedAnim = a }, label = { Text(a.labelAr) })
                    }
                  }

                  Text("الحجم: ${fontSize.toInt()}sp", style = MaterialTheme.typography.labelSmall)
                  Slider(value = fontSize, onValueChange = { fontSize = it }, valueRange = 22f..84f)

                  Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("اللون:", style = MaterialTheme.typography.labelSmall)
                    paletteColors.forEach { argb ->
                      Box(
                        modifier =
                          Modifier.size(28.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .clickable { textColor = argb }
                            .then(
                              if (textColor == argb) Modifier.padding(2.dp) else Modifier
                            ),
                      )
                    }
                  }

                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text("توهج نيون (Glow)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = enableGlow, onCheckedChange = { enableGlow = it })
                  }

                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text("قالب الفيديو داخل حروف النص (Text Matte)", fontWeight = FontWeight.Bold, color = Color(0xFFE5B95C))
                      Text("تشغيل الفيديو حصراً داخل حروف النص فوق خلفية داكنة", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
                    }
                    Switch(
                      checked = useVideoMatte,
                      onCheckedChange = { useVideoMatte = it },
                      modifier = Modifier.testTag("text_matte_switch"),
                    )
                  }

                  Button(
                    onClick = {
                      if (textInput.isNotBlank()) {
                        onAddTextLayer(
                          TextLayerConfig(
                            id = UUID.randomUUID().toString(),
                            text = textInput,
                            font = selectedFont,
                            fontSizeSp = fontSize,
                            textColorArgb = textColor,
                            glowRadiusPx = if (enableGlow) 14f else 0f,
                            animation = selectedAnim,
                            startMs = playheadMs,
                            endMs = playheadMs + 5000L,
                            useVideoMatte = useVideoMatte,
                            posY = if (useVideoMatte) 0.5f else 0.78f,
                          )
                        )
                      }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("add_text_layer_btn"),
                  ) {
                    Icon(Icons.Default.Title, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (useVideoMatte) "تطبيق قناع الفيديو داخل النص" else "إضافة النص عند مؤشر الزمن")
                  }
                }
              }
            }

            items(project.textLayers, key = { it.id }) { layer ->
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(10.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(layer.text, fontWeight = FontWeight.Bold)
                    Text(
                      "${layer.font.labelAr} · ${if (layer.useVideoMatte) "Text Matte" else layer.animation.labelAr} · ${Formatters.formatDuration(layer.startMs)}",
                      style = MaterialTheme.typography.labelSmall,
                      color = Color(0xFF38BDF8),
                    )
                  }
                  IconButton(onClick = { onRemoveTextLayer(layer.id) }) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "حذف النص", tint = Color(0xFFFB7185))
                  }
                }
              }
            }
          }

          1 -> {
            motionTemplatesTabItems(
              project = project,
              playheadMs = playheadMs,
              tplType = tplType,
              onTplTypeChange = { tplType = it },
              tplTitle = tplTitle,
              onTplTitleChange = { tplTitle = it },
              tplSub = tplSub,
              onTplSubChange = { tplSub = it },
              tplAccent = tplAccent,
              onTplAccentChange = { tplAccent = it },
              paletteColors = paletteColors,
              onAddMotionTemplate = onAddMotionTemplate,
              onRemoveMotionTemplate = onRemoveMotionTemplate,
            )
          }

          2 -> {
            drawQrIdentityTabItems(
              project = project,
              brushStyle = brushStyle,
              onBrushStyleChange = { brushStyle = it },
              brushColor = brushColor,
              onBrushColorChange = { brushColor = it },
              paletteColors = paletteColors,
              onStartInteractiveDraw = onStartInteractiveDraw,
              onRemovePathDrawing = onRemovePathDrawing,
              onUpdateQrOverlay = onUpdateQrOverlay,
              onUpdateTimecode = onUpdateTimecode,
              onUpdateWatermark = onUpdateWatermark,
              onDismiss = onDismiss,
            )
          }
        }
      }
    }
  }
}
