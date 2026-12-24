package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.db.entity.PersonalTemplateEntity
import com.example.domain.util.Formatters
import com.example.editor.RenderEstimate
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.VideoEditorUiState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TemplatesAndExportSheet(
  state: VideoEditorUiState,
  onUpdateOutput: (targetFps: Int?, targetHeight: Int?, hdrToSdr: Boolean?, useProxy: Boolean?, export4K: Boolean?, lossless: Boolean?, title: String?) -> Unit,
  onSaveTemplate: (name: String, category: String) -> Unit,
  onApplyTemplate: (PersonalTemplateEntity) -> Unit,
  onDeleteTemplate: (Long) -> Unit,
  onExportBundleZip: () -> Unit,
  onImportBundleZip: () -> Unit,
  onStartExport: () -> Unit,
  onPlayExportedVideo: (String, String) -> Unit,
  onDismiss: () -> Unit,
) {
  var titleInput by remember(state.project.title) { mutableStateOf(state.project.title) }
  var templateName by remember { mutableStateOf("") }

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("التصدير، البروكسي 4K، القوالب، والحزم المحمولة", style = MaterialTheme.typography.headlineSmall)

      OutlinedTextField(
        value = titleInput,
        onValueChange = {
          titleInput = it
          onUpdateOutput(null, null, null, null, null, null, it)
        },
        label = { Text("اسم المشروع (يحفظ تلقائياً في Room)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )

      Text("معدل الإطارات (FPS)", style = MaterialTheme.typography.titleSmall)
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(24, 30, 60).forEach { fps ->
          FilterChip(
            selected = state.project.targetFps == fps,
            onClick = { onUpdateOutput(fps, null, null, null, null, null, null) },
            label = { LtrTechnicalText("$fps FPS") },
          )
        }
      }

      Text("جودة التصدير المستهدفة", style = MaterialTheme.typography.titleSmall)
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(720 to "720p", 1080 to "1080p FHD", 2160 to "4K UHD").forEach { (h, label) ->
          FilterChip(
            selected = state.project.targetHeightPx == h,
            onClick = { onUpdateOutput(null, h, null, null, null, null, null) },
            label = { LtrTechnicalText(label) },
          )
        }
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
          Text("معاينة بروكسي 720p السلس", style = MaterialTheme.typography.titleSmall)
          Text("تحرير سلس لمقاطع 4K ثم التصدير بالأصلية", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = state.project.useProxyPreview, onCheckedChange = { onUpdateOutput(null, null, null, it, null, null, null) })
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("التصدير بالجودة الأصلية 4K عند الإتاحة", style = MaterialTheme.typography.titleSmall)
        Switch(checked = state.project.exportOriginal4K, onCheckedChange = { onUpdateOutput(null, null, null, null, it, null, null) })
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("تصحيح ألوان HDR إلى SDR تلقائياً", style = MaterialTheme.typography.titleSmall)
        Switch(checked = state.project.hdrToSdr, onCheckedChange = { onUpdateOutput(null, null, it, null, null, null, null) })
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
          Text("وضع القص السريع بدون إعادة ترميز", style = MaterialTheme.typography.titleSmall)
          Text("نسخ عينات MediaMuxer مباشرة عند عدم وجود مؤثرات بصرية", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = state.project.losslessFastTrim, onCheckedChange = { onUpdateOutput(null, null, null, null, null, it, null) })
      }

      val est: RenderEstimate = state.renderEstimate
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
      ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("مُقدّر التصدير المباشر (Render Estimator)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
          Text(est.modeLabelAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TechnicalBadge(text = "المدة: ${Formatters.formatDuration(est.estimatedDurationMs)}")
            TechnicalBadge(text = "الحجم المتوقع: ${Formatters.formatBytes(est.estimatedSizeBytes)}")
            TechnicalBadge(text = "~${est.estimatedRenderSeconds} ث")
          }
        }
      }

      if (state.isExporting) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          LinearProgressIndicator(progress = { state.exportProgress / 100f }, modifier = Modifier.fillMaxWidth())
          Text("${state.exportStageLabel} (${state.exportProgress}%)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
      }

      state.lastExportResult?.let { exported ->
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("تم التصدير: ${exported.displayName}", style = MaterialTheme.typography.titleSmall)
              Text(Formatters.formatBytes(exported.sizeBytes), style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { onPlayExportedVideo(exported.outputUriString, exported.displayName) }) {
              Text("تشغيل")
            }
          }
        }
      }

      Button(
        onClick = onStartExport,
        enabled = !state.isExporting,
        modifier = Modifier.fillMaxWidth().testTag("editor_confirm_export_btn"),
      ) {
        Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (state.isExporting) "جارٍ التصدير..." else "تصدير الفيديو النهائي")
      }

      HorizontalDivider()

      Text("القوالب الشخصية المحفوظة", style = MaterialTheme.typography.titleSmall)
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
          value = templateName,
          onValueChange = { templateName = it },
          label = { Text("اسم القالب") },
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
        Button(
          onClick = {
            onSaveTemplate(templateName, "مونتاج سريع")
            templateName = ""
          }
        ) {
          Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(4.dp))
          Text("حفظ")
        }
      }
      state.personalTemplates.forEach { tpl ->
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
          modifier = Modifier.fillMaxWidth().clickable { onApplyTemplate(tpl) },
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(tpl.name, style = MaterialTheme.typography.titleSmall)
              Text("${tpl.targetResolution} · ${tpl.targetFps}fps · استخدام ${tpl.usageCount}", style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { onDeleteTemplate(tpl.id) }) {
              Icon(Icons.Default.DeleteOutline, contentDescription = "حذف القالب", tint = MaterialTheme.colorScheme.error)
            }
          }
        }
      }

      HorizontalDivider()

      Text("حزمة المشروع المحمولة (.videhatak.zip)", style = MaterialTheme.typography.titleSmall)
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onExportBundleZip, modifier = Modifier.weight(1f)) {
          Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("تصدير حزمة .zip", maxLines = 1)
        }
        OutlinedButton(onClick = onImportBundleZip, modifier = Modifier.weight(1f)) {
          Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("استيراد حزمة", maxLines = 1)
        }
      }
      Spacer(Modifier.height(14.dp))
    }
  }
}
