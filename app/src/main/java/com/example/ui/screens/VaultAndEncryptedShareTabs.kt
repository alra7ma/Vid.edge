package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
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
import com.example.data.local.db.entity.VaultItemEntity
import com.example.domain.util.Formatters
import com.example.security.ExportSafetyLevel
import com.example.security.ThermalAndBatteryGuard
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.SecurityAndAdminUiState

@Composable
fun PrivateVaultTab(
  state: SecurityAndAdminUiState,
  onRequestUnlockBiometric: () -> Unit,
  onOpenPinPrompt: () -> Unit,
  onLockVault: () -> Unit,
  onPickVideoForVault: () -> Unit,
  onPlayVaultItem: (VaultItemEntity) -> Unit,
  onRestoreVaultItem: (VaultItemEntity) -> Unit,
  onDeleteVaultItem: (VaultItemEntity) -> Unit,
  onEncryptedShareVaultItem: (VaultItemEntity, String) -> Unit,
) {
  var shareTarget by remember { mutableStateOf<VaultItemEntity?>(null) }

  if (!state.vaultUnlocked) {
    Column(
      modifier = Modifier.fillMaxSize().padding(20.dp),
      verticalArrangement = Arrangement.Center,
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(22.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Icon(
            imageVector = Icons.Default.Lock,
            contentDescription = "الخزنة مقفلة",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
          )
          Text(
            text = "الخزنة الخاصة محمية ومشفّرة",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
          )
          Text(
            text =
              "تُحفظ الفيديوهات داخل مجلد خاص معزول عن تطبيقات المعرض بملف .nomedia ومشفّر بمفتاح AES-256-GCM داخل Android Keystore.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          TechnicalBadge(
            text = "${state.vaultItems.size} ملفات محمية حالياً",
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          )
          Button(
            onClick = onRequestUnlockBiometric,
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("vault_unlock_biometric_btn"),
          ) {
            Icon(Icons.Default.Fingerprint, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("فتح بالبصمة أو قفل الجهاز")
          }
          OutlinedButton(
            onClick = onOpenPinPrompt,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("vault_unlock_pin_btn"),
          ) {
            Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (state.settings.vaultPinHash.isBlank()) "إنشاء رمز قفل PIN للخزنة" else "فتح برمز القفل PIN")
          }
        }
      }
    }
    return
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Default.LockOpen, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
              Text("الخزنة مفتوحة (${state.vaultItems.size})", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(
              onClick = onLockVault,
              modifier = Modifier.testTag("vault_lock_now_btn"),
            ) {
              Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("قفل الآن")
            }
          }
          Text(
            text = "ملفات الخزنة مخفية تماماً عن المعرض (.nomedia) وتُفك مؤقتاً أثناء المشاهدة فقط.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
              onClick = onPickVideoForVault,
              enabled = !state.isBusy,
              modifier = Modifier.weight(1f).testTag("vault_import_video_btn"),
            ) {
              Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("إضافة وتشفير فيديو")
            }
            OutlinedButton(
              onClick = onOpenPinPrompt,
              modifier = Modifier.testTag("vault_change_pin_btn"),
            ) {
              Text("رمز PIN")
            }
          }
        }
      }
    }

    if (state.vaultItems.isEmpty()) {
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text("لا توجد فيديوهات في الخزنة بعد", style = MaterialTheme.typography.titleSmall)
            Text(
              "اضغط «إضافة وتشفير فيديو» لاختيار فيديو وتشفيره فوراً داخل الخزنة.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    } else {
      items(state.vaultItems, key = { it.id }) { item ->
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
                  text = item.originalName,
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  TechnicalBadge(text = Formatters.formatBytes(item.sizeBytes))
                  if (item.durationMs > 0L) {
                    TechnicalBadge(text = Formatters.formatDuration(item.durationMs))
                  }
                  TechnicalBadge(
                    text = "AES-GCM",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                  )
                }
              }
              IconButton(onClick = { onPlayVaultItem(item) }) {
                Icon(Icons.Default.PlayArrow, contentDescription = "تشغيل مؤمن", tint = MaterialTheme.colorScheme.primary)
              }
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = { onRestoreVaultItem(item) },
                enabled = !state.isBusy,
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("استعادة", maxLines = 1)
              }
              OutlinedButton(
                onClick = { shareTarget = item },
                enabled = !state.isBusy,
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Default.EnhancedEncryption, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("ZIP مشفّر", maxLines = 1)
              }
              IconButton(onClick = { onDeleteVaultItem(item) }, enabled = !state.isBusy) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "حذف نهائي", tint = MaterialTheme.colorScheme.error)
              }
            }
          }
        }
      }
    }
  }

  shareTarget?.let { target ->
    var pwd by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { shareTarget = null },
      title = { Text("تغليف ZIP مشفّر AES-256") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("أدخل كلمة المرور لحماية «${target.originalName}» قبل المشاركة:")
          OutlinedTextField(
            value = pwd,
            onValueChange = { pwd = it },
            label = { Text("كلمة المرور (4+ أحرف)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onEncryptedShareVaultItem(target, pwd)
            shareTarget = null
          },
          enabled = pwd.length >= 4,
        ) { Text("تشفير وإنشاء ZIP") }
      },
      dismissButton = {
        TextButton(onClick = { shareTarget = null }) { Text("إلغاء") }
      },
    )
  }
}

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
    // 1. Password-Protected AES-256 ZIP Share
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

    // 2. Battery & Thermal Safe Export Guard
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
