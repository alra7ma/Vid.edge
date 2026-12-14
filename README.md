# فيديوهاتك edge (Videhatak Edge)

تطبيق أندرويد عربي متكامل (**RTL**) لإنتاج الفيديو والهندسة الصوتية والتصوير الذكي وإدارة الوسائط والأمان، مبني بـ **Kotlin + Jetpack Compose + Material Design 3** بمعمارية **Clean Architecture + MVVM** (`com.aistudio.videhatak.kxmpzq`).

---

## حالة المشروع: جميع المراحل مكتملة (14/14) ✅

1. **الأساس والمعرض الذكي والفحص والـ CI/CD:** واجهة عربية فخمة RTL، خطوط عربية مدمجة (`Cairo`، `IBM Plex Sans Arabic`، `JetBrains Mono`)، قاعدة بيانات `Room` + `DataStore`، الوصول الآمن عبر **Photo Picker** و**SAF** بدون أذونات تخزين مرفوضة، المعرض الذكي والألبومات التلقائية، مكتشف التكرار (`Perceptual dHash` + `SHA-256`)، فاحص الملفات الضخمة، وفاحص العتاد `MediaCodecList`.
2. **المشغل الاحترافي وبوابة Wi-Fi والبث DLNA والأتمتة:** مشغل `Media3 ExoPlayer` + `MediaSessionService`، `PiP`، إيماءات، ترجمة مزدوجة، إضاءة محيطية `Palette API`، خادم `Wi-Fi HTTP + QR`، بث `DLNA/UPnP`، ومركز المهام والوصفات.
3. **منظومة التحميل الفائقة:** `youtubedl-android` و`OkHttp + Byte-Range + DoH`، استئناف، وضع جاهز للمونتاج، دمج `DASH` و`HLS AES-128`، مسجل البث المباشر، المتصفح الذكي القانص، الترجمات والفصول، ومتابعة القوائم.
4. **نواة المحرر متعدد المسارات:** `Media3 Transformer`، الخط الزمني بالتكبير والـ `Ripple Edit`، الإيقاع المغناطيسي، البروكسي `720p` والتصدير `4K`، `Compound Clips`، `Software EIS`، والقص السريع بدون إعادة ترميز.
5. **مختبر الألوان وOpenGL ES Shaders:** `Keyframes` بـ `Easing`، الكروما + `Spill Suppression`، المنظور 4 زوايا `Homography`، أقنعة القص، `Reinhard Color Match`، قطّارة `WB`، استيراد `.cube 3D LUTs`، `Video Scopes` و`Zebra`، و23 مؤثر `GLSL` أحادي المسار.
6. **الذكاء البصري المحلي والطبقات والترجمة:** تغبيش الوجوه وتتبع الأجسام بـ `ML Kit`، إعادة التأطير `9:16`، أفضل لقطة مبتسمة، نصوص وقناع الفيديو `TextMatteGlEffect`، قوالب الحركة، الرسم الحر، `ZXing QR`، المزامنة الصوتية، ومحرر `.srt` بالإملاء العربي وفصول يوتيوب.
7. **هندسة الصوت الكاملة والإنتاج الإبداعي:** استخراج وتحويل `MP3 / M4A / WAV / OGG / FLAC` + `ID3` + نغمة رنين `30s`، محلل طيف `32-Band FFT`، تداخل `200ms`، حذف الصمت، عزل الضوضاء والطنين `50/60Hz`، `De-Esser` و`De-Click`، `Mid-Side`، `WSOLA` و`Pitch`، `K-Weighted LUFS`، `Auto-Ducking`، `8D`، مسجل الاستوديو، `TTS`، ومصدّر `Audiogram Pro MP4`.
8. **صناعة المحتوى الآلية والضغط الذكي والتغليف السريع:** `Slideshow + Beat Sync`، شبكة الصور المتحركة، ملخص المجلد التلقائي، `CameraX Time-Lapse / Stop-Motion` مع `Onion Skin`، النص لفيديو ريلز، ضاغط `H.264/HEVC` بـ `10/25/100MB`، التصدير متعدد المقاسات، مقسم متعدد الأوضاع، وأدوات `Lossless` (`MediaMuxer`، `Fast-Start moov`) + `WorkManager`.
9. **طبيب الفيديو والامتثال للمنصات والمصغرات والـ OCR:** فحص صحة الملف والذرات و`SHA-256`، مدقق امتثال شورتس/تيك توك/ريلز/واتساب/تيليجرام مع `Safe-Zone` وإصلاح تلقائي، حزمة النشر، مقارنة `PSNR/SSIM` وخريطة الفروقات وفيديو قبل/بعد، ضبط تزامن الصوت الحي بالمللي ثانية، مزيل البيانات الوصفية، `ML Kit OCR`، `Contact/Sprite + WebVTT`، تقارير `PDF` و`HTML5`، `GIF` و`512×512 Animated WebP`، مصغرات `16:9`، الشاشة المقسمة، إطار الهاتف، وخلفية الفيديو الحية.
10. **أدوات التصوير والتسجيل والذكاء المحلي:** مسجل الشاشة (`MediaProjection` + زر عائم + صوت داخلي/ميكروفون)، فيديو ردة الفعل واللوح السينمائي `1kHz`، كاميرا المُلَقّن الاحترافية (`Room`، إملاء عربي، مرآة، تمرير بالصوت/التصفيق/أزرار الصوت/الحركة/الوجه، `AE/AF/AWB`، الأفق، `Histogram/Zebra/Focus Peaking`، كاميرا التوثيق، ميكروفون بلوتوث/USB-C)، وعزل الخلفية محلياً عبر `ML Kit Selfie Segmentation`.
11. **الأمان والحماية والإدارة الشاملة:** الخزنة الخاصة (`BiometricPrompt` + `PIN PBKDF2-HMAC-SHA256` + `.nomedia` + `AES-256-GCM`)، مشاركة `AES-256 ZIP` بكلمة مرور، الوضع العائم للأدوات السريعة، الحماية الحرارية والبطارية للتصدير، منظف المساحة الذكي، سجل التشخيص المنقّح `.txt`، والنسخ الاحتياطي الكامل `ZIP`.
12. **الاختبارات الآلية الشاملة:** حزمة اختبارات وحدات حقيقية لمحركات الفيديو والألوان والـ `DSP` والـ `LUFS` والـ `FFT` وقارئات `SRT/VTT/M3U8/LUT`.
13. **تحسين الأداء وجودة التجربة والاستقرار:** `LruCache + ReusableBitmapPool`، فحص المساحة المسبق `StatFs`، منع التكرار وطوابير `WorkManager` الفريدة، تنظيف الموارد، تدقيق RTL ومناطق اللمس `48dp`، `Deep Links` و`Share Sheet`، واختبارات الاستقرار و`Compose UI`.
14. **التدقيق النهائي والإنتاج:** تضييق `FileProvider` إلى مساري الكاش المشاركين فقط (`diagnostics/` و`encrypted_shares/`)، عزل الخزنة والإعدادات من النسخ السحابي التلقائي (`backup_rules.xml` و`data_extraction_rules.xml`)، تحصين مسار الرفع في خادم Wi-Fi المحلي، معالجة جميع أخطاء `Android Lint` (0 أخطاء)، وتفعيل `Lint` في مسار البناء على GitHub.

---

## الأمان والخصوصية والتحقق
- **وصول بدون أذونات تخزين مفرطة:** يعتمد التطبيق على `Photo Picker` النظامي و`SAF (OpenDocumentTree)` بدون `READ_EXTERNAL_STORAGE` أو `MANAGE_EXTERNAL_STORAGE`.
- **حماية الخزنة الخاصة:** ملفات الخزنة مشفّرة بـ `AES-256-GCM` عبر `AndroidKeyStore` داخل `filesDir/private_vault` مع `.nomedia` ومستبعدة من النسخ الاحتياطي السحابي ونقل الجهاز التلقائي.
- **مشاركة مقيدة النطاق:** `FileProvider` مخوّل فقط لمجلدي الكاش `cacheDir/diagnostics/` و`cacheDir/encrypted_shares/`.
- **تطهير أسماء الملفات عبر Wi-Fi:** تحقّق صارم من المسار القانوني (`canonicalPath`) ومنع اجتياز المجلدات عند رفع الملفات عبر المتصفح المحلي.

---

## خطوات الرفع إلى GitHub وبناء ملف APK تلقائياً

1. **رفع المشروع إلى مستودع GitHub:**
   ```bash
   git init
   git add .
   git commit -m "Videhatak Studio v1.0 - Phases 1 to 14 Complete"
   git branch -M main
   git remote add origin https://github.com/USERNAME/videhatak-android.git
   git push -u origin main
   ```

2. **ضبط التوقيع الرقمي الثابت (لتثبيت كل نسخة فوق السابقة بسلاسة):**
   - الخيار الموصى به للإصدارات النهائية: أنشئ مفتاح توقيع مرة واحدة:
     ```bash
     keytool -genkeypair -v -keystore my-upload-key.jks \
       -alias upload -keyalg RSA -keysize 2048 -validity 10000
     base64 -w 0 my-upload-key.jks
     ```
     ثم أضف في GitHub (**Settings → Secrets and variables → Actions**):
     - `UPLOAD_KEYSTORE_BASE64`
     - `STORE_PASSWORD`
     - `KEY_PASSWORD`
   - **الوضع التلقائي بدون أسرار:** يقوم `.github/workflows/build-apk.yml` بتوليد وحفظ `debug.keystore` ثابت في GitHub Cache (`videhatak-consistent-debug-keystore-v1`) لضمان تطابق التوقيع عبر كل البناءات التجريبية.

3. **معرّف التطبيق ورقم الإصدار التلقائي:**
   - `applicationId` ثابت: `com.aistudio.videhatak.kxmpzq`
   - `versionCode` يرتفع تلقائياً في كل تشغيل عبر `GITHUB_RUN_NUMBER` (`1.0.1` ثم `1.0.2`...) بحيث **تتثبت كل نسخة APK جديدة فوق النسخة القديمة مباشرة دون الحاجة لحذف التطبيق ودون فقدان بيانات Room أو الخزنة**.

4. **خطوات التحقق التلقائي في GitHub Actions (`.github/workflows/build-apk.yml`):**
   - تشغيل اختبارات الوحدات وRobolectric/Compose (`./gradlew :app:testDebugUnitTest --no-daemon`).
   - تشغيل فحص **Android Lint** (`./gradlew :app:lintDebug --no-daemon`) ورفع تقريره.
   - بناء ملف APK الموقّع (`assembleRelease` عند توفر أسرار التوقيع أو `assembleDebug` بالتوقيع الثابت).

5. **مكان تنزيل ملف APK:**
   - افتح تبويب **Actions** ← اختر آخر تشغيل ناجح لـ **Build Videhatak APK** ← انزل إلى قسم **Artifacts** وحمّل:
     - `videhatak-release-v1.0.<رقم>` أو
     - `videhatak-debug-v1.0.<رقم>`
