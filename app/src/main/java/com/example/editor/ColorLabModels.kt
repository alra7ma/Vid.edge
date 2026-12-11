package com.example.editor

import kotlinx.serialization.Serializable

@Serializable
enum class EasingCurve(val labelAr: String) {
  LINEAR("خطي (Linear)"),
  EASE_IN_OUT("انسيابي (Ease In-Out)"),
  BOUNCE("ارتدادي (Bounce)"),
  SPRING("نابض (Spring)"),
}

@Serializable
data class TransformKeyframe(
  val id: String,
  val timeFraction: Float, // 0f..1f within clip
  val posX: Float = 0f, // -1f..1f
  val posY: Float = 0f, // -1f..1f
  val scale: Float = 1f, // 0.2f..3.0f
  val rotationDeg: Float = 0f, // -180f..180f
  val opacity: Float = 1f, // 0f..1f
  val easing: EasingCurve = EasingCurve.EASE_IN_OUT,
)

@Serializable
enum class TransitionType(val labelAr: String, val shaderId: Int) {
  NONE("بدون انتقال", 0),
  CROSS_DISSOLVE("ذوبان متداخل (Cross-Dissolve)", 1),
  FADE_BLACK("تلاشي للأسود (Fade)", 2),
  WIPE_LEFT("مسح أفقي (Wipe)", 3),
  WIPE_RIGHT("مسح عكسي (Wipe Rev)", 4),
  RADIAL_REVEAL("كشف دائري (Radial)", 5),
  SLIDE_LEFT("انزلاق سينمائي (Slide)", 6),
  ZOOM_IN("تقريب انتقالي (Zoom)", 7),
  DIAGONAL("مسح مائل (Diagonal)", 8),
}

@Serializable
data class ClipTransition(
  val type: TransitionType = TransitionType.NONE,
  val durationMs: Long = 700L,
)

@Serializable
enum class ChromaScreenPreset(val labelAr: String, val r: Float, val g: Float, val b: Float) {
  GREEN("شاشة خضراء", 0.0f, 0.78f, 0.28f),
  BLUE("شاشة زرقاء", 0.0f, 0.30f, 0.85f),
  CUSTOM("لون مخصص", 0.0f, 0.78f, 0.28f),
}

@Serializable
data class ChromaKeyConfig(
  val enabled: Boolean = false,
  val preset: ChromaScreenPreset = ChromaScreenPreset.GREEN,
  val keyR: Float = 0.0f,
  val keyG: Float = 0.78f,
  val keyB: Float = 0.28f,
  val similarity: Float = 0.34f,
  val edgeFeather: Float = 0.14f,
  val spillSuppression: Float = 0.65f,
)

@Serializable
data class PerspectiveWarpConfig(
  val enabled: Boolean = false,
  val topLeftX: Float = 0f,
  val topLeftY: Float = 0f,
  val topRightX: Float = 0f,
  val topRightY: Float = 0f,
  val bottomLeftX: Float = 0f,
  val bottomLeftY: Float = 0f,
  val bottomRightX: Float = 0f,
  val bottomRightY: Float = 0f,
) {
  val isIdentity: Boolean
    get() =
      !enabled ||
        (topLeftX == 0f && topLeftY == 0f &&
          topRightX == 0f && topRightY == 0f &&
          bottomLeftX == 0f && bottomLeftY == 0f &&
          bottomRightX == 0f && bottomRightY == 0f)
}

@Serializable
enum class ShapeMaskType(val labelAr: String, val shaderId: Int) {
  NONE("بدون قناع", 0),
  CIRCLE("دائرة", 1),
  ROUNDED_RECT("مستطيل دائري", 2),
  STAR("نجمة", 3),
  SOFT_GRADIENT("تدرج ناعم", 4),
  DIAGONAL_SPLIT("تقسيم مائل", 5),
}

@Serializable
data class ShapeMaskConfig(
  val type: ShapeMaskType = ShapeMaskType.NONE,
  val centerX: Float = 0.5f,
  val centerY: Float = 0.5f,
  val radius: Float = 0.42f,
  val feather: Float = 0.06f,
  val invert: Boolean = false,
)

@Serializable
enum class BlendModeType(val labelAr: String, val shaderId: Int) {
  NORMAL("عادي (Normal)", 0),
  SCREEN("تفتيح (Screen)", 1),
  MULTIPLY("تضاعف داكن (Multiply)", 2),
  OVERLAY("تراكب (Overlay)", 3),
  ADD("إضافة ضوئية (Add)", 4),
}

@Serializable
data class ColorSplashConfig(
  val enabled: Boolean = false,
  val targetHueDeg: Float = 0f, // 0=Red, 120=Green, 240=Blue
  val hueRangeDeg: Float = 32f,
)

@Serializable
data class DuotoneConfig(
  val enabled: Boolean = false,
  val shadowR: Float = 0.06f,
  val shadowG: Float = 0.14f,
  val shadowB: Float = 0.34f,
  val highlightR: Float = 0.96f,
  val highlightG: Float = 0.74f,
  val highlightB: Float = 0.32f,
)

@Serializable
data class ColorWheelTint(
  val redOffset: Float = 0f, // -0.5..0.5
  val greenOffset: Float = 0f,
  val blueOffset: Float = 0f,
) {
  val isNeutral: Boolean
    get() = redOffset == 0f && greenOffset == 0f && blueOffset == 0f
}

@Serializable
data class ColorGradingConfig(
  val brightness: Float = 0f, // -0.5..0.5
  val contrast: Float = 1f, // 0.4..1.8
  val saturation: Float = 1f, // 0..2.0
  val temperature: Float = 0f, // -1..1 (cool..warm)
  val tint: Float = 0f, // -1..1 (green..magenta)
  val vignette: Float = 0f, // 0..1
  val clarity: Float = 0f, // 0..1
  val wbGainR: Float = 1f,
  val wbGainG: Float = 1f,
  val wbGainB: Float = 1f,
  val shadowsTint: ColorWheelTint = ColorWheelTint(),
  val midtonesTint: ColorWheelTint = ColorWheelTint(),
  val highlightsTint: ColorWheelTint = ColorWheelTint(),
  val colorSplash: ColorSplashConfig = ColorSplashConfig(),
  val duotone: DuotoneConfig = DuotoneConfig(),
  val activeLutId: String? = null,
  val customCubeLutText: String? = null,
  val customCubeLutName: String? = null,
  val lutIntensity: Float = 0.85f,
) {
  val isDefault: Boolean
    get() =
      brightness == 0f &&
        contrast == 1f &&
        saturation == 1f &&
        temperature == 0f &&
        tint == 0f &&
        vignette == 0f &&
        clarity == 0f &&
        wbGainR == 1f &&
        wbGainG == 1f &&
        wbGainB == 1f &&
        shadowsTint.isNeutral &&
        midtonesTint.isNeutral &&
        highlightsTint.isNeutral &&
        !colorSplash.enabled &&
        !duotone.enabled &&
        activeLutId.isNullOrBlank() &&
        customCubeLutText.isNullOrBlank()
}

@Serializable
enum class GlslShaderType(val labelAr: String, val categoryAr: String, val shaderId: Int) {
  NONE("بدون مؤثر", "الكل", 0),
  GLITCH("تشويش رقمي Glitch", "حركة وعدسة", 1),
  RGB_SPLIT("انقسام ألوان RGB Split", "حركة وعدسة", 2),
  CAMERA_SHAKE("اهتزاز ديناميكي Shake", "حركة وعدسة", 3),
  ZOOM_BLUR("ضبابية التقريب Zoom Blur", "حركة وعدسة", 4),
  RADIAL_SPIN_BLUR("دوران ضبابي Radial Spin", "حركة وعدسة", 5),
  MOTION_TRAILS("أثر الحركة Motion Trails", "حركة وعدسة", 6),
  PIXELATE("بيكسل Pixelate", "عدسة", 7),
  RETRO_VHS("شريط VHS قديم", "ريترو وأفلام", 8),
  BLOOM("توهج سينمائي Bloom", "عدسة وإضاءة", 9),
  BEAT_ZOOM_PULSE("نبض إيقاعي Beat Pulse", "حركة وعدسة", 10),
  ATMOSPHERIC_DEHAZE("إزالة الضباب Dehaze", "تصحيح", 11),
  TILT_SHIFT("تركيز مصغّر Tilt-Shift", "عدسة وإضاءة", 12),
  FISHEYE_BARREL_FIX("تصحيح عدسة Fisheye", "عدسة وإضاءة", 13),
  LOW_LIGHT_LIFT("تحسين الإضاءة الليلية", "تصحيح", 14),
  DE_FLICKER("تقليل وميض LED", "تصحيح", 15),
  WATER_MIRROR("مرآة مائية Water Mirror", "فني", 16),
  KALEIDOSCOPE("كاليدوسكوب Kaleidoscope", "فني", 17),
  SKETCH("رسم قلم رصاص Sketch", "فني", 18),
  COMIC("قصص مصورة Comic", "فني", 19),
  ASCII_MATRIX("مصفوفة ASCII Retro", "فني", 20),
  THERMAL_VISION("رؤية حرارية Thermal", "رؤية", 21),
  NIGHT_VISION("رؤية ليلية Night Vision", "رؤية", 22),
  FILM_GRAIN_DUST("حبيبات وخدوش الفيلم", "ريترو وأفلام", 23),
}

@Serializable
enum class ProceduralBgType(val labelAr: String, val shaderId: Int) {
  NONE("فيديو عادي", 0),
  WAVY_GRADIENTS("تدرجات متموجة فخمة", 1),
  NEON_WAVES("موجات نيون متوهجة", 2),
  FLOATING_PARTICLES("جسيمات ضوئية متطايرة", 3),
  RETRO_GRID("شبكة ريترو 80s", 4),
  COLOR_NEBULA("سديم لوني فضائي", 5),
  CINEMA_COUNTDOWN("العد التنازلي السينمائي 3-2-1", 6),
}

data class VideoScopeData(
  val lumaBins: FloatArray = FloatArray(32),
  val redBins: FloatArray = FloatArray(32),
  val greenBins: FloatArray = FloatArray(32),
  val blueBins: FloatArray = FloatArray(32),
  val waveformCols: Int = 48,
  val waveformRows: Int = 16,
  val waveformGrid: FloatArray = FloatArray(48 * 16),
  val clippedHighlightPercent: Float = 0f,
  val crushedShadowPercent: Float = 0f,
)
