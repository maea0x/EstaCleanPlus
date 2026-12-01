<div dir="rtl">

# Esta Clean+ — منظّف ومشخّص الجهاز في تطبيق واحد

<p>
  <img alt="License: MIT" src="https://img.shields.io/badge/License-MIT-green.svg">
  <img alt="Android 11+" src="https://img.shields.io/badge/Android-11%2B-blue">
  <img alt="Kotlin + Compose" src="https://img.shields.io/badge/Kotlin-Compose-purple">
  <img alt="Flutter module" src="https://img.shields.io/badge/Flutter-add--to--app-teal">
</p>

**Esta Clean+** هو مشروع واحد مفتوح المصدر ومجاني بالكامل (ترخيص MIT) يدمج مشروعين سابقين في تطبيق أندرويد واحد:

| المشروع الأصلي | ما ورثه التطبيق الموحّد |
| --- | --- |
| **Esta Clean** (Kotlin + Jetpack Compose) | التنظيف: كاش، مكررات، صور متشابهة، ملفات كبيرة، بيانات تطبيقات محذوفة، واتساب/تيليجرام، سلة محذوفات بالاستعادة، Shizuku، تنظيف تلقائي، مستكشف المساحة |
| **Phone Doctor** (وحدة Flutter مدمجة) | التشخيص: بطارية متقدمة، حرارة، شبكة، أمان، اختبارات الشاشة والحساسات وسرعة التخزين، سجل فحوصات، تقارير PDF |

### الميزات الجديدة من الدمج

- **درجة صحة موحّدة**: نقطة واحدة من 100 تجمع صحة الجهاز (60%) ونظافة المساحة (40%) في الشاشة الرئيسية.
- **فحص ذكي سريع**: لقطة فورية للبطارية والحرارة والذاكرة والمساحة مع قائمة نتائج واضحة (كل نتيجة لها سبب واقتراح — بدون ذكاء اصطناعي وبكل شفافية).
- **تنبيهات مدمجة**: فحص خلفي كل ساعة ينبّهك عند ارتفاع الحرارة أو الاستنزاف السريع أو تدهور حالة البطارية أو نقص المساحة، مع اقتراح التنظيف الذكي مباشرة.
- **تقرير شامل**: تقرير واحد قابل للمشاركة يجمع التشخيص + الدرجة الموحّدة + حالة المساحة وآخر تنظيف + الأمان.

## لقطات الشاشة

تُضاف لاحقاً — الأقسام: الرئيسية (الدرجة الموحّدة)، التنظيف، التشخيص، المساحة، الدردشة، التطبيقات، السلة.

## البنية التقنية

```
EstaCleanPlus/
├── app/                 ← التطبيق المضيف: Kotlin + Jetpack Compose
│   └── src/main/java/com/esta/clean/
│       ├── MainActivity.kt          (التبويبات: الرئيسية، تنظيف، تشخيص، مساحة، دردشة، تطبيقات، سلة)
│       ├── HomeTab.kt               (الدرجة الموحّدة + الفحص السريع + التنظيف الذكي + الإعدادات)
│       ├── DiagnosticsTab.kt        (إطلاق الفحص الكامل + التنبيهات + التقرير)
│       ├── DiagnosticsActivity.kt   (FlutterActivity يستضيف وحدة التشخيص)
│       ├── Core.kt / Extras.kt      (الفحص، التنظيف، السلة، Shizuku، واتساب/تيليجرام، Treemap)
│       └── health/                  (المنفذ المحلي لمنطق Phone Doctor)
│           ├── Collector.kt         (قراءات النظام الفعلية)
│           ├── Diagnosis.kt         (محرك القواعد + خط الأساس — نفس قواعد Dart)
│           ├── Monitor.kt           (مراقبة خلفية + تنبيهات WorkManager)
│           ├── HealthChannel.kt     (قناة phone_doctor/health لوحدة Flutter)
│           ├── UnifiedHealth.kt     (الدرجة الموحّدة)
│           └── Report.kt            (التقرير الشامل)
└── phone_doctor/        ← وحدة Flutter (add-to-app): شاشات التشخيص الكامل
    └── lib/             (لوحة عامة، بطارية، شبكة، أدوات، سجل + تقارير PDF)
```

- `settings.gradle` يدمج وحدة Flutter عبر الآلية الرسمية `include_flutter.groovy`، والناتج **APK واحد**.
- وحدة Flutter تتواصل مع الكود الأصلي عبر القناة `phone_doctor/health` (نفس واجهة Phone Doctor الأصلي).
- التفاصيل الكاملة في [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## البناء

**المتطلبات:** JDK 17، Android SDK (API 34)، Flutter SDK ≥ 3.24 (اختُبر مع 3.27.x).

### 1) Android Studio
1. افتح مجلد المشروع (الجذر) بعد تشغيل الخطوة 2 أولاً.
2. انتظر مزامنة Gradle ثم Run.

### 2) سطر الأوامر
```bash
# أولاً: توليد ملفات دمج الوحدة (.android) — مرة واحدة بعد أي تعديل على pubspec
cd phone_doctor && flutter pub get && cd ..

# الاختبارات
gradle testDebugUnitTest          # اختبارات Kotlin (التشخيص، خط الأساس، الدرجة الموحّدة)
cd phone_doctor && flutter test && cd ..

# بناء APK
gradle assembleDebug              # APK جاهز للتثبيت
gradle assembleRelease            # APK إصدار (يحتاج توقيعك)
```

> **ملاحظة:** المستودع لا يتضمن `gradlew`/`gradle-wrapper.jar` (ملفات ثنائية)؛ ولّدها مرة واحدة بـ
> `gradle wrapper --gradle-version 8.7` إن أردت، أو استخدم `gradle` مباشرة كما في الأعلى.
>
> **تقارير PDF بالعربية:** ضع خطاً عربياً (مثل Noto Naskh Arabic) باسم `arabic.ttf` في
> `phone_doctor/assets/fonts/` ثم أعد البناء — بدونه يُشارك التقرير كنص بدل PDF.

### 3) بدون أي أدوات محلية — GitHub Actions
ارفع المشروع إلى GitHub؛ سير العمل `.github/workflows/build.yml` يبني APK تلقائياً عند كل
تحديث (يثبّت Flutter ويشغّل الاختبارات)، وحمّله من تبويب **Actions ← Artifacts**.

### التوقيع قبل النشر
ضع ملف keystore الخاص بك واستخدم `signingConfigs` في `app/build.gradle.kts`. لا نرفع أي
مفاتيح إلى المستودع. صلاحية `MANAGE_EXTERNAL_STORAGE` تتطلب تبريراً عند النشر في Google
Play، و`QUERY_ALL_PACKAGES` مقيّدة — راجع [`docs/PRIVACY.md`](docs/PRIVACY.md) قبل أي نشر عام.

## الخصوصية

- كل شيء يعمل **محلياً على جهازك**: لا خادم، لا حساب، لا إعلانات، لا تحليلات.
- السجل وسلة المحذوفات والتقارير داخل مجلد التطبيق نفسه.
- التفاصيل وشرح كل صلاحية في [`docs/PRIVACY.md`](docs/PRIVACY.md).

## الترخيص

مشروع **مفتوح المصدر ومجاني** بالكامل — ترخيص [MIT](LICENSE). استخدمه وعدّله وأعد توزيعه
بحرية، وحتى نسخه تجارياً، مع الإبقاء على إشعار الترخيص.

## المساهمة

مشروعنا مفتوح للجميع: راجع [`CONTRIBUTING.md`](CONTRIBUTING.md). باختصار: افتح Issue أولاً،
والأخبار الجديدة تضاف للغتين (`values/` و`values-ar/`)، وقاعدة التشخيص الجديدة تأخذ اختباراً.

## سجل الإصدارات

راجع [`docs/RELEASE_NOTES.md`](docs/RELEASE_NOTES.md).

</div>

---

# Esta Clean+ (English)

**Esta Clean+** is a single, 100% free and open-source (MIT) Android app that merges two
former projects into one: the **EstaClean** storage cleaner (Kotlin + Jetpack Compose) and
the **Phone Doctor** hardware diagnostics suite (embedded as an add-to-app **Flutter module**).

- Cleaner: cache/temp/thumbnails/empty folders, duplicates, similar images, large files,
  leftover app data, WhatsApp / WhatsApp Business / Telegram media with age filter, trash
  bin with restore, Shizuku support, weekly auto-clean, treemap storage explorer.
- Diagnostics: transparent rule-based health check, advanced battery (cycles, SOH), thermal,
  security, network, screen/sensors/storage-speed tests, history and PDF reports.
- Merged-only features: **unified health score** (device 60% + storage 40%), **quick smart
  check**, hourly **background alerts** (WorkManager) and a shareable **comprehensive report**.

**Build:** JDK 17 + Android SDK 34 + Flutter ≥ 3.24.

```bash
cd phone_doctor && flutter pub get && cd ..
gradle testDebugUnitTest && cd phone_doctor && flutter test && cd ..
gradle assembleDebug
```

> **Note:** the repo ships no `gradlew`/`gradle-wrapper.jar` (binaries); run `gradle wrapper
> --gradle-version 8.7` once to generate them, or just use `gradle` as shown above.
>
> **Arabic PDF reports:** drop an Arabic font (e.g. Noto Naskh Arabic) named `arabic.ttf` into
> `phone_doctor/assets/fonts/` and rebuild — without it the report is shared as text instead.

Or push to GitHub and download the APK from the Actions artifacts tab.

**Privacy:** fully local. No server, no account, no analytics, no ads.

License: [MIT](LICENSE).
