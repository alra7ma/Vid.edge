package com.example.ui.screens

import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.capture.CameraColorFilter
import com.example.data.local.db.entity.TeleprompterScriptEntity
import com.example.editor.automation.AutomationOutputStorage
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.CaptureStudioUiState
import com.example.ui.viewmodel.CaptureStudioViewModel
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun TeleprompterTelemetryCanvas(
  state: CaptureStudioUiState,
  showZebra: Boolean,
  showFocusPeaking: Boolean,
  showGrid: Boolean,
  showEyeLine: Boolean,
  showHorizon: Boolean,
  horizonRollDeg: Float,
) {
  val zebraColor = MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
  val peakingColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.85f)
  val levelOkColor = MaterialTheme.colorScheme.primary
  Canvas(modifier = Modifier.fillMaxSize()) {
    if (showZebra) {
      state.telemetry.zebraCellsNormalized.forEach { (nx, ny) ->
        drawLine(zebraColor, Offset(nx * size.width - 6f, ny * size.height - 6f), Offset(nx * size.width + 6f, ny * size.height + 6f), strokeWidth = 3f)
      }
    }
    if (showFocusPeaking) {
      state.telemetry.focusPeakingNormalized.forEach { (nx, ny) ->
        drawCircle(peakingColor, radius = 3.2f, center = Offset(nx * size.width, ny * size.height))
      }
    }
    if (showGrid) {
      val gColor = Color.White.copy(alpha = 0.3f)
      drawLine(gColor, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), 1.5f)
      drawLine(gColor, Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height), 1.5f)
      drawLine(gColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), 1.5f)
      drawLine(gColor, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f), 1.5f)
    }
    if (showEyeLine) {
      val eyeY = size.height * 0.24f
      drawLine(levelOkColor.copy(alpha = 0.7f), Offset(0f, eyeY), Offset(size.width, eyeY), strokeWidth = 2.5f)
    }
    if (showHorizon) {
      val rad = Math.toRadians(horizonRollDeg.toDouble())
      val cx = size.width / 2f; val cy = size.height / 2f
      val len = 64f
      val dx = (cos(rad) * len).toFloat()
      val dy = (sin(rad) * len).toFloat()
      val c = if (abs(horizonRollDeg) < 2.2f) levelOkColor else Color.White.copy(alpha = 0.75f)
      drawLine(c, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), strokeWidth = 3.5f)
    }
  }
}

@Composable
internal fun TeleprompterTopOverlayBar(
  targetSec: Int,
  recordedMs: Long,
  isRecording: Boolean,
  torchEnabled: Boolean,
  aeAfLocked: Boolean,
  boundCamera: Camera?,
  onToggleCamera: () -> Unit,
  onToggleTorch: () -> Unit,
  onToggleAeAfLock: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.fillMaxWidth().padding(10.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    val remSec = (targetSec - (recordedMs / 1000L).toInt()).coerceAtLeast(0)
    TechnicalBadge(
      text = if (isRecording) "REC ${AutomationOutputStorage.formatClock(recordedMs)} • -${remSec}s" else "جاهز • الهدف ${targetSec}s",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      IconButton(
        onClick = onToggleCamera,
        modifier = Modifier.size(48.dp).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
      ) {
        Icon(Icons.Default.Cameraswitch, contentDescription = "تبديل الكاميرا", tint = Color.White, modifier = Modifier.size(20.dp))
      }
      IconButton(
        onClick = {
          onToggleTorch()
          boundCamera?.cameraControl?.enableTorch(!torchEnabled)
        },
        modifier = Modifier.size(48.dp).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
      ) {
        Icon(Icons.Default.FlashOn, contentDescription = "الفلاش", tint = if (torchEnabled) MaterialTheme.colorScheme.primary else Color.White, modifier = Modifier.size(20.dp))
      }
      IconButton(
        onClick = {
          val cam = boundCamera
          if (cam != null) {
            val next = !aeAfLocked
            onToggleAeAfLock()
            if (next) {
              val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
              val action = FocusMeteringAction.Builder(factory.createPoint(0.5f, 0.5f), FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB)
                .disableAutoCancel()
                .build()
              cam.cameraControl.startFocusAndMetering(action)
            } else {
              cam.cameraControl.cancelFocusAndMetering()
            }
          }
        },
        modifier = Modifier.size(48.dp).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
      ) {
        Icon(Icons.Default.Lock, contentDescription = "قفل AE/AF/AWB", tint = if (aeAfLocked) MaterialTheme.colorScheme.primary else Color.White, modifier = Modifier.size(20.dp))
      }
    }
  }
}

@Composable
internal fun TeleprompterMiniHistogram(
  bars: List<Float>,
  modifier: Modifier = Modifier,
) {
  val histBarColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
  Canvas(
    modifier =
      modifier
        .padding(10.dp)
        .size(width = 96.dp, height = 36.dp)
        .clip(RoundedCornerShape(6.dp))
        .background(Color.Black.copy(alpha = 0.55f))
        .padding(4.dp)
  ) {
    if (bars.isNotEmpty()) {
      val bw = size.width / bars.size
      bars.forEachIndexed { i, v ->
        val bh = (v * size.height).coerceAtLeast(1f)
        drawRect(histBarColor, topLeft = Offset(i * bw, size.height - bh), size = androidx.compose.ui.geometry.Size(bw * 0.78f, bh))
      }
    }
  }
}

@Composable
internal fun TeleprompterRecordControlsRow(
  isRecording: Boolean,
  isPaused: Boolean,
  autoScrollRunning: Boolean,
  onStartClick: () -> Unit,
  onToggleAutoScroll: () -> Unit,
  onPauseResume: () -> Unit,
  onStop: () -> Unit,
) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    if (!isRecording) {
      Button(
        onClick = onStartClick,
        modifier = Modifier.weight(1f).height(48.dp).testTag("teleprompter_record_button"),
      ) {
        Icon(Icons.Default.FiberManualRecord, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text("تسجيل المشهد")
      }
      OutlinedButton(
        onClick = onToggleAutoScroll,
        modifier = Modifier.height(48.dp),
      ) {
        Icon(if (autoScrollRunning) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = null)
        Spacer(Modifier.width(4.dp))
        Text(if (autoScrollRunning) "إيقاف النص" else "تشغيل النص")
      }
    } else {
      OutlinedButton(
        onClick = onPauseResume,
        modifier = Modifier.weight(1f).height(48.dp).testTag("teleprompter_pause_resume_button"),
      ) {
        Icon(if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text(if (isPaused) "استئناف بنفس الملف" else "إيقاف مؤقت")
      }
      Button(
        onClick = onStop,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        modifier = Modifier.weight(1f).height(48.dp).testTag("teleprompter_stop_button"),
      ) {
        Icon(Icons.Default.Stop, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text("إنهاء وحفظ")
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TeleprompterSettingsCard(
  viewModel: CaptureStudioViewModel,
  state: CaptureStudioUiState,
  activeScript: TeleprompterScriptEntity,
  exposureIndex: Int,
  minExposure: Int,
  maxExposure: Int,
  onExposureChange: (Int) -> Unit,
  voiceScrollEnabled: Boolean,
  onToggleVoiceScroll: () -> Unit,
  clapToRecordEnabled: Boolean,
  onToggleClapToRecord: () -> Unit,
  motionTriggerEnabled: Boolean,
  onToggleMotionTrigger: () -> Unit,
  faceTriggerEnabled: Boolean,
  onToggleFaceTrigger: () -> Unit,
  showZebra: Boolean,
  onToggleZebra: () -> Unit,
  showFocusPeaking: Boolean,
  onToggleFocusPeaking: () -> Unit,
  showGrid: Boolean,
  onToggleGrid: () -> Unit,
  showEyeLine: Boolean,
  onToggleEyeLine: () -> Unit,
  showHorizon: Boolean,
  onToggleHorizon: () -> Unit,
  showHistogram: Boolean,
  onToggleHistogram: () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("إعدادات التلقين والتعريض والذكاء التلقائي", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

      Text("التعريض الضوئي (Exposure EV): $exposureIndex", style = MaterialTheme.typography.labelMedium)
      Slider(
        value = exposureIndex.toFloat(),
        onValueChange = { v -> onExposureChange(v.toInt().coerceIn(minExposure, maxExposure)) },
        valueRange = minExposure.toFloat()..maxExposure.coerceAtLeast(minExposure + 1).toFloat(),
      )

      Text("سرعة التلقين (${activeScript.scrollSpeedWpm} WPM) • حجم الخط (${activeScript.fontSizeSp} sp)", style = MaterialTheme.typography.labelMedium)
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Slider(
          value = activeScript.scrollSpeedWpm.toFloat(),
          onValueChange = { viewModel.updateScriptSettings(activeScript.copy(scrollSpeedWpm = it.toInt())) },
          valueRange = 50f..260f,
          modifier = Modifier.weight(1f),
        )
        Slider(
          value = activeScript.fontSizeSp.toFloat(),
          onValueChange = { viewModel.updateScriptSettings(activeScript.copy(fontSizeSp = it.toInt())) },
          valueRange = 18f..42f,
          modifier = Modifier.weight(1f),
        )
      }

      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = activeScript.mirrorText, onClick = { viewModel.updateScriptSettings(activeScript.copy(mirrorText = !activeScript.mirrorText)) }, label = { Text("مرآة النص") })
        FilterChip(selected = voiceScrollEnabled, onClick = onToggleVoiceScroll, label = { Text("تمرير بالصوت") })
        FilterChip(selected = clapToRecordEnabled, onClick = onToggleClapToRecord, label = { Text("تصوير بالتصفيق") })
        FilterChip(selected = motionTriggerEnabled, onClick = onToggleMotionTrigger, label = { Text("تسجيل بالحركة") })
        FilterChip(selected = faceTriggerEnabled, onClick = onToggleFaceTrigger, label = { Text("تسجيل برصد الوجه") })
        FilterChip(selected = showZebra, onClick = onToggleZebra, label = { Text("Zebra") })
        FilterChip(selected = showFocusPeaking, onClick = onToggleFocusPeaking, label = { Text("Focus Peaking") })
        FilterChip(selected = showGrid, onClick = onToggleGrid, label = { Text("أثلاث") })
        FilterChip(selected = showEyeLine, onClick = onToggleEyeLine, label = { Text("خط العين") })
        FilterChip(selected = showHorizon, onClick = onToggleHorizon, label = { Text("الأفق") })
        FilterChip(selected = showHistogram, onClick = onToggleHistogram, label = { Text("Histogram") })
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("كاميرا التوثيق (طابع التاريخ والوقت)", style = MaterialTheme.typography.labelLarge)
        Switch(checked = state.documentaryMode, onCheckedChange = { viewModel.updateDocumentaryMode(it) })
      }
      if (state.documentaryMode) {
        OutlinedTextField(
          value = state.documentaryBadge,
          onValueChange = { viewModel.updateDocumentaryBadge(it) },
          label = { Text("وسم التوثيق") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }

      Text("الفلاتر اللونية", style = MaterialTheme.typography.labelLarge)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CameraColorFilter.entries.forEach { f ->
          FilterChip(selected = state.selectedColorFilter == f, onClick = { viewModel.selectColorFilter(f) }, label = { Text(f.labelAr) })
        }
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("الميكروفون (بلوتوث / USB-C / مدمج)", style = MaterialTheme.typography.labelLarge)
        IconButton(onClick = { viewModel.refreshAudioInputs() }) {
          Icon(Icons.Default.Refresh, contentDescription = "تحديث الميكروفونات")
        }
      }
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        state.audioInputs.forEach { dev ->
          FilterChip(
            selected = state.selectedAudioInputId == dev.id,
            onClick = { viewModel.selectAudioInput(dev.id) },
            leadingIcon = { Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { LtrTechnicalText("${dev.typeLabelAr}: ${dev.name}") },
          )
        }
      }
    }
  }
}
