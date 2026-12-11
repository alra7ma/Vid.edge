package com.example.editor.audio

import kotlinx.serialization.Serializable

@Serializable
enum class AudioExportFormat(
  val extension: String,
  val labelAr: String,
  val mimeType: String,
) {
  MP3("mp3", "MP3", "audio/mpeg"),
  M4A("m4a", "M4A / AAC", "audio/mp4"),
  WAV("wav", "WAV (غير مضغوط)", "audio/wav"),
  OGG("ogg", "OGG Vorbis", "audio/ogg"),
  FLAC("flac", "FLAC (بدون فقدان)", "audio/flac"),
}

@Serializable
enum class HumNotchMode(val labelAr: String) {
  OFF("إيقاف"),
  NOTCH_50HZ("50Hz (أوروبا/العربية)"),
  NOTCH_60HZ("60Hz (أمريكا/السعودية)"),
  BOTH_50_60("50Hz + 60Hz + التوافقيات"),
}

@Serializable
enum class MidSideMode(val labelAr: String) {
  NORMAL("ستيريو طبيعي"),
  KARAOKE_MINUS_VOCAL("كاريوكي: عزل الغناء (L-R)"),
  VOCAL_CENTER_BOOST("تعزيز الصوت الوسطي (Mid Boost)"),
  WIDE_STEREO("توسيع المجال الستيريو (Side+)"),
}

@Serializable
enum class MonoRepairMode(val labelAr: String) {
  NONE("بدون تغيير"),
  LEFT_TO_BOTH("نسخ القناة اليسرى لليمين (Dual-Mono)"),
  RIGHT_TO_BOTH("نسخ القناة اليمنى لليسار (Dual-Mono)"),
  SUM_TO_DUAL_MONO("دمج القناتين وتوسيطهما (Mono Fix)"),
}

@Serializable
enum class AcousticSpacePreset(val labelAr: String, val wetMix: Float, val roomScale: Float) {
  DRY("جاف (بدون صدى)", 0f, 0f),
  STUDIO_BOOTH("كابينة استوديو دافئة", 0.16f, 0.32f),
  ROOM("غرفة متوسطة", 0.26f, 0.50f),
  HALL("قاعة سينمائية (Hall)", 0.42f, 0.78f),
  STADIUM("ملعب كبير (Stadium)", 0.56f, 0.96f),
}

@Serializable
enum class LufsTargetPreset(val labelAr: String, val targetLufs: Float) {
  NONE("بدون تطبيع تلقائي", 0f),
  YOUTUBE("يوتيوب (-14 LUFS)", -14.0f),
  TIKTOK("تيك توك / ريلز (-12 LUFS)", -12.0f),
  PODCAST("بودكاست / بث (-16 LUFS)", -16.0f),
}

@Serializable
enum class SoundscapePreset(val labelAr: String, val subtitleAr: String) {
  RAIN("مطر هادئ طبيعي", "قطرات مطر متوازنة للتركيز والخلفيات"),
  WHITE_NOISE("ضوضاء بيضاء (White Noise)", "مغطي ترددات متساوٍ للنوم والعزل"),
  BROWN_NOISE("ضوضاء بنية دافئة (Brown Noise)", "ترددات عميقة مريحة للأذن"),
  METRONOME("ميترونوم إيقاعي (BPM)", "نبضة ضبط الإيقاع والتمارين والمونتاج"),
  LOFI_CHORDS("موسيقى Lo-Fi مجانية الحقوق", "تآلفات بيانو دافئة مع إيقاع هادئ"),
}

@Serializable
enum class BuiltInSfxType(val labelAr: String, val durationMs: Int, val categoryAr: String) {
  WHOOSH("انتقال هوائي (Whoosh)", 850, "انتقالات"),
  POP("فقاعة منبثقة (Pop)", 240, "واجهة"),
  DING("رنين إيجابي (Ding)", 950, "تنبيه"),
  SWOOSH("مسحة سريعة (Swoosh)", 550, "انتقالات"),
  SOFT_IMPACT("صدمة سينمائية عميقة", 1100, "دراما"),
  CHIME("نغمة ترحيب متناغمة", 1300, "تنبيه"),
  CLICK("نقرة ميكانيكية دقيقة", 120, "واجهة"),
  APPLAUSE_SWELL("تصفيق وحماس تدريجي", 2200, "تفاعل"),
}

@Serializable
data class AudioId3Metadata(
  val title: String = "",
  val artist: String = "",
  val album: String = "استوديو فيديوهاتك",
  val year: String = "2026",
  val genre: String = "Podcast / Studio",
  val comment: String = "تم الإنتاج في فيديوهاتك",
  val coverArtUri: String? = null,
)

@Serializable
data class FiveBandEqConfig(
  val band60HzDb: Float = 0f,
  val band250HzDb: Float = 0f,
  val band1kHzDb: Float = 0f,
  val band4kHzDb: Float = 0f,
  val band12kHzDb: Float = 0f,
) {
  val isFlat: Boolean
    get() =
      band60HzDb == 0f &&
        band250HzDb == 0f &&
        band1kHzDb == 0f &&
        band4kHzDb == 0f &&
        band12kHzDb == 0f
}

@Serializable
data class AudioDspChainConfig(
  val humNotchMode: HumNotchMode = HumNotchMode.OFF,
  val spectralNoiseReduction: Float = 0f, // 0..1
  val autoSilenceRemoval: Boolean = false,
  val silenceThresholdDb: Float = -38f,
  val minSilenceMs: Int = 450,
  val deEsserAmount: Float = 0f, // 0..1 (5kHz-8kHz)
  val deClickAmount: Float = 0f, // 0..1
  val monoRepairMode: MonoRepairMode = MonoRepairMode.NONE,
  val midSideMode: MidSideMode = MidSideMode.NORMAL,
  val midGain: Float = 1.0f,
  val sideGain: Float = 1.0f,
  val tempoScale: Float = 1.0f, // 0.5..2.0 pitch-preserved WSOLA
  val pitchSemitones: Float = 0f, // -12..+12 duration-preserved
  val eq: FiveBandEqConfig = FiveBandEqConfig(),
  val compressorEnabled: Boolean = false,
  val compThresholdDb: Float = -18f,
  val compRatio: Float = 4.0f,
  val limiterCeilingDb: Float = -0.8f,
  val lufsTarget: LufsTargetPreset = LufsTargetPreset.NONE,
  val acousticSpace: AcousticSpacePreset = AcousticSpacePreset.DRY,
  val vocalDoublerAmount: Float = 0f, // 0..1
  val spatial8dEnabled: Boolean = false,
  val spatial8dRateHz: Float = 0.25f,
  val fadeInMs: Int = 0,
  val fadeOutMs: Int = 0,
  val podcastMasterOneTap: Boolean = false,
)

data class StereoPcmBuffer(
  val left: FloatArray,
  val right: FloatArray,
  val sampleRate: Int = 44100,
) {
  val frameCount: Int
    get() = minOf(left.size, right.size)

  val durationMs: Long
    get() = ((frameCount.toDouble() / sampleRate.coerceAtLeast(8000)) * 1000.0).toLong()

  fun copy(): StereoPcmBuffer = StereoPcmBuffer(left.copyOf(), right.copyOf(), sampleRate)
}

data class AudioAnalysisReport(
  val sampleRate: Int = 44100,
  val durationMs: Long = 0L,
  val peakDbfs: Float = -96f,
  val rmsDbfs: Float = -96f,
  val integratedLufs: Float = -70f,
  val clippedSampleCount: Int = 0,
  val clippedMomentsMs: List<Long> = emptyList(),
  val spectrum32Bands: List<Float> = List(32) { 0f },
  val energyWaveform: List<Float> = emptyList(),
  val silentRangesCount: Int = 0,
)

@Serializable
data class AudiogramStyleConfig(
  val title: String = "مقطع صوتي من فيديوهاتك",
  val subtitle: String = "استوديو الصوت الاحترافي",
  val accentColorArgb: Long = 0xFFE5B95C,
  val bgStartArgb: Long = 0xFF0A0F1E,
  val bgEndArgb: Long = 0xFF1A2540,
  val includeSubtitles: Boolean = true,
  val widthPx: Int = 1080,
  val heightPx: Int = 1080,
)
