# فيديوهاتك edge (Videhatak Edge)

تطبيق أندرويد عربي (**RTL**) لإنتاج الفيديو والهندسة الصوتية والتصوير الذكي وإدارة الوسائط والأمان، مبني بـ **Kotlin + Jetpack Compose + Material Design 3** بمعمارية **Clean Architecture + MVVM** (`com.aistudio.videhatak.kxmpzq`).

- القواعد الدائمة للمشروع: [`AGENTS.md`](AGENTS.md)
- سجل التغييرات: [`CHANGELOG.md`](CHANGELOG.md)
- حالة المراحل التفصيلية (14/14 مكتملة): [`PROGRESS.md`](PROGRESS.md)

## الوحدات الرئيسية
- **الاستوديو والمعرض الذكي والفحص:** خطوط عربية مدمجة، `Room` + `DataStore`، `Photo Picker` و`SAF` بدون أذونات تخزين مفرطة، مكتشف التكرار (`dHash` + `SHA-256`)، وفاحص العتاد `MediaCodecList`.
- **المشغل والبث والأتمتة:** `Media3 ExoPlayer` + `MediaSessionService` + `PiP`، خادم `Wi-Fi HTTP + QR`، بث `DLNA/UPnP`، ومركز المهام والوصفات.
- **التحميل والقنص:** `youtubedl-android`، `OkHttp` (`Byte-Range` + `DoH`)، دمج `DASH/HLS`، ومتصفح قانص مع مانع إعلانات.
- **المحرر ومختبر الألوان والذكاء البصري:** `Media3 Transformer`، `OpenGL ES 2.0` (`23` مؤثراً أحادي المسار)، `.cube 3D LUTs`، `ML Kit`، وترجمات `.srt`.
- **الصوت والأتمتة وطبيب الفيديو:** `32-Band FFT`، `LUFS`، `Slideshow/Beat Sync`، ضغط `H.264/HEVC`، امتثال المنصات، `OCR`، `GIF/WebP`، وخلفية حية.
- **التصوير والأمان:** `ScreenRecorder`، `Teleprompter CameraX`، `Selfie Segmentation`، الخزنة الخاصة (`AES-256-GCM` + `BiometricPrompt` + `PBKDF2`)، ومشاركة `AES-256 ZIP`.

## الأمان والخصوصية
- يعتمد الوصول للوسائط على `Photo Picker` و`SAF` دون `READ_EXTERNAL_STORAGE` أو `MANAGE_EXTERNAL_STORAGE`.
- تُشفَّر ملفات الخزنة في `filesDir/private_vault` مع `.nomedia` ومستبعدة من النسخ السحابي التلقائي.
- `FileProvider` مقصور على مجلدي الكاش `diagnostics/` و`encrypted_shares/` مع تطهير مسارات الرفع عبر Wi-Fi (`canonicalPath`).

## البناء والتوقيع عبر GitHub Actions (`.github/workflows/build-apk.yml`)
- **الهوية والإصدار:** `applicationId` ثابت (`com.aistudio.videhatak.kxmpzq`)، و`versionCode` يرتفع تلقائياً عبر `GITHUB_RUN_NUMBER`.
- **استراتيجية `debug.keystore` الحتمية (بالترتيب):**
  1. السر `secrets.DEBUG_KEYSTORE_BASE64` (مع `tr -d '[:space:]'` قبل `base64 -d`).
  2. الملف `debug.keystore.base64` في جذر المستودع إن وُجد.
  3. استعادة `.ci-cache/debug.keystore` عبر `actions/cache/restore@v5` بمفتاح `videhatak-debug-keystore-v1`.
  4. توليد مفتاح `PKCS12` (`RSA 2048`، `10000` يوم، `CN=Android Debug,O=Android,C=US`) وحفظه عبر `actions/cache/save@v5` عند `save_cache == 'true'`.
- **تحديث الكاش:** جدولة `cron: '0 3 */5 * *'` مع مهمة `keep-keystore-cache` (`restore` فقط) وحراسة مهمة البناء بـ `if: github.event_name != 'schedule'`.
- **بناء الإصدار النهائي (`release`):** يفعَّل تلقائياً عند إضافة أسرار `UPLOAD_KEYSTORE_BASE64` و`STORE_PASSWORD` و`KEY_PASSWORD`.
- **قيود الكاش:** تتوقف الجدولة بعد `60` يوماً بلا نشاط وقد يُحذف الكاش عند امتلاء `10 GB`؛ لذا يبقى السر `DEBUG_KEYSTORE_BASE64` الضمان الدائم. عند اختلاف توقيع نسخة مثبتة سابقاً، انسخ بياناتك احتياطياً واحذفها مرة واحدة فقط قبل التثبيت الجديد.
- **التحقق والملفات:** يشغّل المسار `:app:testDebugUnitTest` و`:app:lintDebug` ويبني APK، وتُنزَّل الحزم من تبويب **Actions ← Artifacts**.
