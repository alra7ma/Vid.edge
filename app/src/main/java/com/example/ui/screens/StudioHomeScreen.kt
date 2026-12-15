package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.db.entity.ProjectEntity
import com.example.domain.util.Formatters
import com.example.ui.components.LuxuryKpiCard
import com.example.ui.components.SectionHeader
import com.example.ui.navigation.RoadmapPhaseInfo
import com.example.ui.navigation.VidehatakRoadmap
import com.example.ui.viewmodel.StudioUiState

@Composable
fun StudioHomeScreen(
  studioState: StudioUiState,
  hardwareCodecCount: Int,
  duplicateCount: Int,
  onPickVideos: () -> Unit,
  onPickScanFolder: () -> Unit,
  onOpenGallery: () -> Unit,
  onOpenGalleryFavorites: () -> Unit = {},
  onOpenInspectorTab: (Int) -> Unit,
  onOpenCodecs: () -> Unit,
  onOpenSettings: () -> Unit,
  onOpenWifiPortal: () -> Unit = {},
  onOpenDlnaCaster: () -> Unit = {},
  onOpenTaskCenter: () -> Unit = {},
  onOpenProPlayerLatest: () -> Unit = {},
  onOpenDownloadsCenter: () -> Unit = {},
  onOpenSmartBrowser: () -> Unit = {},
  onOpenVideoEditor: () -> Unit = {},
  onOpenAudioStudio: () -> Unit = {},
  onOpenAutomationStudio: (Int) -> Unit = {},
  onOpenVideoDoctor: (Int) -> Unit = {},
  onOpenCaptureStudio: (Int) -> Unit = {},
  onOpenSecurityVault: (Int) -> Unit = {},
  onOpenProjectInEditor: (ProjectEntity) -> Unit = {},
  onCreateProject: (title: String, res: String, ratio: String) -> Unit,
  onDeleteProject: (Long) -> Unit,
  onOpenRoadmapModule: (RoadmapPhaseInfo) -> Unit,
  modifier: Modifier = Modifier,
) {
  var showCreateDialog by remember { mutableStateOf(false) }
  var selectedCategory by remember { mutableStateOf(StudioToolCategory.ALL) }
  var toolSearchQuery by remember { mutableStateOf("") }
  var showSearchBar by remember { mutableStateOf(false) }
  var showRoadmapGuide by remember { mutableStateOf(false) }

  val primaryAccent = MaterialTheme.colorScheme.primary
  val secondaryAccent = MaterialTheme.colorScheme.secondary
  val tertiaryAccent = MaterialTheme.colorScheme.tertiary
  val errorAccent = MaterialTheme.colorScheme.error

  val allTools =
    rememberStudioToolsCatalog(
      onOpenVideoEditor = onOpenVideoEditor,
      onOpenAudioStudio = onOpenAudioStudio,
      onOpenAutomationStudio = onOpenAutomationStudio,
      onOpenCaptureStudio = onOpenCaptureStudio,
      onOpenNewProjectDialog = { showCreateDialog = true },
      onOpenDownloadsCenter = onOpenDownloadsCenter,
      onOpenSmartBrowser = onOpenSmartBrowser,
      onOpenProPlayerLatest = onOpenProPlayerLatest,
      onOpenGallery = onOpenGallery,
      onOpenVideoDoctor = onOpenVideoDoctor,
      onOpenInspectorTab = onOpenInspectorTab,
      onOpenCodecs = onOpenCodecs,
      onOpenWifiPortal = onOpenWifiPortal,
      onOpenDlnaCaster = onOpenDlnaCaster,
      onOpenSecurityVault = onOpenSecurityVault,
      onOpenTaskCenter = onOpenTaskCenter,
      onPickScanFolder = onPickScanFolder,
    )

  val visibleTools =
    remember(allTools, selectedCategory, toolSearchQuery) {
      val q = toolSearchQuery.trim()
      allTools.filter { tool ->
        val catMatch = selectedCategory == StudioToolCategory.ALL || tool.category == selectedCategory
        val qMatch =
          q.isEmpty() ||
            tool.title.contains(q, ignoreCase = true) ||
            tool.subtitle.contains(q, ignoreCase = true)
        catMatch && qMatch
      }
    }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 720.dp).testTag("studio_home_list"),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      item {
        StudioHeroBanner(
          saveFolderName = studioState.settings.saveFolderName,
          onPickVideos = onPickVideos,
          onCreateDraft = { showCreateDialog = true },
          onOpenSaveFolderSettings = onOpenSettings,
        )
      }

      item {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            LuxuryKpiCard(
              title = "الفيديوهات المفهرسة",
              value = studioState.totalVideos.toString(),
              icon = Icons.Default.VideoLibrary,
              accentColor = primaryAccent,
              modifier = Modifier.weight(1f),
              onClick = onOpenGallery,
            )
            LuxuryKpiCard(
              title = "حجم المكتبة",
              value = Formatters.formatBytes(studioState.totalVideoBytes),
              icon = Icons.Default.Storage,
              accentColor = secondaryAccent,
              modifier = Modifier.weight(1f),
              onClick = { onOpenInspectorTab(2) },
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            LuxuryKpiCard(
              title = "مجموعات التكرار",
              value = duplicateCount.toString(),
              icon = Icons.Default.ContentCopy,
              accentColor = errorAccent,
              modifier = Modifier.weight(1f),
              onClick = { onOpenInspectorTab(0) },
            )
            LuxuryKpiCard(
              title = "وحدات ترميز العتاد",
              value = hardwareCodecCount.toString(),
              icon = Icons.Default.Memory,
              accentColor = tertiaryAccent,
              modifier = Modifier.weight(1f),
              onClick = onOpenCodecs,
            )
          }
          LazyRow(
            modifier = Modifier.fillMaxWidth().testTag("studio_summary_strip"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            item {
              StudioSummaryPill(
                label = "المفضلة",
                count = studioState.favoriteCount,
                icon = Icons.Default.Favorite,
                accent = errorAccent,
                testTag = "summary_favorites_pill",
                onClick = onOpenGalleryFavorites,
              )
            }
            item {
              StudioSummaryPill(
                label = "القوالب",
                count = studioState.templatesCount,
                icon = Icons.Default.Style,
                accent = primaryAccent,
                testTag = "summary_templates_pill",
                onClick = onOpenVideoEditor,
              )
            }
            item {
              StudioSummaryPill(
                label = "الوصفات",
                count = studioState.recipesCount,
                icon = Icons.Default.Tune,
                accent = secondaryAccent,
                testTag = "summary_recipes_pill",
                onClick = onOpenTaskCenter,
              )
            }
            item {
              StudioSummaryPill(
                label = "السكريبتات",
                count = studioState.scriptsCount,
                icon = Icons.Default.Description,
                accent = tertiaryAccent,
                testTag = "summary_scripts_pill",
                onClick = { onOpenCaptureStudio(0) },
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
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "أدوات الاستوديو",
              style = MaterialTheme.typography.titleLarge,
              color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
              text = "اختر القسم للوصول الفوري (${visibleTools.size} أداة متاحة)",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(
            onClick = {
              showSearchBar = !showSearchBar
              if (!showSearchBar) toolSearchQuery = ""
            },
            modifier = Modifier.size(48.dp).testTag("toggle_tool_search_btn"),
          ) {
            Icon(
              imageVector = if (showSearchBar) Icons.Default.Close else Icons.Default.Search,
              contentDescription = "بحث في الأدوات",
              tint = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }

      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          AnimatedVisibility(
            visible = showSearchBar,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
          ) {
            OutlinedTextField(
              value = toolSearchQuery,
              onValueChange = { toolSearchQuery = it },
              placeholder = { Text("ابحث عن أداة: مونتاج، تحميل، ضغط، OCR، خزنة...") },
              leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
              trailingIcon = {
                if (toolSearchQuery.isNotEmpty()) {
                  IconButton(onClick = { toolSearchQuery = "" }) {
                    Icon(Icons.Default.Close, contentDescription = "مسح البحث")
                  }
                }
              },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("studio_tool_search_field"),
            )
          }

          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(StudioToolCategory.entries) { cat ->
              FilterChip(
                selected = selectedCategory == cat,
                onClick = { selectedCategory = cat },
                label = { Text(cat.labelAr, maxLines = 1) },
                modifier = Modifier.testTag("tool_cat_${cat.name}"),
              )
            }
          }
        }
      }

      if (visibleTools.isEmpty()) {
        item {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(20.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text("لا توجد أداة مطابقة لبحثك", style = MaterialTheme.typography.titleMedium)
              TextButton(
                onClick = {
                  toolSearchQuery = ""
                  selectedCategory = StudioToolCategory.ALL
                }
              ) {
                Text("عرض كل الأدوات")
              }
            }
          }
        }
      } else {
        val groupedByCat =
          if (selectedCategory == StudioToolCategory.ALL && toolSearchQuery.isBlank()) {
            StudioToolCategory.entries
              .filter { it != StudioToolCategory.ALL }
              .mapNotNull { cat ->
                val list = visibleTools.filter { it.category == cat }
                if (list.isEmpty()) null else cat to list
              }
          } else {
            listOf(selectedCategory to visibleTools)
          }

        groupedByCat.forEach { (cat, toolsInCat) ->
          if (groupedByCat.size > 1) {
            item(key = "header_${cat.name}") {
              Text(
                text = cat.labelAr,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp),
              )
            }
          }
          val rows = toolsInCat.chunked(2)
          items(rows, key = { row -> row.joinToString("_") { it.testTag } }) { pair ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              QuickStudioActionTile(
                title = pair[0].title,
                subtitle = pair[0].subtitle,
                icon = pair[0].icon,
                accent = pair[0].accent,
                modifier = Modifier.weight(1f).testTag(pair[0].testTag),
                onClick = pair[0].onClick,
              )
              if (pair.size > 1) {
                QuickStudioActionTile(
                  title = pair[1].title,
                  subtitle = pair[1].subtitle,
                  icon = pair[1].icon,
                  accent = pair[1].accent,
                  modifier = Modifier.weight(1f).testTag(pair[1].testTag),
                  onClick = pair[1].onClick,
                )
              } else {
                Spacer(modifier = Modifier.weight(1f))
              }
            }
          }
        }
      }

      item {
        SectionHeader(
          title = "المشاريع والمسودات",
          subtitle = "مشاريعك المحفوظة محلياً (${studioState.projects.size} مشروع)",
          actionLabel = "+ مشروع جديد",
          onActionClick = { showCreateDialog = true },
        )
      }

      if (studioState.projects.isEmpty()) {
        item {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(16.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("لا توجد مسودات بعد", style = MaterialTheme.typography.titleMedium)
                Text(
                  text = "أنشئ مسودة مشروع فيديو لبدء المونتاج متعدد المسارات فوراً.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Spacer(Modifier.width(12.dp))
              Button(
                onClick = { showCreateDialog = true },
                modifier = Modifier.testTag("create_first_project_button"),
              ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("إنشاء")
              }
            }
          }
        }
      } else {
        items(studioState.projects, key = { it.id }) { project ->
          ProjectDraftCard(
            project = project,
            onOpen = { onOpenProjectInEditor(project) },
            onDelete = { onDeleteProject(project.id) },
          )
        }
      }

      if (studioState.recentTasks.isNotEmpty()) {
        item {
          SectionHeader(
            title = "سجل العمليات الأخير",
            subtitle = "توثيق تلقائي لعمليات التصدير والفحص والاستيراد",
          )
        }
        items(studioState.recentTasks, key = { it.id }) { task ->
          TaskLogRow(task = task)
        }
      }

      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .clip(RoundedCornerShape(10.dp))
                  .clickable { showRoadmapGuide = !showRoadmapGuide }
                  .padding(vertical = 4.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "دليل القدرات والمراحل المكتملة (${Formatters.wrapLtr("14/14")})",
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                )
                Text(
                  text = "اضغط لاستعراض كافة وحدات وتفاصيل المنظومة",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Icon(
                imageVector =
                  if (showRoadmapGuide) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = "عرض أو إخفاء الدليل",
                tint = MaterialTheme.colorScheme.primary,
              )
            }
            AnimatedVisibility(visible = showRoadmapGuide) {
              LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(VidehatakRoadmap.phases, key = { it.phaseNumber }) { phase ->
                  RoadmapPreviewCard(
                    phase = phase,
                    onClick = { onOpenRoadmapModule(phase) },
                  )
                }
              }
            }
          }
        }
      }

      item { Spacer(Modifier.height(16.dp)) }
    }
  }

  if (showCreateDialog) {
    CreateDraftProjectDialog(
      onDismiss = { showCreateDialog = false },
      onConfirm = { title, res, ratio ->
        onCreateProject(title, res, ratio)
        showCreateDialog = false
      },
    )
  }
}
