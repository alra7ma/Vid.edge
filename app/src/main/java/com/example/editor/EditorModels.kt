package com.example.editor

import kotlinx.serialization.Serializable

@Serializable
enum class EditMode(val labelAr: String) {
  RIPPLE("مغناطيسي (Ripple)"),
  OVERWRITE("استبدال (Overwrite)"),
}

@Serializable
enum class AspectRatioPreset(val labelAr: String, val ratioTag: String, val widthRatio: Float, val heightRatio: Float) {
  RATIO_16_9("سينمائي", "16:9", 16f, 9f),
  RATIO_9_16("طولي Reels", "9:16", 9f, 16f),
  RATIO_1_1("مربع", "1:1", 1f, 1f),
  RATIO_4_5("بورتريه IG", "4:5", 4f, 5f),
  RATIO_235_1("أنمورفيك", "2.35:1", 2.35f, 1f),
  FREE("حر", "Free", 0f, 0f),
}

@Serializable
enum class GuideOverlayMode(val labelAr: String) {
  NONE("بدون شبكة"),
  RULE_OF_THIRDS("قاعدة التثليث"),
  GOLDEN_RATIO("النسبة الذهبية"),
  SAFE_ZONES("مناطق الأمان"),
}

@Serializable
enum class SpeedRampPreset(val labelAr: String) {
  CONSTANT("سرعة ثابتة"),
  MONTAGE_HERO("بطل المونتاج (سريع ← بطيء ← سريع)"),
  BULLET_TIME("لحظة رصاصة (بطيء جداً بالوسط)"),
  RAMP_IN("تسارع متدرج"),
  RAMP_OUT("تباطؤ متدرج"),
  PULSE("نبض إيقاعي"),
}

@Serializable
data class SpeedKeyframe(
  val fraction: Float,
  val speed: Float,
)

@Serializable
data class NormalizedCropRect(
  val left: Float = -1f,
  val right: Float = 1f,
  val bottom: Float = -1f,
  val top: Float = 1f,
) {
  val isDefault: Boolean
    get() = left <= -0.99f && right >= 0.99f && bottom <= -0.99f && top >= 0.99f
}

@Serializable
data class KenBurnsConfig(
  val enabled: Boolean = false,
  val startScale: Float = 1.0f,
  val endScale: Float = 1.24f,
  val startPanX: Float = 0f,
  val startPanY: Float = 0f,
  val endPanX: Float = 0.04f,
  val endPanY: Float = -0.04f,
)

@Serializable
data class JumpPunchInConfig(
  val enabled: Boolean = false,
  val startOffsetMs: Long = 1000L,
  val durationMs: Long = 1800L,
  val scale: Float = 1.38f,
)

@Serializable
data class MotionSampleDto(
  val timeMs: Long,
  val dxNorm: Float,
  val dyNorm: Float,
)

@Serializable
data class LongRangeDto(
  val startMs: Long,
  val endMs: Long,
)

@Serializable
data class ClipAttributes(
  val speed: Float = 1.0f,
  val speedRampPreset: SpeedRampPreset = SpeedRampPreset.CONSTANT,
  val speedKeyframes: List<SpeedKeyframe> = emptyList(),
  val frameBlendingSlowMo: Boolean = false,
  val rotationDegrees: Float = 0f,
  val flipHorizontal: Boolean = false,
  val flipVertical: Boolean = false,
  val cropRect: NormalizedCropRect = NormalizedCropRect(),
  val stabilizeEis: Boolean = false,
  val eisStrength: Float = 0.65f,
  val kenBurns: KenBurnsConfig = KenBurnsConfig(),
  val jumpPunchIn: JumpPunchInConfig = JumpPunchInConfig(),
  val volume: Float = 1.0f,
  val isMuted: Boolean = false,
  val isReversed: Boolean = false,
  val isBoomerang: Boolean = false,
  // Phase 5 extensions
  val transformKeyframes: List<TransformKeyframe> = emptyList(),
  val transitionIn: ClipTransition = ClipTransition(),
  val chromaKey: ChromaKeyConfig = ChromaKeyConfig(),
  val perspectiveWarp: PerspectiveWarpConfig = PerspectiveWarpConfig(),
  val shapeMask: ShapeMaskConfig = ShapeMaskConfig(),
  val blendMode: BlendModeType = BlendModeType.NORMAL,
  val colorGrading: ColorGradingConfig = ColorGradingConfig(),
  val shaderType: GlslShaderType = GlslShaderType.NONE,
  val shaderIntensity: Float = 0.72f,
  val proceduralBg: ProceduralBgType = ProceduralBgType.NONE,
  // Phase 6 extensions (Vision, Auto Reframe, Privacy Blur, Video Matte)
  val autoFaceBlurEnabled: Boolean = false,
  val faceBlurIntensity: Float = 0.85f,
  val trackedFaces: List<TrackedFaceCluster> = emptyList(),
  val trackedObjects: List<TrackedObjectPath> = emptyList(),
  val autoReframe: AutoReframeConfig = AutoReframeConfig(),
  val manualBlurRegions: List<ManualBlurRegion> = emptyList(),
  val textMatteLayer: TextLayerConfig? = null,
)

@Serializable
enum class TrackType(val labelAr: String) {
  MAIN_VIDEO("المسار الرئيسي"),
  OVERLAY_VIDEO("طبقة الشروحات"),
  AUDIO("مسار الصوت"),
}

@Serializable
data class TimelineClip(
  val id: String,
  val trackType: TrackType = TrackType.MAIN_VIDEO,
  val sourceUri: String,
  val proxyUri: String? = null,
  val reversedCacheUri: String? = null,
  val displayName: String,
  val sourceDurationMs: Long,
  val trimStartMs: Long = 0L,
  val trimEndMs: Long = sourceDurationMs,
  val timelineStartMs: Long = 0L,
  val linkedParentClipId: String? = null,
  val isFreezeFrame: Boolean = false,
  val freezeImageUri: String? = null,
  val freezeDurationMs: Long = 2000L,
  val isProceduralGenerator: Boolean = false,
  val compoundGroupId: String? = null,
  val compoundGroupTitle: String? = null,
  val sourceWidth: Int = 1920,
  val sourceHeight: Int = 1080,
  val sourceBitrateBps: Long = 8_000_000L,
  val attributes: ClipAttributes = ClipAttributes(),
  val detectedSceneCutsMs: List<Long> = emptyList(),
  val detectedBlackRangesMs: List<LongRangeDto> = emptyList(),
  val motionOffsets: List<MotionSampleDto> = emptyList(),
) {
  val sourceSpanMs: Long
    get() =
      if (isFreezeFrame) freezeDurationMs.coerceAtLeast(300L)
      else (trimEndMs - trimStartMs).coerceAtLeast(250L)

  val activePlaybackUri: String
    get() =
      if (isFreezeFrame && !freezeImageUri.isNullOrBlank()) freezeImageUri
      else sourceUri
}

@Serializable
data class CompoundGroup(
  val id: String,
  val title: String,
  val collapsed: Boolean = false,
  val memberClipIds: List<String> = emptyList(),
)

@Serializable
data class BeatGridConfig(
  val enabled: Boolean = false,
  val bpm: Int = 120,
  val beatsPerCut: Int = 2,
  val snapToGrid: Boolean = true,
) {
  val beatIntervalMs: Long
    get() = (60_000L / bpm.coerceIn(40, 240)).coerceAtLeast(250L)

  val autoCutIntervalMs: Long
    get() = (beatIntervalMs * beatsPerCut.coerceIn(1, 16)).coerceAtLeast(300L)
}

@Serializable
data class TimelineProjectState(
  val projectId: Long = 0L,
  val title: String = "مشروع مونتاج جديد",
  val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_16_9,
  val targetFps: Int = 30,
  val targetHeightPx: Int = 1080,
  val hdrToSdr: Boolean = true,
  val editMode: EditMode = EditMode.RIPPLE,
  val useProxyPreview: Boolean = true,
  val exportOriginal4K: Boolean = true,
  val losslessFastTrim: Boolean = false,
  val broadcastZebraWarning: Boolean = false,
  val guideOverlay: GuideOverlayMode = GuideOverlayMode.NONE,
  val beatGrid: BeatGridConfig = BeatGridConfig(),
  val clips: List<TimelineClip> = emptyList(),
  val compoundGroups: List<CompoundGroup> = emptyList(),
  // Phase 6 project-wide layers, overlays, chapters & SRT subtitles
  val textLayers: List<TextLayerConfig> = emptyList(),
  val motionTemplates: List<MotionTemplateLayer> = emptyList(),
  val pathDrawings: List<PathDrawLayer> = emptyList(),
  val chapters: List<VideoChapter> = emptyList(),
  val chapterProgressBar: ChapterProgressBarConfig = ChapterProgressBarConfig(),
  val qrOverlay: QrOverlayConfig = QrOverlayConfig(),
  val timecodeStamp: TimecodeStampConfig = TimecodeStampConfig(),
  val watermark: WatermarkConfig = WatermarkConfig(),
  val subtitles: List<EditorSubtitleCue> = emptyList(),
  val subtitleStyle: SubtitleBurnInConfig = SubtitleBurnInConfig(),
)

@Serializable
data class EditorPresetTemplatePayload(
  val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_16_9,
  val targetFps: Int = 30,
  val targetHeightPx: Int = 1080,
  val hdrToSdr: Boolean = true,
  val beatGrid: BeatGridConfig = BeatGridConfig(),
  val defaultAttributes: ClipAttributes = ClipAttributes(),
)

@Serializable
data class PortableProjectBundle(
  val formatVersion: Int = 1,
  val exportedAtMs: Long = System.currentTimeMillis(),
  val project: TimelineProjectState,
  val notes: String = "حزمة مشروع تطبيق فيديوهاتك",
)

data class RenderEstimate(
  val estimatedDurationMs: Long,
  val estimatedSizeBytes: Long,
  val estimatedRenderSeconds: Int,
  val modeLabelAr: String,
  val willLosslessTransmux: Boolean,
)
