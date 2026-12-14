package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppSettings
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import kotlin.math.roundToInt

@Composable
fun SecurityVaultAndToolsEntryCard(
  onOpenSecurityVault: (Int) -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text("الأمان، الخزنة الخاصة، التنظيف والنسخ الاحتياطي", style = MaterialTheme.typography.titleMedium)
      }
      Text(
        text = "وصول مباشر إلى الخزنة المحمية بالبصمة، مشاركة ZIP مشفّرة AES-256، منظف الكاش الذكي، سجل التشخيص، والنسخ الاحتياطي الشامل.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
          onClick = { onOpenSecurityVault(0) },
          modifier = Modifier.weight(1f).testTag("settings_open_vault_btn"),
        ) {
          Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("الخزنة الخاصة", maxLines = 1)
        }
        OutlinedButton(
          onClick = { onOpenSecurityVault(2) },
          modifier = Modifier.weight(1f).testTag("settings_open_cleaner_backup_btn"),
        ) {
          Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("التنظيف والنسخ", maxLines = 1)
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LanguageAndExportDefaultsCard(
  settings: AppSettings,
  onLanguageChange: (String) -> Unit,
  onExportDefaultsChange: (fps: Int, bitrateMbps: Int, hdrToSdr: Boolean) -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text("اللغة وإعدادات التصدير الافتراضية", style = MaterialTheme.typography.titleMedium)
      }

      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("ar" to "العربية (RTL)", "en" to "English", "system" to "لغة النظام").forEach { (code, label) ->
          FilterChip(
            selected = settings.appLanguage == code,
            onClick = { onLanguageChange(code) },
            label = { Text(label) },
            modifier = Modifier.testTag("lang_chip_$code"),
          )
        }
      }

      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.MovieCreation, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
        Text("معدل الإطارات الافتراضي (FPS)", style = MaterialTheme.typography.bodyMedium)
      }
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(24, 30, 60).forEach { fps ->
          FilterChip(
            selected = settings.defaultExportFps == fps,
            onClick = { onExportDefaultsChange(fps, settings.defaultExportBitrateMbps, settings.defaultExportHdrToSdr) },
            label = { LtrTechnicalText("${fps}fps") },
            modifier = Modifier.testTag("default_fps_chip_$fps"),
          )
        }
      }

      Text(
        text = "معدل البت الافتراضي: ${Formatters.wrapLtr("${settings.defaultExportBitrateMbps} Mbps")}",
        style = MaterialTheme.typography.bodyMedium,
      )
      Slider(
        value = settings.defaultExportBitrateMbps.toFloat(),
        onValueChange = {
          onExportDefaultsChange(settings.defaultExportFps, it.roundToInt(), settings.defaultExportHdrToSdr)
        },
        valueRange = 2f..24f,
        steps = 10,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("تصحيح ألوان HDR إلى SDR تلقائياً", style = MaterialTheme.typography.bodyMedium)
          Text(
            "يضمن عرض ألوان متسقة على مختلف الهواتف والمنصات",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = settings.defaultExportHdrToSdr,
          onCheckedChange = {
            onExportDefaultsChange(settings.defaultExportFps, settings.defaultExportBitrateMbps, it)
          },
          modifier = Modifier.testTag("switch_default_hdr_to_sdr"),
        )
      }
    }
  }
}

@Composable
fun ThermalAndFloatingToolboxCard(
  settings: AppSettings,
  onThermalAndChargingChange: (thermalEnabled: Boolean, requireCharging: Boolean) -> Unit,
  onToggleFloatingToolbox: (Boolean) -> Unit,
) {
  val context = LocalContext.current
  val canDrawOverlays = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Thermostat, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
        Text("الحماية الحرارية والوضع العائم للأدوات", style = MaterialTheme.typography.titleMedium)
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("حارس الحرارة والبطارية للتصدير الطويل", style = MaterialTheme.typography.bodyMedium)
          Text(
            "مراقبة حرارة الجهاز ومستوى الشحن (<15%) قبل التصدير الثقيل",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = settings.thermalGuardEnabled,
          onCheckedChange = { onThermalAndChargingChange(it, settings.requireChargingForHeavyExports) },
          modifier = Modifier.testTag("settings_thermal_guard_switch"),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("تقييد التصدير الثقيل أثناء الشحن فقط", style = MaterialTheme.typography.bodyMedium)
          Text(
            "يؤجل المهام الجماعية 1080p/4K حتى توصيل الشاحن",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = settings.requireChargingForHeavyExports,
          onCheckedChange = { onThermalAndChargingChange(settings.thermalGuardEnabled, it) },
          modifier = Modifier.testTag("settings_require_charging_switch"),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.PictureInPictureAlt, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("الوضع العائم للأدوات السريعة (اختياري)", style = MaterialTheme.typography.bodyMedium)
          }
          Text(
            "شريط عائم فوق التطبيقات لتسجيل الشاشة أو الكاميرا أو تحميل رابط منسوخ",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = settings.floatingToolboxEnabled && canDrawOverlays,
          onCheckedChange = { desired -> onToggleFloatingToolbox(desired) },
          modifier = Modifier.testTag("settings_floating_toolbox_switch"),
        )
      }

      if (!canDrawOverlays) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TechnicalBadge(
            text = "إذن العرض فوق التطبيقات غير مفعّل",
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
          )
          OutlinedButton(
            onClick = {
              val intent =
                Intent(
                  Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                  Uri.parse("package:${context.packageName}"),
                )
              context.startActivity(intent)
            },
            modifier = Modifier.testTag("settings_grant_overlay_btn"),
          ) {
            Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("منح الإذن")
          }
        }
      }
    }
  }
}

@Composable
fun ProxyAndNetworkQuickCard(
  settings: AppSettings,
  onSaveNetworkPrefs: (wifiOnly: Boolean, dnsOverHttps: Boolean, proxyHost: String, proxyPort: Int) -> Unit,
) {
  var wifiOnly by remember(settings.wifiOnlyDownloads) { mutableStateOf(settings.wifiOnlyDownloads) }
  var doh by remember(settings.dnsOverHttpsEnabled) { mutableStateOf(settings.dnsOverHttpsEnabled) }
  var host by remember(settings.proxyHost) { mutableStateOf(settings.proxyHost) }
  var portText by remember(settings.proxyPort) {
    mutableStateOf(if (settings.proxyPort > 0) settings.proxyPort.toString() else "")
  }

  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Router, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
        Text("الشبكة والبروكسي للتحميل", style = MaterialTheme.typography.titleMedium)
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("التحميل عبر Wi-Fi فقط", style = MaterialTheme.typography.bodyMedium)
        Switch(checked = wifiOnly, onCheckedChange = { wifiOnly = it })
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("تفعيل DNS over HTTPS (DoH)", style = MaterialTheme.typography.bodyMedium)
        Switch(checked = doh, onCheckedChange = { doh = it })
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
          value = host,
          onValueChange = { host = it },
          label = { Text("Proxy Host") },
          placeholder = { Text("127.0.0.1") },
          singleLine = true,
          modifier = Modifier.weight(2f).testTag("settings_proxy_host_input"),
        )
        OutlinedTextField(
          value = portText,
          onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
          label = { Text("Port") },
          placeholder = { Text("8080") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("settings_proxy_port_input"),
        )
      }

      Button(
        onClick = {
          onSaveNetworkPrefs(wifiOnly, doh, host.trim(), portText.toIntOrNull() ?: 0)
        },
        modifier = Modifier.fillMaxWidth().testTag("settings_save_network_btn"),
      ) {
        Text("حفظ إعدادات الشبكة والبروكسي")
      }
    }
  }
}
