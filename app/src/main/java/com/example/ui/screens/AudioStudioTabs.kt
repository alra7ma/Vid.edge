package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.RingVolume
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.util.Formatters
import com.example.editor.audio.AcousticSpacePreset
import com.example.editor.audio.AudioDspChainConfig
import com.example.editor.audio.AudioExportFormat
import com.example.editor.audio.AudioId3Metadata
import com.example.editor.audio.HumNotchMode
import com.example.editor.audio.LufsTargetPreset
import com.example.editor.audio.MidSideMode
import com.example.editor.audio.MonoRepairMode
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.AudioStudioUiState
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioConvertAndCutTab(
  state: AudioStudioUiState,
  onSelectFormat: (AudioExportFormat) -> Unit,
  onSelectBitrate: (Int) -> Unit,
  onSelectSampleRate: (Int) -> Unit,
  onCutterRangeChange: (Long, Long) -> Unit,
  onApplyCut: () -> Unit,
  onCutRingtone30s: () -> Unit,
  onAddMergeFiles: () -> Unit,
  onAddCurrentToMerge: () -> Unit,
  onRemoveMergeItem: (String) -> Unit,
  onMerge200msCrossfade: () -> Unit,
  onSilenceJumpCut: () -> Unit,
  onUpdateId3: ((AudioId3Metadata) -> AudioId3Metadata) -> Unit,
  onPickCoverArt: () -> Unit,
  onExportAudio: () -> Unit,
  onSendExportToEditor: (String, String) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    // 1. Format, Bitrate, Sample Rate Converter
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("تحويل الصيغة والجودة (Format, Bitrate & Sample Rate)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          AudioExportFormat.entries.forEach { fmt ->
            FilterChip(
              selected = state.exportFormat == fmt,
              onClick = { onSelectFormat(fmt) },
              label = { Text(fmt.labelAr) },
              modifier = Modifier.testTag("audio_fmt_${fmt.name}"),
            )
          }
        }

        Text("معدل البت (Bitrate kbps):", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(64, 96, 128, 192, 256, 320).forEach { kbps ->
            FilterChip(
              selected = state.bitrateKbps == kbps,
              onClick = { onSelectBitrate(kbps) },
              label = { LtrTechnicalText("$kbps kbps") },
            )
          }
        }

        Text("تردد العينة (Sample Rate):", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(22050, 44100, 48000, 96000).forEach { sr ->
            FilterChip(
              selected = state.sampleRateHz == sr,
              onClick = { onSelectSampleRate(sr) },
              label = { LtrTechnicalText("${sr / 1000f} kHz") },
            )
          }
        }
      }
    }

    // 2. Audio Cutter + 30s Ringtone + Jump-Cut Silence Remover
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("قاطع الصوت ونغمة الرنين وحذف الصمت", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        val maxDur = state.totalDurationMs.coerceAtLeast(1000L).toFloat()
        RangeSlider(
          value = state.cutterStartMs.toFloat().coerceIn(0f, maxDur)..state.cutterEndMs.toFloat().coerceIn(0f, maxDur),
          onValueChange = { range -> onCutterRangeChange(range.start.toLong(), range.endInclusive.toLong()) },
          valueRange = 0f..maxDur,
          enabled = state.hasActiveAudio,
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          LtrTechnicalText("من: ${Formatters.formatDuration(state.cutterStartMs)}")
          LtrTechnicalText("إلى: ${Formatters.formatDuration(state.cutterEndMs)}")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = onApplyCut,
            enabled = state.hasActiveAudio,
            modifier = Modifier.weight(1f).testTag("audio_cut_apply_btn"),
          ) {
            Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("قص المحدد", maxLines = 1)
          }
          Button(
            onClick = onCutRingtone30s,
            enabled = state.hasActiveAudio,
            modifier = Modifier.weight(1f).testTag("audio_ringtone_30s_btn"),
          ) {
            Icon(Icons.Default.RingVolume, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("نغمة رنين 30s", maxLines = 1)
          }
        }
        OutlinedButton(
          onClick = onSilenceJumpCut,
          enabled = state.hasActiveAudio,
          modifier = Modifier.fillMaxWidth().testTag("audio_jumpcut_silence_btn"),
        ) {
          Text("حذف الصمت التلقائي الذكي (Jump-Cut · ${state.analysis.silentRangesCount} صمت مرصود)")
        }
      }
    }

    // 3. Standalone Audio Merger with Automatic 200ms Crossfade
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("دامج الصوتيات المستقل (تداخل ناعم 200ms تلقائياً)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(onClick = onAddMergeFiles, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("إضافة ملفات", maxLines = 1)
          }
          OutlinedButton(onClick = onAddCurrentToMerge, enabled = state.hasActiveAudio, modifier = Modifier.weight(1f)) {
            Text("+ المقطع الحالي", maxLines = 1)
          }
        }
        state.mergeQueue.forEach { item ->
          Row(
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            TechnicalBadge(text = Formatters.formatDuration(item.buffer.durationMs))
            IconButton(onClick = { onRemoveMergeItem(item.id) }, modifier = Modifier.size(48.dp)) {
              Icon(Icons.Default.DeleteOutline, contentDescription = "إزالة")
            }
          }
        }
        Button(
          onClick = onMerge200msCrossfade,
          enabled = state.mergeQueue.size >= 2,
          modifier = Modifier.fillMaxWidth().testTag("audio_merge_200ms_btn"),
        ) {
          Icon(Icons.Default.MergeType, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("دمج القائمة بتداخل 200ms (${state.mergeQueue.size} مقاطع)")
        }
      }
    }

    // 4. ID3 Metadata & Album Cover Art + Export
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("علامات ID3 وغلاف الألبوم والتصدير", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
          Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            modifier = Modifier.size(64.dp).clickable(onClick = onPickCoverArt),
          ) {
            if (state.id3Metadata.coverArtUri != null) {
              AsyncImage(model = state.id3Metadata.coverArtUri, contentDescription = "غلاف الألبوم", modifier = Modifier.size(64.dp))
            } else {
              Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Image, contentDescription = "اختيار غلاف")
              }
            }
          }
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
              value = state.id3Metadata.title,
              onValueChange = { v -> onUpdateId3 { it.copy(title = v) } },
              label = { Text("العنوان (Title)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = state.id3Metadata.artist,
              onValueChange = { v -> onUpdateId3 { it.copy(artist = v) } },
              label = { Text("الفنان / المقدم (Artist)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = state.id3Metadata.album,
            onValueChange = { v -> onUpdateId3 { it.copy(album = v) } },
            label = { Text("الألبوم") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = state.id3Metadata.year,
            onValueChange = { v -> onUpdateId3 { it.copy(year = v) } },
            label = { Text("السنة") },
            singleLine = true,
            modifier = Modifier.width(100.dp),
          )
        }
        Button(
          onClick = onExportAudio,
          enabled = state.hasActiveAudio && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("audio_export_btn"),
        ) {
          Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("تصدير وحفظ (${state.exportFormat.labelAr} · ${state.bitrateKbps} kbps)")
        }
        state.lastExportResult?.let { res ->
          OutlinedButton(
            onClick = { onSendExportToEditor(res.outputUriString, res.displayName) },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text("إدراج ${res.displayName} في مسار الصوت بالمحرر")
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioDspMasteringTab(
  state: AudioStudioUiState,
  onUpdateDsp: ((AudioDspChainConfig) -> AudioDspChainConfig) -> Unit,
  onApplyChain: () -> Unit,
  onOneTapPodcastMaster: () -> Unit,
  onPickSecondaryMusic: () -> Unit,
  onApplyAutoDucking: () -> Unit,
) {
  val cfg = state.dspConfig
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    // 1-Tap Podcast Mastering Hero
    Card(
      colors = CardDefaults.cardColors(containerColor = Color(0xFF1A2238)),
      border = BorderStroke(1.dp, Color(0xFFE5B95C).copy(alpha = 0.5f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("ماسترينج البودكاست بضغطة واحدة (-16 LUFS)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
        Text("إزالة طنين الكهرباء 50/60Hz + تخفيف السينات De-Esser + عزل ضوضاء طيفي + EQ صوتي + ضاغط ومحدد -16 LUFS.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFCBD5E1))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
            onClick = onOneTapPodcastMaster,
            enabled = state.hasActiveAudio && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("audio_podcast_master_btn"),
          ) {
            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("ماستر بودكاست")
          }
          OutlinedButton(
            onClick = onApplyChain,
            enabled = state.hasActiveAudio && !state.isBusy,
            modifier = Modifier.weight(1f).testTag("audio_apply_dsp_btn"),
          ) {
            Text("تطبيق التعديلات")
          }
        }
      }
    }

    // Spectral Noise, 50/60Hz Hum Notch, De-Esser, De-Click
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("تنظيف الصوت وعزل الضوضاء (FFT + IIR Notch)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))

        Text("مرشح طنين الكهرباء 50Hz / 60Hz:")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          HumNotchMode.entries.forEach { mode ->
            FilterChip(
              selected = cfg.humNotchMode == mode,
              onClick = { onUpdateDsp { it.copy(humNotchMode = mode) } },
              label = { Text(mode.labelAr) },
            )
          }
        }

        DspSliderRow("مخفض الضوضاء الطيفي (FFT Subtraction)", cfg.spectralNoiseReduction, 0f..1f) { v ->
          onUpdateDsp { it.copy(spectralNoiseReduction = v) }
        }
        DspSliderRow("مرشح De-Esser (5kHz - 8kHz)", cfg.deEsserAmount, 0f..1f) { v ->
          onUpdateDsp { it.copy(deEsserAmount = v) }
        }
        DspSliderRow("مرشح De-Click / De-Pop (الفرقعات)", cfg.deClickAmount, 0f..1f) { v ->
          onUpdateDsp { it.copy(deClickAmount = v) }
        }
      }
    }

    // Stereo Mid-Side, Mono Repair, WSOLA Speed & Pitch Shifter
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("معالجة الستيريو، السرعة (WSOLA) والنبرة (Pitch)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))

        Text("معالجة الستيريو Mid-Side (كاريوكي أو تعزيز الوسط):")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          MidSideMode.entries.forEach { m ->
            FilterChip(
              selected = cfg.midSideMode == m,
              onClick = { onUpdateDsp { it.copy(midSideMode = m) } },
              label = { Text(m.labelAr) },
            )
          }
        }

        Text("إصلاح القناة الأحادية (Mono-to-Dual-Mono):")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          MonoRepairMode.entries.forEach { m ->
            FilterChip(
              selected = cfg.monoRepairMode == m,
              onClick = { onUpdateDsp { it.copy(monoRepairMode = m) } },
              label = { Text(m.labelAr) },
            )
          }
        }

        DspSliderRow(
          label = String.format(Locale.US, "سرعة WSOLA (حفظ النبرة): %.2fx", cfg.tempoScale),
          value = cfg.tempoScale,
          range = 0.5f..2.0f,
        ) { v -> onUpdateDsp { it.copy(tempoScale = v) } }

        DspSliderRow(
          label = String.format(Locale.US, "تغيير النبرة Pitch: %+.1f semitones", cfg.pitchSemitones),
          value = cfg.pitchSemitones,
          range = -12f..12f,
        ) { v -> onUpdateDsp { it.copy(pitchSemitones = v) } }
      }
    }

    // 5-Band EQ + Compressor/Limiter + LUFS Targets + Auto Ducking
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("معادل 5 نطاقات EQ، الضاغط، وتطبيع LUFS", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        DspSliderRow("60Hz Bass: ${cfg.eq.band60HzDb.roundToInt()} dB", cfg.eq.band60HzDb, -12f..12f) { v ->
          onUpdateDsp { it.copy(eq = it.eq.copy(band60HzDb = v)) }
        }
        DspSliderRow("250Hz Warmth: ${cfg.eq.band250HzDb.roundToInt()} dB", cfg.eq.band250HzDb, -12f..12f) { v ->
          onUpdateDsp { it.copy(eq = it.eq.copy(band250HzDb = v)) }
        }
        DspSliderRow("1kHz Body: ${cfg.eq.band1kHzDb.roundToInt()} dB", cfg.eq.band1kHzDb, -12f..12f) { v ->
          onUpdateDsp { it.copy(eq = it.eq.copy(band1kHzDb = v)) }
        }
        DspSliderRow("4kHz Presence: ${cfg.eq.band4kHzDb.roundToInt()} dB", cfg.eq.band4kHzDb, -12f..12f) { v ->
          onUpdateDsp { it.copy(eq = it.eq.copy(band4kHzDb = v)) }
        }
        DspSliderRow("12kHz Air: ${cfg.eq.band12kHzDb.roundToInt()} dB", cfg.eq.band12kHzDb, -12f..12f) { v ->
          onUpdateDsp { it.copy(eq = it.eq.copy(band12kHzDb = v)) }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("تفعيل الضاغط والمحدد (Compressor & Limiter)")
          Switch(checked = cfg.compressorEnabled, onCheckedChange = { c -> onUpdateDsp { it.copy(compressorEnabled = c) } })
        }

        Text("تطبيع ارتفاع الصوت K-Weighted LUFS:")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          LufsTargetPreset.entries.forEach { target ->
            FilterChip(
              selected = cfg.lufsTarget == target,
              onClick = { onUpdateDsp { it.copy(lufsTarget = target) } },
              label = { Text(target.labelAr) },
            )
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(onClick = onPickSecondaryMusic, modifier = Modifier.weight(1f)) {
            Text(if (state.hasSecondaryMusic) state.secondaryMusicTitle.take(16) else "اختيار موسيقى للـ Ducking", maxLines = 1)
          }
          Button(onClick = onApplyAutoDucking, enabled = state.hasActiveAudio, modifier = Modifier.weight(1f).testTag("audio_ducking_btn")) {
            Text("Auto Audio Ducking", maxLines = 1)
          }
        }
      }
    }

    // Spatial 8D, Acoustic Space Presets, Vocal Doubler, Fade In/Out
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("الأجواء المكانية، مضاعفة الصوت و8D Spatial", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          AcousticSpacePreset.entries.forEach { sp ->
            FilterChip(
              selected = cfg.acousticSpace == sp,
              onClick = { onUpdateDsp { it.copy(acousticSpace = sp) } },
              label = { Text(sp.labelAr) },
            )
          }
        }
        DspSliderRow("مضاعف الصوت (Vocal Doubler)", cfg.vocalDoublerAmount, 0f..1f) { v ->
          onUpdateDsp { it.copy(vocalDoublerAmount = v) }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("صوت محيطي 8D (تدوير مكاني تلقائي)")
          Switch(checked = cfg.spatial8dEnabled, onCheckedChange = { onUpdateDsp { c -> c.copy(spatial8dEnabled = it) } })
        }
        DspSliderRow("تلاشي الدخول Fade In: ${cfg.fadeInMs} ms", cfg.fadeInMs.toFloat(), 0f..3000f) { v ->
          onUpdateDsp { it.copy(fadeInMs = v.roundToInt()) }
        }
        DspSliderRow("تلاشي الخروج Fade Out: ${cfg.fadeOutMs} ms", cfg.fadeOutMs.toFloat(), 0f..4000f) { v ->
          onUpdateDsp { it.copy(fadeOutMs = v.roundToInt()) }
        }
        Button(onClick = onApplyChain, enabled = state.hasActiveAudio, modifier = Modifier.fillMaxWidth()) {
          Text("تطبيق كل المؤثرات الهندسية الآن")
        }
      }
    }
  }
}

