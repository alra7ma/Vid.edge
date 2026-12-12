package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.example.capture.ScreenRecordAudioMode
import com.example.capture.ScreenRecordResolution
import com.example.editor.automation.AutomationOutputStorage
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.CaptureStudioUiState
import com.example.ui.viewmodel.CaptureStudioViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScreenRecorderTab(
  viewModel: CaptureStudioViewModel,
  state: CaptureStudioUiState,
  onPlayVideo: (uri: String, title: String) -> Unit,
  onSendVideoToEditor: (uri: String, title: String) -> Unit,
) {
  val context = LocalContext.current
  val cfg = state.screenRecorderConfig
  val recState = state.screenRecorderState

  val screenCaptureLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
      val data = res.data
      if (res.resultCode == Activity.RESULT_OK && data != null) {
        viewModel.startScreenRecordingFromResult(res.resultCode, data)
      } else {
        viewModel.setStatusMessage("تم إلغاء إذن تسجيل الشاشة")
      }
    }

  val launchProjectionPrompt: () -> Unit = {
    val mgr = context.getSystemService(MediaProjectionManager::class.java)
    if (mgr != null) {
      screenCaptureLauncher.launch(mgr.createScreenCaptureIntent())
    }
  }

  val micPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
      launchProjectionPrompt()
    }

  val notifPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
      val needsMic = cfg.audioMode == ScreenRecordAudioMode.MIC_ONLY || cfg.audioMode == ScreenRecordAudioMode.BOTH_MIC_AND_SYSTEM
      if (needsMic && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
      } else {
        launchProjectionPrompt()
      }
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
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Default.ScreenShare, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Text("مسجل الشاشة الاحترافي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            TechnicalBadge(text = if (recState.isRecording) (if (recState.isPaused) "متوقف مؤقتاً" else "يسجل الآن") else "جاهز")
          }

          if (recState.isRecording) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Default.FiberManualRecord, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(8.dp))
              LtrTechnicalText(
                text = AutomationOutputStorage.formatClock(recState.elapsedMs),
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
                useMonospace = true,
              )
            }
          }

          Text("دقة التسجيل", style = MaterialTheme.typography.labelLarge)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScreenRecordResolution.entries.forEach { res ->
              FilterChip(
                selected = cfg.resolution == res,
                onClick = { viewModel.updateScreenRecordResolution(res) },
                enabled = !recState.isRecording,
                label = { LtrTechnicalText(res.labelAr) },
              )
            }
          }

          Text("معدل الإطارات (FPS)", style = MaterialTheme.typography.labelLarge)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(24, 30, 60).forEach { fps ->
              FilterChip(
                selected = cfg.fps == fps,
                onClick = { viewModel.updateScreenRecordFps(fps) },
                enabled = !recState.isRecording,
                label = { LtrTechnicalText("$fps FPS") },
              )
            }
          }

          Text("مصدر الصوت", style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ScreenRecordAudioMode.entries.forEach { mode ->
              val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || (mode != ScreenRecordAudioMode.INTERNAL_SYSTEM && mode != ScreenRecordAudioMode.BOTH_MIC_AND_SYSTEM)
              FilterChip(
                selected = cfg.audioMode == mode,
                onClick = { viewModel.updateScreenRecordAudioMode(mode) },
                enabled = !recState.isRecording && supported,
                label = { Text(mode.labelAr) },
                leadingIcon = { Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp)) },
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("زر تحكم عائم فوق التطبيقات", style = MaterialTheme.typography.titleSmall)
              Text(
                if (Settings.canDrawOverlays(context)) "مفعّل — يظهر شريط عائم للتحكم" else "يتطلب إذن الظهور فوق التطبيقات",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = cfg.showFloatingOverlay,
              onCheckedChange = { enabled ->
                viewModel.updateScreenRecordFloating(enabled)
                if (enabled && !Settings.canDrawOverlays(context)) {
                  val overlayIntent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
                  runCatching { context.startActivity(overlayIntent) }
                }
              },
              enabled = !recState.isRecording,
            )
          }

          if (!recState.isRecording) {
            Button(
              onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                  ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                  notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                  val needsMic = cfg.audioMode == ScreenRecordAudioMode.MIC_ONLY || cfg.audioMode == ScreenRecordAudioMode.BOTH_MIC_AND_SYSTEM
                  if (needsMic && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                  } else {
                    launchProjectionPrompt()
                  }
                }
              },
              modifier = Modifier.fillMaxWidth().height(50.dp).testTag("start_screen_record_button"),
            ) {
              Icon(Icons.Default.FiberManualRecord, contentDescription = null)
              Spacer(Modifier.width(8.dp))
              Text("بدء تسجيل الشاشة الآن")
            }
          } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              OutlinedButton(
                onClick = { viewModel.toggleScreenRecordPause() },
                modifier = Modifier.weight(1f).height(48.dp).testTag("pause_screen_record_button"),
              ) {
                Icon(if (recState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (recState.isPaused) "استئناف" else "إيقاف مؤقت")
              }
              Button(
                onClick = { viewModel.stopScreenRecord() },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                modifier = Modifier.weight(1f).height(48.dp).testTag("stop_screen_record_button"),
              ) {
                Icon(Icons.Default.Stop, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("إنهاء وحفظ")
              }
            }
          }

          recState.errorMessage?.let { err ->
            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
        }
      }
    }

    if (recState.lastOutputUri.isNotBlank()) {
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("آخر تسجيل شاشة مكتمل", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(recState.lastOutputName, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = { onPlayVideo(recState.lastOutputUri, recState.lastOutputName) },
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("تشغيل")
              }
              Button(
                onClick = { onSendVideoToEditor(recState.lastOutputUri, recState.lastOutputName) },
                modifier = Modifier.weight(1f).testTag("send_screen_record_to_editor"),
              ) {
                Icon(Icons.Default.Edit, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("إرسال للمحرر")
              }
            }
          }
        }
      }
    }
  }
}
