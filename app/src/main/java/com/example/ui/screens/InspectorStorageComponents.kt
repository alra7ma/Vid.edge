package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.MediaAsset
import com.example.domain.model.StorageBreakdownItem
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.LuxuryKpiCard
import com.example.ui.viewmodel.MediaInspectorUiState

@Composable
internal fun LargeFileRowCard(
  asset: MediaAsset,
  ratioToMax: Float,
  onDelete: () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = asset.displayName,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          LtrTechnicalText(
            text =
              "${asset.resolutionLabel} · ${Formatters.formatDuration(asset.durationMs)} · ${asset.folderName}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          LtrTechnicalText(
            text = Formatters.formatBytes(asset.sizeBytes),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.primary,
          )
          IconButton(onClick = onDelete) {
            Icon(
              imageVector = Icons.Default.DeleteOutline,
              contentDescription = "حذف الملف الضخم",
              tint = MaterialTheme.colorScheme.error,
            )
          }
        }
      }
      LinearProgressIndicator(
        progress = { ratioToMax },
        modifier = Modifier.fillMaxWidth().height(6.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
      )
    }
  }
}

@Composable
internal fun StorageDashboardContent(state: MediaInspectorUiState) {
  val stats = state.storageStats
  val deviceUsedFraction =
    if (stats.deviceTotalBytes > 0L) {
      ((stats.deviceTotalBytes - stats.deviceFreeBytes).toFloat() /
          stats.deviceTotalBytes.toFloat())
        .coerceIn(0f, 1f)
    } else 0f

  val primaryColor = MaterialTheme.colorScheme.primary
  val secondaryColor = MaterialTheme.colorScheme.secondary
  val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh

  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(modifier = Modifier.size(104.dp), contentAlignment = Alignment.Center) {
          Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = Stroke(width = 12.dp.toPx(), cap = StrokeCap.Round)
            drawArc(
              color = trackColor,
              startAngle = 0f,
              sweepAngle = 360f,
              useCenter = false,
              style = stroke,
            )
            drawArc(
              color = secondaryColor,
              startAngle = -90f,
              sweepAngle = deviceUsedFraction * 360f,
              useCenter = false,
              style = stroke,
            )
            val videoFraction =
              if (stats.deviceTotalBytes > 0L)
                (stats.totalVideoBytes.toFloat() / stats.deviceTotalBytes.toFloat()).coerceIn(0f, 1f)
              else 0f
            drawArc(
              color = primaryColor,
              startAngle = -90f,
              sweepAngle = (videoFraction * 360f).coerceAtLeast(if (stats.totalVideos > 0) 8f else 0f),
              useCenter = false,
              style = stroke,
            )
          }
          LtrTechnicalText(
            text = Formatters.formatPercent((deviceUsedFraction * 100).toInt()),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("مساحة الجهاز والمكتبة", style = MaterialTheme.typography.titleMedium)
          Text(
            text =
              "المتاح على الجهاز: ${Formatters.formatBytes(stats.deviceFreeBytes)} من ${Formatters.formatBytes(stats.deviceTotalBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "حجم الفيديوهات المفهرسة: ${Formatters.formatBytes(stats.totalVideoBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
          )
          Text(
            text = "مساحة قابلة للتوفير من التكرار: ${Formatters.formatBytes(stats.reclaimableDuplicateBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary,
          )
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      LuxuryKpiCard(
        title = "استهلاك الملفات الضخمة",
        value = Formatters.formatBytes(stats.largeFilesBytes),
        icon = Icons.Default.Analytics,
        accentColor = MaterialTheme.colorScheme.error,
        modifier = Modifier.weight(1f),
      )
      LuxuryKpiCard(
        title = "بيانات التنزيلات المسجلة",
        value = Formatters.formatBytes(stats.totalTrackedDownloadsBytes),
        icon = Icons.Default.Storage,
        accentColor = MaterialTheme.colorScheme.secondary,
        modifier = Modifier.weight(1f),
      )
    }

    BreakdownCard(
      title = "توزيع التخزين حسب الدقة",
      items = stats.byResolution,
      barColor = primaryColor,
    )

    BreakdownCard(
      title = "توزيع التخزين حسب الصيغة",
      items = stats.byFormat,
      barColor = secondaryColor,
    )
  }
}

@Composable
private fun BreakdownCard(
  title: String,
  items: List<StorageBreakdownItem>,
  barColor: Color,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(title, style = MaterialTheme.typography.titleMedium)
      if (items.isEmpty()) {
        Text(
          text = "ستظهر الرسوم البيانية فور استيراد أو فحص الفيديوهات.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        items.forEach { item ->
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              LtrTechnicalText(
                text = "${item.label} (${item.count})",
                style = MaterialTheme.typography.labelLarge,
              )
              LtrTechnicalText(
                text =
                  "${Formatters.formatBytes(item.bytes)} · ${Formatters.formatPercent((item.fraction * 100).toInt())}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            LinearProgressIndicator(
              progress = { item.fraction.coerceIn(0.02f, 1f) },
              modifier = Modifier.fillMaxWidth().height(7.dp),
              color = barColor,
              trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
          }
        }
      }
    }
  }
}
