package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.util.Formatters
import com.example.security.ExportSafetyLevel
import com.example.security.ThermalAndBatteryGuard
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.SecurityAndAdminUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EncryptedShareAndBatteryTab(
  state: SecurityAndAdminUiState,
  onPickVideoForEncryptedZip: (onPickedUri: (String, String) -> Unit) -> Unit,
  onCreateEncryptedZip: (sourceUri: String, password: String, customName: String?) -> Unit,
  onRefreshHealth: () -> Unit,
  onUpdateThermalAndCharging: (thermalEnabled: Boolean, requireCharging: Boolean) -> Unit,
) {
  val context = LocalContext.current
  var selectedUri by remember { mutableStateOf("") }
  var selectedName by remember { mutableStateOf("") }
  var zipPassword by remember { mutableStateOf("") }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.EnhancedEncryption, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("مشاركة فيديو مشفّر بكلمة مرور (AES-256 ZIP)", style = MaterialTheme.typography.titleMedium)
          }
          Text(
            text = "يحزم الفيديو الحساس داخل ملف ZIP قياسي مشفّر بـ AES-256 متوافق مع جميع تطبيقات فك الضغط الآمنة قبل إرساله.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedButton(
            onClick = {
              onPickVideoForEncryptedZip { uri, name ->
                selectedUri = uri
                selectedName = name
              }
            },
            modifier = Modifier.fillMaxWidth().testTag("pick_video_for_aes_zip_btn"),
          ) {
            Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (selectedName.isBlank()) "اختيار فيديو من الهاتف" else "المحدد: $selectedName")
          }
          if (state.libraryMedia.isNotEmpty()) {
            Text("أو اختر سريعاً من مكتبتك:", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              state.libraryMedia.take(6).forEach { asset ->
                FilterChip(
                  selected = selectedUri == asset.uriString,
                  onClick = {
                    selectedUri = asset.uriString
                    selectedName = asset.displayName
                  },
                  label = { Text(asset.displayName.take(18), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
              }
            }
          }
          OutlinedTextField(
            value = zipPassword,
            onValueChange = { zipPassword = it },
            label = { Text("كلمة مرور فك الضغط (4+ أحرف)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("aes_zip_password_input"),
          )
          Button(
            onClick = { onCreateEncryptedZip(selectedUri, zipPassword, selectedName.ifBlank { null }) },
            enabled = !state.isBusy && selectedUri.isNotBlank() && zipPassword.length >= 4,
            modifier = Modifier.fillMaxWidth().testTag("create_aes_zip_btn"),
          ) {
            Icon(Icons.Default.EnhancedEncryption, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("إنشاء حزمة ZIP مشفّرة AES-256")
          }

          state.lastEncryptedShare?.let { share ->
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(share.zipFile.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  LtrTechnicalText(text = Formatters.formatBytes(share.sizeBytes), style = MaterialTheme.typography.labelSmall)
                }
                Button(
                  onClick = {
                    val intent =
                      Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"
                        putExtra(Intent.EXTRA_STREAM, share.contentUri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                      }
                    context.startActivity(Intent.createChooser(intent, "مشاركة الفيديو المشفّر"))
                  },
                  modifier = Modifier.testTag("share_aes_zip_btn"),
                ) {
                  Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("مشاركة")
                }
              }
            }
          }
        }
      }
    }

    item {
      val health = state.deviceHealth
      val decision =
        health?.let {
          ThermalAndBatteryGuard.evaluateExportSafety(
            batteryPct = it.batteryPercent,
            isCharging = it.isCharging,
            thermalStatusCode = it.thermalStatusCode,
            batteryTempC = it.batteryTempC,
            thermalGuardEnabled = state.settings.thermalGuardEnabled,
            requireChargingForHeavyExports = state.settings.requireChargingForHeavyExports,
            isHeavyExport = true,
          )
        }
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Default.Thermostat, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
              Text("الحماية الحرارية والبطارية للتصدير", style = MaterialTheme.typography.titleMedium)
            }
            IconButton(onClick = onRefreshHealth) {
              Icon(Icons.Default.Refresh, contentDescription = "تحديث الحالة")
            }
          }
          if (health != null && decision != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              TechnicalBadge(
                text = "البطارية: ${health.batteryPercent}%",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
              )
              TechnicalBadge(
                text = if (health.isCharging) "قيد الشحن" else "غير موصول بالشاحن",
              )
              TechnicalBadge(
                text = health.thermalStatusLabelAr,
                containerColor =
                  if (decision.level == ExportSafetyLevel.WARNING) MaterialTheme.colorScheme.errorContainer
                  else MaterialTheme.colorScheme.tertiaryContainer,
                contentColor =
                  if (decision.level == ExportSafetyLevel.WARNING) MaterialTheme.colorScheme.onErrorContainer
                  else MaterialTheme.colorScheme.onTertiaryContainer,
              )
            }
            Text(
              text = decision.headlineAr,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            )
            Text(
              text = decision.detailAr,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("تفعيل تنبيه الحرارة وانخفاض البطارية (<15%)", style = MaterialTheme.typography.bodyMedium)
              Text(
                "يحذر قبل بدء التصدير الطويل عند ارتفاع الحرارة أو انخفاض الشحن",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = state.settings.thermalGuardEnabled,
              onCheckedChange = {
                onUpdateThermalAndCharging(it, state.settings.requireChargingForHeavyExports)
              },
              modifier = Modifier.testTag("switch_thermal_guard_tab"),
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("التصدير الثقيل أثناء الشحن فقط", style = MaterialTheme.typography.bodyMedium)
              }
              Text(
                "يمنع تصدير 1080p/4K ويؤجل مهام المعالجة الجماعية WorkManager حتى توصيل الشاحن",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = state.settings.requireChargingForHeavyExports,
              onCheckedChange = {
                onUpdateThermalAndCharging(state.settings.thermalGuardEnabled, it)
              },
              modifier = Modifier.testTag("switch_require_charging_tab"),
            )
          }
        }
      }
    }
  }
}
