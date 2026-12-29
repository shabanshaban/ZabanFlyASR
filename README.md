# ZabanFlyASR 2.0.0

تبدیل گفتار به متن روی خود گوشی برای اپ‌های اندرویدی Kotlin و Java. فایل‌های زبان جدا از کتابخانه نصب می‌شوند. با همین نسخه می‌توانید جابه‌جا شدن بین [۳۸ بستهٔ زبان](MODELS.md) را بدون ساخت دوبارهٔ APK انجام دهید.

- ضبط زنده با متن موقت، خروجی نهایی و زمان هر واژه
- تشخیص گفتار و سکوت، شناسایی پایان جمله و پاراگراف‌بندی خودکار
- انتخاب دستی زبان یا تشخیص خودکار یک زبان از بین زبان‌های بستهٔ فعال
- دریافت از اینترنت، وارد کردن فایل موجود، استفاده از سرور شخصی و بررسی SHA-256
- اجرای آفلاین بعد از نصب مدل، بدون نیاز به حساب تلگرام یا سرویس تبدیل صدای ابری

هستهٔ پردازش [TinyASR](vendor/tinyasr) با کد Rust و رابط C در همین مخزن نگهداری می‌شود. [رابط JNI](src/bridge.cpp)، [کتابخانهٔ اندروید](android/ir/zabanfly/voice) و [اپ نمونه](demo) مستقل از برنامهٔ تلگرام ساخته شده‌اند. مدل‌های گفتاری و هسته از پروژهٔ متن‌باز TinyASR هستند. این نسخه شامل آموزش مدل اختصاصی زبان‌فلای نیست.

## شروع سریع

در بلوک `dependencyResolutionManagement.repositories` فایل `settings.gradle.kts` این مخزن را کنار مخزن‌های فعلی اضافه کنید.

```kotlin
maven {
    url = uri("https://raw.githubusercontent.com/shabanshaban/ZabanFlyASR/main/maven")
    content { includeGroup("ir.zabanfly") }
}
```

در بخش `dependencies` فایل `app/build.gradle.kts` نسخهٔ قبلی را با این وابستگی جایگزین کنید.

```kotlin
implementation("ir.zabanfly:asr:2.0.0")
```

برای نصب محلی [فایل AAR](maven/ir/zabanfly/asr/2.0.0/asr-2.0.0.aar) را به `app/libs` منتقل کنید و فقط `implementation(files("libs/asr-2.0.0.aar"))` را قرار دهید. [SHA-256](maven/ir/zabanfly/asr/2.0.0/asr-2.0.0.aar.sha256) برای کنترل نسخه در دسترس است. این دو روش را هم‌زمان به کار نبرید.

کتابخانه از API 21 و اپ نمونه از API 23 پشتیبانی می‌کنند. معماری‌های موجود `arm64-v8a`، `armeabi-v7a` با NEON و `x86_64` هستند. منابع `ir/zabanfly/voice/data/*.gz` را از خروجی Gradle حذف نکنید.

اپ میزبان برای دانلود به مجوز اینترنت و برای ضبط مستقیم به مجوز میکروفون نیاز دارد. در اندروید ۶ به بعد، پیش از ضبط از کاربر مجوز میکروفون بگیرید. برای پردازش PCM موجود با مدل محلی هیچ‌کدام لازم نیست.

```xml
<uses-permission android:name="android.permission.INTERNET"/>
<uses-permission android:name="android.permission.RECORD_AUDIO"/>
```

## نمونهٔ Kotlin

همهٔ فراخوانی‌ها هم‌زمان روی نخ فراخوان اجرا می‌شوند. عملیات را در نخ پس‌زمینه انجام دهید. ورودی `ShortArray` با صدای تک‌کانالهٔ PCM16 و نرخ ۱۶۰۰۰ هرتز است. فایل‌های MP3، Ogg و AAC را پیش از پردازش به این قالب تبدیل کنید.

```kotlin
import ir.zabanfly.voice.OfflineVoice
import ir.zabanfly.voice.VoiceModels
import java.io.File

val store = VoiceModels(File(context.noBackupFilesDir, "speech"))
val pack = requireNotNull(VoiceModels.find("en-fa"))
val model = store.download(pack, null) // Reuses an intact cached file.

OfflineVoice(model).use { engine ->
    val result = engine.transcribeDetailed(pcm, OfflineVoice.AUTO)
    val language = result.language
    val text = result.text
    val firstWordTime = result.words.firstOrNull()?.startSeconds
}
```

در تمرین انگلیسی بهتر است زبان هدف را با `engine.transcribe(pcm, "en")` مشخص کنید. برای فارسی از `"fa"` استفاده کنید. فراخوانی قدیمی `transcribe(pcm)` زبان اول بسته را انتخاب می‌کند. در حالت خودکار، گفتار بسیار کوتاه یا ترکیبی ممکن است اشتباه تشخیص داده شود. انتخاب زبان برای هر نوبت یک بار انجام می‌شود.

### ضبط زنده

این مثال از یک نمونهٔ باز `OfflineVoice` استفاده می‌کند. مقدار `chunks` دنباله‌ای از قطعه‌های صدای میکروفون است. در اپ نمونه خواندن صدا و پردازش آن روی دو نخ مجزا انجام می‌شوند.

```kotlin
val finalResult = engine.startStream(OfflineVoice.AUTO).use { stream ->
    for (chunk in chunks) {
        val current = stream.push(chunk)
        showPreview(current.text)
    }
    stream.finish()
}
```

- در رابط کاربری هر بار متن قبلی را با `current.text` جایگزین کنید. دادهٔ برگشتی کل متن همان نوبت را دارد. تغییرات نمایشی را روی نخ اصلی اعمال کنید.
- `committedText` و `partialText` بخش‌های تثبیت‌شده و موقت‌اند. در پایان امکان اصلاح پاراگراف‌بندی وجود دارد. `words` و `partialWords` زمان‌ها را به ثانیه می‌دهند. مدل ممکن است نشانهٔ شکست خط را هم به‌صورت واژه برگرداند.
- `pauseSeconds` و `endOfTurnProbability` آخرین مکث و احتمال پایان جمله را نشان می‌دهند. مقدار اولیهٔ هر دو ‎−۱ است. احتمال پایان جمله معیاری برای نمره‌دهی تلفظ نیست.
- در بستهٔ چندزبانه، حالت خودکار برای شروع از حداکثر ۴ ثانیه صدای زنده یا ۱۲ ثانیه صدای فایل استفاده می‌کند. اگر پنجره ساکت باشد، تشخیص با پنجرهٔ بعدی ادامه پیدا می‌کند. گزینهٔ دستی برای نمایش سریع‌تر اولین کلمات مناسب است.
- برای فایل‌های طولانی از `engine.startFile("fa")`، سپس `push(buffer, offset, count)` و در پایان `finish()` استفاده کنید. محدودیت ۱۵ ثانیه برداشته شده است. متن و زمان واژه‌ها در حافظه می‌مانند. برای ضبط چندساعته نوبت‌های مجزا مدیریت کنید.
- هر موتور تنها یک نوبت فعال دارد. `finish()` نوبت را می‌بندد و `close()` بدون تکمیل، آن را لغو می‌کند. موتور را برای نوبت‌های بعدی باز نگه دارید و هنگام خروج ببندید. برای کنترل بار پردازشی از `OfflineVoice(model, threads, beam)` با مقادیر ۱ تا ۴ استفاده کنید.
- [نمونهٔ قابل کامپایل Kotlin](tests/Example.kt) و [پیاده‌سازی کامل ضبط در اندروید](demo/TestVoice.java)

## فایل‌های زبان و هاست شخصی

برای شروع فارسی و انگلیسی بستهٔ [en-fa](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/en-fa.tzf.gz) کافی است. فایل فشرده را بدون استخراج انتخاب کنید. برای دریافت از حافظه، به `store.install(inputStream, null)` جریان ورودی بدهید و آن را در اپ میزبان ببندید. برای حذف، موتور را ببندید و `store.remove(pack)` را اجرا کنید.

به‌صورت پیش‌فرض `download` ابتدا فایل معتبر موجود را برمی‌گرداند، سپس در صورت نیاز نسخهٔ مشخص Hugging Face و پس از آن GitHub را امتحان می‌کند. برای قطع وابستگی دانلود به این دو سرویس، ابزار زیر با Python 3.9 یا جدیدتر فقط بسته‌های مورد نظر را برای هاست شما آماده می‌کند.

```sh
python3 tools/mirror.py mirror en-fa fr-de tr-az
# Or prepare all 38 using an existing offline collection
python3 tools/mirror.py mirror all --from-dir /path/to/downloaded-packs
```

پوشهٔ خروجی شامل فایل‌های تأییدشده، فهرست JSON و متن مجوزهاست. محتویات آن را روی HTTPS قرار دهید. سرور باید بایت‌های فایل را بدون استخراج یا ارسال هدر `Content-Encoding: gzip` تحویل دهد. در برنامه به جای `download` از این کد استفاده کنید. متغیر `baseUrl` آدرس پوشه در هاست شماست.

```kotlin
val model = if (store.installed(pack) &&
    runCatching { VoiceModels.identify(store.file(pack)) == pack }.getOrDefault(false)
) store.file(pack) else store.fetch(pack, java.net.URL(baseUrl.trimEnd('/') + "/" + pack.fileName), null)
```

فراخوانی `fetch` فقط نشانی تعیین‌شده و تغییرمسیرهای HTTPS آن را دنبال می‌کند. فهرست مجاز داخل کتابخانه ثابت است. دریافت مدل ناشناس یا نسخه‌ای با محتوای متفاوت نیازمند به‌روزرسانی فهرست و بررسی سازگاری است. برای لغو دانلود، در تابع پیشرفت مقدار `false` برگردانید.

## ساخت و آزمون

روی لینوکس x86_64 از Java 17 یا 21، Android SDK 36، Build Tools 35.0.0، NDK r28c، Rust با پشتیبانی edition 2024 و ابزارهای zip و unzip استفاده کنید. متغیرهای `ANDROID_HOME` و `ANDROID_NDK_HOME` را تنظیم کنید. ساخت با Rust 1.101.0 بررسی شده است. وابستگی خارجی Cargo وجود ندارد.

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
./build.sh
./build-demo.sh
python3 tests/check_package.py
```

فایل `ZabanFlyASR.aar` و اپ نمونه با شناسهٔ `ir.zabanfly.voice.v2` ساخته می‌شوند. کلید امضای نمونه در هر ساخت موقتی است. برای نصب ساخت بعدی نمونه با کلید دیگر، حذف نمونهٔ قبلی لازم می‌شود و مدل‌های داخل آن هم پاک می‌شوند. شناسهٔ نسخهٔ ۱ جداست.

[نتایج و روش تکرار تست‌ها](tests/RESULTS.md) • [فهرست بسته‌ها](MODELS.md)

## منبع و مجوزها

کد هسته و مدل‌های جانبی از [نسخهٔ ثابت TinyASR](https://github.com/dkaraush/tinyasr/tree/c2e03f26442ab2e4b9e14c3919a85eede2f86d84) و فایل‌های تشخیص گفتار از [نسخهٔ ثابت مدل‌ها](https://huggingface.co/TelegramMessenger/TinyASR/tree/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models) هستند. ناشر این نسخه‌ها را تحت Apache 2.0 عرضه کرده است. Silero VAD مجوز MIT دارد. هنگام بازتوزیع، مجوزها و اعلان‌های مربوط را نگه دارید. [اعلان‌ها](NOTICE.txt) و [متن مجوز بالادستی](vendor/tinyasr/LICENSE) همراه خروجی اندروید در `assets/zabanfly-asr` قرار دارند. نسخهٔ ۱ در مسیر جداگانهٔ Maven برای سازگاری باقی مانده است.
