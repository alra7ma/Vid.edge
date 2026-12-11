# فيديوهاتك (Videhatak Studio)

تطبيق أندرويد متكامل لإنتاج وتنظيم وفحص الفيديو باللغة العربية (**RTL**) مبني بـ **Kotlin + Jetpack Compose + Material Design 3** بمعمارية **Clean Architecture + MVVM**.

---

## المزايا المنجزة في المرحلة (1/14)
- **الهوية البصرية الفخمة RTL**: واجهة عربية كاملة تدعم الوضع الداكن والفاتح والتلقائي، خطوط عربية مدمجة (`Cairo` و `IBM Plex Sans Arabic` و `JetBrains Mono`)، وعرض صحيح للأرقام والروابط، مع اختصارات التطبيق السريعة (`App Shortcuts`).
- **قاعدة البيانات المحلية Room + DataStore**: 12 جدولاً تغطي المشاريع والمسودات، القوالب الشخصية، وصفات الأتمتة، سجل التنزيلات، متابعة القوائم، سكريبتات ومشاهد الملقن، الإشارات المرجعية، الوسائط والوسوم والمفضلة، الخزنة، وسجل المهام.
- **إدارة الوصول الحديثة للوسائط (Android 13–15)**: استخدام **Photo Picker** النظامي وإطار التخزين الآمن **SAF (`OpenDocumentTree`)** لاختيار مجلد الحفظ ومجلدات الفحص دون طلب أذونات تخزين مرفوضة في Google Play.
- **معرض الوسائط الذكي**: بحث فوري، فلترة متقدمة (الصيغة، الدقة، المدة، الوسوم، المفضلة)، وألبومات ذكية تلقائية (`4K`, `1080p`, `طولي`, `عرضي`, `60fps+`, `ملفات ضخمة`).
- **مكتشف الفيديوهات المكررة والملفات الضخمة**: مقارنة `SHA-256` للتطابق التام وبصمة بصرية **Perceptual dHash** على إطارات موزعة لاكتشاف التكرار حتى بعد إعادة الضغط عبر واتساب، مع لوحة إحصائيات التخزين والبيانات.
- **فاحص قدرات الترميز بالعتاد**: فحص حقيقي عبر `MediaCodecList` لعرض دعم `H.264 / AVC` و `HEVC / H.265` و `AV1` و `VP9` وأقصى دقة ومعدل إطارات و `10-bit HDR`.

---

## خطوات الرفع إلى GitHub وبناء ملف APK تلقائياً

1. **إنشاء مستودع على GitHub ورفع المشروع:**
   ```bash
   git init
   git add .
   git commit -m "Phase 1: Videhatak Studio Core"
   git branch -M main
   git remote add origin https://github.com/USERNAME/videhatak-android.git
   git push -u origin main
   ```

2. **ضبط التوقيع الرقمي الثابت (Consistent Signing) — اختياري لكنه موصى به للإصدارات النهائية:**
   لضمان تثبيت كل نسخة APK جديدة فوق القديمة دون حذف التطبيق ودون فقدان بيانات Room:
   - أنشئ مفتاح توقيع مرة واحدة فقط:
     ```bash
     keytool -genkeypair -v -keystore my-upload-key.jks \
       -alias upload -keyalg RSA -keysize 2048 -validity 10000
     base64 -w 0 my-upload-key.jks
     ```
   - في GitHub افتح: **Settings → Secrets and variables → Actions → New repository secret** وأضف:
     - `UPLOAD_KEYSTORE_BASE64`: ناتج أمر `base64` أعلاه.
     - `STORE_PASSWORD`: كلمة مرور الـ keystore.
     - `KEY_PASSWORD`: كلمة مرور الـ alias (`upload`).
   - *(في حال عدم إضافة الأسرار بعد، يقوم الـ workflow تلقائياً بتوليد وحفظ `debug.keystore` ثابت في GitHub Cache لضمان ثبات التوقيع في النسخ التجريبية).*

3. **معرّف التطبيق ورقم الإصدار التلقائي:**
   - `applicationId` ثابت: `com.aistudio.videhatak.kxmpzq`
   - `versionCode` يرتفع تلقائياً في كل بناء عبر `GITHUB_RUN_NUMBER` (مثلاً `1.0.1` ثم `1.0.2`...) حتى تتثبت كل نسخة فوق السابقة بسلاسة.

4. **مكان تنزيل ملف APK بعد البناء:**
   - افتح تبويب **Actions** في مستودع GitHub.
   - اختر آخر تشغيل ناجح لـ **Build Videhatak APK**.
   - انزل إلى قسم **Artifacts** في أسفل الصفحة وحمّل الحزمة:
     - `videhatak-release-v1.0.<رقم>` (عند ضبط أسرار التوقيع)، أو
     - `videhatak-debug-v1.0.<رقم>` (البناء التجريبي الموقع بثبات).
