# بناء Warsha Native بدون Android Studio

المشروع يحتوي Workflow للبناء والاختبار على GitHub Actions. لا تحتاج تثبيت Android Studio أو Android SDK على جهازك.

## خطوات البناء

1. أنشئ مستودعًا جديدًا على GitHub (يمكن أن يكون Private).
2. ارفع **كل محتويات** مجلد المشروع، بما فيها المجلد المخفي `.github/workflows`.
3. افتح تبويب **Actions** في المستودع.
4. اختر Workflow باسم **Android build and device tests**.
5. اضغط **Run workflow** وانتظر انتهاء مهمتي البناء والاختبار.
6. إذا نجح التشغيل، افتح صفحة التشغيل ثم **Artifacts**.
7. نزّل الملف `WarshaNative-debug-and-test-results.zip`، وستجد بداخله APK التجريبي وتقارير الاختبارات.

## ما الذي ينفذه Workflow؟

- يجهز Java 17 وGradle 8.9 وAndroid SDK API 35.
- يشغل `testDebugUnitTest`.
- يشغل اختبارات Room والمستودع على محاكي Android API 35 باستخدام `connectedDebugAndroidTest`.
- يبني APK بواسطة `assembleDebug`.
- يرفع APK وتقارير الاختبارات كـ Artifact لمدة 14 يومًا.

## ملاحظات مهمة

- هذا APK من نوع Debug للتجربة، وليس إصدار Release موقعًا للنشر.
- أول تشغيل قد يستغرق وقتًا لتنزيل Gradle واعتماديات Android وصورة المحاكي.
- إذا فشل Workflow، افتح سجل المهمة الفاشلة وأرسل رسالة الخطأ كاملة لإصلاحها.
- لا ترفع مفاتيح توقيع أو كلمات مرور أو نسخ بيانات حقيقية إلى المستودع.
- لا تستخدم ملف `key.jks` الموجود في مشروع WebView القديم؛ اعتبره مكشوفًا.
- نجاح البناء والاختبارات على المحاكي لا يغني عن اختبار Google Drive وواجهات التطبيق على هاتف فعلي.
