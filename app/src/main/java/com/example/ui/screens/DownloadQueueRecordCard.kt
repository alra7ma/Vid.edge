package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.db.entity.DownloadRecordEntity
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge

@Composable
internal fun DownloadQueueRecordCard(
  record: DownloadRecordEntity,
  onCancel: () -> Unit,
  onRetry: () -> Unit,
  onDelete: () -> Unit,
  onPlay: (String) -> Unit,
  onEdit: (String) -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = record.title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TechnicalBadge(text = record.platform)
            TechnicalBadge(text = "${record.qualityLabel} · ${record.format}")
            if (record.editorReadyMode) {
              TechnicalBadge(text = "H.264 Ready")
            }
          }
        }
        TechnicalBadge(
          text =
            when (record.status) {
              "DOWNLOADING" -> "${record.progressPercent}%"
              "MUXING" -> "دمج DASH"
              "COMPLETED" -> "مكتمل"
              "FAILED" -> "فشل"
              "CANCELLED" -> "ملغى"
              else -> "في الانتظار"
            },
          containerColor =
            when (record.status) {
              "COMPLETED" -> MaterialTheme.colorScheme.secondaryContainer
              "FAILED" -> MaterialTheme.colorScheme.errorContainer
              else -> MaterialTheme.colorScheme.primaryContainer
            },
          contentColor =
            when (record.status) {
              "COMPLETED" -> MaterialTheme.colorScheme.onSecondaryContainer
              "FAILED" -> MaterialTheme.colorScheme.onErrorContainer
              else -> MaterialTheme.colorScheme.onPrimaryContainer
            },
        )
      }

      if (record.status == "DOWNLOADING" || record.status == "MUXING" || record.status == "QUEUED") {
        LinearProgressIndicator(
          progress = { (record.progressPercent.coerceIn(0, 100)) / 100f },
          modifier = Modifier.fillMaxWidth().height(5.dp),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          LtrTechnicalText(
            text =
              "${Formatters.formatBytes(record.bytesDownloaded)} / ${
                if (record.totalBytes > 0L) Formatters.formatBytes(record.totalBytes) else "—"
              }",
            style = MaterialTheme.typography.labelSmall,
          )
          if (record.speedBytesPerSec > 0L) {
            LtrTechnicalText(
              text = "${Formatters.formatBytes(record.speedBytesPerSec)}/s",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }

      if (record.errorMessage.isNotBlank()) {
        Text(
          text = record.errorMessage,
          style = MaterialTheme.typography.bodySmall,
          color =
            if (record.status == "COMPLETED") MaterialTheme.colorScheme.secondary
            else MaterialTheme.colorScheme.error,
        )
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (record.status == "DOWNLOADING" || record.status == "QUEUED" || record.status == "MUXING") {
          OutlinedButton(onClick = onCancel) {
            Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("إيقاف")
          }
        }
        if (record.status == "FAILED" || record.status == "CANCELLED") {
          OutlinedButton(onClick = onRetry) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("إعادة")
          }
        }
        val uri = record.outputUri
        if (record.status == "COMPLETED" && !uri.isNullOrBlank()) {
          Button(onClick = { onPlay(uri) }) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("تشغيل")
          }
          OutlinedButton(
            onClick = { onEdit(uri) },
            modifier = Modifier.testTag("download_edit_btn_${record.id}"),
          ) {
            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("للمحرر")
          }
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onDelete) {
          Icon(Icons.Default.DeleteOutline, contentDescription = "حذف السجل", tint = MaterialTheme.colorScheme.error)
        }
      }
    }
  }
}
