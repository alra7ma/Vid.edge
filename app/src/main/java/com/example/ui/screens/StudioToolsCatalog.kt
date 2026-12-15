package com.example.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCopy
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

internal enum class StudioToolCategory(val labelAr: String) {
  ALL("الكل"),
  CREATE("المونتاج والتصوير"),
  MEDIA("التحميل والمشاهدة"),
  INSPECT("الفحص والجودة"),
  SECURITY("الشبكة والأمان"),
}

internal data class StudioToolDescriptor(
  val category: StudioToolCategory,
  val title: String,
  val subtitle: String,
  val icon: ImageVector,
  val accent: Color,
  val testTag: String,
  val onClick: () -> Unit,
)

@Composable
internal fun rememberStudioToolsCatalog(
  onOpenVideoEditor: () -> Unit,
  onOpenAudioStudio: () -> Unit,
  onOpenAutomationStudio: (Int) -> Unit,
  onOpenCaptureStudio: (Int) -> Unit,
  onOpenNewProjectDialog: () -> Unit,
  onOpenDownloadsCenter: () -> Unit,
  onOpenSmartBrowser: () -> Unit,
  onOpenProPlayerLatest: () -> Unit,
  onOpenGallery: () -> Unit,
  onOpenVideoDoctor: (Int) -> Unit,
  onOpenInspectorTab: (Int) -> Unit,
  onOpenCodecs: () -> Unit,
  onOpenWifiPortal: () -> Unit,
  onOpenDlnaCaster: () -> Unit,
  onOpenSecurityVault: (Int) -> Unit,
  onOpenTaskCenter: () -> Unit,
  onPickScanFolder: () -> Unit,
): List<StudioToolDescriptor> {
  val primaryAccent = MaterialTheme.colorScheme.primary
  val secondaryAccent = MaterialTheme.colorScheme.secondary
  val tertiaryAccent = MaterialTheme.colorScheme.tertiary
  val errorAccent = MaterialTheme.colorScheme.error

  return remember(
    primaryAccent,
    secondaryAccent,
    tertiaryAccent,
    errorAccent,
    onOpenVideoEditor,
    onOpenAudioStudio,
    onOpenAutomationStudio,
    onOpenCaptureStudio,
    onOpenNewProjectDialog,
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
        onClick = onOpenNewProjectDialog,
      ),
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
}
