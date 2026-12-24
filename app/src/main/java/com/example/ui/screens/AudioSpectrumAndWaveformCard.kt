package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.AudioStudioUiState
import java.util.Locale

@Composable
internal fun AudioSpectrumAndWaveformCard(
  state: AudioStudioUiState,
  onTogglePlay: () -> Unit,
  onSeek: (Long) -> Unit,
  onExtractVideo: () -> Unit,
  onPickAudioFile: () -> Unit,
  onPickFromLibrary: () -> Unit,
  onSendToEditor: () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = Color(0xFF0C1220)),
    border = BorderStroke(1.dp, Color(0xFF25324D)),
    shape = RoundedCornerShape(16.dp),
    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      // Source Load Actions
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(
          onClick = onExtractVideo,
          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
          modifier = Modifier.weight(1f).testTag("audio_extract_video_btn"),
        ) {
          Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(Modifier.width(4.dp))
          Text("من فيديو", style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
        OutlinedButton(
          onClick = onPickAudioFile,
          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
          modifier = Modifier.weight(1f).testTag("audio_pick_file_btn"),
        ) {
          Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(Modifier.width(4.dp))
          Text("ملف صوتي", style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
        OutlinedButton(
          onClick = onPickFromLibrary,
          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
          modifier = Modifier.weight(1f).testTag("audio_pick_library_btn"),
        ) {
          Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(Modifier.width(4.dp))
          Text("المكتبة", style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
      }

      // 32-Band Real-Time FFT Spectrum Canvas
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .height(64.dp)
            .background(Color(0xFF070B14), RoundedCornerShape(10.dp))
            .padding(horizontal = 6.dp, vertical = 6.dp)
      ) {
        val bands = state.liveSpectrum
        Canvas(modifier = Modifier.fillMaxSize()) {
          val n = bands.size.coerceAtLeast(1)
          val slotW = size.width / n
          val barW = slotW * 0.68f
          val brush =
            Brush.verticalGradient(
              colors = listOf(Color(0xFF38BDF8), Color(0xFFE5B95C), Color(0xFFB7882B))
            )
          for (i in 0 until n) {
            val v = bands[i].coerceIn(0.04f, 1f)
            val bh = size.height * v
            drawRoundRect(
              brush = brush,
              topLeft = Offset(i * slotW, size.height - bh),
              size = Size(barW, bh),
              cornerRadius = CornerRadius(4f, 4f),
            )
          }
        }
        Row(
          modifier = Modifier.align(Alignment.TopStart),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(13.dp))
          LtrTechnicalText(
            text = if (state.isRecording) "LIVE MIC · 32-BAND FFT" else "32-BAND REALTIME FFT",
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF94A3B8),
          )
        }
      }

      // Energy Waveform + Playback Control
      if (state.hasActiveAudio) {
        val wave = state.analysis.energyWaveform
        Canvas(
          modifier =
            Modifier.fillMaxWidth()
              .height(34.dp)
              .background(Color(0xFF0A101D), RoundedCornerShape(8.dp))
              .padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
          if (wave.isNotEmpty()) {
            val slot = size.width / wave.size
            val progressFrac =
              if (state.totalDurationMs > 0L) (state.playheadMs.toFloat() / state.totalDurationMs).coerceIn(0f, 1f) else 0f
            for (i in wave.indices) {
              val frac = i.toFloat() / wave.size
              val amp = wave[i].coerceIn(0.06f, 1f)
              val h = size.height * amp
              val color = if (frac <= progressFrac) Color(0xFFE5B95C) else Color(0xFF334155)
              drawRoundRect(
                color = color,
                topLeft = Offset(i * slot, (size.height - h) / 2f),
                size = Size((slot * 0.68f).coerceAtLeast(2f), h),
                cornerRadius = CornerRadius(3f, 3f),
              )
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          IconButton(
            onClick = onTogglePlay,
            modifier = Modifier.size(48.dp).background(Color(0xFFE5B95C), RoundedCornerShape(12.dp)).testTag("audio_play_pause_btn"),
          ) {
            Icon(
              imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
              contentDescription = if (state.isPlaying) "إيقاف" else "تشغيل",
              tint = Color(0xFF090D16),
            )
          }
          Slider(
            value = state.playheadMs.toFloat(),
            onValueChange = { onSeek(it.toLong()) },
            valueRange = 0f..state.totalDurationMs.coerceAtLeast(1L).toFloat(),
            modifier = Modifier.weight(1f),
          )
          LtrTechnicalText(
            text = "${Formatters.formatDuration(state.playheadMs)}/${Formatters.formatDuration(state.totalDurationMs)}",
            color = Color.White,
            useMonospace = true,
          )
        }

        // LUFS, Peak dBFS, Clipping Detector Telemetry Strip
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TechnicalBadge(
            text = String.format(Locale.US, "%.1f LUFS", state.analysis.integratedLufs),
            containerColor = Color(0xFF16243E),
            contentColor = Color(0xFF38BDF8),
          )
          TechnicalBadge(
            text = String.format(Locale.US, "Peak %.1f dBFS", state.analysis.peakDbfs),
            containerColor = Color(0xFF16243E),
            contentColor = Color(0xFFE5B95C),
          )
          if (state.analysis.clippedSampleCount > 0) {
            Surface(color = Color(0xFF5A1622), shape = RoundedCornerShape(8.dp)) {
              Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
              ) {
                Icon(Icons.Default.Warning, contentDescription = "Clipping", tint = Color(0xFFFB7185), modifier = Modifier.size(12.dp))
                Text(
                  text = "تشويه 0dBFS (${state.analysis.clippedSampleCount})",
                  style = MaterialTheme.typography.labelSmall,
                  color = Color(0xFFFB7185),
                )
              }
            }
          } else {
            TechnicalBadge(
              text = "بدون تشويه 0dBFS",
              containerColor = Color(0xFF0E3A2A),
              contentColor = Color(0xFF34D399),
            )
          }
        }
      }

      if (state.lastExportResult != null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "آخر تصدير: ${state.lastExportResult.displayName}",
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF34D399),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          TextButton(onClick = onSendToEditor) {
            Text("إرسال للمونتاج")
          }
        }
      }
    }
  }
}
