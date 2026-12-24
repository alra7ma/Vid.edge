package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.analyzer.PerceptualHashCalculator
import com.example.domain.model.MediaAsset
import com.example.domain.model.SmartAlbumSummary
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge

@Composable
internal fun SmartAlbumChipCard(
  album: SmartAlbumSummary,
  isSelected: Boolean,
  onClick: () -> Unit,
) {
  Card(
    modifier = Modifier.width(148.dp).clickable(onClick = onClick),
    colors =
      CardDefaults.cardColors(
        containerColor =
          if (isSelected) MaterialTheme.colorScheme.primaryContainer
          else MaterialTheme.colorScheme.surfaceContainer
      ),
    border =
      BorderStroke(
        width = if (isSelected) 1.5.dp else 1.dp,
        color =
          if (isSelected) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
      ),
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = album.type.titleAr,
          style = MaterialTheme.typography.labelLarge,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        LtrTechnicalText(
          text = album.count.toString(),
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.primary,
        )
      }
      LtrTechnicalText(
        text = Formatters.formatBytes(album.totalBytes),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MediaAssetCard(
  asset: MediaAsset,
  onPlay: () -> Unit,
  onEdit: () -> Unit,
  onInspect: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenTagDialog: () -> Unit,
  onRequestDelete: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth().clickable(onClick = onPlay),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.clickable(onClick = onPlay),
          ) {
            Icon(
              imageVector = Icons.Default.PlayArrow,
              contentDescription = "تشغيل ${asset.displayName}",
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(10.dp).size(24.dp),
            )
          }
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = asset.displayName,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                imageVector = Icons.Default.FolderOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp),
              )
              Text(
                text = asset.folderName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
        Row {
          IconButton(onClick = onEdit) {
            Icon(
              imageVector = Icons.Default.MovieCreation,
              contentDescription = "فتح في المحرر",
              tint = MaterialTheme.colorScheme.primary,
            )
          }
          IconButton(onClick = onInspect) {
            Icon(
              imageVector = Icons.Default.Info,
              contentDescription = "البصمة والتفاصيل",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(onClick = onToggleFavorite) {
            Icon(
              imageVector =
                if (asset.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
              contentDescription = "مفضلة",
              tint =
                if (asset.isFavorite) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(onClick = onOpenTagDialog) {
            Icon(
              imageVector = Icons.Default.Label,
              contentDescription = "الوسوم",
              tint = MaterialTheme.colorScheme.secondary,
            )
          }
          IconButton(onClick = onRequestDelete) {
            Icon(
              imageVector = Icons.Default.DeleteOutline,
              contentDescription = "حذف",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        TechnicalBadge(
          text = asset.formatLabel,
          containerColor = MaterialTheme.colorScheme.secondaryContainer,
          contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        TechnicalBadge(text = asset.resolutionLabel)
        TechnicalBadge(text = Formatters.formatFps(asset.frameRate))
        TechnicalBadge(text = Formatters.formatDuration(asset.durationMs))
        TechnicalBadge(
          text = Formatters.formatBytes(asset.sizeBytes),
          containerColor = MaterialTheme.colorScheme.primaryContainer,
          contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        if (asset.isPortrait) {
          TechnicalBadge(text = "9:16 طولي")
        }
      }

      if (asset.tags.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          asset.tags.forEach { tag ->
            Surface(
              color = MaterialTheme.colorScheme.tertiaryContainer,
              shape = RoundedCornerShape(8.dp),
            ) {
              Text(
                text = "#$tag",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun AssetMetadataDialog(
  asset: MediaAsset,
  onPlay: () -> Unit,
  onEdit: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("بطاقة البصمة والبيانات التقنية") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(asset.displayName, style = MaterialTheme.typography.titleSmall)
        MetadataPairRow("الأبعاد", Formatters.formatResolution(asset.width, asset.height))
        MetadataPairRow("الحجم", Formatters.formatBytes(asset.sizeBytes))
        MetadataPairRow("المدة", Formatters.formatDuration(asset.durationMs))
        MetadataPairRow("معدل البت", Formatters.formatBitrate(asset.bitrateBps))
        MetadataPairRow("الإطارات", Formatters.formatFps(asset.frameRate))
        MetadataPairRow(
          "SHA-256",
          if (asset.sha256Hash.isNotEmpty()) asset.sha256Hash.take(24) + "..." else "غير محسوب",
        )
        MetadataPairRow(
          "dHash إطارات",
          if (asset.dHashes.isNotEmpty())
            PerceptualHashCalculator.encodeHashesCsv(asset.dHashes)
          else "غير محسوب",
        )
      }
    },
    confirmButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onEdit) { Text("للمحرر") }
        Button(onClick = onPlay) { Text("تشغيل") }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("إغلاق") }
    },
  )
}

@Composable
private fun MetadataPairRow(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    LtrTechnicalText(text = value, useMonospace = true, style = MaterialTheme.typography.labelSmall)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssetTagEditorDialog(
  asset: MediaAsset,
  onAddTag: (String) -> Unit,
  onRemoveTag: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  var newTag by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("وسوم الفيديو") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = newTag,
          onValueChange = { newTag = it },
          label = { Text("أضف وسماً جديداً") },
          placeholder = { Text("مثال: مونتاج، واتساب، مهم") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        if (asset.tags.isNotEmpty()) {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            asset.tags.forEach { tag ->
              FilterChip(
                selected = true,
                onClick = { onRemoveTag(tag) },
                label = { Text("#$tag ×") },
              )
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (newTag.isNotBlank()) {
            onAddTag(newTag)
            newTag = ""
          }
          onDismiss()
        }
      ) {
        Text("حفظ")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("إغلاق") }
    },
  )
}
