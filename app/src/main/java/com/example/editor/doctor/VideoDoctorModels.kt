package com.example.editor.doctor

import android.graphics.Bitmap
import com.example.editor.AspectRatioPreset
import com.example.editor.automation.MoovPlacementStatus
import kotlinx.serialization.Serializable

@Serializable
enum class PlatformTarget(
  val labelAr: String,
  val aspectHint: String,
  val maxDurationSec: Long,
  val maxSizeMb: Double,
  val minWidthPx: Int,
  val recommendedHeightPx: Int,
  val preferredVertical: Boolean,
  val maxFps: Int,
  val maxVideoBitrateKbps: Int,
  val topSafeFrac: Float,
  val bottomSafeFrac: Float,
  val rightSafeFrac: Float,
) {
  YOUTUBE_SHORTS(
    labelAr = "يوتيوب شورتس (9:16)",
    aspectHint = "9:16",
    maxDurationSec = 180L,
    maxSizeMb = 512.0,
    minWidthPx = 720,
    recommendedHeightPx = 1080,
    preferredVertical = true,
    maxFps = 60,
    maxVideoBitrateKbps = 12000,
    topSafeFrac = 0.14f,
    bottomSafeFrac = 0.22f,
    rightSafeFrac = 0.15f,
  ),
  TIKTOK(
    labelAr = "تيك توك (TikTok)",
    aspectHint = "9:16",
    maxDurationSec = 600L,
    maxSizeMb = 287.0,
    minWidthPx = 720,
    recommendedHeightPx = 1080,
    preferredVertical = true,
    maxFps = 60,
    maxVideoBitrateKbps = 8000,
    topSafeFrac = 0.13f,
    bottomSafeFrac = 0.24f,
    rightSafeFrac = 0.17f,
  ),
  INSTAGRAM_REELS(
    labelAr = "إنستغرام ريلز (Reels)",
    aspectHint = "9:16",
    maxDurationSec = 90L,
    maxSizeMb = 150.0,
    minWidthPx = 720,
    recommendedHeightPx = 1080,
    preferredVertical = true,
    maxFps = 60,
    maxVideoBitrateKbps = 6000,
    topSafeFrac = 0.14f,
    bottomSafeFrac = 0.26f,
    rightSafeFrac = 0.16f,
  ),
  WHATSAPP(
    labelAr = "واتساب (حالة ومحادثة)",
    aspectHint = "أي أبعاد",
    maxDurationSec = 90L,
    maxSizeMb = 16.0,
    minWidthPx = 480,
    recommendedHeightPx = 720,
    preferredVertical = false,
    maxFps = 30,
    maxVideoBitrateKbps = 2200,
    topSafeFrac = 0.12f,
    bottomSafeFrac = 0.18f,
    rightSafeFrac = 0.06f,
  ),
  TELEGRAM(
    labelAr = "تيليجرام (Telegram)",
    aspectHint = "أي أبعاد",
    maxDurationSec = 1800L,
    maxSizeMb = 1950.0,
    minWidthPx = 480,
    recommendedHeightPx = 1080,
    preferredVertical = false,
    maxFps = 60,
    maxVideoBitrateKbps = 10000,
    topSafeFrac = 0.08f,
    bottomSafeFrac = 0.10f,
    rightSafeFrac = 0.05f,
  ),
}

@Serializable
data class MediaHealthReport(
  val uriString: String,
  val displayName: String,
  val containerFormat: String,
  val width: Int,
  val height: Int,
  val rotationDegrees: Int,
  val fps: Float,
  val durationMs: Long,
  val sizeBytes: Long,
  val totalBitrateBps: Long,
  val videoCodecMime: String,
  val audioCodecMime: String,
  val audioSampleRateHz: Int,
  val audioChannelCount: Int,
  val sha256Hex: String,
  val moovPlacement: MoovPlacementStatus = MoovPlacementStatus.NOT_MP4,
  val isContainerHealthy: Boolean = true,
  val integrityNotes: List<String> = emptyList(),
  val metadataTags: Map<String, String> = emptyMap(),
) {
  val effectiveWidth: Int get() = if (rotationDegrees == 90 || rotationDegrees == 270) height else width
  val effectiveHeight: Int get() = if (rotationDegrees == 90 || rotationDegrees == 270) width else height
  val isVertical: Boolean get() = effectiveHeight > effectiveWidth
  val sizeMb: Double get() = sizeBytes / (1024.0 * 1024.0)
}

@Serializable
enum class CheckSeverity { PASS, WARN, FAIL }

@Serializable
data class ComplianceCheckItem(
  val titleAr: String,
  val detailsAr: String,
  val severity: CheckSeverity,
)

@Serializable
data class PlatformComplianceReport(
  val platform: PlatformTarget,
  val isReadyToUpload: Boolean,
  val scorePercent: Int,
  val checks: List<ComplianceCheckItem>,
  val safeZoneHintAr: String,
)

@Serializable
data class QualityDiffMetrics(
  val psnrDb: Double,
  val ssimScore: Double,
  val meanAbsError: Double,
  val changedPixelPercent: Double,
)

data class VisualDiffResult(
  val timestampMs: Long,
  val frameA: Bitmap,
  val frameB: Bitmap,
  val diffHeatmap: Bitmap,
  val metrics: QualityDiffMetrics,
)

@Serializable
enum class SplitComparisonStyle(val labelAr: String) {
  SWEEP_SLIDER("مقارنة متحركة ذهاباً وإياباً"),
  SIDE_BY_SIDE("جنباً إلى جنب (قبل | بعد)"),
  SPLIT_CENTER("نصف ونصف مع خط فاصل متوهج"),
}

@Serializable
data class PublishKitResult(
  val kitFolderName: String,
  val kitFolderUriString: String,
  val videoUriString: String,
  val coverUriString: String,
  val chaptersUriString: String,
  val srtUriString: String,
  val totalSizeBytes: Long,
)

@Serializable
data class FrameOcrBlock(
  val text: String,
  val leftNorm: Float,
  val topNorm: Float,
  val rightNorm: Float,
  val bottomNorm: Float,
)

@Serializable
data class FrameOcrResult(
  val timestampMs: Long,
  val fullText: String,
  val blocks: List<FrameOcrBlock>,
)

@Serializable
data class FrameExportBundleResult(
  val exportedCount: Int,
  val folderDisplayName: String,
  val firstOutputUriString: String,
  val totalSizeBytes: Long,
)

@Serializable
data class SpriteSheetResult(
  val imageUriString: String,
  val vttUriString: String,
  val displayName: String,
  val cols: Int,
  val rows: Int,
  val tileWidthPx: Int,
  val tileHeightPx: Int,
  val sizeBytes: Long,
)

@Serializable
data class AdvancedGifConfig(
  val title: String = "صورة_متحركة",
  val startMs: Long = 0L,
  val endMs: Long = 4000L,
  val fps: Int = 12,
  val widthPx: Int = 420,
  val speedMultiplier: Float = 1.0f,
  val reversePlayback: Boolean = false,
  val enableFloydSteinbergDither: Boolean = true,
  val maxColors: Int = 128,
)

@Serializable
enum class StickerShapeMask(val labelAr: String) {
  ROUNDED_SQUARE("مربع بحواف ناعمة"),
  CIRCLE_BADGE("دائري مع إطار ذهبي"),
  FULL_SQUARE("مربع كامل 512×512"),
}

@Serializable
enum class StickerPlatformPreset(val labelAr: String, val maxKb: Int) {
  WHATSAPP("ملصق واتساب (≤500KB)", 485),
  TELEGRAM("ملصق تيليجرام (≤256KB)", 248),
}

@Serializable
data class AnimatedWebpStickerConfig(
  val title: String = "ملصق_فيديوهاتك",
  val startMs: Long = 0L,
  val endMs: Long = 2800L,
  val fps: Int = 15,
  val platform: StickerPlatformPreset = StickerPlatformPreset.WHATSAPP,
  val mask: StickerShapeMask = StickerShapeMask.ROUNDED_SQUARE,
  val captionText: String = "",
  val reversePlayback: Boolean = false,
)

@Serializable
enum class ThumbnailFontFamily(val labelAr: String) {
  CAIRO("خط القاهرة الجريء (Cairo)"),
  IBM_ARABIC("خط IBM Plex العربي"),
}

@Serializable
data class ThumbnailStudioConfig(
  val headline: String = "عنوان الفيديو الجذاب هنا",
  val badgeText: String = "حصري 2026",
  val stickerEmoji: String = "🔥",
  val qrContent: String = "",
  val fontFamily: ThumbnailFontFamily = ThumbnailFontFamily.CAIRO,
  val primaryColorArgb: Int = 0xFFE5B95C.toInt(),
  val accentColorArgb: Int = 0xFF38BDF8.toInt(),
  val vignetteStrength: Float = 0.55f,
  val brightnessBoost: Float = 1.08f,
  val export1080p: Boolean = true,
)

@Serializable
enum class SplitScreenLayoutMode(val labelAr: String, val aspectRatio: AspectRatioPreset) {
  LEFT_RIGHT("جنباً إلى جنب (16:9)", AspectRatioPreset.RATIO_16_9),
  TOP_BOTTOM("أعلى وأسفل (9:16)", AspectRatioPreset.RATIO_9_16),
}

@Serializable
enum class SplitAudioSourceMode(val labelAr: String) {
  FIRST_ONLY("صوت الفيديو الأول"),
  SECOND_ONLY("صوت الفيديو الثاني"),
  MIX_BOTH("دمج الصوتين معاً"),
}

@Serializable
data class SplitScreenVideoConfig(
  val layout: SplitScreenLayoutMode = SplitScreenLayoutMode.LEFT_RIGHT,
  val audioMode: SplitAudioSourceMode = SplitAudioSourceMode.MIX_BOTH,
  val durationCapSec: Int = 20,
  val gapPx: Int = 8,
  val labelA: String = "المشهد أ",
  val labelB: String = "المشهد ب",
)

@Serializable
enum class DeviceBezelStyle(val labelAr: String, val frameColorArgb: Long, val accentArgb: Long) {
  TITANIUM_PRO("تيتانيوم احترافي داكن", 0xFF272B36, 0xFF64748B),
  CHAMPAGNE_GOLD("ذهبي شامبانيا فاخر", 0xFF8C6B32, 0xFFE5B95C),
  OBSIDIAN_MINIMAL("أسود سينمائي رفيع", 0xFF11131A, 0xFF38BDF8),
}

@Serializable
data class DeviceMockupConfig(
  val bezelStyle: DeviceBezelStyle = DeviceBezelStyle.TITANIUM_PRO,
  val titleOverlay: String = "عرض احترافي على الهاتف",
  val showDynamicIsland: Boolean = true,
  val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_9_16,
  val backdropColorArgb: Long = 0xFF0A0F1D,
  val durationCapSec: Int = 25,
)
