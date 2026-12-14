package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.analyzer.PerceptualHashCalculator
import com.example.domain.model.DurationTier
import com.example.domain.model.MediaAsset
import com.example.domain.model.ResolutionTier
import com.example.domain.model.SmartAlbumSummary
import com.example.domain.model.SmartAlbumType
import com.example.domain.util.Formatters
import com.example.ui.components.EmptyMediaStateCard
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.SectionHeader
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.MediaInspectorUiState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SmartGalleryScreen(
  state: MediaInspectorUiState,
  onPickVideos: () -> Unit,
  onPickSafFolder: () -> Unit,
  onRescanFolders: () -> Unit,
  onQueryChange: (String) -> Unit,
  onSelectAlbum: (SmartAlbumType) -> Unit,
  onSelectFormat: (String) -> Unit,
  onSelectResolutionTier: (ResolutionTier) -> Unit,
  onSelectDurationTier: (DurationTier) -> Unit,
  onSelectTag: (String?) -> Unit,
  onToggleFavoritesOnly: () -> Unit,
  onResetFilters: () -> Unit,
  onToggleFavorite: (MediaAsset) -> Unit,
  onAddTag: (MediaAsset, String) -> Unit,
  onRemoveTag: (MediaAsset, String) -> Unit,
  onDeleteAsset: (MediaAsset, Boolean) -> Unit,
  onPlayAsset: (MediaAsset) -> Unit = {},
  onEditAsset: (MediaAsset) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var showFilterSheet by remember { mutableStateOf(false) }
  var inspectedAsset by remember { mutableStateOf<MediaAsset?>(null) }
  var tagTargetAsset by remember { mutableStateOf<MediaAsset?>(null) }
  var deleteTargetAsset by remember { mutableStateOf<MediaAsset?>(null) }

  val folderSummaries =
    remember(state.allMedia) {
      val priorityOrder =
        listOf(
          "المونتاج",
          "الضغط_والتغليف",
          "المحتوى_الآلي",
          "التصوير_والتسجيل",
          "طبيب_الفيديو",
          "الاستوديو_الصوتي",
          "Downloads",
          "Live",
        )
      state.allMedia
        .groupBy { it.folderName.ifBlank { "مكتبة الجهاز" } }
        .mapValues { (_, items) -> items.size }
        .entries
        .sortedWith(
          compareBy<Map.Entry<String, Int>> { entry ->
            val idx = priorityOrder.indexOfFirst { p -> entry.key.contains(p, ignoreCase = true) }
            if (idx >= 0) idx else priorityOrder.size
          }.thenByDescending { it.value }
        )
    }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 720.dp).testTag("smart_gallery_list"),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        SectionHeader(
          title = "معرض الوسائط الذكي",
          subtitle = "بحث، فلترة متقدمة، وألبومات تلقائية حسب الدقة والاتجاه ومعدل الإطارات",
        )
      }

      if (state.isScanning) {
        item {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
              text = "جارٍ تحليل الفيديوهات واستخراج البصمة البصرية dHash و SHA-256...",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.secondary,
            )
          }
        }
      }

      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = onPickVideos,
            modifier = Modifier.weight(1f).testTag("gallery_pick_videos_btn"),
          ) {
            Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("استيراد من المعرض", maxLines = 1)
          }
          OutlinedButton(
            onClick = onPickSafFolder,
            modifier = Modifier.weight(1f).testTag("gallery_saf_folder_btn"),
          ) {
            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("مسح مجلد SAF", maxLines = 1)
          }
          IconButton(
            onClick = onRescanFolders,
            modifier = Modifier.testTag("gallery_rescan_btn"),
          ) {
            Icon(Icons.Default.Refresh, contentDescription = "إعادة فحص المجلدات")
          }
        }
      }

      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedTextField(
            value = state.filterState.query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f).testTag("gallery_search_field"),
            placeholder = { Text("ابحث بالاسم، المجلد، أو الوسم...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "بحث") },
            trailingIcon = {
              if (state.filterState.query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                  Icon(Icons.Default.Close, contentDescription = "مسح البحث")
                }
              }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
          )
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.medium,
            modifier =
              Modifier.size(54.dp)
                .clickable { showFilterSheet = true }
                .testTag("gallery_open_filters_btn"),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Default.FilterList,
                contentDescription = "فلترة متقدمة",
                tint = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }

      item {
        Text(
          text = "الألبومات الذكية التلقائية",
          style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          items(state.smartAlbums, key = { it.type.name }) { album ->
            SmartAlbumChipCard(
              album = album,
              isSelected = state.filterState.selectedAlbum == album.type,
              onClick = { onSelectAlbum(album.type) },
            )
          }
        }
      }

      if (folderSummaries.size > 1) {
        item {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = "مجلدات المخرجات والمصادر",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              items(folderSummaries, key = { "folder_${it.key}" }) { (folder, count) ->
                val isSelected = state.filterState.query == folder
                FilterChip(
                  selected = isSelected,
                  onClick = { onQueryChange(if (isSelected) "" else folder) },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Default.FolderOpen,
                      contentDescription = null,
                      modifier = Modifier.size(16.dp),
                    )
                  },
                  label = { Text("$folder ($count)", maxLines = 1) },
                )
              }
            }
          }
        }
      }

      if (state.tags.isNotEmpty()) {
        item {
          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.tags, key = { it.id }) { tag ->
              FilterChip(
                selected = state.filterState.selectedTag == tag.name,
                onClick = { onSelectTag(tag.name) },
                label = { Text("#${tag.name}") },
              )
            }
          }
        }
      }

      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "النتائج (${Formatters.wrapLtr("${state.filteredMedia.size}/${state.allMedia.size}")})",
            style = MaterialTheme.typography.titleMedium,
          )
          if (state.filterState != com.example.domain.model.MediaFilterState()) {
            TextButton(onClick = onResetFilters) {
              Text("إعادة ضبط الفلاتر")
            }
          }
        }
      }

      if (state.allMedia.isEmpty()) {
        item {
          EmptyMediaStateCard(
            title = "ابدأ ببناء مكتبتك الذكية",
            description =
              "اختر مقاطع فيديو عبر منتقي النظام الآمن (Android 13-15) أو اربط مجلدات مثل WhatsApp Video أو DCIM عبر SAF ليتم تصنيفها تلقائياً.",
            onPickVideos = onPickVideos,
            onConnectFolder = onPickSafFolder,
          )
        }
      } else if (state.filteredMedia.isEmpty()) {
        item {
          Card(
            colors =
              CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(20.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text("لا توجد نتائج مطابقة للفلاتر الحالية", style = MaterialTheme.typography.titleMedium)
              OutlinedButton(onClick = onResetFilters) { Text("عرض جميع الفيديوهات") }
            }
          }
        }
      } else {
        items(state.filteredMedia, key = { it.id }) { asset ->
          MediaAssetCard(
            asset = asset,
            onPlay = { onPlayAsset(asset) },
            onEdit = { onEditAsset(asset) },
            onInspect = { inspectedAsset = asset },
            onToggleFavorite = { onToggleFavorite(asset) },
            onOpenTagDialog = { tagTargetAsset = asset },
            onRequestDelete = { deleteTargetAsset = asset },
          )
        }
      }

      item { Spacer(Modifier.height(16.dp)) }
    }
  }

  if (showFilterSheet) {
    ModalBottomSheet(onDismissRequest = { showFilterSheet = false }) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Text("فلترة متقدمة", style = MaterialTheme.typography.headlineSmall)

        Text("الصيغة", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf("الكل", "MP4", "MKV", "WEBM", "MOV").forEach { fmt ->
            FilterChip(
              selected = state.filterState.selectedFormat == fmt,
              onClick = { onSelectFormat(fmt) },
              label = { Text(fmt) },
            )
          }
        }

        Text("الدقة", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          ResolutionTier.entries.forEach { tier ->
            FilterChip(
              selected = state.filterState.resolutionTier == tier,
              onClick = { onSelectResolutionTier(tier) },
              label = { Text(tier.labelAr) },
            )
          }
        }

        Text("المدة", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          DurationTier.entries.forEach { tier ->
            FilterChip(
              selected = state.filterState.durationTier == tier,
              onClick = { onSelectDurationTier(tier) },
              label = { Text(tier.labelAr) },
            )
          }
        }

        FilterChip(
          selected = state.filterState.favoritesOnly,
          onClick = onToggleFavoritesOnly,
          label = { Text("المفضلة فقط") },
          leadingIcon = { Icon(Icons.Default.Favorite, contentDescription = null, modifier = Modifier.size(16.dp)) },
        )

        Row(
          modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedButton(
            onClick = {
              onResetFilters()
              showFilterSheet = false
            },
            modifier = Modifier.weight(1f),
          ) {
            Text("مسح الكل")
          }
          Button(
            onClick = { showFilterSheet = false },
            modifier = Modifier.weight(1f),
          ) {
            Text("تطبيق")
          }
        }
      }
    }
  }

  inspectedAsset?.let { asset ->
    AssetMetadataDialog(
      asset = asset,
      onPlay = {
        inspectedAsset = null
        onPlayAsset(asset)
      },
      onEdit = {
        inspectedAsset = null
        onEditAsset(asset)
      },
      onDismiss = { inspectedAsset = null },
    )
  }

  tagTargetAsset?.let { asset ->
    AssetTagEditorDialog(
      asset = asset,
      onAddTag = { tag -> onAddTag(asset, tag) },
      onRemoveTag = { tag -> onRemoveTag(asset, tag) },
      onDismiss = { tagTargetAsset = null },
    )
  }

  deleteTargetAsset?.let { asset ->
    AlertDialog(
      onDismissRequest = { deleteTargetAsset = null },
      title = { Text("حذف أو إزالة الفيديو") },
      text = { Text("هل تريد إزالة «${asset.displayName}» من الفهرس فقط أم حذفه من التخزين أيضاً؟") },
      confirmButton = {
        Button(
          onClick = {
            onDeleteAsset(asset, true)
            deleteTargetAsset = null
          }
        ) {
          Text("حذف نهائي")
        }
      },
      dismissButton = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          TextButton(
            onClick = {
              onDeleteAsset(asset, false)
              deleteTargetAsset = null
            }
          ) {
            Text("من الفهرس فقط")
          }
          TextButton(onClick = { deleteTargetAsset = null }) { Text("إلغاء") }
        }
      },
    )
  }
}

@Composable
private fun SmartAlbumChipCard(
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
private fun MediaAssetCard(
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
private fun AssetMetadataDialog(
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
private fun AssetTagEditorDialog(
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
