package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestorePage
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.util.Formatters
import com.example.security.CleanableCategory
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.SecurityAndAdminUiState

@Composable
fun CleanerDiagnosticsAndBackupTab(
  state: SecurityAndAdminUiState,
  onRefreshScan: () -> Unit,
  onToggleCategory: (CleanableCategory) -> Unit,
  onCleanSelected: () -> Unit,
  onGenerateDiagnosticLog: () -> Unit,
  onSaveDiagnosticLogSaf: () -> Unit,
  onExportFullBackupSaf: () -> Unit,
  onImportFullBackupSaf: () -> Unit,
) {
  val context = LocalContext.current

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // 1. Smart Storage Cleaner
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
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
              Icon(Icons.Default.CleaningServices, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Text("منظف المساحة الذكي", style = MaterialTheme.typography.titleMedium)
            }
            IconButton(onClick = onRefreshScan) {
              Icon(Icons.Default.Refresh, contentDescription = "إعادة فحص الكاش")
            }
          }
          Text(
            text = "يحسب وينظف ملفات الكاش والبروكسي والمؤقتات فقط، مع حماية كاملة للخزنة الخاصة والتصديرات وقاعدة البيانات.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TechnicalBadge(
              text = "القابل للتنظيف: ${Formatters.formatBytes(state.cleanableReport.totalCleanableBytes)}",
              containerColor = MaterialTheme.colorScheme.primaryContainer,
              contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            TechnicalBadge(
              text = "الخزنة المحمية: ${Formatters.formatBytes(state.cleanableReport.vaultProtectedBytes)}",
              containerColor = MaterialTheme.colorScheme.tertiaryContainer,
              contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
          }
        }
      }
    }

    items(state.cleanableReport.categories, key = { it.category.name }) { info ->
      val checked = info.category in state.selectedCleanCategories
      Card(
        modifier = Modifier.fillMaxWidth().clickable { onToggleCategory(info.category) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Checkbox(
            checked = checked,
            onCheckedChange = { onToggleCategory(info.category) },
          )
          Column(modifier = Modifier.weight(1f)) {
            Text(info.category.titleAr, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            Text(
              info.category.descriptionAr,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Column(horizontalAlignment = Alignment.End) {
            LtrTechnicalText(text = Formatters.formatBytes(info.sizeBytes), style = MaterialTheme.typography.labelMedium)
            Text("${info.fileCount} ملف", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
    }

    item {
      Button(
        onClick = onCleanSelected,
        enabled = !state.isBusy && state.selectedCleanCategories.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().testTag("clean_selected_cache_btn"),
      ) {
        Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("تنظيف الفئات المحددة الآن")
      }
    }

    // 2. Diagnostic Log Export
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.BugReport, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
            Text("سجل التشخيص القابل للتصدير", style = MaterialTheme.typography.titleMedium)
          }
          Text(
            text = "يصدر ملف .txt منقّحاً يحتوي على مواصفات الجهاز، البطارية، حالة التخزين، وآخر ${state.taskLogsCount} سجل مهام دون تضمين أي كلمات مرور.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
              onClick = onGenerateDiagnosticLog,
              enabled = !state.isBusy,
              modifier = Modifier.weight(1f).testTag("generate_diagnostic_log_btn"),
            ) {
              Icon(Icons.Default.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("إنشاء ومشاركة")
            }
            OutlinedButton(
              onClick = onSaveDiagnosticLogSaf,
              enabled = !state.isBusy,
              modifier = Modifier.weight(1f).testTag("save_diagnostic_saf_btn"),
            ) {
              Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("حفظ .txt (SAF)")
            }
          }

          state.lastDiagnosticExport?.let { diag ->
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(diag.file.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  LtrTechnicalText(text = Formatters.formatBytes(diag.sizeBytes), style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                  onClick = {
                    val shareIntent =
                      Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, diag.contentUri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                      }
                    context.startActivity(Intent.createChooser(shareIntent, "مشاركة سجل التشخيص"))
                  },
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

    // 3. Full Backup ZIP Export & Restore
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Backup, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
            Text("النسخ الاحتياطي الشامل والاستعادة (ZIP)", style = MaterialTheme.typography.titleMedium)
          }
          Text(
            text = "تصدير واستيراد حزمة ZIP كاملة تشمل المشاريع، القوالب الشخصية، وصفات الأتمتة، سكريبتات الملقّن والمشاهد، العلامات المرجعية، الاشتراكات، وإعدادات التطبيق.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
              onClick = onExportFullBackupSaf,
              enabled = !state.isBusy,
              modifier = Modifier.weight(1f).testTag("export_full_backup_zip_btn"),
            ) {
              Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("تصدير نسخة ZIP")
            }
            OutlinedButton(
              onClick = onImportFullBackupSaf,
              enabled = !state.isBusy,
              modifier = Modifier.weight(1f).testTag("import_full_backup_zip_btn"),
            ) {
              Icon(Icons.Default.RestorePage, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("استعادة من ZIP")
            }
          }
          state.lastBackupSummary?.let { sum ->
            Text(
              text = "آخر استعادة: ${sum.projectsRestored} مشاريع · ${sum.scriptsRestored} سكريبتات · ${sum.templatesRestored} قوالب · ${sum.recipesRestored} وصفات",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.tertiary,
            )
          }
        }
      }
    }
  }
}
