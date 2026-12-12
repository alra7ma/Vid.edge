package com.example.capture

import kotlinx.serialization.Serializable

@Serializable
enum class ScreenRecordResolution(val labelAr: String, val shortSidePx: Int) {
  HD_720P("720p HD", 720),
  FHD_1080P("1080p Full HD", 1080),
}

@Serializable
enum class ScreenRecordAudioMode(val labelAr: String) {
  NONE("بدون صوت"),
  MIC_ONLY("الميكروفون فقط"),
  INTERNAL_SYSTEM("صوت النظام الداخلي (API 29+)"),
  BOTH_MIC_AND_SYSTEM("الميكروفون + صوت النظام"),
}

@Serializable
data class ScreenRecorderConfig(
  val resolution: ScreenRecordResolution = ScreenRecordResolution.HD_720P,
  val fps: Int = 30,
  val audioMode: ScreenRecordAudioMode = ScreenRecordAudioMode.MIC_ONLY,
  val showFloatingOverlay: Boolean = true,
  val videoBitrateMbps: Int = 8,
)

data class ScreenRecorderState(
  val isRecording: Boolean = false,
  val isPaused: Boolean = false,
  val elapsedMs: Long = 0L,
  val lastOutputUri: String = "",
  val lastOutputName: String = "",
  val lastOutputBytes: Long = 0L,
  val errorMessage: String? = null,
)

@Serializable
data class SlateConfig(
  val projectTitle: String = "حلقة جديدة — فيديوهاتك",
  val sceneNumber: String = "01",
  val takeNumber: Int = 1,
  val directorName: String = "المخرج",
  val fpsLabel: String = "30 FPS",
  val cameraLabel: String = "CAM A",
)

@Serializable
enum class ReactionLayoutMode(val labelAr: String) {
  TOP_RIGHT_PIP("نافذة علوية يمين"),
  BOTTOM_LEFT_PIP("نافذة سفلية يسار"),
  SIDE_BY_SIDE("جنباً إلى جنب (16:9)"),
  SPLIT_VERTICAL("أعلى وأسفل (9:16)"),
}

@Serializable
enum class CameraColorFilter(val labelAr: String) {
  NONE("طبيعي"),
  CINEMA_WARM("سينما دافئة"),
  MONOCHROME("أبيض وأسود"),
  VIVID_STUDIO("ألوان مشبعة"),
  TEAL_ORANGE("سينمائي تيل وبرتقالي"),
}

@Serializable
enum class SelfieBgMode(val labelAr: String) {
  BLUR("ضبابية الخلفية"),
  SOLID_COLOR("لون استوديو موحد"),
  CUSTOM_IMAGE("صورة خلفية مخصصة"),
  TRANSPARENT_STICKER("ملصق شفاف PNG"),
}

@Serializable
data class SelfieSegmentationConfig(
  val bgMode: SelfieBgMode = SelfieBgMode.BLUR,
  val blurRadiusPx: Int = 22,
  val solidColorArgb: Int = 0xFF0E172A.toInt(),
  val customBgImageUri: String = "",
)

data class AudioInputDeviceUi(
  val id: Int,
  val name: String,
  val typeLabelAr: String,
)

data class CameraTelemetrySnapshot(
  val lumaHistogram: List<Float> = List(24) { 0f },
  val overexposedPercent: Float = 0f,
  val focusSharpnessPercent: Int = 0,
  val motionDeltaPercent: Float = 0f,
  val zebraCellsNormalized: List<Pair<Float, Float>> = emptyList(),
  val focusPeakingNormalized: List<Pair<Float, Float>> = emptyList(),
)
