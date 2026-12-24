package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.util.Formatters
import com.example.editor.audio.BuiltInSfxType
import com.example.editor.audio.SoundscapePreset
import com.example.ui.components.LtrTechnicalText
import com.example.ui.viewmodel.AudioStudioUiState
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioRecorderAndTtsTab(
  state: AudioStudioUiState,
  onToggleRecord: () -> Unit,
  onToggleLiveHumClean: (Boolean) -> Unit,
  onUpdateTts: (text: String?, lang: String?, speed: Float?, pitch: Float?) -> Unit,
  onSpeakTts: () -> Unit,
  onSynthTtsToStudio: () -> Unit,
  onGenerateSfx: (BuiltInSfxType) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    // 1. Standalone Studio Voice Recorder
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("مسجل الصوت الاحترافي (Studio Voice Recorder)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("تنظيف طنين 50/60Hz والضجيج تلقائياً")
          Switch(checked = state.liveCleanHumOnRecord, onCheckedChange = onToggleLiveHumClean)
        }
        val meterFrac = ((state.recordingMeterDb + 60f) / 60f).coerceIn(0f, 1f)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          LtrTechnicalText(String.format(Locale.US, "Mic Level: %.1f dBFS", state.recordingMeterDb))
          LtrTechnicalText(Formatters.formatDuration(state.recordingElapsedMs))
        }
        LinearProgressIndicator(progress = { meterFrac }, modifier = Modifier.fillMaxWidth().height(10.dp))
        Button(
          onClick = onToggleRecord,
          colors =
            ButtonDefaults.buttonColors(
              containerColor = if (state.isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            ),
          modifier = Modifier.fillMaxWidth().testTag("studio_record_toggle_btn"),
        ) {
          Icon(if (state.isRecording) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null)
          Spacer(Modifier.width(6.dp))
          Text(if (state.isRecording) "إيقاف وحفظ التسجيل" else "بدء تسجيل صوتي عالي النقاء")
        }
      }
    }

    // 2. Android TextToSpeech (TTS) Studio Reader
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("محوّل النص إلى كلام بشري (TextToSpeech TTS)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip(selected = state.ttsLanguageTag == "ar", onClick = { onUpdateTts(null, "ar", null, null) }, label = { Text("العربية") })
          FilterChip(selected = state.ttsLanguageTag == "en", onClick = { onUpdateTts(null, "en", null, null) }, label = { Text("English") })
        }
        OutlinedTextField(
          value = state.ttsText,
          onValueChange = { onUpdateTts(it, null, null, null) },
          label = { Text("اكتب النص المطلوب قراءته وحفظه كصوت") },
          minLines = 3,
          modifier = Modifier.fillMaxWidth().testTag("tts_text_input"),
        )
        DspSliderRow(String.format(Locale.US, "سرعة النطق: %.2fx", state.ttsSpeed), state.ttsSpeed, 0.5f..1.8f) {
          onUpdateTts(null, null, it, null)
        }
        DspSliderRow(String.format(Locale.US, "طبقة الصوت Pitch: %.2f", state.ttsPitch), state.ttsPitch, 0.6f..1.6f) {
          onUpdateTts(null, null, null, it)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(onClick = onSpeakTts, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("معاينة النطق")
          }
          Button(onClick = onSynthTtsToStudio, enabled = !state.isBusy, modifier = Modifier.weight(1f).testTag("tts_synth_btn")) {
            Text("حفظ كصوت بالاستوديو")
          }
        }
      }
    }

    // 3. Built-in Procedural SFX Library
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("مكتبة المؤثرات الصوتية المدمجة (Built-in SFX)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          BuiltInSfxType.entries.forEach { sfx ->
            OutlinedButton(
              onClick = { onGenerateSfx(sfx) },
              modifier = Modifier.testTag("sfx_btn_${sfx.name}"),
            ) {
              Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(Modifier.width(4.dp))
              Text(sfx.labelAr)
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioCreativeProductionTab(
  state: AudioStudioUiState,
  onUpdateParams: (loopSec: Int?, soundSec: Int?, bpm: Int?) -> Unit,
  onExtendLoop: () -> Unit,
  onGenerateSoundscape: (SoundscapePreset) -> Unit,
  onPickSecondaryMusic: () -> Unit,
  onMixBumper: (BuiltInSfxType) -> Unit,
  onUpdateAudiogram: (title: String?, subtitle: String?, includeSubs: Boolean?, subText: String?, accentArgb: Long?) -> Unit,
  onPickCoverArt: () -> Unit,
  onExportAudiogram: () -> Unit,
  onPlayAudiogram: (String) -> Unit,
) {
  var selectedBumperSfx by remember { mutableStateOf(BuiltInSfxType.WHOOSH) }

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    // 1. Seamless Audio Loop Extender
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("مُمدّد الخلفيات الموسيقية المتواصل (Seamless Loop)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        DspSliderRow("المدة المطلوبة: ${state.loopTargetSeconds} ثانية", state.loopTargetSeconds.toFloat(), 10f..180f) {
          onUpdateParams(it.roundToInt(), null, null)
        }
        Button(onClick = onExtendLoop, enabled = state.hasActiveAudio && !state.isBusy, modifier = Modifier.fillMaxWidth().testTag("audio_loop_extend_btn")) {
          Icon(Icons.Default.Loop, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("تمديد الخلفية بسلاسة دون انقطاع")
        }
      }
    }

    // 2. Procedural Soundscapes & Royalty-Free Lo-Fi Music Generator
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("مولّد الأجواء الصوتية وموسيقى Lo-Fi (مجانية الحقوق)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        DspSliderRow("مدة التوليد: ${state.soundscapeDurationSec} ث", state.soundscapeDurationSec.toFloat(), 4f..60f) {
          onUpdateParams(null, it.roundToInt(), null)
        }
        DspSliderRow("إيقاع الميترونوم / Lo-Fi: ${state.soundscapeBpm} BPM", state.soundscapeBpm.toFloat(), 60f..160f) {
          onUpdateParams(null, null, it.roundToInt())
        }
        SoundscapePreset.entries.forEach { preset ->
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(10.dp))
                .clickable { onGenerateSoundscape(preset) }
                .padding(10.dp)
                .testTag("soundscape_${preset.name}"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(preset.labelAr, style = MaterialTheme.typography.labelLarge)
              Text(preset.subtitleAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Default.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          }
        }
      }
    }

    // 3. Audio Bumper Mixer
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("صانع Audio Bumper (مقدمة صوت + مؤثر + موسيقى)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(BuiltInSfxType.WHOOSH, BuiltInSfxType.SWOOSH, BuiltInSfxType.CHIME, BuiltInSfxType.SOFT_IMPACT).forEach { sfx ->
            FilterChip(selected = selectedBumperSfx == sfx, onClick = { selectedBumperSfx = sfx }, label = { Text(sfx.labelAr) })
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(onClick = onPickSecondaryMusic, modifier = Modifier.weight(1f)) {
            Text(if (state.hasSecondaryMusic) state.secondaryMusicTitle.take(14) else "خلفية موسيقية (أو Lo-Fi)", maxLines = 1)
          }
          Button(onClick = { onMixBumper(selectedBumperSfx) }, enabled = !state.isBusy, modifier = Modifier.weight(1f).testTag("audio_bumper_mix_btn")) {
            Text("مزج Bumper", maxLines = 1)
          }
        }
      }
    }

    // 4. Audiogram Pro Generator (MP4)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("مولّد فيديو الموجات الصوتية (Audiogram Pro MP4)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        OutlinedTextField(
          value = state.audiogramStyle.title,
          onValueChange = { onUpdateAudiogram(it, null, null, null, null) },
          label = { Text("عنوان الفيديو") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = state.audiogramStyle.subtitle,
          onValueChange = { onUpdateAudiogram(null, it, null, null, null) },
          label = { Text("اسم الحلقة أو البودكاست") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("إظهار ترجمة نصية متزامنة أسفل الموجات")
          Switch(
            checked = state.audiogramStyle.includeSubtitles,
            onCheckedChange = { onUpdateAudiogram(null, null, it, null, null) },
          )
        }
        if (state.audiogramStyle.includeSubtitles) {
          OutlinedTextField(
            value = state.audiogramSubtitleText,
            onValueChange = { onUpdateAudiogram(null, null, null, it, null) },
            label = { Text("جمل الترجمة (كل سطر يظهر تباعاً)") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          OutlinedButton(onClick = onPickCoverArt, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("صورة الغلاف")
          }
          Button(onClick = onExportAudiogram, enabled = state.hasActiveAudio && !state.isBusy, modifier = Modifier.weight(1f).testTag("audio_export_audiogram_btn")) {
            Icon(Icons.Default.VideoFile, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("تصدير MP4")
          }
        }
        state.lastAudiogramUri?.let { uri ->
          Button(
            onClick = { onPlayAudiogram(uri) },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0E7490)),
            modifier = Modifier.fillMaxWidth().testTag("audio_play_audiogram_btn"),
          ) {
            Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("تشغيل فيديو Audiogram Pro الآن")
          }
        }
      }
    }
  }
}

@Composable
internal fun DspSliderRow(
  label: String,
  value: Float,
  range: ClosedFloatingPointRange<Float>,
  onValueChange: (Float) -> Unit,
) {
  Column {
    Text(label, style = MaterialTheme.typography.labelMedium)
    Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onValueChange, valueRange = range)
  }
}
