package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.DuplicateMatchKind
import com.example.domain.model.MediaAsset
import com.example.domain.model.StorageBreakdownItem
import com.example.domain.util.Formatters
import com.example.ui.components.EmptyMediaStateCard
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.LuxuryKpiCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.MediaInspectorUiState

@Composable
fun InspectorHubScreen(
  state: MediaInspectorUiState,
  initialTab: Int,
  onPickVideos: () -> Unit,
  onPickSafFolder: () -> Unit,
  onLargeThresholdChange: (Int) -> Unit,
  onDeleteAsset: (MediaAsset, Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  var selectedTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
  var deleteTarget by remember { mutableStateOf<MediaAsset?>(null) }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 720.dp),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        SectionHeader(
          title = "مركز الفحص والتخزين الذكي",
          subtitle = "كشف التكرار البصري، الملفات الضخمة، وتحليل البيانات والمساحة",
        )
      }

      item {
        val tabs = listOf("مكتشف التكرار", "الملفات الضخمة", "لوحة التخزين")
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          tabs.forEachIndexed { index, title ->
            SegmentedButton(
              selected = selectedTab == index,
              onClick = { selectedTab = index },
              shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
              modifier = Modifier.testTag("inspector_tab_$index"),
            ) {
              Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
          }
        }
      }

      when (selectedTab) {
        0 -> {
          item {
            DuplicateSummaryBanner(
              groupCount = state.duplicateGroups.size,
              reclaimableBytes = state.storageStats.reclaimableDuplicateBytes,
              hammingThreshold = state.settings.dHashHammingThreshold,
            )
          }

          if (state.allMedia.isEmpty()) {
            item {
              EmptyMediaStateCard(
                title = "لا توجد فيديوهات مفهرسة للفحص",
                description =
                  "أضف مجلدات عبر SAF (مثل WhatsApp Video و DCIM) أو اختر مقاطع فيديو لاكتشاف التكرار البصري حتى بعد إعادة الضغط.",
                onPickVideos = onPickVideos,
                onConnectFolder = onPickSafFolder,
              )
            }
          } else if (state.duplicateGroups.isEmpty()) {
            item {
              Card(
                colors =
                  CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(18.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "سليم",
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(32.dp),
                  )
                  Column {
                    Text("مكتبتك خالية من التكرار!", style = MaterialTheme.typography.titleMedium)
                    Text(
                      text =
                        "تم فحص ${state.allMedia.size} مقطع باستخدام SHA-256 وبصمة dHash البصرية دون أي نسخ مكررة.",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          } else {
            items(state.duplicateGroups, key = { it.groupId }) { group ->
              DuplicateGroupCard(
                group = group,
                onDeleteCopy = { asset -> deleteTarget = asset },
              )
            }
          }
        }

        1 -> {
          item {
            Card(
              colors =
                CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            ) {
              Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Text(
                  text = "حد الملف الضخم الحالي: ${Formatters.wrapLtr("${state.settings.largeFileThresholdMb} MB")}",
                  style = MaterialTheme.typography.titleSmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  listOf(50, 100, 250, 500).forEach { mb ->
                    FilterChip(
                      selected = state.settings.largeFileThresholdMb == mb,
                      onClick = { onLargeThresholdChange(mb) },
                      label = { LtrTechnicalText("${mb}MB") },
                    )
                  }
                }
              }
            }
          }

          if (state.largeFiles.isEmpty()) {
            item {
              Card(
                colors =
                  CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              ) {
                Column(
                  modifier = Modifier.fillMaxWidth().padding(18.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Text("لا توجد ملفات تتجاوز الحد المحدد", style = MaterialTheme.typography.titleMedium)
                  Text(
                    text = "يمكنك خفض الحد إلى 50MB أو فحص مجلدات جديدة لاكتشاف الفيديوهات كبيرة الحجم.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          } else {
            val maxBytes = state.largeFiles.maxOf { it.sizeBytes }.coerceAtLeast(1L)
            items(state.largeFiles, key = { it.id }) { asset ->
              LargeFileRowCard(
                asset = asset,
                ratioToMax = (asset.sizeBytes.toFloat() / maxBytes.toFloat()).coerceIn(0.05f, 1f),
                onDelete = { deleteTarget = asset },
              )
            }
          }
        }

        2 -> {
          item {
            StorageDashboardContent(state = state)
          }
        }
      }

      item { Spacer(Modifier.height(16.dp)) }
    }
  }

  deleteTarget?.let { asset ->
    AlertDialog(
      onDismissRequest = { deleteTarget = null },
      title = { Text("تأكيد تنظيف النسخة") },
      text = {
        Text(
          "سيتم توفير ${Formatters.formatBytes(asset.sizeBytes)} عند حذف «${asset.displayName}»."
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onDeleteAsset(asset, true)
            deleteTarget = null
          }
        ) {
          Text("حذف من التخزين")
        }
      },
      dismissButton = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          TextButton(
            onClick = {
              onDeleteAsset(asset, false)
              deleteTarget = null
            }
          ) {
            Text("إزالة من الفهرس")
          }
          TextButton(onClick = { deleteTarget = null }) { Text("إلغاء") }
        }
      },
    )
  }
}

@Composable
private fun DuplicateSummaryBanner(
  groupCount: Int,
  reclaimableBytes: Long,
  hammingThreshold: Int,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("محرك Perceptual dHash + SHA-256", style = MaterialTheme.typography.titleMedium)
        TechnicalBadge(
          text = "Hamming ≤ $hammingThreshold bits",
          containerColor = MaterialTheme.colorScheme.secondaryContainer,
          contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
      }
      Text(
        text = "يكتشف المقاطع المكررة حتى بعد إعادة ضغطها وإرسالها عبر واتساب أو تغيير دقتها، مع اقتراح إبقاء النسخة الأعلى جودة.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        LuxuryKpiCard(
          title = "مجموعات التكرار",
          value = groupCount.toString(),
          icon = Icons.Default.ContentCopy,
          accentColor = MaterialTheme.colorScheme.error,
          modifier = Modifier.weight(1f),
        )
        LuxuryKpiCard(
          title = "مساحة قابلة للاسترداد",
          value = Formatters.formatBytes(reclaimableBytes),
          icon = Icons.Default.Storage,
          accentColor = MaterialTheme.colorScheme.tertiary,
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}

@Composable
private fun DuplicateGroupCard(
  group: DuplicateGroup,
  onDeleteCopy: (MediaAsset) -> Unit,
) {
  Card(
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
        TechnicalBadge(
          text = group.matchKind.labelAr,
          containerColor =
            if (group.matchKind == DuplicateMatchKind.EXACT_SHA256)
              MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.primaryContainer,
          contentColor =
            if (group.matchKind == DuplicateMatchKind.EXACT_SHA256)
              MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onPrimaryContainer,
        )
        LtrTechnicalText(
          text = "تطابق ${group.similarityPercent}% · توفير ${Formatters.formatBytes(group.reclaimableBytes)}",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.tertiary,
        )
      }

      group.items.forEachIndexed { index, asset ->
        val isMaster = index == 0
        Surface(
          color =
            if (isMaster) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.surfaceContainerLow,
          shape = RoundedCornerShape(12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Text(
                  text = asset.displayName,
                  style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f, fill = false),
                )
                if (isMaster) {
                  TechnicalBadge(
                    text = "الأصل الأفضل",
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                  )
                }
              }
              LtrTechnicalText(
                text =
                  "${asset.resolutionLabel} · ${Formatters.formatBytes(asset.sizeBytes)} · ${asset.folderName}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            if (!isMaster) {
              IconButton(onClick = { onDeleteCopy(asset) }) {
                Icon(
                  imageVector = Icons.Default.DeleteOutline,
                  contentDescription = "حذف النسخة المكررة",
                  tint = MaterialTheme.colorScheme.error,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun LargeFileRowCard(
  asset: MediaAsset,
  ratioToMax: Float,
  onDelete: () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = asset.displayName,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          LtrTechnicalText(
            text =
              "${asset.resolutionLabel} · ${Formatters.formatDuration(asset.durationMs)} · ${asset.folderName}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          LtrTechnicalText(
            text = Formatters.formatBytes(asset.sizeBytes),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.primary,
          )
          IconButton(onClick = onDelete) {
            Icon(
              imageVector = Icons.Default.DeleteOutline,
              contentDescription = "حذف الملف الضخم",
              tint = MaterialTheme.colorScheme.error,
            )
          }
        }
      }
      LinearProgressIndicator(
        progress = { ratioToMax },
        modifier = Modifier.fillMaxWidth().height(6.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
      )
    }
  }
}

@Composable
private fun StorageDashboardContent(state: MediaInspectorUiState) {
  val stats = state.storageStats
  val deviceUsedFraction =
    if (stats.deviceTotalBytes > 0L) {
      ((stats.deviceTotalBytes - stats.deviceFreeBytes).toFloat() /
          stats.deviceTotalBytes.toFloat())
        .coerceIn(0f, 1f)
    } else 0f

  val primaryColor = MaterialTheme.colorScheme.primary
  val secondaryColor = MaterialTheme.colorScheme.secondary
  val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh

  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(modifier = Modifier.size(104.dp), contentAlignment = Alignment.Center) {
          Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = Stroke(width = 12.dp.toPx(), cap = StrokeCap.Round)
            drawArc(
              color = trackColor,
              startAngle = 0f,
              sweepAngle = 360f,
              useCenter = false,
              style = stroke,
            )
            drawArc(
              color = secondaryColor,
              startAngle = -90f,
              sweepAngle = deviceUsedFraction * 360f,
              useCenter = false,
              style = stroke,
            )
            val videoFraction =
              if (stats.deviceTotalBytes > 0L)
                (stats.totalVideoBytes.toFloat() / stats.deviceTotalBytes.toFloat()).coerceIn(0f, 1f)
              else 0f
            drawArc(
              color = primaryColor,
              startAngle = -90f,
              sweepAngle = (videoFraction * 360f).coerceAtLeast(if (stats.totalVideos > 0) 8f else 0f),
              useCenter = false,
              style = stroke,
            )
          }
          LtrTechnicalText(
            text = Formatters.formatPercent((deviceUsedFraction * 100).toInt()),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("مساحة الجهاز والمكتبة", style = MaterialTheme.typography.titleMedium)
          Text(
            text =
              "المتاح على الجهاز: ${Formatters.formatBytes(stats.deviceFreeBytes)} من ${Formatters.formatBytes(stats.deviceTotalBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "حجم الفيديوهات المفهرسة: ${Formatters.formatBytes(stats.totalVideoBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
          )
          Text(
            text = "مساحة قابلة للتوفير من التكرار: ${Formatters.formatBytes(stats.reclaimableDuplicateBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary,
          )
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      LuxuryKpiCard(
        title = "استهلاك الملفات الضخمة",
        value = Formatters.formatBytes(stats.largeFilesBytes),
        icon = Icons.Default.Analytics,
        accentColor = MaterialTheme.colorScheme.error,
        modifier = Modifier.weight(1f),
      )
      LuxuryKpiCard(
        title = "بيانات التنزيلات المسجلة",
        value = Formatters.formatBytes(stats.totalTrackedDownloadsBytes),
        icon = Icons.Default.Storage,
        accentColor = MaterialTheme.colorScheme.secondary,
        modifier = Modifier.weight(1f),
      )
    }

    BreakdownCard(
      title = "توزيع التخزين حسب الدقة",
      items = stats.byResolution,
      barColor = primaryColor,
    )

    BreakdownCard(
      title = "توزيع التخزين حسب الصيغة",
      items = stats.byFormat,
      barColor = secondaryColor,
    )
  }
}

@Composable
private fun BreakdownCard(
  title: String,
  items: List<StorageBreakdownItem>,
  barColor: Color,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(title, style = MaterialTheme.typography.titleMedium)
      if (items.isEmpty()) {
        Text(
          text = "ستظهر الرسوم البيانية فور استيراد أو فحص الفيديوهات.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        items.forEach { item ->
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              LtrTechnicalText(
                text = "${item.label} (${item.count})",
                style = MaterialTheme.typography.labelLarge,
              )
              LtrTechnicalText(
                text =
                  "${Formatters.formatBytes(item.bytes)} · ${Formatters.formatPercent((item.fraction * 100).toInt())}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            LinearProgressIndicator(
              progress = { item.fraction.coerceIn(0.02f, 1f) },
              modifier = Modifier.fillMaxWidth().height(7.dp),
              color = barColor,
              trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
          }
        }
      }
    }
  }
}
