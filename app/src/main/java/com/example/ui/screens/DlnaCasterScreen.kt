package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.MediaAsset
import com.example.domain.util.Formatters
import com.example.network.DlnaDevice
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.SectionHeader
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.ConnectivityAndTasksUiState

@Composable
fun DlnaCasterScreen(
  state: ConnectivityAndTasksUiState,
  onDiscoverTvs: () -> Unit,
  onSelectTv: (DlnaDevice) -> Unit,
  onCastAsset: (MediaAsset) -> Unit,
  onControlTv: (String) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 720.dp),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
          }
          SectionHeader(
            title = "البث اللاسلكي للتلفاز الذكي (DLNA)",
            subtitle = "اكتشاف شاشات UPnP / DLNA عبر SSDP وبث الفيديوهات المحلية",
            modifier = Modifier.weight(1f),
          )
        }
      }

      item {
        Button(
          onClick = onDiscoverTvs,
          enabled = !state.isDiscoveringDlna,
          modifier = Modifier.fillMaxWidth().testTag("dlna_scan_btn"),
        ) {
          Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(if (state.isDiscoveringDlna) "جارٍ البحث عبر SSDP..." else "البحث عن شاشات التلفاز على الشبكة")
        }
      }

      if (state.isDiscoveringDlna) {
        item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
      }

      if (state.dlnaDevices.isEmpty()) {
        item {
          Card(
            colors =
              CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(16.dp),
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(Icons.Default.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Text(
                text = "تأكد من اتصال الهاتف والتلفاز الذكي بنفس شبكة Wi-Fi ثم اضغط بحث لاكتشاف أجهزة DLNA / UPnP.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      } else {
        item { Text("الشاشات المكتشفة (${state.dlnaDevices.size})", style = MaterialTheme.typography.titleMedium) }
        items(state.dlnaDevices, key = { it.avTransportControlUrl }) { tv ->
          val selected = state.selectedDlnaDevice?.avTransportControlUrl == tv.avTransportControlUrl
          Card(
            modifier = Modifier.fillMaxWidth().clickable { onSelectTv(tv) },
            colors =
              CardDefaults.cardColors(
                containerColor =
                  if (selected) MaterialTheme.colorScheme.primaryContainer
                  else MaterialTheme.colorScheme.surfaceContainer
              ),
            border =
              BorderStroke(
                width = if (selected) 1.5.dp else 1.dp,
                color =
                  if (selected) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
              ),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(14.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(Icons.Default.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                  Text(tv.friendlyName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                  Text(tv.manufacturer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
              }
              if (selected) TechnicalBadge(text = "متصل")
            }
          }
        }
      }

      if (state.selectedDlnaDevice != null) {
        item {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Text("التحكم بالتلفاز: ${state.selectedDlnaDevice.friendlyName}", style = MaterialTheme.typography.titleSmall)
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Button(onClick = { onControlTv("Play") }, modifier = Modifier.weight(1f)) {
                  Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("تشغيل")
                }
                OutlinedButton(onClick = { onControlTv("Pause") }, modifier = Modifier.weight(1f)) {
                  Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("إيقاف مؤقت")
                }
                OutlinedButton(onClick = { onControlTv("Stop") }, modifier = Modifier.weight(1f)) {
                  Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("إيقاف")
                }
              }
            }
          }
        }
      }

      item {
        Text(
          "اختر فيديو للبث المباشر (${state.sharedMedia.size})",
          style = MaterialTheme.typography.titleMedium,
        )
      }

      items(state.sharedMedia, key = { it.id }) { asset ->
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = asset.displayName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              LtrTechnicalText(
                text = "${asset.resolutionLabel} · ${Formatters.formatBytes(asset.sizeBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Button(onClick = { onCastAsset(asset) }) {
              Icon(Icons.Default.Cast, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("بث")
            }
          }
        }
      }

      item { Spacer(Modifier.height(16.dp)) }
    }
  }
}
