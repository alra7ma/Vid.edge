package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.db.entity.ProjectEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge

@Composable
internal fun StudioHeroBanner(
  saveFolderName: String,
  onPickVideos: () -> Unit,
  onCreateDraft: () -> Unit,
  onOpenSaveFolderSettings: () -> Unit,
) {
  Card(
    shape = MaterialTheme.shapes.extraLarge,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Box(modifier = Modifier.fillMaxWidth().heightIn(min = 224.dp)) {
      Image(
        painter = painterResource(id = R.drawable.img_studio_hero_1796939431461),
        contentDescription = "خلفية استوديو فيديوهاتك edge",
        contentScale = ContentScale.Crop,
        modifier = Modifier.matchParentSize(),
      )
      Box(
        modifier =
          Modifier.matchParentSize()
            .background(
              Brush.verticalGradient(
                colors = listOf(Color(0x9E090D16), Color(0xD6090D16), Color(0xF7090D16))
              )
            )
            .background(
              Brush.horizontalGradient(
                colors = listOf(Color(0x2EE5B95C), Color.Transparent, Color(0x2438BDF8))
              )
            )
      )
      Column(
        modifier = Modifier.fillMaxWidth().heightIn(min = 224.dp).padding(18.dp),
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TechnicalBadge(
            text = "VIDEHATAK EDGE STUDIO",
            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f, fill = false),
          )
          Surface(
            color = Color(0x33FFFFFF),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpenSaveFolderSettings),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              Icon(
                imageVector = Icons.Default.FolderOpen,
                contentDescription = "مجلد الحفظ",
                tint = Color(0xFFE5B95C),
                modifier = Modifier.size(14.dp),
              )
              Text(
                text = "الحفظ: $saveFolderName",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = "استوديو فيديوهاتك edge",
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White,
          )
          Text(
            text = "مونتاج، تحميل متقدم، هندسة صوتية، وفحص جودة — بمخرجات منظمة وأداء محلي فائق.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFFCBD5E1),
            maxLines = 2,
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = onPickVideos,
            modifier = Modifier.weight(1f).testTag("hero_import_video_button"),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
          ) {
            Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("استيراد فيديوهات", maxLines = 1)
          }
          OutlinedButton(
            onClick = onCreateDraft,
            modifier = Modifier.weight(1f).testTag("hero_new_project_button"),
            border = BorderStroke(1.dp, Color(0x66E5B95C)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFE4A3)),
          ) {
            Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("مشروع جديد", maxLines = 1)
          }
        }
      }
    }
  }
}

@Composable
internal fun QuickStudioActionTile(
  title: String,
  subtitle: String,
  icon: ImageVector,
  accent: Color,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  Card(
    modifier = modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.24f)),
    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    shape = MaterialTheme.shapes.medium,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 13.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(
        color = accent.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.3f)),
        shape = RoundedCornerShape(12.dp),
      ) {
        Icon(
          imageVector = icon,
          contentDescription = title,
          tint = accent,
          modifier = Modifier.padding(9.dp).size(22.dp),
        )
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
internal fun QuickResumeProjectBanner(
  project: ProjectEntity,
  onResume: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onResume),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
    shape = MaterialTheme.shapes.medium,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Surface(
        color = MaterialTheme.colorScheme.primary,
        shape = RoundedCornerShape(10.dp),
      ) {
        Icon(
          imageVector = Icons.Default.PlayArrow,
          contentDescription = "استئناف المشروع",
          tint = MaterialTheme.colorScheme.onPrimary,
          modifier = Modifier.padding(8.dp).size(20.dp),
        )
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = "استئناف آخر مشروع: ${project.title}",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        LtrTechnicalText(
          text = "${project.targetResolution} · ${project.aspectRatio}",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      TechnicalBadge(
        text = "متابعة",
        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
        contentColor = MaterialTheme.colorScheme.primary,
      )
    }
  }
}

@Composable
internal fun StudioSummaryPill(
  label: String,
  count: Int,
  icon: ImageVector,
  accent: Color,
  testTag: String,
  onClick: () -> Unit,
) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).testTag(testTag),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = accent,
        modifier = Modifier.size(16.dp),
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
      )
      LtrTechnicalText(
        text = count.toString(),
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        color = accent,
        useMonospace = true,
      )
    }
  }
}

@Composable
internal fun ProjectDraftCard(
  project: ProjectEntity,
  onOpen: () -> Unit,
  onDelete: () -> Unit,
) {
  Card(
    modifier = Modifier.clickable(onClick = onOpen),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = project.title,
          style = MaterialTheme.typography.titleMedium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          TechnicalBadge(text = project.targetResolution)
          TechnicalBadge(text = project.aspectRatio)
          TechnicalBadge(
            text = "مسودة",
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          )
        }
      }
      IconButton(onClick = onDelete) {
        Icon(
          imageVector = Icons.Default.DeleteOutline,
          contentDescription = "حذف المسودة",
          tint = MaterialTheme.colorScheme.error,
        )
      }
    }
  }
}

@Composable
internal fun TaskLogRow(task: TaskLogEntity) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(text = task.title, style = MaterialTheme.typography.titleSmall)
        Text(
          text = task.details,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (task.bytesProcessed > 0L) {
        LtrTechnicalText(
          text = Formatters.formatBytes(task.bytesProcessed),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.secondary,
          useMonospace = true,
        )
      }
    }
  }
}

@Composable
internal fun CreateDraftProjectDialog(
  onDismiss: () -> Unit,
  onConfirm: (title: String, res: String, ratio: String) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var selectedRes by remember { mutableStateOf("1080p") }
  var selectedRatio by remember { mutableStateOf("16:9") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("إنشاء مسودة مشروع فيديو") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("اسم المشروع") },
          placeholder = { Text("مثال: ريلز مراجعة المنتج") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("project_title_input"),
        )
        Text("الدقة المستهدفة", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf("4K", "1080p", "720p").forEach { res ->
            FilterChip(
              selected = selectedRes == res,
              onClick = { selectedRes = res },
              label = { LtrTechnicalText(res) },
            )
          }
        }
        Text("الأبعاد", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf("16:9", "9:16", "1:1").forEach { ratio ->
            FilterChip(
              selected = selectedRatio == ratio,
              onClick = { selectedRatio = ratio },
              label = { LtrTechnicalText(ratio) },
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(title, selectedRes, selectedRatio) },
        modifier = Modifier.testTag("confirm_create_project_button"),
      ) {
        Text("حفظ المسودة")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("إلغاء") }
    },
  )
}
