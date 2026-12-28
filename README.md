# ZabanFlyASR

کتابخانهٔ اندروید برای تبدیل گفتار به متن روی دستگاه. یک نسخه برای ۳۸ بستهٔ گفتاری فهرست فعلی TinyASR کافی است. در اپ نمونه می‌توانید بسته را پیدا و دانلود کنید، فایل قبلی را از گوشی وارد کنید، زبان گفتار را انتخاب کنید و نتیجهٔ ضبط را ببینید.

- کتابخانه برای Android 5.0 به بالا و اپ تست برای Android 6.0 به بالا ساخته شده‌اند.
- پردازنده‌های پشتیبانی‌شده شامل `arm64-v8a`، `armeabi-v7a` و `x86_64` هستند.
- ورودی موتور PCM تک‌کاناله، ۱۶ بیت علامت‌دار، ۱۶ کیلوهرتز و بین ۰٫۲ تا ۱۵ ثانیه است. خروجی پس از پایان جمله تولید می‌شود.
- برنامه فقط برای دریافت مدل به اینترنت نیاز دارد. اپ نمونه صدای کاربر را در حافظهٔ موقت پردازش می‌کند و آن را در فایل نمی‌نویسد.
- انتخاب زبان گفتار دستی است. تشخیص بستهٔ واردشده با بررسی محتوای فایل انجام می‌شود.
- این نسخه آزمایشی است. برای دقت هر زبان، از جمله زبان‌های دارای گویش‌های مختلف، روی گوشی‌های هدف آزمون جداگانه بگیرید.

## نصب از GitHub

این مخزن شامل فایل AAR و یک مخزن Maven است. در `settings.gradle.kts` بخش زیر را داخل `dependencyResolutionManagement.repositories` موجود اضافه کنید. مخزن‌های فعلی پروژه را نگه دارید.

```kotlin
maven {
    url = uri("https://raw.githubusercontent.com/shabanshaban/ZabanFlyASR/main/maven")
    content { includeGroup("ir.zabanfly") }
}
```

در بخش `dependencies` فایل `app/build.gradle.kts` بنویسید

```kotlin
implementation("ir.zabanfly:asr:1.0.0")
```

برای نصب محلی، [فایل AAR](maven/ir/zabanfly/asr/1.0.0/asr-1.0.0.aar) را به `app/libs` منتقل کنید و فقط از وابستگی محلی زیر استفاده کنید.

```kotlin
implementation(files("libs/asr-1.0.0.aar"))
```

در پروژه‌هایی که نسخهٔ آزمایشی قدیمی دارند، وابستگی قبلی را حذف کنید تا کلاس‌ها تکراری نشوند. برای ساخت‌های حساس، محتوای وابستگی را با [SHA-256 نسخه](maven/ir/zabanfly/asr/1.0.0/asr-1.0.0.aar.sha256) کنترل و در تنظیمات تأیید وابستگی Gradle ثبت کنید.

## مجوزهای اپ

خود کتابخانه هیچ مجوزی به برنامهٔ میزبان اضافه نمی‌کند. برای دانلود اینترنتی در اپ و ضبط از میکروفون، این خطوط را در عنصر `manifest` قرار دهید. مجوز میکروفون را موقع ضبط نیز از کاربر بگیرید. برای وارد کردن فایل با انتخابگر سیستم به مجوز دسترسی عمومی به حافظه نیازی نیست.

```xml
<uses-permission android:name="android.permission.INTERNET"/>
<uses-permission android:name="android.permission.RECORD_AUDIO"/>
```

## نمونهٔ Kotlin

کدهای مدل و زبان از [فهرست نسخه](MODELS.md) خوانده می‌شوند. عملیات دانلود، باز کردن و پردازش همگام است. تابع نمونه را در ترد پس‌زمینه اجرا کنید.

```kotlin
import android.content.Context
import ir.zabanfly.voice.OfflineVoice
import ir.zabanfly.voice.VoiceModels
import java.io.File

fun recognize(context: Context, pcm: ShortArray, id: String, language: String): String {
    val store = VoiceModels(File(context.noBackupFilesDir, "speech"))
    val pack = requireNotNull(VoiceModels.find(id))
    require(language in pack.languages)
    val file = store.download(pack) { done, total ->
        // Update progress on the UI thread. Return false to cancel.
        true
    }
    return OfflineVoice(file).use { it.transcribe(pcm, language) }
}
```

برای فارسی از `recognize(context, pcm, "en-fa", "fa")` و برای آلمانی از `recognize(context, pcm, "fr-de", "de")` استفاده کنید. در تمرین‌های پشت‌سرهم، یک نمونهٔ `OfflineVoice` را تا پایان جلسه نگه دارید و با تغییر مدل یا پایان کار، `close()` را صدا بزنید. ورودی باید نمونه‌های صوتی باشد. دادهٔ فشردهٔ OGG، MP3 یا هدر فایل WAV را مستقیماً وارد نکنید.

| عملیات | رابط |
|---|---|
| تمام بسته‌ها | `VoiceModels.ALL` |
| نام فایل، حجم و زبان‌ها | `pack.fileName`، `pack.bytes`، `pack.languages` |
| وجود فایل با اندازهٔ صحیح | `store.installed(pack)` |
| بررسی کامل فایل | `VoiceModels.identify(file)` |
| وارد کردن فایل با هر نام | `input.use { store.install(it, null) }` |
| دریافت از یک نشانی HTTPS دلخواه | `store.fetch(pack, url, null)` |
| دسترسی آفلاین به فایل | `store.file(pack)` |
| حذف از حافظهٔ برنامه | `store.remove(pack)` |

بار اول مدل از [نسخهٔ مشخص روی Hugging Face](https://huggingface.co/TelegramMessenger/TinyASR/tree/7a22af6ecb5b28aab96afb92be6b528b079a4d7d/models) دریافت می‌شود. در صورت خطا، دانلود از مخزن بالادستی در GitHub هم امتحان می‌شود. فایل با SHA-256 مورد انتظار تطبیق داده می‌شود و تنها پس از تأیید جایگزین می‌شود. دانلود مجدد با وجود فایل معتبر به شبکه نیاز ندارد. هر برنامه حافظهٔ خصوصی خودش را دارد.

## اپ تست و ساخت از سورس

- [صفحهٔ تست اندروید](demo/TestVoice.java) شامل جست‌وجو، دانلود و لغو، ورود فایل، تعویض و حذف مدل و ضبط صداست. برای فارسی، بستهٔ `en-fa` یا `fa` را انتخاب کنید. داخل بستهٔ چندزبانه، زبان گفتار را پیش از ضبط انتخاب کنید.
- سورس موتور در [src](src) و رابط عمومی جاوا در [android](android/ir/zabanfly/voice) است. فایل مدل و کلید امضا در مخزن قرار نمی‌گیرند.
- در لینوکس x86_64 با JDK 17 یا 21، Android SDK 35، Build Tools 35.0.0، NDK r28c، Bash، zip و unzip اجرا کنید. در صورت استفاده از کامپایلر Eclipse می‌توانید `ECJ_JAR` را تعیین کنید.

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.2.13676358"
bash build.sh
bash build-demo.sh
```

فایل‌های خروجی `ZabanFlyASR.aar` و `ZabanFlyVoiceTest.apk` هستند. اسکریپت دمو برای هر ساخت یک کلید موقت جدید ایجاد می‌کند. این APK برای تست است. برای جایگزین کردن یک نسخهٔ تست با امضای متفاوت باید نسخهٔ تست قبلی را حذف کنید. تعویض مدل داخل برنامه نیازی به نصب مجدد ندارد.

## دامنه و شرایط استفاده

این نسخه فقط فایل فشردهٔ اصلی بسته‌های [فهرست تأییدشده](MODELS.md) را می‌پذیرد. افزودن مدل منتشرشده در آینده به بررسی سازگاری و به‌روزرسانی فهرست نیاز دارد. [نتایج آزمون](tests/RESULTS.md) دامنهٔ بررسی را توضیح می‌دهد.

مدل‌ها و موتور رسمی تلگرام در این مخزن و فایل AAR قرار ندارند. [ناشر](https://huggingface.co/TelegramMessenger/TinyASR#license) وزن‌های مدل را نیز مشمول GPL نسخهٔ ۳ یا بالاتر معرفی می‌کند. پیش از توزیع تجاری اپ یا میزبانی مدل، شرایط انتشار آن‌ها را جداگانه بررسی کنید. [منابع و اعلان‌ها](NOTICE.txt)
