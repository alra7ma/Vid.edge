package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.editor.ProceduralBgType
import com.example.editor.TrackType
import com.example.editor.VideoScopeData
import com.example.ui.components.TechnicalBadge

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProceduralBackgroundsSheet(
  isGenerating: Boolean,
  onAddBackgroundClip: (ProceduralBgType, Long, TrackType) -> Unit,
  onDismiss: () -> Unit,
) {
  var durationMs by remember { mutableLongStateOf(3000L) }
  var targetTrack by remember { mutableStateOf(TrackType.MAIN_VIDEO) }

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("مولّد الخلفيات المتحركة والعد التنازلي 3-2-1", style = MaterialTheme.typography.headlineSmall)

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(2000L to "2 ث", 3000L to "3 ث", 5000L to "5 ث", 8000L to "8 ث").forEach { (ms, lbl) ->
          FilterChip(selected = durationMs == ms, onClick = { durationMs = ms }, label = { Text(lbl) })
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
          selected = targetTrack == TrackType.MAIN_VIDEO,
          onClick = { targetTrack = TrackType.MAIN_VIDEO },
          label = { Text("مسار المقدمة V1") },
        )
        FilterChip(
          selected = targetTrack == TrackType.OVERLAY_VIDEO,
          onClick = { targetTrack = TrackType.OVERLAY_VIDEO },
          label = { Text("طبقة PIP (V2)") },
        )
      }

      ProceduralBgType.entries.filter { it != ProceduralBgType.NONE }.forEach { bgType ->
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          modifier =
            Modifier.fillMaxWidth().clickable(enabled = !isGenerating) {
              onAddBackgroundClip(bgType, durationMs, targetTrack)
              onDismiss()
            },
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFFE5B95C))
              Text(bgType.labelAr, style = MaterialTheme.typography.titleSmall)
            }
            TechnicalBadge(text = "GLSL Shader")
          }
        }
      }
      Spacer(Modifier.height(14.dp))
    }
  }
}

@Composable
fun VideoScopesMonitorPanel(
  scopeData: VideoScopeData,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = Color(0xEE080C14),
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(1.dp, Color(0xFF2B3954)),
    modifier = modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
  ) {
    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Video Scopes الحي (RGB Histogram + Waveform)", style = MaterialTheme.typography.labelSmall, color = Color(0xFFE5B95C))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          val clipWarn = scopeData.clippedHighlightPercent > 3f
          TechnicalBadge(
            text = "حرق ${String.format("%.1f%%", scopeData.clippedHighlightPercent)}",
            containerColor = if (clipWarn) Color(0xFF5A1622) else Color(0xFF172033),
            contentColor = if (clipWarn) Color(0xFFFB7185) else Color(0xFFCBD5E1),
          )
          TechnicalBadge(
            text = "ظل ${String.format("%.1f%%", scopeData.crushedShadowPercent)}",
            containerColor = Color(0xFF172033),
            contentColor = Color(0xFF38BDF8),
          )
        }
      }

      Row(modifier = Modifier.fillMaxWidth().height(68.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // RGB Histogram
        Canvas(modifier = Modifier.weight(1f).fillMaxSize().background(Color(0xFF04070D), RoundedCornerShape(6.dp))) {
          val n = scopeData.lumaBins.size
          val stepX = size.width / (n - 1).coerceAtLeast(1)
          fun drawChannel(bins: FloatArray, color: Color) {
            val p = Path()
            for (i in 0 until n) {
              val x = i * stepX
              val y = size.height - (bins[i].coerceIn(0f, 1f) * (size.height - 6f)) - 3f
              if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            drawPath(p, color = color, style = Stroke(width = 2f))
          }
          drawChannel(scopeData.redBins, Color(0xCCFB7185))
          drawChannel(scopeData.greenBins, Color(0xCC34D399))
          drawChannel(scopeData.blueBins, Color(0xCC38BDF8))
        }

        // Luma Waveform Monitor
        Canvas(modifier = Modifier.weight(1f).fillMaxSize().background(Color(0xFF04070D), RoundedCornerShape(6.dp))) {
          val cols = scopeData.waveformCols
          val rows = scopeData.waveformRows
          val cw = size.width / cols
          val ch = size.height / rows
          // Broadcast Safe IRE lines
          drawLine(Color(0x44FB7185), Offset(0f, size.height * 0.1f), Offset(size.width, size.height * 0.1f), 1f)
          drawLine(Color(0x4438BDF8), Offset(0f, size.height * 0.9f), Offset(size.width, size.height * 0.9f), 1f)
          for (r in 0 until rows) {
            for (c in 0 until cols) {
              val v = scopeData.waveformGrid.getOrElse(r * cols + c) { 0f }
              if (v > 0.04f) {
                drawRect(
                  color = Color(0xFF34D399).copy(alpha = v.coerceIn(0.08f, 0.95f)),
                  topLeft = Offset(c * cw, r * ch),
                  size = Size(cw + 0.5f, ch + 0.5f),
                )
              }
            }
          }
        }
      }
    }
  }
}
