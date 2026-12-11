package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.domain.util.Formatters
import com.example.editor.audio.BuiltInSfxType
import com.example.editor.audio.LufsTargetPreset
import com.example.editor.audio.SoundscapePreset
import com.example.ui.components.LtrTechnicalText
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorAudioAndVoiceoverSheet(
  playheadMs: Long,
  isRecordingVoiceover: Boolean,
  voiceoverMeterDb: Float,
  voiceoverElapsedMs: Long,
  isAnalyzing: Boolean,
  onToggleSyncedVoiceover: (Boolean) -> Unit,
  onInsertSfx: (BuiltInSfxType) -> Unit,
  onInsertSoundscape: (SoundscapePreset) -> Unit,
  onSynthesizeTts: (String, String) -> Unit,
  onMasterAudio: (LufsTargetPreset, Boolean, Boolean) -> Unit,
  onOpenFullAudioStudio: () -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var cleanHum by remember { mutableStateOf(true) }
  var ttsInput by remember { mutableStateOf("") }
  var ttsLang by remember { mutableStateOf("ar") }

  val micLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) onToggleSyncedVoiceover(cleanHum)
    }

  val handleRecordToggle: () -> Unit = {
    if (isRecordingVoiceover) {
      onToggleSyncedVoiceover(cleanHum)
    } else {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
          PackageManager.PERMISSION_GRANTED
      if (granted) onToggleSyncedVoiceover(cleanHum)
      else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
  }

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
          Text("التعليق الصوتي، المؤثرات والماسترينج", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
          Text("تسجيل متزامن، SFX مدمجة، TTS، وAuto-Ducking", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
        }
        TextButton(onClick = onDismiss) { Text("تم") }
      }

      if (isAnalyzing) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
      }

      LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().height(460.dp),
      ) {
        // 1. Synced Video Voiceover Recorder
        item {
          Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("تسجيل تعليق صوتي متزامن عند ${Formatters.formatDuration(playheadMs)}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color(0xFFE5B95C))
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("تنظيف طنين 50/60Hz والضجيج تلقائياً")
                Switch(checked = cleanHum, onCheckedChange = { cleanHum = it })
              }
              val meterFrac = ((voiceoverMeterDb + 60f) / 60f).coerceIn(0f, 1f)
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                LtrTechnicalText(String.format(Locale.US, "Level: %.1f dBFS", voiceoverMeterDb), color = Color(0xFF38BDF8))
                LtrTechnicalText(Formatters.formatDuration(voiceoverElapsedMs), color = Color.White)
              }
              LinearProgressIndicator(progress = { meterFrac }, modifier = Modifier.fillMaxWidth().height(8.dp))
              Button(
                onClick = handleRecordToggle,
                colors = ButtonDefaults.buttonColors(containerColor = if (isRecordingVoiceover) Color(0xFFDC2626) else Color(0xFFE5B95C), contentColor = if (isRecordingVoiceover) Color.White else Color(0xFF090D16)),
                modifier = Modifier.fillMaxWidth().testTag("editor_voiceover_btn"),
              ) {
                Icon(if (isRecordingVoiceover) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (isRecordingVoiceover) "إيقاف وإدراج التعليق على المسار" else "بدء تسجيل التعليق مع تشغيل الفيديو")
              }
            }
          }
        }

        // 2. Mastering, LUFS & Auto Ducking
        item {
          Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("الماسترينج الفوري وخفض الموسيقى (Ducking)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color(0xFF34D399))
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onMasterAudio(LufsTargetPreset.YOUTUBE, true, false) }, modifier = Modifier.weight(1f)) {
                  Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("YouTube -14 LUFS", maxLines = 1)
                }
                OutlinedButton(onClick = { onMasterAudio(LufsTargetPreset.TIKTOK, true, false) }, modifier = Modifier.weight(1f)) {
                  Text("TikTok -12 LUFS", maxLines = 1)
                }
              }
              OutlinedButton(onClick = { onMasterAudio(LufsTargetPreset.YOUTUBE, false, true) }, modifier = Modifier.fillMaxWidth()) {
                Text("تطبيق Auto Audio Ducking (خفض الموسيقى تحت الفيديو)")
              }
            }
          }
        }

        // 3. Built-in SFX & Royalty-Free Lo-Fi
        item {
          Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("إدراج مؤثر صوتي مدمج أو موسيقى Lo-Fi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color(0xFF38BDF8))
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BuiltInSfxType.entries.forEach { sfx ->
                  OutlinedButton(onClick = { onInsertSfx(sfx) }) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(sfx.labelAr)
                  }
                }
              }
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onInsertSoundscape(SoundscapePreset.LOFI_CHORDS) }, modifier = Modifier.weight(1f)) {
                  Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(15.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("+ خلفية Lo-Fi")
                }
                OutlinedButton(onClick = { onInsertSoundscape(SoundscapePreset.RAIN) }, modifier = Modifier.weight(1f)) {
                  Text("+ مطر هادئ")
                }
              }
            }
          }
        }

        // 4. TextToSpeech & Link to Full Audio Studio
        item {
          Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("تعليق صوتي ذكي من النص (TTS)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = ttsLang == "ar", onClick = { ttsLang = "ar" }, label = { Text("العربية") })
                FilterChip(selected = ttsLang == "en", onClick = { ttsLang = "en" }, label = { Text("English") })
              }
              OutlinedTextField(
                value = ttsInput,
                onValueChange = { ttsInput = it },
                label = { Text("النص لتحويله لصوت عند ${Formatters.formatDuration(playheadMs)}") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
              )
              Button(
                onClick = {
                  onSynthesizeTts(ttsInput, ttsLang)
                  ttsInput = ""
                },
                enabled = ttsInput.isNotBlank() && !isAnalyzing,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("إدراج نطق TTS بالمسار الصوتي")
              }
              OutlinedButton(onClick = onOpenFullAudioStudio, modifier = Modifier.fillMaxWidth()) {
                Text("فتح استوديو الصوت الكامل (32-Band FFT & Audiogram)")
              }
            }
          }
        }
      }
    }
  }
}
