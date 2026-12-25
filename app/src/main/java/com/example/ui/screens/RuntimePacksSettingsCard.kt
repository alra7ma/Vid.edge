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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.util.Formatters
import com.example.runtime.RuntimePackId
import com.example.runtime.RuntimePackManager
import com.example.runtime.RuntimePackUiState
import com.example.ui.components.LtrTechnicalText
import kotlinx.coroutines.launch

@Composable
fun RuntimePacksSettingsCard(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val packStates by RuntimePackManager.packStates.collectAsStateWithLifecycle()
  var showManifestEditor by remember { mutableStateOf(false) }
  var manifestUrlDraft by remember { mutableStateOf(RuntimePackManager.getManifestUrl(context)) }
  var manifestSavedMsg by remember { mutableStateOf("") }

  LaunchedEffect(Unit) {
    RuntimePackManager.refreshStates(context)
  }

  val totalInstalled = packStates.values.sumOf { it.installedBytes }

  Card(
    modifier = modifier.fillMaxWidth().testTag("runtime_packs_card"),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Default.Extension, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Column {
            Text("حزم التشغيل عند الطلب", style = MaterialTheme.typography.titleMedium)
            Text(
              text =
                if (totalInstalled > 0L)
                  "المساحة المستخدمة: ${Formatters.formatBytes(totalInstalled)} · المعمارية: ${RuntimePackManager.primaryAbi()}"
                else
                  "لا يُنزَّل شيء تلقائياً عند التشغيل · المعمارية: ${RuntimePackManager.primaryAbi()}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        IconButton(
          onClick = { showManifestEditor = !showManifestEditor },
          modifier = Modifier.testTag("runtime_packs_source_toggle"),
        ) {
          Icon(Icons.Default.Settings, contentDescription = "مصدر الحزم")
        }
      }

      if (showManifestEditor) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text =
              if (manifestUrlDraft.isBlank()) "المصدر الحالي: خادم Maven Central الرسمي (مباشر وتلقائي دون إعداد)"
              else "مصدر مخصّص عبر HTTPS",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedTextField(
            value = manifestUrlDraft,
            onValueChange = { manifestUrlDraft = it },
            label = { Text("رابط قائمة مخصّص (اختياري HTTPS)") },
            placeholder = { Text("اتركه فارغاً لاستخدام Maven Central الرسمي") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("runtime_manifest_url_input"),
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
              onClick = {
                val ok = RuntimePackManager.setManifestUrl(context, manifestUrlDraft)
                manifestSavedMsg =
                  if (!ok) "يجب أن يبدأ الرابط بـ https:// أو يُترك فارغاً"
                  else if (manifestUrlDraft.isBlank()) "تم تفعيل المصدر الرسمي الافتراضي"
                  else "تم حفظ الرابط الآمن"
              },
              modifier = Modifier.testTag("runtime_manifest_save_btn"),
            ) {
              Text("حفظ المصدر")
            }
            TextButton(
              onClick = {
                manifestUrlDraft = ""
                RuntimePackManager.setManifestUrl(context, "")
                manifestSavedMsg = "تمت استعادة Maven Central الرسمي"
              },
              modifier = Modifier.testTag("runtime_manifest_reset_btn"),
            ) {
              Text("الافتراضي")
            }
          }
          if (manifestSavedMsg.isNotBlank()) {
            Text(
              text = manifestSavedMsg,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }

      RuntimePackId.entries.forEach { id ->
        val state = packStates[id] ?: RuntimePackUiState(id = id)
        RuntimePackItemRow(
          state = state,
          onDownload = { scope.launch { RuntimePackManager.downloadPack(context, id) } },
          onCancel = { RuntimePackManager.cancelDownload(id) },
          onDelete = { scope.launch { RuntimePackManager.deletePack(context, id) } },
        )
      }

      Text(
        text = "ميزة التعرف على الوجه والنصوص تستخدم Google Play Services تلقائياً عند الحاجة دون تضخيم التطبيق.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun RuntimePackItemRow(
  state: RuntimePackUiState,
  onDownload: () -> Unit,
  onCancel: () -> Unit,
  onDelete: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state.isInstalled) {
              Icon(
                Icons.Default.CheckCircle,
                contentDescription = "مثبّتة",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
              )
            }
            Text(state.id.titleAr, style = MaterialTheme.typography.titleSmall)
          }
          Spacer(Modifier.height(2.dp))
          Text(
            text = state.id.descriptionAr,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.width(8.dp))
        LtrTechnicalText(
          text =
            if (state.isInstalled && state.installedBytes > 0L) Formatters.formatBytes(state.installedBytes)
            else state.id.approxSizeLabel,
          useMonospace = true,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
      }

      if (state.isDownloading) {
        LinearProgressIndicator(
          progress = { state.progressFraction },
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text =
              if (state.totalBytes > 0L)
                "${state.statusMessageAr} (${Formatters.formatBytes(state.downloadedBytes)} / ${Formatters.formatBytes(state.totalBytes)})"
              else state.statusMessageAr,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
          )
          TextButton(
            onClick = onCancel,
            modifier = Modifier.testTag("pack_cancel_${state.id.storageKey}"),
          ) {
            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("إلغاء")
          }
        }
      } else {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (state.isInstalled) {
            OutlinedButton(
              onClick = onDelete,
              modifier = Modifier.testTag("pack_delete_${state.id.storageKey}"),
            ) {
              Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("حذف لتوفير المساحة")
            }
          } else {
            Button(
              onClick = onDownload,
              modifier = Modifier.testTag("pack_download_${state.id.storageKey}"),
            ) {
              Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("تنزيل عند الحاجة")
            }
          }
        }
      }

      if (state.errorMessageAr.isNotBlank()) {
        Text(
          text = state.errorMessageAr,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      } else if (!state.isDownloading && state.statusMessageAr.isNotBlank()) {
        Text(
          text = state.statusMessageAr,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }
  }
}
