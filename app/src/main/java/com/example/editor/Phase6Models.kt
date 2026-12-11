package com.example.editor

import kotlinx.serialization.Serializable

@Serializable
enum class EditorFontChoice(val labelAr: String) {
  CAIRO("القاهرة (Cairo)"),
  IBM_PLEX("آي بي إم عربي (IBM Plex)"),
  JETBRAINS_MONO("رقمي تقني (JetBrains Mono)"),
}

@Serializable
enum class TextAnimationType(val labelAr: String) {
  NONE("ثابت"),
  TYPEWRITER("آلة كاتبة"),
  FADE("تلاشي ناعم"),
  SLIDE_UP("انزلاق للأعلى"),
  CURVED_ARC("نص منحني (قوس)"),
}

@Serializable
enum class OverlayCorner(val labelAr: String) {
  TOP_RIGHT("أعلى اليمين"),
  TOP_LEFT("أعلى اليسار"),
  BOTTOM_RIGHT("أسفل اليمين"),
  BOTTOM_LEFT("أسفل اليسار"),
  CENTER("المنتصف"),
}

@Serializable
data class NormalizedBoxKeyframe(
  val timeFraction: Float = 0f,
  val centerX: Float = 0.5f,
  val centerY: Float = 0.5f,
  val widthNorm: Float = 0.22f,
  val heightNorm: Float = 0.22f,
)

@Serializable
data class TimedNormalizedBox(
  val timeMs: Long,
  val centerX: Float,
  val centerY: Float,
  val widthNorm: Float,
  val heightNorm: Float,
)

@Serializable
data class TrackedFaceCluster(
  val clusterId: Int,
  val labelAr: String,
  val sampleCenterX: Float,
  val sampleCenterY: Float,
  val sampleWidthNorm: Float,
  val sampleHeightNorm: Float,
  val excludedFromBlur: Boolean = false,
  val detections: List<TimedNormalizedBox> = emptyList(),
)

@Serializable
enum class ObjectAttachMode(val labelAr: String) {
  BLUR("تغبيش متتبع"),
  ARROW_TAG("سهم متتبع"),
  TEXT_LABEL("تسمية فوق الجسم"),
}

@Serializable
data class TrackedObjectPath(
  val trackingId: Int,
  val labelAr: String,
  val attachMode: ObjectAttachMode = ObjectAttachMode.ARROW_TAG,
  val customLabelText: String = "نقطة مهمة",
  val accentColorArgb: Long = 0xFFE5B95C,
  val samples: List<TimedNormalizedBox> = emptyList(),
)

@Serializable
data class ReframeSample(
  val timeMs: Long,
  val centerXNorm: Float,
)

@Serializable
data class AutoReframeConfig(
  val enabled: Boolean = false,
  val samples: List<ReframeSample> = emptyList(),
)

@Serializable
data class SmilingFrameCandidate(
  val timestampMs: Long,
  val smileScore: Float,
  val previewUriString: String,
)

@Serializable
data class ManualBlurRegion(
  val id: String,
  val title: String = "تغبيش مخصص",
  val startMs: Long = 0L,
  val endMs: Long = 5000L,
  val intensity: Float = 0.85f,
  val keyframes: List<NormalizedBoxKeyframe> = listOf(NormalizedBoxKeyframe()),
)

@Serializable
data class TextLayerConfig(
  val id: String,
  val text: String = "عنوان عربي احترافي",
  val font: EditorFontChoice = EditorFontChoice.CAIRO,
  val fontSizeSp: Float = 38f,
  val textColorArgb: Long = 0xFFFFFFFF,
  val strokeColorArgb: Long = 0xFF090D16,
  val strokeWidthPx: Float = 6f,
  val shadowColorArgb: Long = 0xAA000000,
  val shadowRadiusPx: Float = 10f,
  val glowColorArgb: Long = 0xFF38BDF8,
  val glowRadiusPx: Float = 0f,
  val animation: TextAnimationType = TextAnimationType.FADE,
  val posX: Float = 0.5f,
  val posY: Float = 0.78f,
  val startMs: Long = 0L,
  val endMs: Long = 5000L,
  val useVideoMatte: Boolean = false,
  val matteBackdropArgb: Long = 0xFF060910,
)

@Serializable
enum class MotionTemplateType(val labelAr: String) {
  INTRO_LUXURY("شاشة بداية فخمة"),
  OUTRO_SUBSCRIBE("شاشة نهاية ومتابعة"),
  LOWER_THIRD("شريط تعريفي سفلي"),
  FOLLOW_POPUP("رسوم متابعين وإعجاب"),
  QUOTE_CARD("بطاقة اقتباس"),
  STATS_CARD("بطاقة إحصائية متحركة"),
}

@Serializable
data class MotionTemplateLayer(
  val id: String,
  val type: MotionTemplateType,
  val primaryTitle: String,
  val secondarySubtitle: String = "",
  val accentColorArgb: Long = 0xFFE5B95C,
  val startMs: Long = 0L,
  val durationMs: Long = 3500L,
)

@Serializable
data class VideoChapter(
  val id: String,
  val startMs: Long,
  val title: String,
)

@Serializable
data class ChapterProgressBarConfig(
  val enabled: Boolean = false,
  val accentColorArgb: Long = 0xFFE5B95C,
  val showTitlePill: Boolean = true,
)

@Serializable
enum class PathBrushStyle(val labelAr: String) {
  SOLID_PEN("قلم رسم متصل"),
  NEON_HIGHLIGHT("تظليل نيون متوهج"),
  DASHED_ARROW("سهم مسار متقطع"),
}

@Serializable
data class NormalizedPoint(
  val x: Float,
  val y: Float,
)

@Serializable
data class PathDrawLayer(
  val id: String,
  val title: String = "رسم توضيحي",
  val points: List<NormalizedPoint> = emptyList(),
  val colorArgb: Long = 0xFFE5B95C,
  val strokeWidthDp: Float = 5f,
  val brushStyle: PathBrushStyle = PathBrushStyle.NEON_HIGHLIGHT,
  val startMs: Long = 0L,
  val endMs: Long = 5000L,
  val animateReveal: Boolean = true,
)

@Serializable
data class QrOverlayConfig(
  val enabled: Boolean = false,
  val contentUrl: String = "https://videhatak.app",
  val caption: String = "امسح للانتقال للرابط",
  val corner: OverlayCorner = OverlayCorner.BOTTOM_LEFT,
  val sizeFraction: Float = 0.16f,
)

@Serializable
enum class TimecodeStampStyle(val labelAr: String) {
  TIMECODE_SMPTE("كود زمني SMPTE"),
  ELAPSED_SECONDS("الوقت المنقضي"),
  REC_CAM_DATE("طابع كاميرا + تاريخ"),
}

@Serializable
data class TimecodeStampConfig(
  val enabled: Boolean = false,
  val style: TimecodeStampStyle = TimecodeStampStyle.TIMECODE_SMPTE,
  val corner: OverlayCorner = OverlayCorner.TOP_LEFT,
  val dateLabel: String = "2026-12-11",
)

@Serializable
data class WatermarkConfig(
  val enabled: Boolean = false,
  val text: String = "@VidehatakStudio",
  val isBouncing: Boolean = false,
  val opacity: Float = 0.45f,
  val corner: OverlayCorner = OverlayCorner.TOP_RIGHT,
)

@Serializable
data class EditorSubtitleCue(
  val id: String,
  val startMs: Long,
  val endMs: Long,
  val text: String,
)

@Serializable
data class SubtitleBurnInConfig(
  val burnInEnabled: Boolean = true,
  val karaokeWordHighlight: Boolean = true,
  val font: EditorFontChoice = EditorFontChoice.CAIRO,
  val fontSizeSp: Float = 26f,
  val textColorArgb: Long = 0xFFFFFFFF,
  val highlightColorArgb: Long = 0xFFE5B95C,
  val bgBoxArgb: Long = 0xAA090D16,
)

data class AudioSyncResult(
  val offsetMs: Long,
  val confidence: Float,
  val targetClipId: String,
)
