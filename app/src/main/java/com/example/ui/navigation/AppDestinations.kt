package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
sealed interface AppRoute {
  @Serializable data object StudioHome : AppRoute

  @Serializable data object SmartGallery : AppRoute

  @Serializable data class InspectorHub(val initialTab: Int = 0) : AppRoute

  @Serializable data object CodecInspector : AppRoute

  @Serializable data object SettingsPermissions : AppRoute

  @Serializable data class ProPlayer(val uriString: String, val title: String) : AppRoute

  @Serializable data object WifiPortal : AppRoute

  @Serializable data object DlnaCaster : AppRoute

  @Serializable data class TaskCenter(val initialTab: Int = 0) : AppRoute

  @Serializable data object DownloadsCenter : AppRoute

  @Serializable data class MediaSnifferBrowser(val initialUrl: String = "") : AppRoute

  @Serializable data class VideoEditor(val projectId: Long = 0L, val initialTitle: String = "", val seedMediaUri: String = "") : AppRoute

  @Serializable data object AudioStudio : AppRoute

  @Serializable data class AutomationStudio(val initialTab: Int = 0) : AppRoute

  @Serializable data class VideoDoctor(val initialTab: Int = 0) : AppRoute

  @Serializable data class CaptureStudio(val initialTab: Int = 0) : AppRoute

  @Serializable data class SecurityVault(val initialTab: Int = 0) : AppRoute

  @Serializable
  data class RoadmapModulePreview(
    val phaseNumber: Int,
    val title: String,
    val description: String,
  ) : AppRoute
}

data class RoadmapPhaseInfo(
  val phaseNumber: Int,
  val title: String,
  val description: String,
  val isCompleted: Boolean = false,
)

object VidehatakRoadmap {
  val phases: List<RoadmapPhaseInfo> =
    listOf(
      RoadmapPhaseInfo(1, "الأساس والمعرض الذكي والفحص", "الهوية، Room، المعرض الذكي، التكرار البصري، فاحص العتاد، CI/CD", isCompleted = true),
      RoadmapPhaseInfo(2, "المشغل الاحترافي وبوابة Wi-Fi والبث DLNA والأتمتة", "Media3 ExoPlayer، PiP، الترجمة التفاعلية، خادم Wi-Fi + QR، بث DLNA، ومركز المهام والوصفات", isCompleted = true),
      RoadmapPhaseInfo(3, "منظومة التحميل الفائقة", "youtubedl-android، OkHttp + Byte-Range + DoH، دمج DASH وHLS AES-128، المتصفح القانص، الفصول والترجمات، القوائم", isCompleted = true),
      RoadmapPhaseInfo(4, "نواة المحرر متعدد المسارات", "Media3 Transformer، الخط الزمني بالتكبير والـ Ripple، الإيقاع المغناطيسي، البروكسي 4K، Compound Clips، EIS، والقص السريع", isCompleted = true),
      RoadmapPhaseInfo(
        5,
        "مختبر الألوان ومؤثرات OpenGL Shaders والخلفيات",
        "Keyframes بـ Easing، إزالة الكروما + Spill، المنظور 4 زوايا، الأقنعة، Reinhard Color Match، قطّارة WB، .cube 3D LUTs، Video Scopes، Zebra، 23 Shaders، وعد 3-2-1",
        isCompleted = true,
      ),
      RoadmapPhaseInfo(
        6,
        "الذكاء البصري المحلي، الطبقات، المزامنة، والترجمة",
        "ML Kit تغبيش الوجوه وتتبع الأجسام، إعادة التأطير 9:16، أفضل لقطة مبتسمة، نصوص وقناع الفيديو، قوالب الحركة، الرسم الحر، QR، العلامة المرتدة، مزامنة الصوت، SRT + كاريوكي + إملاء عربي، وفصول يوتيوب",
        isCompleted = true,
      ),
      RoadmapPhaseInfo(
        7,
        "هندسة الصوت الكاملة والإنتاج الإبداعي",
        "استخراج/تحويل MP3/M4A/WAV/OGG/FLAC + ID3 + نغمة رنين 30s، محلل 32-Band FFT، تداخل 200ms، حذف الصمت، عزل الضوضاء والطنين 50/60Hz، De-Esser/De-Click، Mid-Side كاريوكي، WSOLA والـ Pitch، K-Weighted LUFS (-14/-12/-16)، Auto-Ducking، 8D، مسجل الاستوديو والتعليق المتزامن، TTS، SFX، وAudiogram Pro MP4",
        isCompleted = true,
      ),
      RoadmapPhaseInfo(
        8,
        "صناعة المحتوى الآلية، الضغط الذكي، والتغليف السريع",
        "Slideshow + Beat Sync، شبكة الصور المتحركة، ملخص المجلد التلقائي، CameraX Time-Lapse وStop-Motion مع Onion Skin، النص لفيديو ريلز + TTS، البرومو والعدادات، ضاغط H.264/HEVC بـ 10/25/100MB وحجم مخصص، تصدير 16:9+9:16+1:1، ختم Intro/Outro، مقسم متعدد الأوضاع، وأدوات Lossless (MP4/MKV/MOV، صوت، تدوير، Fast-Start moov) + WorkManager",
        isCompleted = true,
      ),
      RoadmapPhaseInfo(
        9,
        "طبيب الفيديو، الامتثال للمنصات، المصغرات، والـ OCR",
        "فحص المواصفات والذرات وSHA-256، مدقق شورتس/تيك توك/ريلز/واتساب/تيليجرام + Safe-Zone وإصلاح تلقائي، حزمة النشر، مقارنة PSNR/SSIM وخريطة الفروقات وفيديو قبل/بعد، ضبط تزامن الصوت الحي بالمللي ثانية، مسح البيانات الوصفية، ML Kit OCR، Contact/Sprite + WebVTT، تقارير PDF وHTML5، GIF (Median-Cut + Dither)، ملصقات 512×512 Animated WebP، مصغرات 16:9، الشاشة المقسمة، إطار الهاتف، وخلفية الفيديو الحية",
        isCompleted = true,
      ),
      RoadmapPhaseInfo(
        10,
        "أدوات التصوير والتسجيل والذكاء المحلي",
        "مسجل الشاشة (MediaProjection + زر عائم + صوت داخلي/ميكروفون)، ردة الفعل + اللوح السينمائي 1kHz، كاميرا المُلَقّن (Room، إملاء عربي، مرآة، تمرير بالصوت/التصفيق/أزرار الصوت/الحركة/الوجه، AE/AF/AWB، الأفق، Histogram/Zebra/Focus Peaking، كاميرا التوثيق، ميكروفون بلوتوث/USB-C)، وعزل الخلفية محلياً بـ ML Kit",
        isCompleted = true,
      ),
      RoadmapPhaseInfo(
        11,
        "الأمان، الحماية، والإدارة الشاملة",
        "الخزنة الخاصة (.nomedia + AES-256-GCM + BiometricPrompt/PIN)، مشاركة ZIP مشفّرة AES-256، الوضع العائم للأدوات السريعة، الحماية الحرارية والبطارية للتصدير، الإعدادات الشاملة، منظف المساحة الذكي، سجل التشخيص .txt، والنسخ الاحتياطي الكامل ZIP",
        isCompleted = true,
      ),
      RoadmapPhaseInfo(
        12,
        "الاختبارات الآلية الشاملة",
        "حزمة اختبارات وحدات حقيقية لمحركات الفيديو والألوان، Homography، Reinhard WB، LUTs، قارئات SRT/VTT/M3U8/فصول يوتيوب، ومعالجات الصوت DSP وLUFS والـ FFT",
        isCompleted = true,
      ),
      RoadmapPhaseInfo(
        13,
        "تحسين الأداء، جودة التجربة، والاستقرار",
        "LruCache + Bitmap Pool، فحص المساحة قبل المهام، منع التكرار وWorkManager Unique Queue، تنظيف تسريبات الكاميرا والمشغل وWebView، تدقيق RTL ومناطق اللمس 48dp، SavedStateHandle، Deep Links وShare Sheet، واختبارات Compose UI",
        isCompleted = true,
      ),
      RoadmapPhaseInfo(
        14,
        "التدقيق النهائي والأمان والإنتاج",
        "تدقيق FileProvider وBackup والاعتماديات، فحص Manifest والمسارات، تفعيل Android Lint في CI/CD، والتوثيق الختامي لاكتمال 14/14 مرحلة",
        isCompleted = true,
      ),
    )
}
