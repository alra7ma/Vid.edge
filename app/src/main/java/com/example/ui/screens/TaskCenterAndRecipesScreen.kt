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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.automation.PipelineStepType
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.SectionHeader
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.ConnectivityAndTasksUiState

@Composable
fun TaskCenterAndRecipesScreen(
  state: ConnectivityAndTasksUiState,
  initialTab: Int,
  onRunRecipe: (com.example.data.local.db.entity.AutomationRecipeEntity) -> Unit,
  onCreateRecipe: (name: String, stepIds: List<String>) -> Unit,
  onDeleteRecipe: (Long) -> Unit,
  onClearTasks: () -> Unit,
  onRemoveDownload: (Long) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var selectedTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
  var showCreateRecipeDialog by remember { mutableStateOf(false) }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 720.dp),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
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
            title = "مركز المهام والأتمتة السريعة",
            subtitle = "إدارة العمليات الموحدة، وصفات Pipelines بضغطة واحدة، وطابور التنزيل",
            modifier = Modifier.weight(1f),
          )
        }
      }

      item {
        val tabs = listOf("سجل المهام", "وصفات الأتمتة", "طابور التنزيل")
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          tabs.forEachIndexed { index, label ->
            SegmentedButton(
              selected = selectedTab == index,
              onClick = { selectedTab = index },
              shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
            ) {
              Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
          }
        }
      }

      when (selectedTab) {
        0 -> {
          item {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("العمليات المسجلة (${state.taskLogs.size})", style = MaterialTheme.typography.titleMedium)
              if (state.taskLogs.isNotEmpty()) {
                TextButton(onClick = onClearTasks) {
                  Icon(Icons.Default.ClearAll, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("مسح السجل")
                }
              }
            }
          }
          if (state.taskLogs.isEmpty()) {
            item {
              Card(
                colors =
                  CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              ) {
                Text(
                  text = "لا توجد مهام مسجلة حالياً. أي عملية قص، بث، فحص، أو وصفة أتمتة ستظهر هنا.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(18.dp),
                )
              }
            }
          } else {
            items(state.taskLogs, key = { it.id }) { log ->
              Card(
                colors =
                  CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(12.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                      TechnicalBadge(text = log.taskType)
                      Text(
                        log.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                    Text(
                      log.details,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 2,
                    )
                  }
                  TechnicalBadge(
                    text = log.status,
                    containerColor =
                      if (log.status == "SUCCESS") MaterialTheme.colorScheme.tertiaryContainer
                      else MaterialTheme.colorScheme.secondaryContainer,
                    contentColor =
                      if (log.status == "SUCCESS") MaterialTheme.colorScheme.onTertiaryContainer
                      else MaterialTheme.colorScheme.onSecondaryContainer,
                  )
                }
              }
            }
          }
        }

        1 -> {
          item {
            Button(
              onClick = { showCreateRecipeDialog = true },
              modifier = Modifier.fillMaxWidth().testTag("create_recipe_btn"),
            ) {
              Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("إنشاء وصفة أتمتة (Pipeline) جديدة")
            }
          }

          if (state.isRunningPipeline) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
          }

          items(state.recipes, key = { it.id }) { recipe ->
            val stepLabels =
              recipe.actionsJson
                .split(",")
                .mapNotNull { id -> PipelineStepType.entries.firstOrNull { it.id == id.trim() }?.labelAr }

            Card(
              colors =
                CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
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
                  Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                      recipe.name,
                      style = MaterialTheme.typography.titleMedium,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  IconButton(onClick = { onDeleteRecipe(recipe.id) }) {
                    Icon(
                      Icons.Default.DeleteOutline,
                      contentDescription = "حذف الوصفة",
                      tint = MaterialTheme.colorScheme.error,
                    )
                  }
                }
                stepLabels.forEachIndexed { idx, stepName ->
                  Text(
                    text = "${Formatters.wrapLtr("${idx + 1}.")} $stepName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Button(
                  onClick = { onRunRecipe(recipe) },
                  enabled = !state.isRunningPipeline,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("تشغيل الآن بضغطة واحدة")
                }
              }
            }
          }
        }

        2 -> {
          if (state.downloadQueue.isEmpty()) {
            item {
              Card(
                colors =
                  CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              ) {
                Text(
                  text = "طابور التنزيل فارغ. يمكنك إرسال روابط من متصفح الكمبيوتر عبر بوابة Wi-Fi أو إضافتها يدوياً.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(18.dp),
                )
              }
            }
          } else {
            items(state.downloadQueue, key = { it.id }) { dl ->
              Card(
                colors =
                  CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(12.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(dl.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    LtrTechnicalText(
                      text = "${dl.qualityLabel} · ${dl.sourceUrl}",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    TechnicalBadge(text = dl.status)
                    IconButton(onClick = { onRemoveDownload(dl.id) }) {
                      Icon(Icons.Default.DeleteOutline, contentDescription = "حذف", tint = MaterialTheme.colorScheme.error)
                    }
                  }
                }
              }
            }
          }
        }
      }

      item { Spacer(Modifier.height(16.dp)) }
    }
  }

  if (showCreateRecipeDialog) {
    CreatePipelineDialog(
      onDismiss = { showCreateRecipeDialog = false },
      onConfirm = { name, steps ->
        onCreateRecipe(name, steps)
        showCreateRecipeDialog = false
      },
    )
  }
}

@Composable
private fun CreatePipelineDialog(
  onDismiss: () -> Unit,
  onConfirm: (String, List<String>) -> Unit,
) {
  var name by remember { mutableStateOf("") }
  val selectedSteps = remember { mutableStateListOf(PipelineStepType.AUDIT_DUPLICATES.id) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("إنشاء وصفة أتمتة سريعة") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("اسم الوصفة") },
          placeholder = { Text("مثال: صيانة الفيديوهات الأسبوعية") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text("اختر خطوات التنفيذ:", style = MaterialTheme.typography.labelLarge)
        PipelineStepType.entries.forEach { step ->
          val checked = step.id in selectedSteps
          Row(
            modifier =
              Modifier.fillMaxWidth().clickable {
                if (checked) selectedSteps.remove(step.id) else selectedSteps.add(step.id)
              },
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Checkbox(
              checked = checked,
              onCheckedChange = { isChecked ->
                if (isChecked) {
                  if (step.id !in selectedSteps) selectedSteps.add(step.id)
                } else {
                  selectedSteps.remove(step.id)
                }
              },
            )
            Text(step.labelAr, style = MaterialTheme.typography.bodyMedium)
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name.ifBlank { "وصفة مخصصة" }, selectedSteps.toList()) },
        enabled = selectedSteps.isNotEmpty(),
      ) {
        Text("حفظ الوصفة")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("إلغاء") }
    },
  )
}
