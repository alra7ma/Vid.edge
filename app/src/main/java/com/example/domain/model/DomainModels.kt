package com.example.domain.model

enum class ThemeMode(val labelAr: String) {
  SYSTEM("تلقائي (النظام)"),
  DARK("الوضع الداكن الفاخر"),
  LIGHT("الوضع الفاتح النهاري"),
}

data class AppSettings(
  val themeMode: ThemeMode = ThemeMode.DARK,
  val saveFolderUri: String? = null,
  val saveFolderName: String = "غير محدد بعد",
  val scanFolderUris: Set<String> = emptySet(),
  val largeFileThresholdMb: Int = 100,
  val dHashHammingThreshold: Int = 10,
  val preferredQuality: String = "1080p",
  val autoComputeHashes: Boolean = true,
  val networkBytesTracked: Long = 0L,
  val lastScanTimestamp: Long = 0L,
  // Phase 3: Download Engine & Network Preferences
  val wifiOnlyDownloads: Boolean = false,
  val editorReadyFormatDefault: Boolean = false,
  val maxConcurrentDownloads: Int = 2,
  val speedLimitKbps: Int = 0,
  val proxyHost: String = "",
  val proxyPort: Int = 0,
  val dnsOverHttpsEnabled: Boolean = false,
  val customUserAgent: String = "",
  val customReferer: String = "",
  val filenameTemplate: String = "{index} - {title} [{quality}]",
  val organizeByFolderMode: String = "BY_PLATFORM",
  val scheduledDownloadEnabled: Boolean = false,
  val scheduledHour: Int = 2,
  val scheduledMinute: Int = 0,
  // Phase 9: Video Live Wallpaper Service Preferences
  val liveWallpaperVideoUri: String = "",
  val liveWallpaperMuted: Boolean = true,
  val liveWallpaperScaleCrop: Boolean = true,
  // Phase 11: Security Vault, Thermal Guard, Floating Toolbox & Export Defaults
  val appLanguage: String = "ar", // "ar", "en", "system"
  val vaultPinHash: String = "",
  val thermalGuardEnabled: Boolean = true,
  val requireChargingForHeavyExports: Boolean = false,
  val floatingToolboxEnabled: Boolean = false,
  val defaultExportFps: Int = 30,
  val defaultExportBitrateMbps: Int = 8,
  val defaultExportHdrToSdr: Boolean = true,
)

enum class ResolutionTier(val labelAr: String) {
  ALL("الكل"),
  UHD_4K("4K فائق"),
  FHD_1080("1080p عالي"),
  HD_720("720p قياسي"),
  SD("أقل من 720p"),
}

enum class DurationTier(val labelAr: String) {
  ALL("كل المدد"),
  SHORT("قصير (< دقيقتين)"),
  MEDIUM("متوسط (2–10 دقائق)"),
  LONG("طويل (> 10 دقائق)"),
}

enum class SmartAlbumType(val titleAr: String, val subtitleAr: String) {
  ALL("كل الفيديوهات", "مكتبة الاستوديو الكاملة"),
  UHD_4K("دقة 4K فائقة", "2160p وما فوق"),
  FHD_1080("دقة 1080p", "جودة Full HD القياسية"),
  PORTRAIT("فيديوهات طولية", "Reels • Shorts • TikTok"),
  LANDSCAPE("فيديوهات عرضية", "سينمائية 16:9"),
  HIGH_FPS("سلاسة 60fps+", "معدل إطارات مرتفع"),
  LARGE_FILES("ملفات ضخمة", "أكبر من حد التنبيه"),
  FAVORITES("المفضلة", "مقاطعك المميزة بنجمة"),
}

data class MediaAsset(
  val id: Long,
  val uriString: String,
  val displayName: String,
  val mimeType: String,
  val formatLabel: String,
  val sizeBytes: Long,
  val durationMs: Long,
  val width: Int,
  val height: Int,
  val frameRate: Float,
  val bitrateBps: Long,
  val folderName: String,
  val isFavorite: Boolean,
  val tags: List<String>,
  val sha256Hash: String,
  val dHashes: List<Long>,
  val dateAddedMs: Long,
) {
  val is4K: Boolean
    get() = maxOf(width, height) >= 3840 || minOf(width, height) >= 2160

  val is1080p: Boolean
    get() = !is4K && (maxOf(width, height) >= 1920 || minOf(width, height) >= 1080)

  val is720p: Boolean
    get() = !is4K && !is1080p && (maxOf(width, height) >= 1280 || minOf(width, height) >= 720)

  val isPortrait: Boolean
    get() = height > width && width > 0

  val isLandscape: Boolean
    get() = width >= height && width > 0

  val isHighFps: Boolean
    get() = frameRate >= 55f

  val resolutionLabel: String
    get() =
      when {
        width <= 0 || height <= 0 -> "غير معروف"
        is4K -> "4K"
        is1080p -> "1080p"
        is720p -> "720p"
        else -> "${minOf(width, height)}p"
      }
}

data class SmartAlbumSummary(
  val type: SmartAlbumType,
  val count: Int,
  val totalBytes: Long,
)

data class MediaFilterState(
  val query: String = "",
  val selectedAlbum: SmartAlbumType = SmartAlbumType.ALL,
  val selectedFormat: String = "الكل",
  val resolutionTier: ResolutionTier = ResolutionTier.ALL,
  val durationTier: DurationTier = DurationTier.ALL,
  val selectedTag: String? = null,
  val minSizeMb: Int = 0,
  val favoritesOnly: Boolean = false,
)

enum class DuplicateMatchKind(val labelAr: String) {
  EXACT_SHA256("تطابق تام SHA-256"),
  VISUAL_DHASH("تشابه بصري (إعادة ضغط/واتساب)"),
}

data class DuplicateGroup(
  val groupId: String,
  val matchKind: DuplicateMatchKind,
  val similarityPercent: Int,
  val hammingDistance: Int,
  val items: List<MediaAsset>,
  val reclaimableBytes: Long,
)

data class StorageBreakdownItem(
  val label: String,
  val count: Int,
  val bytes: Long,
  val fraction: Float,
)

data class StorageDashboardStats(
  val totalVideos: Int = 0,
  val totalVideoBytes: Long = 0L,
  val totalTrackedDownloadsBytes: Long = 0L,
  val reclaimableDuplicateBytes: Long = 0L,
  val largeFilesCount: Int = 0,
  val largeFilesBytes: Long = 0L,
  val deviceFreeBytes: Long = 0L,
  val deviceTotalBytes: Long = 0L,
  val byResolution: List<StorageBreakdownItem> = emptyList(),
  val byFormat: List<StorageBreakdownItem> = emptyList(),
)

data class HardwareCodecInfo(
  val codecName: String,
  val mimeType: String,
  val familyLabel: String, // H.264 / AVC, HEVC / H.265, AV1, VP9
  val isEncoder: Boolean,
  val isHardwareAccelerated: Boolean,
  val maxWidth: Int,
  val maxHeight: Int,
  val maxFrameRate: Int,
  val maxBitrateMbps: Float,
  val supports10BitHdr: Boolean,
) {
  val maxResolutionTag: String
    get() =
      when {
        maxWidth >= 7680 || maxHeight >= 4320 -> "8K UHD"
        maxWidth >= 3840 || maxHeight >= 2160 -> "4K UHD"
        maxWidth >= 2560 || maxHeight >= 1440 -> "2K QHD"
        maxWidth >= 1920 || maxHeight >= 1080 -> "1080p FHD"
        else -> "${maxWidth}×${maxHeight}"
      }
}
