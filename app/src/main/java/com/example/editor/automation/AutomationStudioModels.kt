package com.example.editor.automation

import com.example.editor.AspectRatioPreset
import kotlinx.serialization.Serializable

@Serializable
enum class SlideshowTransition(val labelAr: String) {
  CROSSFADE("تلاشي متداخل"),
  SLIDE_LEFT("انزلاق جانبي"),
  ZOOM_IN("تقريب كين بيرنز"),
  FADE_BLACK("وميض أسود سينمائي"),
  WIPE_RADIAL("مسح دائري"),
  NONE("قطع مباشر (Cut)"),
}

@Serializable
enum class SlideshowReelTemplate(
  val labelAr: String,
  val aspectRatio: AspectRatioPreset,
  val defaultTransition: SlideshowTransition,
  val defaultSlideMs: Long,
  val bgColorArgb: Long,
  val accentColorArgb: Long,
) {
  TIKTOK_FAST(
    labelAr = "تيك توك سريع (9:16)",
    aspectRatio = AspectRatioPreset.RATIO_9_16,
    defaultTransition = SlideshowTransition.ZOOM_IN,
    defaultSlideMs = 1400L,
    bgColorArgb = 0xFF0A0F1D,
    accentColorArgb = 0xFFE5B95C,
  ),
  REELS_CINEMATIC(
    labelAr = "ريلز سينمائي (9:16)",
    aspectRatio = AspectRatioPreset.RATIO_9_16,
    defaultTransition = SlideshowTransition.CROSSFADE,
    defaultSlideMs = 2400L,
    bgColorArgb = 0xFF101320,
    accentColorArgb = 0xFF38BDF8,
  ),
  MEMORIES_WIDE(
    labelAr = "ذكريات عريضة (16:9)",
    aspectRatio = AspectRatioPreset.RATIO_16_9,
    defaultTransition = SlideshowTransition.FADE_BLACK,
    defaultSlideMs = 3000L,
    bgColorArgb = 0xFF0E1118,
    accentColorArgb = 0xFFF59E0B,
  ),
  SQUARE_ALBUM(
    labelAr = "ألبوم مربع (1:1)",
    aspectRatio = AspectRatioPreset.RATIO_1_1,
    defaultTransition = SlideshowTransition.SLIDE_LEFT,
    defaultSlideMs = 2200L,
    bgColorArgb = 0xFF151828,
    accentColorArgb = 0xFF10B981,
  ),
}

@Serializable
data class SlideshowSlideItem(
  val id: String,
  val imageUriString: String,
  val caption: String = "",
  val durationMs: Long = 2200L,
)

@Serializable
data class SlideshowConfig(
  val title: String = "عرض صور فيديوهاتك",
  val template: SlideshowReelTemplate = SlideshowReelTemplate.REELS_CINEMATIC,
  val transition: SlideshowTransition = SlideshowTransition.CROSSFADE,
  val transitionDurationMs: Long = 450L,
  val fps: Int = 30,
  val targetHeightPx: Int = 1080,
  val beatSyncEnabled: Boolean = true,
  val kenBurnsMotion: Boolean = true,
  val audioUriString: String = "",
)

@Serializable
data class BeatSyncAnalysis(
  val estimatedBpm: Int = 120,
  val beatTimestampsMs: List<Long> = emptyList(),
  val peakStrengths: List<Float> = emptyList(),
  val durationMs: Long = 0L,
)

@Serializable
enum class CollageGridLayout(val labelAr: String, val cellCount: Int) {
  SPLIT_2_H("انقسام أفقي (2)", 2),
  SPLIT_2_V("انقسام عمودي (2)", 2),
  GRID_3_HERO("شبكة ثلاثية (3)", 3),
  QUAD_4("شبكة رباعية (4)", 4),
  GRID_6("شبكة سداسية (6)", 6),
}

@Serializable
enum class CollageAnimationStyle(val labelAr: String) {
  BREATHING_ZOOM("تكبير نبضي ناعم"),
  STAGGER_REVEAL("ظهور متتابع"),
  PAN_DRIFT("انسياب بانورامي"),
}

@Serializable
data class CollageConfig(
  val title: String = "تجميع صور متحرك",
  val layout: CollageGridLayout = CollageGridLayout.QUAD_4,
  val animationStyle: CollageAnimationStyle = CollageAnimationStyle.BREATHING_ZOOM,
  val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_9_16,
  val durationMs: Long = 6000L,
  val gapPx: Int = 16,
  val cornerRadiusPx: Float = 26f,
  val bgColorArgb: Long = 0xFF090D16,
  val borderColorArgb: Long = 0xFFE5B95C,
  val audioUriString: String = "",
)

@Serializable
data class HighlightCandidateClip(
  val sourceUriString: String,
  val displayName: String,
  val totalDurationMs: Long,
  val highlightStartMs: Long,
  val highlightEndMs: Long,
  val visualScore: Float,
)

@Serializable
data class HighlightReelConfig(
  val title: String = "ملخص المجلد التلقائي",
  val targetDurationSec: Int = 20,
  val clipSegmentMs: Long = 2200L,
  val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_9_16,
  val beatSyncWithAudio: Boolean = true,
  val audioUriString: String = "",
)

@Serializable
enum class CaptureStudioMode(val labelAr: String) {
  TIME_LAPSE("فاصل زمني (Time-Lapse)"),
  STOP_MOTION("إيقاف الحركة (Stop-Motion)"),
}

@Serializable
data class StopMotionFrame(
  val id: String,
  val uriString: String,
  val capturedAtMs: Long,
)

@Serializable
data class TimeLapseConfig(
  val mode: CaptureStudioMode = CaptureStudioMode.TIME_LAPSE,
  val intervalSec: Float = 2.0f,
  val maxFrames: Int = 60,
  val playbackFps: Int = 24,
  val onionSkinEnabled: Boolean = true,
  val onionSkinAlpha: Float = 0.38f,
  val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_9_16,
)

@Serializable
enum class TextToVideoTheme(
  val labelAr: String,
  val bgStartArgb: Long,
  val bgEndArgb: Long,
  val accentArgb: Long,
  val textArgb: Long,
) {
  ROYAL_GOLD("ذهبي فاخر", 0xFF0B1020, 0xFF1B142C, 0xFFE5B95C, 0xFFFFFFFF),
  NEWS_BREAK("إخباري عاجل", 0xFF160B12, 0xFF33111E, 0xFFEF4444, 0xFFFFFFFF),
  TECH_CYAN("تقني نيون", 0xFF071926, 0xFF0F2D3D, 0xFF38BDF8, 0xFFF8FAFC),
  WARM_PAPER("مقالي دافئ", 0xFF1E1915, 0xFF342A21, 0xFFF59E0B, 0xFFFEF3C7),
}

@Serializable
data class TextSlideItem(
  val index: Int,
  val text: String,
  val durationMs: Long,
  val synthesizedWavPath: String? = null,
)

@Serializable
data class TextToVideoConfig(
  val title: String = "فيديو مقالي بالذكاء الصوتي",
  val scriptText: String = "",
  val theme: TextToVideoTheme = TextToVideoTheme.ROYAL_GOLD,
  val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_9_16,
  val enableTtsNarration: Boolean = true,
  val ttsLanguageTag: String = "ar",
  val ttsSpeechRate: Float = 1.0f,
  val showProgressBar: Boolean = true,
)

@Serializable
enum class PromoTemplateStyle(val labelAr: String, val accentArgb: Long) {
  FLASH_SALE("عرض خاطف جريء", 0xFFEF4444),
  LUXURY_LAUNCH("إطلاق منتج فاخر", 0xFFE5B95C),
  APP_SHOWCASE("تعريف سريع بتطبيق", 0xFF38BDF8),
}

@Serializable
data class PromoConfig(
  val headline: String = "منتجك الجديد بأعلى جودة",
  val badgeText: String = "عرض خاص 30%",
  val feature1: String = "تصميم عصري فائق السلاسة",
  val feature2: String = "أداء سريع وموثوق يومياً",
  val feature3: String = "ضمان كامل وتجربة مجانية",
  val ctaText: String = "اطلب الآن من الرابط بالوصف",
  val style: PromoTemplateStyle = PromoTemplateStyle.LUXURY_LAUNCH,
  val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_9_16,
  val durationSec: Int = 12,
  val audioUriString: String = "",
)

@Serializable
enum class GeneratorWidgetStyle(val labelAr: String) {
  TOP_PROGRESS_BAR("شريط تقدم علوي متدرج"),
  SEGMENTED_REELS_BAR("شريط مقسم للستوري والريلز"),
  CIRCULAR_RING_TIMER("مؤقت حلقي دائري"),
  BIG_COUNTDOWN("عداد تنازلي كبير 10..0"),
}

@Serializable
data class OverlayGeneratorConfig(
  val style: GeneratorWidgetStyle = GeneratorWidgetStyle.CIRCULAR_RING_TIMER,
  val durationSec: Int = 10,
  val labelText: String = "انتظر المفاجأة...",
  val accentColorArgb: Long = 0xFFE5B95C,
  val bgColorArgb: Long = 0xFF090D16,
  val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_9_16,
)

@Serializable
enum class VideoCodecChoice(val labelAr: String, val mimeType: String) {
  H264("H.264 (توافق شامل)", "video/avc"),
  HEVC("HEVC / H.265 (توفير 50% من الحجم)", "video/hevc"),
}

@Serializable
enum class CompressionPlatformPreset(
  val labelAr: String,
  val targetHeightPx: Int,
  val videoBitrateKbps: Int,
  val audioBitrateKbps: Int,
  val codec: VideoCodecChoice,
  val maxSizeMbHint: Double? = null,
) {
  WHATSAPP("واتساب (سريع وخفيف)", 720, 1800, 96, VideoCodecChoice.H264, 16.0),
  TELEGRAM("تيليجرام (دقة عالية)", 1080, 4200, 128, VideoCodecChoice.HEVC),
  INSTAGRAM_REELS("إنستغرام / تيك توك", 1080, 5000, 128, VideoCodecChoice.H264),
  YOUTUBE_HD("يوتيوب 1080p", 1080, 8000, 192, VideoCodecChoice.H264),
  ARCHIVE_HEVC("أرشفة HEVC فائقة التوفير", 1080, 2600, 96, VideoCodecChoice.HEVC),
  CUSTOM("مخصص", 720, 2500, 128, VideoCodecChoice.H264),
}

@Serializable
data class CompressionConfig(
  val preset: CompressionPlatformPreset = CompressionPlatformPreset.WHATSAPP,
  val codec: VideoCodecChoice = VideoCodecChoice.H264,
  val targetHeightPx: Int = 720,
  val videoBitrateKbps: Int = 1800,
  val audioBitrateKbps: Int = 96,
  val targetFileSizeMb: Double? = null,
)

data class CompressionPlan(
  val effectiveHeightPx: Int,
  val videoBitrateBps: Int,
  val audioBitrateBps: Int,
  val estimatedSizeBytes: Long,
  val estimatedSavingPercent: Int,
  val warningMessage: String? = null,
)

@Serializable
enum class VideoSplitMode(val labelAr: String) {
  STATUS_30S("حالات واتساب (30 ثانية)"),
  STATUS_60S("ريلز / حالات (60 ثانية)"),
  BY_DURATION_SEC("حسب مدة محددة (ثوانٍ)"),
  BY_COUNT("حسب عدد الأجزاء"),
  BY_SIZE_MB("حسب الحجم (ميجابايت)"),
  BY_CHAPTERS("حسب الفصول"),
}

@Serializable
data class VideoSplitSegment(
  val index: Int,
  val label: String,
  val startMs: Long,
  val endMs: Long,
)

@Serializable
enum class LosslessContainerFormat(val labelAr: String, val extension: String) {
  MP4("MP4 (عالمي)", "mp4"),
  MOV("MOV (QuickTime / Apple)", "mov"),
  MKV("MKV (Matroska)", "mkv"),
}

@Serializable
enum class LosslessToolType(val labelAr: String) {
  REMUX_CONTAINER("تغيير الحاوية (MP4 / MKV / MOV)"),
  REPLACE_AUDIO("استبدال الصوت السريع بدون ترميز الفيديو"),
  FIX_ROTATION("إصلاح التدوير (0° / 90° / 180° / 270°)"),
  FAST_START_MOOV("تهيئة MP4 للبث الفوري (Fast-Start moov)"),
}

@Serializable
enum class BatchJobKind(val labelAr: String) {
  BATCH_COMPRESS("ضغط جماعي ذكي"),
  MULTI_ASPECT_EXPORT("تصدير متعدد المقاسات (16:9 + 9:16 + 1:1)"),
  INTRO_OUTRO_STAMP("ختم المقدمة والخاتمة الجماعي"),
  BATCH_SPLIT("تقسيم الفيديو متعدد الأوضاع"),
  LOSSLESS_FAST_START("تهيئة Fast-Start moov جماعية"),
}

@Serializable
data class BatchJobPayload(
  val kind: BatchJobKind,
  val title: String,
  val sourceUris: List<String>,
  val introUri: String? = null,
  val outroUri: String? = null,
  val compressionConfig: CompressionConfig = CompressionConfig(),
  val splitMode: VideoSplitMode = VideoSplitMode.STATUS_30S,
  val splitParamValue: Int = 30,
  val aspectRatios: List<AspectRatioPreset> =
    listOf(AspectRatioPreset.RATIO_16_9, AspectRatioPreset.RATIO_9_16, AspectRatioPreset.RATIO_1_1),
  val saveFolderUri: String? = null,
)
