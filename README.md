# ZabanFlyASR 2.0.0

[فارسی](#فارسی) · [English](#english)

<div dir="rtl">

## فارسی

با این کتابخانه می‌توانید در اپ‌های اندرویدی Kotlin و Java گفتار را روی خود گوشی به متن تبدیل کنید. فایل‌های زبان جدا از کتابخانه نصب می‌شوند. بدون ساخت دوبارهٔ APK می‌توانید بین [۳۸ بستهٔ زبان](MODELS.md) جابه‌جا شوید.

- ضبط زنده با متن موقت، خروجی نهایی و زمان هر واژه
- تشخیص گفتار و سکوت، شناسایی پایان نوبت گفتار و پاراگراف‌بندی خودکار
- انتخاب دستی زبان یا تشخیص خودکار یک زبان از بین زبان‌های بستهٔ فعال
- دریافت از اینترنت، وارد کردن فایل موجود، استفاده از سرور شخصی و بررسی SHA-256
- اجرای آفلاین بعد از نصب مدل، بدون نیاز به حساب تلگرام یا سرویس تبدیل صدای ابری

هستهٔ پردازش [TinyASR](vendor/tinyasr) با کد Rust و رابط C در همین مخزن نگهداری می‌شود. [رابط JNI](src/bridge.cpp)، [کتابخانهٔ اندروید](android/ir/zabanfly/voice) و [اپ نمونه](demo) مستقل از برنامهٔ تلگرام ساخته شده‌اند. مدل‌های گفتاری و هسته از پروژهٔ متن‌باز TinyASR هستند. این نسخه شامل آموزش مدل اختصاصی زبان‌فلای نیست.

### شروع سریع

در بلوک `dependencyResolutionManagement.repositories` فایل `settings.gradle.kts` این مخزن را کنار مخزن‌های فعلی اضافه کنید.

</div>

```kotlin
maven {
    url = uri("https://raw.githubusercontent.com/shabanshaban/ZabanFlyASR/main/maven")
    content { includeGroup("ir.zabanfly") }
}
```

<div dir="rtl">

در بخش `dependencies` فایل `app/build.gradle.kts` نسخهٔ قبلی را با این وابستگی جایگزین کنید.

</div>

```kotlin
implementation("ir.zabanfly:asr:2.0.0")
```

<div dir="rtl">

برای نصب محلی [فایل AAR](maven/ir/zabanfly/asr/2.0.0/asr-2.0.0.aar) را به `app/libs` منتقل کنید و فقط `implementation(files("libs/asr-2.0.0.aar"))` را قرار دهید. [SHA-256](maven/ir/zabanfly/asr/2.0.0/asr-2.0.0.aar.sha256) برای کنترل نسخه در دسترس است. این دو روش را هم‌زمان به کار نبرید.

کتابخانه از API 21 و اپ نمونه از API 23 پشتیبانی می‌کنند. معماری‌های موجود `arm64-v8a`، `armeabi-v7a` با NEON و `x86_64` هستند. منابع `ir/zabanfly/voice/data/*.gz` را از خروجی Gradle حذف نکنید.

اپ میزبان برای دانلود به مجوز اینترنت و برای ضبط مستقیم به مجوز میکروفون نیاز دارد. در اندروید ۶ به بعد، پیش از ضبط از کاربر مجوز میکروفون بگیرید. برای پردازش PCM موجود با مدل محلی هیچ‌کدام لازم نیست.

</div>

```xml
<uses-permission android:name="android.permission.INTERNET"/>
<uses-permission android:name="android.permission.RECORD_AUDIO"/>
```

<div dir="rtl">

### نمونهٔ Kotlin

هر فراخوانی تا پایان پردازش، نخ فراخوان را مشغول نگه می‌دارد. این عملیات را روی نخ پس‌زمینه اجرا کنید. ورودی `ShortArray` با صدای تک‌کانالهٔ PCM16 و نرخ ۱۶۰۰۰ هرتز است. فایل‌های MP3، Ogg و AAC را پیش از پردازش به این قالب تبدیل کنید.

</div>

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

<div dir="rtl">

در تمرین انگلیسی بهتر است زبان هدف را با `engine.transcribe(pcm, "en")` مشخص کنید. برای فارسی از `"fa"` استفاده کنید. فراخوانی قدیمی `transcribe(pcm)` زبان اول بسته را انتخاب می‌کند. در حالت خودکار، گفتار بسیار کوتاه یا ترکیبی ممکن است اشتباه تشخیص داده شود. انتخاب زبان برای هر نوبت یک بار انجام می‌شود.

#### ضبط زنده

این مثال از یک نمونهٔ باز `OfflineVoice` استفاده می‌کند. مقدار `chunks` دنباله‌ای از قطعه‌های صدای میکروفون است و تابع `showPreview` متن را روی نخ اصلی نمایش می‌دهد. در اپ نمونه خواندن صدا و پردازش آن روی دو نخ مجزا انجام می‌شوند.

</div>

```kotlin
val finalResult = engine.startStream(OfflineVoice.AUTO).use { stream ->
    for (chunk in chunks) {
        val current = stream.push(chunk)
        showPreview(current.text)
    }
    stream.finish()
}
```

<div dir="rtl">

- در رابط کاربری هر بار متن قبلی را با `current.text` جایگزین کنید. دادهٔ برگشتی کل متن همان نوبت را دارد. تغییرات نمایشی را روی نخ اصلی اعمال کنید.
- `committedText` و `partialText` بخش‌های تثبیت‌شده و موقت‌اند. در پایان امکان اصلاح پاراگراف‌بندی وجود دارد. `words` و `partialWords` زمان‌ها را به ثانیه می‌دهند. مدل ممکن است نشانهٔ شکست خط را هم به‌صورت واژه برگرداند.
- `pauseSeconds` و `endOfTurnProbability` آخرین مکث و احتمال پایان نوبت گفتار را نشان می‌دهند. مقدار اولیهٔ هر دو `-1` است. احتمال پایان نوبت گفتار معیاری برای نمره‌دهی تلفظ نیست.
- در بستهٔ چندزبانه، حالت خودکار برای شروع از حداکثر ۴ ثانیه صدای زنده یا ۱۲ ثانیه صدای فایل استفاده می‌کند. اگر پنجره ساکت باشد، تشخیص با پنجرهٔ بعدی ادامه پیدا می‌کند. گزینهٔ دستی برای نمایش سریع‌تر اولین کلمات مناسب است.
- برای فایل‌های طولانی از `engine.startFile("fa")`، سپس `push(buffer, offset, count)` و در پایان `finish()` استفاده کنید. محدودیت ۱۵ ثانیه برداشته شده است. متن و زمان واژه‌ها در حافظه می‌مانند. برای ضبط چندساعته نوبت‌های مجزا مدیریت کنید.
- هر موتور تنها یک نوبت فعال دارد. `finish()` نوبت را می‌بندد و `close()` بدون تکمیل، آن را لغو می‌کند. موتور را برای نوبت‌های بعدی باز نگه دارید و هنگام خروج ببندید. برای کنترل بار پردازشی از `OfflineVoice(model, threads, beam)` با مقادیر ۱ تا ۴ استفاده کنید.

[نمونهٔ قابل کامپایل Kotlin](tests/Example.kt) و [پیاده‌سازی کامل ضبط در اندروید](demo/TestVoice.java)

### فایل‌های زبان و هاست شخصی

برای شروع فارسی و انگلیسی بستهٔ [en-fa](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/en-fa.tzf.gz) کافی است. فایل فشرده را بدون استخراج انتخاب کنید. برای دریافت از حافظه، به `store.install(inputStream, null)` جریان ورودی بدهید و آن را در اپ میزبان ببندید. برای حذف، موتور را ببندید و `store.remove(pack)` را اجرا کنید.

به‌صورت پیش‌فرض `download` ابتدا فایل معتبر موجود را برمی‌گرداند، سپس در صورت نیاز نسخهٔ مشخص Hugging Face و پس از آن GitHub را امتحان می‌کند. برای قطع وابستگی دانلود به این دو سرویس، ابزار زیر با Python 3.9 یا جدیدتر فقط بسته‌های مورد نظر را برای هاست شما آماده می‌کند.

</div>

```sh
python3 tools/mirror.py mirror en-fa fr-de tr-az
# Or prepare all 38 using an existing offline collection
python3 tools/mirror.py mirror all --from-dir /path/to/downloaded-packs
```

<div dir="rtl">

پوشهٔ خروجی شامل فایل‌های تأییدشده، فهرست JSON و متن مجوزهاست. محتویات آن را روی HTTPS قرار دهید. سرور باید بایت‌های فایل را بدون استخراج یا ارسال هدر `Content-Encoding: gzip` تحویل دهد. در برنامه به جای `download` از این کد استفاده کنید. متغیر `baseUrl` آدرس پوشه در هاست شماست.

</div>

```kotlin
val model = if (store.installed(pack) &&
    runCatching { VoiceModels.identify(store.file(pack)) == pack }.getOrDefault(false)
) store.file(pack) else store.fetch(pack, java.net.URL(baseUrl.trimEnd('/') + "/" + pack.fileName), null)
```

<div dir="rtl">

فراخوانی `fetch` فقط نشانی تعیین‌شده و تغییرمسیرهای HTTPS آن را دنبال می‌کند. فهرست مجاز داخل کتابخانه ثابت است. دریافت مدل ناشناس یا نسخه‌ای با محتوای متفاوت نیازمند به‌روزرسانی فهرست و بررسی سازگاری است. برای لغو دانلود، در تابع پیشرفت مقدار `false` برگردانید.

### ساخت و آزمون

روی لینوکس x86_64 از Java 17 یا 21، Android SDK 36، Build Tools 35.0.0، NDK r28c، Rust با پشتیبانی edition 2024 و ابزارهای zip و unzip استفاده کنید. متغیرهای `ANDROID_HOME` و `ANDROID_NDK_HOME` را تنظیم کنید. ساخت با Rust 1.101.0 بررسی شده است. وابستگی خارجی Cargo وجود ندارد.

</div>

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
./build.sh
./build-demo.sh
python3 tests/check_package.py
```

<div dir="rtl">

فایل `ZabanFlyASR.aar` و اپ نمونه با شناسهٔ `ir.zabanfly.voice.v2` ساخته می‌شوند. کلید امضای نمونه در هر ساخت موقتی است. برای نصب ساخت بعدی نمونه با کلید دیگر، حذف نمونهٔ قبلی لازم می‌شود و مدل‌های داخل آن هم پاک می‌شوند. شناسهٔ نسخهٔ ۱ جداست.

[نتایج و روش تکرار تست‌ها](tests/RESULTS.md) • [فهرست بسته‌ها](MODELS.md)

### منبع و مجوزها

کد هسته و مدل‌های جانبی از [نسخهٔ ثابت TinyASR](https://github.com/dkaraush/tinyasr/tree/c2e03f26442ab2e4b9e14c3919a85eede2f86d84) و فایل‌های تشخیص گفتار از [نسخهٔ ثابت مدل‌ها](https://huggingface.co/TelegramMessenger/TinyASR/tree/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models) هستند. ناشر این نسخه‌ها را تحت Apache 2.0 عرضه کرده است. Silero VAD مجوز MIT دارد. هنگام بازتوزیع، مجوزها و اعلان‌های مربوط را نگه دارید. [اعلان‌ها](NOTICE.txt) و [متن مجوز بالادستی](vendor/tinyasr/LICENSE) همراه خروجی اندروید در `assets/zabanfly-asr` قرار دارند. نسخهٔ ۱ در مسیر جداگانهٔ Maven برای سازگاری باقی مانده است.

</div>

[English ↓](#english) · [بازگشت به فارسی ↑](#فارسی)

---

## English

ZabanFlyASR transcribes speech on Android devices using Kotlin or Java. Install language packs separately and switch between [38 packs](MODELS.md) without rebuilding your APK.

- Show live previews, final transcripts and word timestamps.
- Detect speech, silence and the end of a turn. Format long transcripts into paragraphs.
- Select a language manually or detect one of the languages in the active pack.
- Download packs, import local files or use your own server. The library verifies each pack against its SHA-256 checksum.
- Run offline after installation. Recognition requires no Telegram account or cloud speech service.

This repository includes the [TinyASR Rust engine and C API](vendor/tinyasr), a [JNI bridge](src/bridge.cpp), the [Android library](android/ir/zabanfly/voice) and a [demo app](demo). The library runs independently of the Telegram app. The recognition engine and speech models come from the open-source TinyASR project.

### Quick start

Add the Maven repository alongside your existing repositories in the `dependencyResolutionManagement.repositories` block of `settings.gradle.kts`.

```kotlin
maven {
    url = uri("https://raw.githubusercontent.com/shabanshaban/ZabanFlyASR/main/maven")
    content { includeGroup("ir.zabanfly") }
}
```

In the `dependencies` block of `app/build.gradle.kts`, add this dependency or replace the previous version.

```kotlin
implementation("ir.zabanfly:asr:2.0.0")
```

For local installation, copy the [AAR](maven/ir/zabanfly/asr/2.0.0/asr-2.0.0.aar) into `app/libs` and use only `implementation(files("libs/asr-2.0.0.aar"))`. Verify the file against the [SHA-256 checksum](maven/ir/zabanfly/asr/2.0.0/asr-2.0.0.aar.sha256). Choose one installation method to avoid duplicate classes.

The library requires Android API 21 or later. The demo requires API 23 or later. Supported ABIs are `arm64-v8a`, `armeabi-v7a` with NEON and `x86_64`. Keep `ir/zabanfly/voice/data/*.gz` in your Gradle output.

Declare internet access for downloads and microphone access for live recording in your app manifest. On Android 6 and later, request microphone permission at runtime before recording. Processing existing PCM samples with a local model requires neither permission.

```xml
<uses-permission android:name="android.permission.INTERNET"/>
<uses-permission android:name="android.permission.RECORD_AUDIO"/>
```

### Kotlin example

All calls are synchronous. Run them on a background thread. Supply a `ShortArray` of mono, signed 16-bit PCM samples at 16 kHz. Decode MP3, Ogg or AAC audio to this format first.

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

For an English exercise, specify the target language with `engine.transcribe(pcm, "en")`. For Persian, use `"fa"`. The original `transcribe(pcm)` overload selects the first language in the pack. Automatic detection selects one language per session and may struggle with very short or mixed-language speech.

#### Live transcription

Use an open `OfflineVoice` instance. Here, `chunks` supplies successive microphone buffers and `showPreview` updates the UI on the main thread. The demo captures and processes audio on separate threads.

```kotlin
val finalResult = engine.startStream(OfflineVoice.AUTO).use { stream ->
    for (chunk in chunks) {
        val current = stream.push(chunk)
        showPreview(current.text)
    }
    stream.finish()
}
```

- Replace the previous preview with `current.text` on each update. It contains the whole session so far.
- `committedText` and `partialText` hold confirmed and provisional text. Final paragraph formatting may revise earlier text. `words` and `partialWords` include timestamps in seconds. A line break may appear as a word.
- `pauseSeconds` and `endOfTurnProbability` report the last pause and the probability that the speaker has finished. Both start at `-1`. This probability does not measure pronunciation quality.
- For multilingual packs, automatic detection initially buffers up to 4 seconds of live input or 12 seconds of recorded audio. If it hears silence, it continues with the next window. Select a language manually for a faster first preview.
- For long recordings, call `engine.startFile("fa")`, feed chunks with `push(buffer, offset, count)` and call `finish()` at the end. The former 15-second limit is gone. Text and timestamps stay in memory, so split multi-hour recordings into sessions.
- Each engine supports one active session. `finish()` returns the final result and ends the session. Calling `close()` before finishing cancels it. Reuse the engine across sessions and close it when done. To tune CPU usage, pass values from 1 to 4 for both `threads` and `beam` in `OfflineVoice(model, threads, beam)`.

[Compilable Kotlin example](tests/Example.kt) · [Android microphone implementation](demo/TestVoice.java)

### Language packs and self-hosting

The [en-fa pack](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/en-fa.tzf.gz) supports both English and Persian. Keep the file compressed. To import a local pack, pass its stream to `store.install(inputStream, null)` and close the stream in your app. To remove a pack, close its engine and call `store.remove(pack)`.

By default, `download` reuses a verified local file. If needed, it tries the pinned Hugging Face revision, then GitHub. To host your own copies, use Python 3.9 or later to prepare the packs you need.

```sh
python3 tools/mirror.py mirror en-fa fr-de tr-az
# Or prepare all 38 using an existing offline collection
python3 tools/mirror.py mirror all --from-dir /path/to/downloaded-packs
```

Publish the output directory over HTTPS. It includes the verified files, a JSON catalog and license notices. Serve the original compressed bytes without extracting them or setting `Content-Encoding: gzip`. Set `baseUrl` to your hosted directory and replace the `download` call with the following code.

```kotlin
val model = if (store.installed(pack) &&
    runCatching { VoiceModels.identify(store.file(pack)) == pack }.getOrDefault(false)
) store.file(pack) else store.fetch(pack, java.net.URL(baseUrl.trimEnd('/') + "/" + pack.fileName), null)
```

`fetch` follows only the supplied URL and its HTTPS redirects. The library has a built-in list of accepted files. New packs or changed contents require a catalog update and compatibility check. To cancel a download, return `false` from the progress callback.

### Build and test

On Linux x86_64, install Java 17 or 21, Android SDK 36, Build Tools 35.0.0, NDK r28c, Rust with edition 2024 support, `zip` and `unzip`. Set `ANDROID_HOME` and `ANDROID_NDK_HOME`. The build was tested with Rust 1.101.0 and has no external Cargo dependencies.

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
./build.sh
./build-demo.sh
python3 tests/check_package.py
```

The scripts produce `ZabanFlyASR.aar` and a demo APK with application ID `ir.zabanfly.voice.v2`. Each demo build uses a temporary signing key. If the key changes, uninstall the previous demo before installing the new one. Uninstalling removes its downloaded packs. The version 1 demo has a separate application ID.

[Test results and instructions](tests/RESULTS.md) · [Pack catalog](MODELS.md)

### Sources and licenses

The engine and support models come from a [pinned TinyASR revision](https://github.com/dkaraush/tinyasr/tree/c2e03f26442ab2e4b9e14c3919a85eede2f86d84). The speech packs come from a [pinned model revision](https://huggingface.co/TelegramMessenger/TinyASR/tree/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models). The publisher releases both under Apache 2.0. Silero VAD uses the MIT license. Retain the applicable licenses and notices when redistributing. Android builds include the [notices](NOTICE.txt) and [upstream license](vendor/tinyasr/LICENSE) in `assets/zabanfly-asr`. Version 1 remains available at its original Maven path for compatibility.

[فارسی ↑](#فارسی) · [Back to English ↑](#english)
