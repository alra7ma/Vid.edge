package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.local.db.entity.PlaylistSubscriptionEntity
import com.example.domain.model.AppSettings
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.SectionHeader
import com.example.ui.components.TechnicalBadge

@Composable
fun PlaylistSubscriptionsTab(
  subscriptions: List<PlaylistSubscriptionEntity>,
  isChecking: Boolean,
  onAddSubscription: (url: String, title: String, autoDownload: Boolean) -> Unit,
  onToggleAutoDownload: (PlaylistSubscriptionEntity) -> Unit,
  onCheckNow: (PlaylistSubscriptionEntity) -> Unit,
  onDelete: (Long) -> Unit,
) {
  var showAddDialog by remember { mutableStateOf(false) }

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SectionHeader(
      title = "متابعة القنوات وقوائم التشغيل",
      subtitle = "فحص الحلقات الجديدة محلياً وجدولتها بالترقيم التلقائي عند توفر Wi-Fi",
      actionLabel = "+ إضافة قناة/قائمة",
      onActionClick = { showAddDialog = true },
    )

    if (subscriptions.isEmpty()) {
      Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Text(
          text = "لا توجد قنوات أو قوائم قيد المتابعة بعد. أضف رابط قائمة تشغيل أو اضغط متابعة بعد تحليل الرابط.",
          style = MaterialTheme.typography.bodyMedium,
          modifier = Modifier.padding(16.dp),
        )
      }
    } else {
      subscriptions.forEach { sub ->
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
                Text(sub.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LtrTechnicalText(
                  text = sub.playlistUrl,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              IconButton(onClick = { onDelete(sub.id) }) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "حذف المتابعة", tint = MaterialTheme.colorScheme.error)
              }
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TechnicalBadge(text = "${sub.itemCount} حلقة")
                Text("تنزيل تلقائي Wi-Fi", style = MaterialTheme.typography.labelMedium)
                Switch(checked = sub.autoDownload, onCheckedChange = { onToggleAutoDownload(sub) })
              }
              OutlinedButton(onClick = { onCheckNow(sub) }, enabled = !isChecking) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("فحص الجديد")
              }
            }
          }
        }
      }
    }
  }

  if (showAddDialog) {
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var autoDl by remember { mutableStateOf(true) }
    AlertDialog(
      onDismissRequest = { showAddDialog = false },
      title = { Text("متابعة قناة أو قائمة تشغيل") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            OutlinedTextField(
              value = url,
              onValueChange = { url = it },
              label = { Text("رابط القناة أو القائمة") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }
          OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("الاسم المميز للمجلد") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("تحميل الجديد تلقائياً عبر Wi-Fi")
            Switch(checked = autoDl, onCheckedChange = { autoDl = it })
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onAddSubscription(url, title, autoDl)
            showAddDialog = false
          }
        ) {
          Text("حفظ المتابعة")
        }
      },
      dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("إلغاء") } },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadNetworkSettingsTab(
  settings: AppSettings,
  onSaveSettings: (
    wifiOnly: Boolean,
    editorReadyDefault: Boolean,
    maxConcurrent: Int,
    speedLimitKbps: Int,
    proxyHost: String,
    proxyPort: Int,
    dnsOverHttps: Boolean,
    userAgent: String,
    referer: String,
    filenameTemplate: String,
    organizeByFolderMode: String,
    scheduleEnabled: Boolean,
    scheduleHour: Int,
    scheduleMinute: Int,
  ) -> Unit,
) {
  var wifiOnly by remember(settings) { mutableStateOf(settings.wifiOnlyDownloads) }
  var editorReadyDefault by remember(settings) { mutableStateOf(settings.editorReadyFormatDefault) }
  var maxConcurrent by remember(settings) { mutableIntStateOf(settings.maxConcurrentDownloads) }
  var speedLimitStr by remember(settings) { mutableStateOf(if (settings.speedLimitKbps > 0) settings.speedLimitKbps.toString() else "") }
  var proxyHost by remember(settings) { mutableStateOf(settings.proxyHost) }
  var proxyPortStr by remember(settings) { mutableStateOf(if (settings.proxyPort > 0) settings.proxyPort.toString() else "") }
  var dohEnabled by remember(settings) { mutableStateOf(settings.dnsOverHttpsEnabled) }
  var userAgent by remember(settings) { mutableStateOf(settings.customUserAgent) }
  var referer by remember(settings) { mutableStateOf(settings.customReferer) }
  var filenameTemplate by remember(settings) { mutableStateOf(settings.filenameTemplate) }
  var organizeMode by remember(settings) { mutableStateOf(settings.organizeByFolderMode) }
  var scheduleEnabled by remember(settings) { mutableStateOf(settings.scheduledDownloadEnabled) }
  var scheduleHour by remember(settings) { mutableIntStateOf(settings.scheduledHour) }

  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("سياسة الشبكة والجدولة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Default.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
          Text("التحميل عبر Wi-Fi فقط")
        }
        Switch(checked = wifiOnly, onCheckedChange = { wifiOnly = it })
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Default.MovieCreation, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Text("تفعيل وضع جاهز للمونتاج افتراضياً")
        }
        Switch(checked = editorReadyDefault, onCheckedChange = { editorReadyDefault = it })
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
          Text("تشفير DNS-over-HTTPS (Cloudflare DoH)")
        }
        Switch(checked = dohEnabled, onCheckedChange = { dohEnabled = it })
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Default.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Text("جدولة التحميل ليلاً (${Formatters.wrapLtr("%02d:00".format(scheduleHour))})")
        }
        Switch(checked = scheduleEnabled, onCheckedChange = { scheduleEnabled = it })
      }
      if (scheduleEnabled) {
        Slider(
          value = scheduleHour.toFloat(),
          onValueChange = { scheduleHour = it.toInt() },
          valueRange = 0f..23f,
          steps = 22,
        )
      }

      Text("عدد التنزيلات المتزامنة: $maxConcurrent")
      Slider(
        value = maxConcurrent.toFloat(),
        onValueChange = { maxConcurrent = it.toInt() },
        valueRange = 1f..4f,
        steps = 2,
      )

      CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        OutlinedTextField(
          value = speedLimitStr,
          onValueChange = { speedLimitStr = it.filter(Char::isDigit) },
          label = { Text("حد السرعة KB/s (اتركه فارغاً لسرعة مفتوحة)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = proxyHost,
            onValueChange = { proxyHost = it },
            label = { Text("Proxy Host") },
            singleLine = true,
            modifier = Modifier.weight(2f),
          )
          OutlinedTextField(
            value = proxyPortStr,
            onValueChange = { proxyPortStr = it.filter(Char::isDigit) },
            label = { Text("Port") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
        }
        OutlinedTextField(
          value = referer,
          onValueChange = { referer = it },
          label = { Text("Custom Referer") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = userAgent,
          onValueChange = { userAgent = it },
          label = { Text("Custom User-Agent") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }

      HorizontalDivider()
      Text("قوالب التسمية وتنظيم المجلدات", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        OutlinedTextField(
          value = filenameTemplate,
          onValueChange = { filenameTemplate = it },
          label = { Text("قالب الاسم ({index} {title} {quality} {channel})") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
          "BY_PLATFORM" to "مجلد لكل منصة",
          "BY_PLAYLIST" to "مجلد لكل قائمة",
          "FLAT" to "مجلد موحد",
        ).forEach { (key, label) ->
          FilterChip(
            selected = organizeMode == key,
            onClick = { organizeMode = key },
            leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text(label) },
          )
        }
      }

      Button(
        onClick = {
          onSaveSettings(
            wifiOnly,
            editorReadyDefault,
            maxConcurrent,
            speedLimitStr.toIntOrNull() ?: 0,
            proxyHost,
            proxyPortStr.toIntOrNull() ?: 0,
            dohEnabled,
            userAgent,
            referer,
            filenameTemplate,
            organizeMode,
            scheduleEnabled,
            scheduleHour,
            0,
          )
        },
        modifier = Modifier.fillMaxWidth().testTag("save_network_settings_btn"),
      ) {
        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("حفظ إعدادات التنزيل والشبكة")
      }
    }
  }
}
