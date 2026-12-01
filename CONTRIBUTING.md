<div dir="rtl">

# المساهمة في Esta Clean+

شكراً لاهتمامك! المشروع مفتوح ومجاني (MIT) وكل مساهمة مرحب بها.

## الفكرة العامة

1. افتح **Issue** أولاً لمناقشة الفكرة (خطأ أو ميزة) قبل الكود الكبير.
2. اشتق فرعاً من `main` باسم واضح: `fix/duplicate-scan-crash` أو `feat/scan-exclusions-ui`.
3. اجعل كل Pull Request واحداً منطقياً واحداً مع وصف واضح.

## التطوير محلياً

```bash
# المتطلبات: JDK 17، Android SDK 34، Flutter >= 3.24
cd phone_doctor && flutter pub get && cd ..   # يولّد phone_doctor/.android (مرة واحدة)
gradle testDebugUnitTest
cd phone_doctor && flutter test && cd ..
gradle assembleDebug && adb install -r app/build/outputs/apk/debug/*.apk
```

اختبر على جهاز حقيقي: الحرارة ودورات الشحن وSOH وThermal Headroom لا تعمل على المحاكي.

## قواعد مهمة

- **اللغتان معاً**: أي نص جديد يضاف إلى `app/src/main/res/values/strings.xml` (إنجليزي)
  و`values-ar/strings.xml` (عربي) — الـ CI لا يمنع النسيان، لكن المراجعة ستفعله.
- **قواعد التشخيص شفافة**: كل قاعدة جديدة في `DiagnosisEngine`/`Baseline` تحتاج:
  اختبار في `DiagnosisTest`/`BaselineTest` + نصوص عربي/إنجليزي + توثيقاً في
  `docs/ARCHITECTURE.md` إن غيّرت درجة الصحة.
- **لا تكسر الوحدتين**: قناة `phone_doctor/health` عقد بين Kotlin وDart — أي تغيير في
  أسماء الأساليب يجب أن يتم في الطرفين معاً.
- **خصوصية أولاً**: لا تضف أي شبكة/تحليلات/تبعيات تتبع. الحفظ محلي فقط.
- التنسيق: Kotlin الرسمية (ktlint ذهنيًا)، Dart عبر `flutter analyze` نظيف.

## أولويات مقترحة حالياً

- تخطي تحذير `QUERY_ALL_PACKAGES` عبر بدائل `getInstalledPackages` المقيدة عند النشر.
- دراسة خطوط البطارية في `MonitorWorker` (رسم بالـ Compose داخل التقرير).
- ترجمات إضافية (فرنسية/تركية) عبر ملفات `values-xx` جديدة.

## بلاغ الأخطاء

اذكر: إصدار Android ونوع الجهاز، الخطوات لإعادة الإنتاج، ولقطة من "سجل العمليات"
إن كانت المشكلة في التنظيف، ولا ترفق أي ملفات شخصية.

</div>
