package com.example.ui.screens

import android.webkit.JavascriptInterface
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.download.SniffedMediaItem
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge

internal class SnifferJsBridge(
  private val onDiscovered: (url: String) -> Unit,
) {
  @JavascriptInterface
  fun onMediaUrlFound(url: String) {
    val clean = url.trim()
    if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
      onDiscovered(clean)
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaSnifferCapturedSheet(
  sniffedItems: List<SniffedMediaItem>,
  adBlockerEnabled: Boolean,
  onAdBlockerToggle: (Boolean) -> Unit,
  onDownloadSniffedItem: (SniffedMediaItem) -> Unit,
  onInspectUrlInDownloader: (url: String, cookie: String) -> Unit,
  onRecordLiveStream: (url: String, title: String, cookie: String) -> Unit,
  onDismiss: () -> Unit,
) {
  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column {
          Text("الوسائط المكتشفة (${sniffedItems.size})", style = MaterialTheme.typography.titleLarge)
          Text(
            "يتم تمرير ملفات تعريف الارتباط Cookies وReferer تلقائياً للتحميل",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(checked = adBlockerEnabled, onCheckedChange = onAdBlockerToggle)
      }

      if (sniffedItems.isEmpty()) {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        ) {
          Text(
            text = "شغّل الفيديو داخل الصفحة وسيقوم القانص الذكي بالتقاط روابط MP4 و M3U8 و MPD تلقائياً.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(16.dp),
          )
        }
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxWidth().height(340.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(sniffedItems, key = { it.url }) { item ->
            SniffedMediaItemCard(
              item = item,
              onDownload = {
                onDownloadSniffedItem(item)
                onDismiss()
              },
              onRecordLive = {
                onRecordLiveStream(item.url, item.titleHint, item.cookieHeader)
                onDismiss()
              },
              onInspect = {
                onInspectUrlInDownloader(item.url, item.cookieHeader)
                onDismiss()
              },
            )
          }
        }
      }
      Spacer(Modifier.height(14.dp))
    }
  }
}

@Composable
private fun SniffedMediaItemCard(
  item: SniffedMediaItem,
  onDownload: () -> Unit,
  onRecordLive: () -> Unit,
  onInspect: () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(Icons.Default.VideoFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          TechnicalBadge(text = item.mediaKind)
          if (item.cookieHeader.isNotBlank()) {
            TechnicalBadge(
              text = "Cookies ✓",
              containerColor = MaterialTheme.colorScheme.secondaryContainer,
              contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
          }
        }
        Text(
          item.titleHint,
          style = MaterialTheme.typography.labelLarge,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      LtrTechnicalText(
        text = item.url,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onDownload, modifier = Modifier.weight(1f)) {
          Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("تنزيل")
        }
        if (item.mediaKind == "M3U8") {
          OutlinedButton(onClick = onRecordLive) {
            Icon(
              Icons.Default.FiberManualRecord,
              contentDescription = null,
              tint = Color(0xFFEF4444),
              modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text("تسجيل مباشر")
          }
        } else {
          OutlinedButton(onClick = onInspect) {
            Text("تحليل")
          }
        }
      }
    }
  }
}
