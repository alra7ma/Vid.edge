package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Wifi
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
import com.example.ui.components.LuxuryKpiCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.TechnicalBadge
import com.example.ui.navigation.RoadmapPhaseInfo
import com.example.ui.navigation.VidehatakRoadmap
import com.example.ui.viewmodel.StudioUiState

private enum class StudioToolCategory(val labelAr: String) {
  ALL("الكل"),
  CREATE("المونتاج والتصوير"),
  MEDIA("التحميل والمشاهدة"),
  INSPECT("الفحص والجودة"),
  SECURITY("الشبكة والأمان"),
}

private data class StudioToolDescriptor(
  val category: StudioToolCategory,
  val title: String,
  val subtitle: String,
  val icon: ImageVector,
  val accent: Color,
  val testTag: String,
  val onClick: () -> Unit,
)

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
    remember(
      primaryAccent,
      secondaryAccent,
      tertiaryAccent,
      errorAccent,
      onOpenVideoEditor,
      onOpenAudioStudio,
      onOpenAutomationStudio,
      onOpenCaptureStudio,
      onOpenDownloadsCenter,
      onOpenSmartBrowser,
      onOpenProPlayerLatest,
      onOpenGallery,
      onOpenVideoDoctor,
      onOpenInspectorTab,
      onOpenCodecs,
      onOpenWifiPortal,
      onOpenDlnaCaster,
      onOpenSecurityVault,
      onOpenTaskCenter,
      onPickScanFolder,
    ) {
      listOf(
        // المونتاج والتصوير
        StudioToolDescriptor(
          category = StudioToolCategory.CREATE,
          title = "المحرر متعدد المسارات",
          subtitle = "Media3 · EIS · بروكسي 4K · Ripple",
          icon = Icons.Default.MovieCreation,
          accent = primaryAccent,
          testTag = "tile_video_editor",
          onClick = onOpenVideoEditor,
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.CREATE,
          title = "استوديو الصوت والإنتاج",
          subtitle = "32-FFT · LUFS · TTS · Audiogram",
          icon = Icons.Default.GraphicEq,
          accent = tertiaryAccent,
          testTag = "tile_audio_studio",
          onClick = onOpenAudioStudio,
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.CREATE,
          title = "صناعة المحتوى الآلية",
          subtitle = "Slideshow · ملخص · تايم لابس · TTS",
          icon = Icons.Default.PhotoLibrary,
          accent = primaryAccent,
          testTag = "tile_auto_content",
          onClick = { onOpenAutomationStudio(0) },
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.CREATE,
          title = "كاميرا المُلَقّن والتوثيق",
          subtitle = "إملاء عربي • AE/AF • Peaking",
          icon = Icons.Default.RecordVoiceOver,
          accent = primaryAccent,
          testTag = "tile_teleprompter_camera",
          onClick = { onOpenCaptureStudio(0) },
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.CREATE,
          title = "مسجل الشاشة وعزل AI",
          subtitle = "ردة الفعل • Slate • ML Kit",
          icon = Icons.Default.ScreenShare,
          accent = tertiaryAccent,
          testTag = "tile_screen_recorder_ai",
          onClick = { onOpenCaptureStudio(1) },
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.CREATE,
          title = "مشروع مونتاج جديد",
          subtitle = "قوالب شخصية وحزم .zip",
          icon = Icons.Default.Add,
          accent = secondaryAccent,
          testTag = "tile_new_editor_project",
          onClick = { showCreateDialog = true },
        ),
        // التحميل والمشاهدة
        StudioToolDescriptor(
          category = StudioToolCategory.MEDIA,
          title = "منظومة التحميل",
          subtitle = "yt-dlp · DASH · HLS · القوائم",
          icon = Icons.Default.Download,
          accent = secondaryAccent,
          testTag = "tile_downloads_center",
          onClick = onOpenDownloadsCenter,
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.MEDIA,
          title = "المتصفح القانص",
          subtitle = "اقتناص MP4/M3U8 ومنع الإعلانات",
          icon = Icons.Default.Language,
          accent = primaryAccent,
          testTag = "tile_smart_browser",
          onClick = onOpenSmartBrowser,
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.MEDIA,
          title = "المشغل الاحترافي",
          subtitle = "Media3 · PiP · ترجمة مزدوجة",
          icon = Icons.Default.PlayCircle,
          accent = tertiaryAccent,
          testTag = "tile_pro_player",
          onClick = onOpenProPlayerLatest,
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.MEDIA,
          title = "المعرض الذكي",
          subtitle = "بحث وألبومات 4K/طولي",
          icon = Icons.Default.VideoLibrary,
          accent = primaryAccent,
          testTag = "tile_gallery",
          onClick = onOpenGallery,
        ),
        // الفحص والجودة
        StudioToolDescriptor(
          category = StudioToolCategory.INSPECT,
          title = "طبيب الفيديو والامتثال",
          subtitle = "فحص • المنصات • المصغرات",
          icon = Icons.Default.HealthAndSafety,
          accent = primaryAccent,
          testTag = "tile_video_doctor",
          onClick = { onOpenVideoDoctor(0) },
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.INSPECT,
          title = "الـ OCR والملصقات والخلفية",
          subtitle = "GIF • WebP • PDF • HTML5",
          icon = Icons.Default.DocumentScanner,
          accent = secondaryAccent,
          testTag = "tile_ocr_stickers",
          onClick = { onOpenVideoDoctor(2) },
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.INSPECT,
          title = "الضغط والتغليف السريع",
          subtitle = "H.265 · تقسيم · 16:9+9:16 · FastStart",
          icon = Icons.Default.Compress,
          accent = secondaryAccent,
          testTag = "tile_smart_compressor",
          onClick = { onOpenAutomationStudio(4) },
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.INSPECT,
          title = "مكتشف التكرار",
          subtitle = "بصمة dHash و SHA-256",
          icon = Icons.Default.ContentCopy,
          accent = errorAccent,
          testTag = "tile_duplicates",
          onClick = { onOpenInspectorTab(0) },
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.INSPECT,
          title = "الملفات الضخمة",
          subtitle = "تنظيف المساحة المهدرة",
          icon = Icons.Default.Analytics,
          accent = secondaryAccent,
          testTag = "tile_large_files",
          onClick = { onOpenInspectorTab(1) },
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.INSPECT,
          title = "فاحص العتاد",
          subtitle = "AV1 • HEVC • H.264",
          icon = Icons.Default.Memory,
          accent = tertiaryAccent,
          testTag = "tile_codecs",
          onClick = onOpenCodecs,
        ),
        // الشبكة والأمان
        StudioToolDescriptor(
          category = StudioToolCategory.SECURITY,
          title = "بوابة Wi-Fi + QR",
          subtitle = "مشاركة ورفع وطابور عن بُعد",
          icon = Icons.Default.Wifi,
          accent = tertiaryAccent,
          testTag = "tile_wifi_portal",
          onClick = onOpenWifiPortal,
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.SECURITY,
          title = "البث للتلفاز DLNA",
          subtitle = "بث لاسلكي للشاشات الذكية",
          icon = Icons.Default.Cast,
          accent = secondaryAccent,
          testTag = "tile_dlna_caster",
          onClick = onOpenDlnaCaster,
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.SECURITY,
          title = "الخزنة الخاصة وZIP مشفّر",
          subtitle = "بصمة الإصبع • .nomedia • AES-256",
          icon = Icons.Default.Lock,
          accent = primaryAccent,
          testTag = "tile_private_vault",
          onClick = { onOpenSecurityVault(0) },
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.SECURITY,
          title = "التنظيف والنسخ الاحتياطي",
          subtitle = "كاش ذكي • تشخيص • ZIP شامل",
          icon = Icons.Default.CleaningServices,
          accent = secondaryAccent,
          testTag = "tile_cleaner_backup",
          onClick = { onOpenSecurityVault(2) },
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.SECURITY,
          title = "مركز المهام والأتمتة",
          subtitle = "سجل العمليات والوصفات",
          icon = Icons.Default.AutoAwesome,
          accent = primaryAccent,
          testTag = "tile_task_center",
          onClick = onOpenTaskCenter,
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.SECURITY,
          title = "ربط مجلد SAF",
          subtitle = "فحص مجلدات واتساب/الكاميرا",
          icon = Icons.Default.FolderOpen,
          accent = primaryAccent,
          testTag = "tile_saf_scan",
          onClick = onPickScanFolder,
        ),
        StudioToolDescriptor(
          category = StudioToolCategory.SECURITY,
          title = "التخزين والبيانات",
          subtitle = "إحصائيات الاستهلاك",
          icon = Icons.Default.Storage,
          accent = secondaryAccent,
          testTag = "tile_storage_dashboard",
          onClick = { onOpenInspectorTab(2) },
        ),
      )
    }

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

@Composable
private fun StudioHeroBanner(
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
        contentDescription = "خلفية استوديو فيديوهاتك",
        contentScale = ContentScale.Crop,
        modifier = Modifier.matchParentSize(),
      )
      Box(
        modifier =
          Modifier.matchParentSize()
            .background(
              Brush.verticalGradient(
                colors = listOf(Color(0xBB090D16), Color(0xDD090D16), Color(0xF5090D16))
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
private fun QuickStudioActionTile(
  title: String,
  subtitle: String,
  icon: ImageVector,
  accent: Color,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  Card(
    modifier = modifier.clickable(onClick = onClick),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    shape = MaterialTheme.shapes.medium,
  ) {
    Row(
      modifier = Modifier.padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(
        color = accent.copy(alpha = 0.16f),
        shape = RoundedCornerShape(12.dp),
      ) {
        Icon(
          imageVector = icon,
          contentDescription = title,
          tint = accent,
          modifier = Modifier.padding(9.dp).size(22.dp),
        )
      }
      Column(modifier = Modifier.weight(1f)) {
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
private fun StudioSummaryPill(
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
private fun ProjectDraftCard(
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
private fun RoadmapPreviewCard(
  phase: RoadmapPhaseInfo,
  onClick: () -> Unit,
) {
  Card(
    modifier = Modifier.width(210.dp).clickable(onClick = onClick),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TechnicalBadge(
          text = "المرحلة ${Formatters.wrapLtr("${phase.phaseNumber}/14")}",
          containerColor = MaterialTheme.colorScheme.secondaryContainer,
          contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        if (phase.isCompleted) {
          TechnicalBadge(
            text = "مكتملة ✓",
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          )
        }
      }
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
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun TaskLogRow(task: TaskLogEntity) {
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
private fun CreateDraftProjectDialog(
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
