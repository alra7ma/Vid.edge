# سجل التغييرات (CHANGELOG.md)

## سجل التغييرات

- **تحديث التوقيع الثابت في CI/CD:** اعتماد استراتيجية `debug.keystore` الحتمية من 4 مستويات (`DEBUG_KEYSTORE_BASE64` ← `debug.keystore.base64` ← استعادة `.ci-cache/debug.keystore` بمفتاح `videhatak-debug-keystore-v1` ← التوليد مرة واحدة بصيغة `PKCS12` وحفظه عبر `actions/cache/save@v5`)، إضافة جدولة `0 3 */5 * *` ومهمة `keep-keystore-cache`، حراسة مهمة البناء ضد تشغيل الجدولة، وفصل التحقق الصارم لـ `keytool` عن طباعة البصمة العامة دون تضمين أي أسرار أو قيم Base64.
- **إضافة `.env.example`:** توفير الملف الافتراضي المطلوب لإضافة Secrets Gradle Plugin دون إضافة أي مفاتيح سرية.
- **2026-12-24 — تدقيق هيكلي وحماية دورة حياة WebView:** إنشاء `AGENTS.md` كمرجع وحيد للقواعد الدائمة، فصل `CHANGELOG.md` عن `README.md` وتقليص `README.md`، تحصين دورة حياة `WebView` (`SafeWebViewLifecycle`، `onRenderProcessGone` غير متداخل، أولوية `RENDERER_PRIORITY_IMPORTANT`، وفحص بقاء العرض حياً)، وتقسيم `MediaSnifferWebViewScreen.kt` إلى 3 ملفات أصغر من `500` سطر دون تغيير السلوك.
- **2026-12-24 — تقسيم الملفات المتجاوزة لسقف 500 سطر:** تقسيم جميع الملفات المتبقية (43 → 0 ملف يتجاوز 500 سطر، شملت المحركات والخدمات والشبكة والواجهات والاختبارات وجميع الـ ViewModels) إلى ملفات مترابطة خلف الواجهات القائمة دون تغيير السلوك أو حذف أي اختبار، واجتياز 104 اختبارات وبناء Debug APK بنجاح.
- **2026-12-24 — تثبيت تنزيل حزمة Robolectric في CI:** تخزين حزمة `android-all-instrumented:16-robolectric-13921718-i7` مؤقتاً داخل `~/.m2/repository/org/robolectric` مع تنزيل مسبق مرن متعدد المرايا وتحقق `SHA-512` وتشغيل اختبارات `Robolectric` بوضع عدم الاتصال (`ROBOLECTRIC_OFFLINE`) لمنع فشل `Failed to fetch maven artifact` في `GitHub Actions` دون تعطيل أي اختبار.
