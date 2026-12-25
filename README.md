# Montage AI — استوديو المونتاج الأصلي لأندرويد

**مشروع أندرويد أصلي حقيقي** بلغة Kotlin + Jetpack Compose + Media3 + Room، مع مساعد ذكاء اصطناعي ينفّذ أوامر التحرير محلياً عبر Function Calling. لا يوجد WebView ولا HTML داخل التطبيق.

- **المعرّف (مجلد البيانات):** `com.montagai.app`
- **الإصدار الحالي:** `2.6.0` (versionCode 9) · أندرويد 7.0+ (minSdk 24، targetSdk 36)
- **التحميل:** [MontageAI.apk](https://github.com/adoneeee/montage-ai/releases/latest) أو من مجلد Releases في المستودع.

## المزايا الأساسية

| الجزء | التنفيذ الأصلي |
| --- | --- |
| المشاريع | قاعدة **Room** حقيقية (`projects`, `clips`, `media_assets`, `chat_messages`) مع حفظ تلقائي وفتح/تكرار/حذف |
| الوسائط | استيراد من مدير ملفات الجهاز (فيديو/صور/صوت)، ونسخها إلى تخزين التطبيق الخاص، واستخراج المدة والأبعاد والمصغّرات |
| المعاينة | **Media3 CompositionPlayer** مع تشغيل/إيقاف وانتقال على التايملاين |
| التحرير | تايملاين متعدد المسارات: إضافة/قص/تقسيم/تكرار/حذف، trim، سرعة، فلاتر، ألوان، تلاشٍ، إطارات مفتاحية، نصوص وملصقات وترجمات، قوالب جاهزة، قص بالإيقاع (beat cut)، تراجع/إعادة |
| التصدير | **Media3 Transformer** محلياً بصيغة MP4 (H.264/AAC) بدقة 480/720/1080p ومعدل 24/30/60 fps، مع شريط تقدّم وحفظ مباشر في `التنزيلات/Montage AI/` عبر MediaStore — بدون رفع أي ملف |
| المفتاح والإعدادات | **EncryptedSharedPreferences** (AES256-GCM + MasterKey) لحفظ مفتاح API والإعدادات مشفّرة على الجهاز، مع زر «اختبار الاتصال» ومسح المفتاح |
| المساعد الذكي | OpenAI / Gemini / OpenRouter / Groq / DeepSeek / Ollama / مخصص، مع ~25 أداة حقيقية تعدّل المشروع مباشرة وتُسجَّل في سجل المحادثة داخل Room |
| يرى الفيديو ويسمعه | **يرى**: لقطات (storyboard) تُستخرج من التايملاين وتُرفق مع كل رسالة، وأداة `see_video` لمشاهدة نطاق محدد. **يسمع**: تفريغ الكلام إلى نص بتوقيتات (`transcribe_media`)، كابشنز تلقائية متزامنة (`add_captions`)، وتحليل حركة/إضاءة/صوت على الجهاز (`analyze_media`) مع حذف اللقطات الصامتة/الثابتة المملة (`auto_cut_boring`) |
| الواجهة | **iOS 26 / Liquid Glass**: نظام تصميم مبني على قيم Apple HIG (ألوان النظام الداكنة، مقياس الخطوط، بطاقات inset-grouped، مفاتيح وأشرطة مقسّمة وشرائح iOS) مع طبقة زجاجية وظيفية للأشرطة والأزرار العائمة والأوراق (لمعة علوية + حد شعري + ظل)، خلفية متدرّجة داكنة، تدرّج حافة التمرير، ودعم RTL عربي كامل |

## البناء والتطوير

المشروع الأصلي داخل `android-app/` باستخدام Gradle Kotlin DSL:

```bash
cd android-app
./gradlew assembleDebug     # APK للتجربة
./gradlew assembleRelease   # APK موقّع → app/build/outputs/apk/release/app-release.apk
```

المتطلبات: **JDK 21**، Android SDK (`platforms;android-36` + `build-tools;36.0.0`)، و`ANDROID_HOME` مضبوط.

مفتاح التوقيع: `android/keystore/montage-release.keystore` (الاسم المستعار `montage`، كلمة السر `montage2025`). **احتفظ بهذا الملف**؛ كل تحديث يُوقَّع بنفس المفتاح ليُثبَّت فوق الإصدار السابق بدون إزالة التطبيق. بصمة الشهادة: `071e2d84…`.

### بنية الكود

```
android-app/
  settings.gradle.kts, build.gradle.kts, gradle.properties, gradlew
  app/build.gradle.kts                         AGP 9.5.3 · Kotlin 2.3.10 · Compose BOM
  app/src/main/AndroidManifest.xml
  app/src/main/java/com/montagai/app/
    MainActivity.kt, MontageApplication.kt, EditorViewModel.kt
    data/     EditorModels · ProjectDatabase (Room) · ProjectRepository · SecureSettings
    editor/   TimelineEngine · NativeComposer · NativeExporter · PreviewController · DrawRenderer
    ai/       AiAssistant (Function Calling + تنفيذ الأدوات الأصلية) · MediaInspector (لقطات + تحليل
              حركة/صوت + فك ترميز PCM) · MediaTranscriber (Whisper/Gemini تفريغ الكلام) · PcmResampler
    ui/       HomeScreen · EditorScreen · TimelineView · InspectorPanel · DrawUi · AiChatPanel ·
              SettingsScreen · Components · theme/Theme · theme/Glass (Liquid Glass layer)
legacy (v1.0.0):
  index.html, src/, android/, montage-ai.html   نسخة WebView القديمة (محتفظ بها للمرجعية)
MontageAI.apk                                   أحدث APK أصلي موقّع وجاهز للتثبيت
scripts/release.sh                              رفع إصدار جديد (Commit + Tag + APK + Release)
.github/workflows/release.yml                   بناء ونشر الريليز تلقائياً عند Push لـ v*
```

## GitHub والتحديثات

- المستودع: https://github.com/adoneeee/montage-ai (الفرع `main`)
- الإصدار `v1.0.0`: النسخة الأولى (WebView) مع `MontageAI.apk` + `montage-ai.html`
- الإصدار `v2.0.0`: **المشروع الأصلي Kotlin/Compose** مع `MontageAI.apk`
- الإصدار `v2.1.0`: إصلاح المعاينة (فيديو + صوت + فلاتر/صوت/تلاشي فعلي)، دمج شريط الوقت والمسطرة داخل التايملاين، نقل أزرار الإضافة داخل اللوحة، وإضافة تبويب التأثيرات والمصغّرات وسحب المقاطع
- الإصدار `v2.2.0`: إصلاح جذري للشاشة السوداء/عدم الصوت (مدد صريحة لكل عنصر في Composition، معالجة الصور والفراغات، صوت الفيديو داخل تسلسل الصوت، إصلاح CanvasOverlay)، إعادة شريط التشغيل والوقت فوق التايملاين، أنيميشن دخول/خروج للنصوص والأشكال (13 حركة)، أشكال هندسية قابلة للإضافة من التطبيق أو بالذكاء الاصطناعي، وأداة «قص من جزء إلى جزء» (اقتصاص/حذف نطاق) مع أزرار سريعة للمقطع المحدد
- الإصدار `v2.2.1`: منع تراكب المقاطع عند السحب (تثبيت مواقعها تلقائياً)، الحفاظ على طبقة الصوت عند تغيير السرعة، ومعالجة أكثر أماناً للصوتيات غير المدعومة
- الإصدار `v2.3.0`: **إصلاح الشاشة السوداء عند التعديل** (إعادة إنشاء `CompositionPlayer` لكل تغيير لأن Media3 1.11.2 يترك مستشعرات الفيديو ميتة بعد أول `setComposition`)، **تايملاين جديد بشكل CapCut** (مسطرة وقت فوق المسارات + مؤشر ثابت في المنتصف + فيلم مصغّرات + شارة السرعة + زر «+» في نهاية المسار + وقت حالي/إجمالي مثبّت)، **أداة الرسم على الفيديو** (قلم/نيون/قلم عريض/منقّط/سهم + ممحاة + 13 لوناً + حجم وشفافية + تراجع/مسح) تُحفظ كمقطع شفاف قابل للقص والتحريك والأنيميشن، **منتقي نسبة العرض** (أصلي/9:16/16:9/1:1/4:3/3:4/5.8"/4:5)، وتكبير مساحة المعاينة
- الإصدار `v2.4.0`: **المساعد صار يشوف الفيديو ويسمعه فعلياً** — لقطات من التايملاين تُرفق مع كل رسالة (مع إمكانية إيقافها من الإعدادات)، أداة `see_video` لمشاهدة أي نطاق، تفريغ الكلام إلى نص عبر Whisper (OpenAI/Groq) أو Gemini مع تخزين مؤقت، **كابشنز تلقائية** متزامنة مع الكلام (`add_captions`)، تحليل على الجهاز للحركة/الإضاءة/الصوت (`analyze_media`)، و**حذف اللقطات الصامتة أو الثابتة المملة** (`auto_cut_boring`)، إضافة إلى أزرار طلبات سريعة في دردشة الذكاء الاصطناعي
- الإصدار `v2.5.0`: **إصلاح فشل المساعد عند مزوّدات ترفض الصور** — عند عطل خدمة فحص الصور عند المزوّد (مثل NVIDIA التي ترجع `HTTP 503 content safety screening is temporarily unavailable` لأي طلب فيه صورة) يكتشف التطبيق الخطأ ويعيد الطلب تلقائياً بالنص فقط، ويوقف إرفاق اللقطات لهذا المزوّد/النموذج لبقية الجلسة، مع رسائل خطأ عربية واضحة بدل نص JSON خام (401/404/429/503)، وملاحظة داخل الإعدادات عند استخدام NVIDIA
- الإصدار `v2.6.0`: **إعادة تصميم كاملة بأسلوب iOS 26 / Liquid Glass** وفق دليل Apple HIG (مهارة `apple-design`): نظام توكنز جديد (`theme/Theme.kt`) بألوان iOS الداكنة ومقياس الخطوط والبطاقات والأقسام، طبقة زجاجية وظيفية (`theme/Glass.kt`: `liquidGlass` · `GlassSurface` · `GlassIconButton` · `GlassPillButton` · `ScrollEdgeFade` · `IosBackdrop`) للأشرطة العائمة والأزرار والشرائح فقط مع إبقاء المحتوى على أسطح صلبة، عناصر iOS أصلية (Segmented Control، Switch، TextField، Chip، Slider، Progress، Sheet بـ grabber)، إعادة بناء الشاشة الرئيسية والمحرّر والتايملاين ولوحة التفاصيل والدردشة والإعدادات، وفحص تباين WCAG للألوان (5.28:1 للأزرار الأساسية)
- **قاعدة العمل:** كل تعديل يُرفع إلى GitHub، وكل إصدار جديد يُنشر الـ APK الموقّع في Releases.

لإصدار تحديث محلياً:

```bash
./scripts/release.sh 2.1.1 "وصف التحديث"
```

أو ارفع Tag يبدأ بـ `v` (مثل `v2.0.1`) ويتولى `.github/workflows/release.yml` البناء والنشر تلقائياً. سر التوقيع `KEYSTORE_BASE64` محفوظ مسبقاً في Actions ويطابق بصمة `v1.0.0`، لذا التحديث من `v1.0.0` إلى `v2.0.0` يتم فوق التثبيت الحالي دون فقدان المعرّف.

## ملاحظات

- التطبيق يعمل محلياً بالكامل؛ الاتصال بالإنترنت مطلوب فقط عند استخدام مساعد ذكاء اصطناعي سحابي (أو Ollama محلياً على الشبكة).
- رؤية الفيديو تحتاج نموذجاً يدعم الصور (GPT-4o / Gemini / …)؛ إذا كان النموذج نصياً فقط يتجاهل التطبيق اللقطات تلقائياً ويكمل بالتحليل الصوتي. تفريغ الكلام يحتاج مزوّداً يدعم `/audio/transcriptions` (OpenAI `whisper-1` أو Groq `whisper-large-v3-turbo`) أو Gemini (يعمل مباشرة)، ويمكن تحديد نموذج التفريغ من الإعدادات.
- مفتاح API لا يُخزَّن بنص عادي ولا يُرسل إلا إلى المزوّد الذي تختاره.
- لتثبيت APK يدوياً: انقله للهاتف، افتحه من «الملفات»، ووافق على «تثبيت تطبيقات غير معروفة» عند الطلب.
