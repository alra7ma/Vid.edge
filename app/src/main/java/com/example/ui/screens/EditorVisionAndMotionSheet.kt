package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.SentimentSatisfiedAlt
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.example.domain.util.Formatters
import com.example.editor.ObjectAttachMode
import com.example.editor.SmilingFrameCandidate
import com.example.editor.TimelineClip
import com.example.editor.TimelineProjectState
import com.example.ui.components.TechnicalBadge
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorVisionAndMotionSheet(
  project: TimelineProjectState,
  clip: TimelineClip,
  isAnalyzing: Boolean,
  smilingCandidates: List<SmilingFrameCandidate>,
  onScanFacesAndBlur: (Boolean) -> Unit,
  onToggleFaceBlur: (Boolean, Float) -> Unit,
  onToggleFaceExclusion: (Int) -> Unit,
  onScanObjects: () -> Unit,
  onUpdateObjectBinding: (Int, ObjectAttachMode, String) -> Unit,
  onEnableAutoReframe: () -> Unit,
  onDisableAutoReframe: () -> Unit,
  onFindBestSmilingFrames: () -> Unit,
  onInsertSmilingFreezeFrame: (SmilingFrameCandidate) -> Unit,
  onAddManualBlur: (Float, Float, Float, Float) -> Unit,
  onAddManualBlurKeyframe: (String, Float, Float, Float, Float) -> Unit,
  onRemoveManualBlur: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var tabIdx by remember { mutableIntStateOf(0) }
  var blurStrength by remember(clip.id) { mutableFloatStateOf(clip.attributes.faceBlurIntensity) }
  var manualX by remember { mutableFloatStateOf(0.5f) }
  var manualY by remember { mutableFloatStateOf(0.5f) }
  var manualW by remember { mutableFloatStateOf(0.24f) }
  var manualH by remember { mutableFloatStateOf(0.20f) }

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
          Text("الذكاء البصري المحلي (ML Kit)", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
          Text("معالجة كاملة على الجهاز لحماية الخصوصية والتتبع", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
        }
        TextButton(onClick = onDismiss) { Text("تم") }
      }

      if (isAnalyzing) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
      }

      TabRow(selectedTabIndex = tabIdx, containerColor = Color(0xFF111827), contentColor = Color(0xFFE5B95C)) {
        Tab(selected = tabIdx == 0, onClick = { tabIdx = 0 }, text = { Text("تغبيش الوجوه") })
        Tab(selected = tabIdx == 1, onClick = { tabIdx = 1 }, text = { Text("تتبع الأجسام") })
        Tab(selected = tabIdx == 2, onClick = { tabIdx = 2 }, text = { Text("التأطير والابتسامة") })
      }

      LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().height(430.dp),
      ) {
        when (tabIdx) {
          0 -> {
            item {
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                      Icon(Icons.Default.Face, contentDescription = null, tint = Color(0xFFE5B95C))
                      Text("تغبيش الوجوه التلقائي (الخصوصية)", style = MaterialTheme.typography.titleSmall)
                    }
                    Switch(
                      checked = clip.attributes.autoFaceBlurEnabled,
                      onCheckedChange = { onToggleFaceBlur(it, blurStrength) },
                      modifier = Modifier.testTag("vision_face_blur_switch"),
                    )
                  }
                  Text("قوة التغبيش: ${(blurStrength * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
                  Slider(
                    value = blurStrength,
                    onValueChange = {
                      blurStrength = it
                      if (clip.attributes.autoFaceBlurEnabled) onToggleFaceBlur(true, it)
                    },
                    valueRange = 0.2f..1.0f,
                  )
                  Button(
                    onClick = { onScanFacesAndBlur(true) },
                    enabled = !isAnalyzing,
                    modifier = Modifier.fillMaxWidth().testTag("vision_scan_faces_btn"),
                  ) {
                    Icon(Icons.Default.BlurOn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("فحص وكشف الوجوه في المقطع")
                  }
                }
              }
            }

            if (clip.attributes.trackedFaces.isNotEmpty()) {
              item {
                Text("الوجوه المكتشفة (اضغط للاستثناء من التغبيش):", style = MaterialTheme.typography.labelLarge, color = Color(0xFFE5B95C))
              }
              items(clip.attributes.trackedFaces, key = { it.clusterId }) { face ->
                Card(
                  colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
                  border = BorderStroke(1.dp, if (face.excludedFromBlur) Color(0xFF34D399) else Color(0xFF334155)),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Column {
                      Text(face.labelAr, fontWeight = FontWeight.Bold)
                      Text(
                        "${face.detections.size} إطارات متتبعة · X=${(face.sampleCenterX * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF94A3B8),
                      )
                    }
                    FilterChip(
                      selected = face.excludedFromBlur,
                      onClick = { onToggleFaceExclusion(face.clusterId) },
                      label = { Text(if (face.excludedFromBlur) "مستثنى (واضح)" else "مغبّش") },
                    )
                  }
                }
              }
            }

            item {
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  Text("منطقة تغبيش يدوية متحركة (Keyframes)", style = MaterialTheme.typography.titleSmall, color = Color(0xFF38BDF8))
                  Text("اضبط الموضع والأبعاد وأضف منطقة التغبيش ثم حركها بمفاتيح الزمن", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
                  Text("أفقي X: ${(manualX * 100).roundToInt()}% · رأسي Y: ${(manualY * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Slider(value = manualX, onValueChange = { manualX = it }, valueRange = 0.08f..0.92f, modifier = Modifier.weight(1f))
                    Slider(value = manualY, onValueChange = { manualY = it }, valueRange = 0.08f..0.92f, modifier = Modifier.weight(1f))
                  }
                  Text("العرض: ${(manualW * 100).roundToInt()}% · الارتفاع: ${(manualH * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Slider(value = manualW, onValueChange = { manualW = it }, valueRange = 0.08f..0.60f, modifier = Modifier.weight(1f))
                    Slider(value = manualH, onValueChange = { manualH = it }, valueRange = 0.08f..0.60f, modifier = Modifier.weight(1f))
                  }
                  OutlinedButton(
                    onClick = { onAddManualBlur(manualX, manualY, manualW, manualH) },
                    modifier = Modifier.fillMaxWidth().testTag("vision_add_manual_blur_btn"),
                  ) {
                    Text("+ إضافة منطقة تغبيش عند مؤشر الزمن")
                  }
                }
              }
            }

            items(clip.attributes.manualBlurRegions, key = { it.id }) { region ->
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(10.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(region.title, fontWeight = FontWeight.Bold)
                    Text("${region.keyframes.size} نقاط مفتاحية (Keyframes)", style = MaterialTheme.typography.labelSmall, color = Color(0xFF38BDF8))
                  }
                  TextButton(onClick = { onAddManualBlurKeyframe(region.id, manualX, manualY, manualW, manualH) }) {
                    Text("+ موضع حالي")
                  }
                  IconButton(onClick = { onRemoveManualBlur(region.id) }) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "حذف التغبيش", tint = Color(0xFFFB7185))
                  }
                }
              }
            }
          }

          1 -> {
            item {
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.TrackChanges, contentDescription = null, tint = Color(0xFF38BDF8))
                    Text("تتبع الأجسام المتحركة (ML Kit Object Tracking)", style = MaterialTheme.typography.titleSmall)
                  }
                  Text(
                    "اربط تغبيشاً أو سهماً توجيهياً أو تسمية نصية فوق أي جسم متحرك طوال المقطع",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                  )
                  Button(
                    onClick = onScanObjects,
                    enabled = !isAnalyzing,
                    modifier = Modifier.fillMaxWidth().testTag("vision_track_objects_btn"),
                  ) {
                    Text("رصد وتتبع الأجسام المتحركة الآن")
                  }
                }
              }
            }

            items(clip.attributes.trackedObjects, key = { it.trackingId }) { obj ->
              var labelDraft by remember(obj.trackingId, obj.customLabelText) { mutableStateOf(obj.customLabelText) }
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(obj.labelAr, fontWeight = FontWeight.Bold)
                    TechnicalBadge(text = "${obj.samples.size} إطارات")
                  }
                  LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ObjectAttachMode.entries) { mode ->
                      FilterChip(
                        selected = obj.attachMode == mode,
                        onClick = { onUpdateObjectBinding(obj.trackingId, mode, labelDraft) },
                        label = { Text(mode.labelAr) },
                      )
                    }
                  }
                  if (obj.attachMode != ObjectAttachMode.BLUR) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                      OutlinedTextField(
                        value = labelDraft,
                        onValueChange = { labelDraft = it },
                        label = { Text("نص السهم / التسمية") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                      )
                      Button(onClick = { onUpdateObjectBinding(obj.trackingId, obj.attachMode, labelDraft) }) {
                        Text("تطبيق")
                      }
                    }
                  }
                }
              }
            }
          }

          2 -> {
            item {
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.CenterFocusStrong, contentDescription = null, tint = Color(0xFFE5B95C))
                    Text("إعادة التأطير الذكي (16:9 ← 9:16)", style = MaterialTheme.typography.titleSmall)
                  }
                  Text(
                    "يتبع وجه المتحدث تلقائياً ليظل في منتصف الكادر الطولي للريلز والشورتس.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                  )
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                      onClick = onEnableAutoReframe,
                      enabled = !isAnalyzing,
                      modifier = Modifier.weight(1f).testTag("vision_auto_reframe_btn"),
                    ) {
                      Text(if (clip.attributes.autoReframe.enabled) "تحديث 9:16" else "تفعيل 9:16 ذكي")
                    }
                    if (clip.attributes.autoReframe.enabled) {
                      OutlinedButton(onClick = onDisableAutoReframe) {
                        Text("إيقاف")
                      }
                    }
                  }
                  if (clip.attributes.autoReframe.enabled) {
                    TechnicalBadge(
                      text = "نشط: ${project.aspectRatio.ratioTag} · ${clip.attributes.autoReframe.samples.size} نقطة تتبع",
                      containerColor = Color(0xFF0A3829),
                      contentColor = Color(0xFF34D399),
                    )
                  }
                }
              }
            }

            item {
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.SentimentSatisfiedAlt, contentDescription = null, tint = Color(0xFF34D399))
                    Text("كاشف أفضل لقطة مبتسمة للمصغرات", style = MaterialTheme.typography.titleSmall)
                  }
                  Button(
                    onClick = onFindBestSmilingFrames,
                    enabled = !isAnalyzing,
                    modifier = Modifier.fillMaxWidth().testTag("vision_best_smile_btn"),
                  ) {
                    Text("البحث عن أفضل لقطات الابتسامة")
                  }
                }
              }
            }

            items(smilingCandidates, key = { it.previewUriString }) { candidate ->
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(10.dp),
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Image(
                    painter = rememberAsyncImagePainter(candidate.previewUriString),
                    contentDescription = "لقطة مبتسمة",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)),
                  )
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("نسبة الابتسامة: ${(candidate.smileScore * 100).roundToInt()}%", fontWeight = FontWeight.Bold, color = Color(0xFF34D399))
                    Text("التوقيت: ${Formatters.formatDuration(candidate.timestampMs)}", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
                  }
                  Button(onClick = { onInsertSmilingFreezeFrame(candidate) }) {
                    Text("إدراج")
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}
