package com.example.ui.screens

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.SectionHeader
import com.example.ui.components.TechnicalBadge
import com.example.ui.navigation.VidehatakRoadmap
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPermissionsScreen(
  settings: AppSettings,
  onThemeModeChange: (ThemeMode) -> Unit,
  onPickSaveFolder: () -> Unit,
  onAddScanFolder: () -> Unit,
  onRemoveScanFolder: (String) -> Unit,
  onRescanFolders: () -> Unit,
  onLaunchPhotoPicker: () -> Unit,
  onLargeThresholdChange: (Int) -> Unit,
  onHammingThresholdChange: (Int) -> Unit,
  onAutoComputeHashesChange: (Boolean) -> Unit,
  onPreferredQualityChange: (String) -> Unit,
  onLanguageChange: (String) -> Unit = {},
  onExportDefaultsChange: (fps: Int, bitrateMbps: Int, hdrToSdr: Boolean) -> Unit = { _, _, _ -> },
  onThermalAndChargingChange: (thermalEnabled: Boolean, requireCharging: Boolean) -> Unit = { _, _ -> },
  onToggleFloatingToolbox: (Boolean) -> Unit = {},
  onSaveNetworkPrefs: (wifiOnly: Boolean, dnsOverHttps: Boolean, proxyHost: String, proxyPort: Int) -> Unit = { _, _, _, _ -> },
  onOpenSecurityVault: (Int) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 720.dp).testTag("settings_list"),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        SectionHeader(
          title = "الإعدادات الشاملة والأمان وإدارة التخزين",
          subtitle = "المظهر واللغة، التصدير الافتراضي، البروكسي، الخزنة الخاصة، التنظيف والنسخ الاحتياطي",
        )
      }

      item {
        SecurityVaultAndToolsEntryCard(onOpenSecurityVault = onOpenSecurityVault)
      }

      // Theme selector
      item {
        Card(
          colors =
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text("مظهر التطبيق (RTL)", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              ThemeMode.entries.forEach { mode ->
                FilterChip(
                  selected = settings.themeMode == mode,
                  onClick = { onThemeModeChange(mode) },
                  label = { Text(mode.labelAr) },
                  modifier = Modifier.testTag("theme_chip_${mode.name}"),
                )
              }
            }
          }
        }
      }

      item {
        LanguageAndExportDefaultsCard(
          settings = settings,
          onLanguageChange = onLanguageChange,
          onExportDefaultsChange = onExportDefaultsChange,
        )
      }

      item {
        ThermalAndFloatingToolboxCard(
          settings = settings,
          onThermalAndChargingChange = onThermalAndChargingChange,
          onToggleFloatingToolbox = onToggleFloatingToolbox,
        )
      }

      item {
        ProxyAndNetworkQuickCard(
          settings = settings,
          onSaveNetworkPrefs = onSaveNetworkPrefs,
        )
      }

      // SAF Save Folder
      item {
        Card(
          colors =
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Text("مجلد الحفظ الافتراضي (SAF)", style = MaterialTheme.typography.titleMedium)
            }
            Text(
              text = "المجلد الحالي: ${settings.saveFolderName}",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.primary,
            )
            if (!settings.saveFolderUri.isNullOrBlank()) {
              LtrTechnicalText(
                text = settings.saveFolderUri,
                useMonospace = true,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Button(
              onClick = onPickSaveFolder,
              modifier = Modifier.fillMaxWidth().testTag("pick_save_folder_btn"),
            ) {
              Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("اختيار مجلد الحفظ عبر SAF")
            }
          }
        }
      }

      // Android 13-15 Modern Media Access Card
      item {
        Card(
          colors =
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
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
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                Text("أذونات الوسائط الحديثة", style = MaterialTheme.typography.titleMedium)
              }
              TechnicalBadge(
                text = "API ${Build.VERSION.SDK_INT}",
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
              )
            }
            Text(
              text =
                "يعتمد التطبيق على منتقي الوسائط النظامي (Android 13–15 Photo Picker) وإطار التخزين الآمن (SAF) دون طلب أذونات قراءة واسعة مرفوضة في سياسات Google Play.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = onLaunchPhotoPicker,
                modifier = Modifier.weight(1f).testTag("settings_photo_picker_btn"),
              ) {
                Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("منتقي الفيديو", maxLines = 1)
              }
              Button(
                onClick = onAddScanFolder,
                modifier = Modifier.weight(1f).testTag("settings_add_scan_folder_btn"),
              ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("ربط مجلد فحص", maxLines = 1)
              }
            }

            if (settings.scanFolderUris.isNotEmpty()) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "مجلدات الفحص المرتبطة (${settings.scanFolderUris.size})",
                  style = MaterialTheme.typography.labelLarge,
                )
                IconButton(onClick = onRescanFolders) {
                  Icon(Icons.Default.Refresh, contentDescription = "إعادة فحص الكل")
                }
              }
              settings.scanFolderUris.forEach { uriStr ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  LtrTechnicalText(
                    text = uriStr,
                    useMonospace = true,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.weight(1f),
                  )
                  IconButton(onClick = { onRemoveScanFolder(uriStr) }) {
                    Icon(
                      imageVector = Icons.Default.DeleteOutline,
                      contentDescription = "فك ربط المجلد",
                      tint = MaterialTheme.colorScheme.error,
                    )
                  }
                }
              }
            }
          }
        }
      }

      // Duplicate & Quality Settings
      item {
        Card(
          colors =
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Text("إعدادات الفحص والجودة", style = MaterialTheme.typography.titleMedium)

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("حساب البصمة البصرية تلقائياً", style = MaterialTheme.typography.bodyMedium)
                Text(
                  text = "توليد dHash و SHA-256 عند الاستيراد لكشف تكرار واتساب",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(
                checked = settings.autoComputeHashes,
                onCheckedChange = onAutoComputeHashesChange,
              )
            }

            Text(
              text = "حساسية التشابه البصري (Hamming): ${Formatters.wrapLtr("${settings.dHashHammingThreshold} bits")}",
              style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
              value = settings.dHashHammingThreshold.toFloat(),
              onValueChange = { onHammingThresholdChange(it.roundToInt()) },
              valueRange = 2f..20f,
              steps = 17,
            )

            Text(
              text = "حد الملفات الضخمة: ${Formatters.wrapLtr("${settings.largeFileThresholdMb} MB")}",
              style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
              value = settings.largeFileThresholdMb.toFloat(),
              onValueChange = { onLargeThresholdChange((it / 25f).roundToInt() * 25) },
              valueRange = 50f..1000f,
              steps = 37,
            )

            Text("الجودة الافتراضية المفضلة", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              listOf("4K", "1080p", "720p").forEach { q ->
                FilterChip(
                  selected = settings.preferredQuality == q,
                  onClick = { onPreferredQualityChange(q) },
                  label = { LtrTechnicalText(q) },
                )
              }
            }
          }
        }
      }

      item {
        SectionHeader(
          title = "خطة تطوير فيديوهاتك (14 مرحلة)",
          subtitle = "متابعة التقدم المسجلة في PROGRESS.md",
        )
      }

      items(VidehatakRoadmap.phases, key = { it.phaseNumber }) { phase ->
        Card(
          colors =
            CardDefaults.cardColors(
              containerColor =
                if (phase.isCompleted) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.25f)
                else MaterialTheme.colorScheme.surfaceContainerLow
            ),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            if (phase.isCompleted) {
              Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = "مكتملة",
                tint = MaterialTheme.colorScheme.tertiary,
              )
            } else {
              TechnicalBadge(text = Formatters.wrapLtr("${phase.phaseNumber}/14"))
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = phase.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = phase.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
              )
            }
          }
        }
      }

      item { Spacer(Modifier.height(16.dp)) }
    }
  }
}
