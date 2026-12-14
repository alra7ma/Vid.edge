package com.example.ui.screens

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
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Storage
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

@Composable
fun StudioHomeScreen(
  studioState: StudioUiState,
  hardwareCodecCount: Int,
  duplicateCount: Int,
  onPickVideos: () -> Unit,
  onPickScanFolder: () -> Unit,
  onOpenGallery: () -> Unit,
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

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 720.dp),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(18.dp),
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
              accentColor = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f),
              onClick = onOpenGallery,
            )
            LuxuryKpiCard(
              title = "حجم المكتبة",
              value = Formatters.formatBytes(studioState.totalVideoBytes),
              icon = Icons.Default.Storage,
              accentColor = MaterialTheme.colorScheme.secondary,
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
              accentColor = MaterialTheme.colorScheme.error,
              modifier = Modifier.weight(1f),
              onClick = { onOpenInspectorTab(0) },
            )
            LuxuryKpiCard(
              title = "وحدات ترميز العتاد",
              value = hardwareCodecCount.toString(),
              icon = Icons.Default.Memory,
              accentColor = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.weight(1f),
              onClick = onOpenCodecs,
            )
          }
        }
      }

      item {
        SectionHeader(
          title = "أدوات الاستوديو السريعة",
          subtitle = "وصول فوري للمعرض الذكي، فحص التكرار والملفات الضخمة، والعتاد",
        )
      }

      item {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            QuickStudioActionTile(
              title = "المعرض الذكي",
              subtitle = "بحث وألبومات 4K/طولي",
              icon = Icons.Default.VideoLibrary,
              accent = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f).testTag("tile_gallery"),
              onClick = onOpenGallery,
            )
            QuickStudioActionTile(
              title = "مكتشف التكرار",
              subtitle = "بصمة dHash و SHA-256",
              icon = Icons.Default.ContentCopy,
              accent = MaterialTheme.colorScheme.error,
              modifier = Modifier.weight(1f).testTag("tile_duplicates"),
              onClick = { onOpenInspectorTab(0) },
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            QuickStudioActionTile(
              title = "الملفات الضخمة",
              subtitle = "تنظيف المساحة المهدرة",
              icon = Icons.Default.Analytics,
              accent = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.weight(1f).testTag("tile_large_files"),
              onClick = { onOpenInspectorTab(1) },
            )
            QuickStudioActionTile(
              title = "فاحص العتاد",
              subtitle = "AV1 • HEVC • H.264",
              icon = Icons.Default.Memory,
              accent = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.weight(1f).testTag("tile_codecs"),
              onClick = onOpenCodecs,
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            QuickStudioActionTile(
              title = "ربط مجلد SAF",
              subtitle = "فحص مجلدات واتساب/الكاميرا",
              icon = Icons.Default.FolderOpen,
              accent = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f).testTag("tile_saf_scan"),
              onClick = onPickScanFolder,
            )
            QuickStudioActionTile(
              title = "التخزين والبيانات",
              subtitle = "إحصائيات الاستهلاك",
              icon = Icons.Default.Storage,
              accent = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.weight(1f).testTag("tile_storage_dashboard"),
              onClick = { onOpenInspectorTab(2) },
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            QuickStudioActionTile(
              title = "بوابة Wi-Fi + QR",
              subtitle = "مشاركة ورفع وطابور عن بُعد",
              icon = Icons.Default.Wifi,
              accent = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.weight(1f).testTag("tile_wifi_portal"),
              onClick = onOpenWifiPortal,
            )
            QuickStudioActionTile(
              title = "البث للتلفاز DLNA",
              subtitle = "بث لاسلكي للشاشات الذكية",
              icon = Icons.Default.Cast,
              accent = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.weight(1f).testTag("tile_dlna_caster"),
              onClick = onOpenDlnaCaster,
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            QuickStudioActionTile(
              title = "مركز المهام والأتمتة",
              subtitle = "سجل العمليات والوصفات",
              icon = Icons.Default.AutoAwesome,
              accent = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f).testTag("tile_task_center"),
              onClick = onOpenTaskCenter,
            )
            QuickStudioActionTile(
              title = "المشغل الاحترافي",
              subtitle = "Media3 · PiP · ترجمة مزدوجة",
              icon = Icons.Default.PlayCircle,
              accent = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.weight(1f).testTag("tile_pro_player"),
              onClick = onOpenProPlayerLatest,
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            QuickStudioActionTile(
              title = "منظومة التحميل",
              subtitle = "yt-dlp · DASH · HLS · القوائم",
              icon = Icons.Default.Download,
              accent = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.weight(1f).testTag("tile_downloads_center"),
              onClick = onOpenDownloadsCenter,
            )
            QuickStudioActionTile(
              title = "المتصفح القانص",
              subtitle = "اقتناص MP4/M3U8 ومنع الإعلانات",
              icon = Icons.Default.Language,
              accent = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f).testTag("tile_smart_browser"),
              onClick = onOpenSmartBrowser,
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            QuickStudioActionTile(
              title = "المحرر متعدد المسارات",
              subtitle = "Media3 · EIS · بروكسي 4K · Ripple",
              icon = Icons.Default.MovieCreation,
              accent = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f).testTag("tile_video_editor"),
              onClick = onOpenVideoEditor,
            )
            QuickStudioActionTile(
              title = "استوديو الصوت والإنتاج",
              subtitle = "32-FFT · LUFS · TTS · Audiogram",
              icon = Icons.Default.GraphicEq,
              accent = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.weight(1f).testTag("tile_audio_studio"),
              onClick = onOpenAudioStudio,
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            QuickStudioActionTile(
              title = "صناعة المحتوى الآلية",
              subtitle = "Slideshow · ملخص · تايم لابس · TTS",
              icon = Icons.Default.PhotoLibrary,
              accent = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f).testTag("tile_auto_content"),
              onClick = { onOpenAutomationStudio(0) },
            )
            QuickStudioActionTile(
              title = "الضغط والتغليف السريع",
              subtitle = "H.265 · تقسيم · 16:9+9:16 · FastStart",
              icon = Icons.Default.Compress,
              accent = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.weight(1f).testTag("tile_smart_compressor"),
              onClick = { onOpenAutomationStudio(4) },
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            QuickStudioActionTile(
              title = "طبيب الفيديو والامتثال",
              subtitle = "فحص • المنصات • المصغرات",
              icon = Icons.Default.HealthAndSafety,
              accent = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f).testTag("tile_video_doctor"),
              onClick = { onOpenVideoDoctor(0) },
            )
            QuickStudioActionTile(
              title = "الـ OCR والملصقات والخلفية",
              subtitle = "GIF • WebP • PDF • HTML5",
              icon = Icons.Default.DocumentScanner,
              accent = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.weight(1f).testTag("tile_ocr_stickers"),
              onClick = { onOpenVideoDoctor(2) },
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            QuickStudioActionTile(
              title = "كاميرا المُلَقّن والتوثيق",
              subtitle = "إملاء عربي • AE/AF • Peaking",
              icon = Icons.Default.RecordVoiceOver,
              accent = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f).testTag("tile_teleprompter_camera"),
              onClick = { onOpenCaptureStudio(0) },
            )
            QuickStudioActionTile(
              title = "مسجل الشاشة وعزل AI",
              subtitle = "ردة الفعل • Slate • ML Kit",
              icon = Icons.Default.ScreenShare,
              accent = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.weight(1f).testTag("tile_screen_recorder_ai"),
              onClick = { onOpenCaptureStudio(1) },
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            QuickStudioActionTile(
              title = "الخزنة الخاصة وZIP مشفّر",
              subtitle = "بصمة الإصبع • .nomedia • AES-256",
              icon = Icons.Default.Lock,
              accent = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f).testTag("tile_private_vault"),
              onClick = { onOpenSecurityVault(0) },
            )
            QuickStudioActionTile(
              title = "التنظيف والنسخ الاحتياطي",
              subtitle = "كاش ذكي • تشخيص • ZIP شامل",
              icon = Icons.Default.CleaningServices,
              accent = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.weight(1f).testTag("tile_cleaner_backup"),
              onClick = { onOpenSecurityVault(2) },
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            QuickStudioActionTile(
              title = "مشروع مونتاج جديد",
              subtitle = "قوالب شخصية وحزم .zip",
              icon = Icons.Default.Add,
              accent = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.weight(1f).testTag("tile_new_editor_project"),
              onClick = { showCreateDialog = true },
            )
            Spacer(modifier = Modifier.weight(1f))
          }
        }
      }

      item {
        SectionHeader(
          title = "المشاريع والمسودات",
          subtitle = "قاعدة بيانات Room المحلية نشطة (${studioState.projects.size} مشروع)",
          actionLabel = "+ مشروع جديد",
          onActionClick = { showCreateDialog = true },
        )
      }

      if (studioState.projects.isEmpty()) {
        item {
          Card(
            colors =
              CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(16.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "لا توجد مسودات بعد",
                  style = MaterialTheme.typography.titleMedium,
                )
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

      item {
        SectionHeader(
          title = "خارطة استوديو فيديوهاتك (14/14 مرحلة مكتملة)",
          subtitle = "جميع المراحل مفعّلة بالكامل — اضغط لمعاينة تفاصيل أي مرحلة",
        )
      }

      item {
        LazyRow(
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          items(VidehatakRoadmap.phases, key = { it.phaseNumber }) { phase ->
            RoadmapPreviewCard(
              phase = phase,
              onClick = { onOpenRoadmapModule(phase) },
            )
          }
        }
      }

      if (studioState.recentTasks.isNotEmpty()) {
        item {
          SectionHeader(
            title = "سجل المهام الأخير",
            subtitle = "توثيق تلقائي لعمليات الفحص والاستيراد",
          )
        }
        items(studioState.recentTasks, key = { it.id }) { task ->
          TaskLogRow(task = task)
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
    Box(modifier = Modifier.fillMaxWidth().heightIn(min = 230.dp)) {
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
                colors =
                  listOf(
                    Color(0xBB090D16),
                    Color(0xDD090D16),
                    Color(0xF5090D16),
                  )
              )
            )
      )
      Column(
        modifier = Modifier.fillMaxWidth().heightIn(min = 230.dp).padding(18.dp),
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TechnicalBadge(
            text = "PHASE 14/14 · PRODUCTION READY & AUDITED",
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
            text = "استوديو فيديوهاتك",
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White,
          )
          Text(
            text = "إدارة وسائط ذكية، كشف التكرار البصري عبر الإطارات، وفحص قدرات العتاد في مكان واحد.",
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
        Text(
          text = task.title,
          style = MaterialTheme.typography.titleSmall,
        )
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
