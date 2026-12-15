<p align="center">
  <img src="docs/icon.png" width="140" alt="Khaviar Walkie icon"/>
</p>

<h1 align="center">خاویار واکی — Khaviar Walkie</h1>

<p align="center">
  واکی‌تاکی و پیام‌رسان محلی روی وای‌فای؛ بدون سرور، بدون اینترنت و بدون ثبت‌نام با رمز.
</p>

---

## فارسی

### معرفی
«خاویار واکی» یک اپلیکیشن اندروید (Kotlin + Jetpack Compose) است که دستگاه‌های متصل به **یک شبکهٔ وای‌فای** را به‌صورت خودکار پیدا می‌کند و امکان **صحبت گروهی (push-to-talk)** و **ارسال پیام متنی** بین آن‌ها را فراهم می‌کند. هیچ سرور یا اینترنتی لازم نیست؛ همه‌چیز مستقیماً روی شبکهٔ محلی انجام می‌شود.

### امکانات
- **ورود فقط با نام کاربری** — بدون رمز عبور و بدون حساب کاربری.
- **کشف خودکار کاربران اطراف** روی همان وای‌فای (UDP broadcast + multicast).
- **واکی‌تاکی گروهی**: دکمهٔ بزرگ را نگه دار و صحبت کن، رها کن تا ارسال شود.
  - نمایش «در حال صحبت» برای هر کاربر با حلقهٔ متحرک.
  - نیمه‌دوطرفه: وقتی کسی صحبت می‌کند، دکمهٔ تو غیرفعال می‌شود.
  - نوار سطح صدا هنگام ارسال.
- **پیام متنی گروهی** به همهٔ افراد کانال، با نمایش فرستنده، ساعت، حباب‌های چت و شمارندهٔ پیام‌های خوانده‌نشده.
- **رابط کاربری مدرن و تیره** با رنگ‌های مینتی، راست‌به‌چپ کامل و آیکون اختصاصی (Adaptive Icon + Monochrome).
- بدون نیاز به اینترنت، حساب کاربری، یا تنظیم سرور.

### نحوهٔ کار فنی
- ارتباط روی پورت UDP **45871**.
- حضور: بسته‌های `K1|P|<id>|<name>` هر ۲ ثانیه به broadcast (`255.255.255.255`) و گروه multicast (`239.255.77.77`).
- صدا: ضبط با `AudioRecord` (PCM 16-bit، 16kHz، mono، منبع `VOICE_COMMUNICATION`)، ارسال در بسته‌های ۲۰ میلی‌ثانیه‌ای (۶۴۰ بایت) به‌صورت unicast به کاربران کشف‌شده و پخش با `AudioTrack`.
- متن: بسته‌های `K1|T|<id>|<name>|<msgId>|<timestamp>|<text>` با حذف پیام‌های تکراری.
- خداحافظی: `K1|B|<id>` هنگام خروج.
- `MulticastLock` برای دریافت مطمئن بسته‌های multicast روی وای‌فای.

### ساخت
پیش‌نیازها:
- JDK 17
- Android SDK Platform 35 و Build-Tools 35.0.0 (`ANDROID_HOME` یا فایل `local.properties`)
- اتصال به اینترنت برای دریافت وابستگی‌های Gradle (مخازن Aliyun و Google/Maven Central در `settings.gradle.kts` تنظیم شده‌اند)

```bash
./gradlew assembleDebug
```

خروجی: `app/build/outputs/apk/debug/app-debug.apk`

نصب روی گوشی متصل:
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

| مشخصه | مقدار |
|---|---|
| `applicationId` | `com.khaviar.app` |
| نسخه | `2.1.0` (versionCode 12) |
| minSdk / targetSdk | 24 / 35 |
| زبان | Kotlin 2.0.21، Jetpack Compose (Material 3) |

### مجوزها
- `RECORD_AUDIO` — ضبط صدا هنگام نگه‌داشتن دکمهٔ صحبت (در زمان اجرا پرسیده می‌شود).
- `INTERNET`، `ACCESS_NETWORK_STATE`، `ACCESS_WIFI_STATE` — ارتباط UDP و تشخیص اتصال وای‌فای.
- `CHANGE_WIFI_MULTICAST_STATE` — فعال‌کردن MulticastLock.

### محدودیت‌ها و نکات امنیتی
- هر دو دستگاه باید روی **یک وای‌فای** باشند؛ در شبکه‌هایی با «جداسازی کلاینت» (AP/Client Isolation) یا وای‌فای مهمان، دستگاه‌ها همدیگر را نمی‌بینند.
- صدا و پیام‌ها روی شبکهٔ محلی **رمزنگاری نمی‌شوند**؛ برای شبکه‌های مورد اعتماد استفاده شود.
- کانال **گروهی** است؛ همهٔ افراد حاضر در کانال صدا و پیام‌ها را دریافت می‌کنند.
- APK فعلی با کلید debug امضا شده است؛ برای انتشار عمومی باید کلید release خودتان را تنظیم کنید.
- روی برخی گوشی‌ها (مانند MIUI) ممکن است لازم باشد حالت ذخیرهٔ باتری برای برنامه غیرفعال شود تا در پس‌زمینه متوقف نشود؛ با این حال برنامه برای کار کردن باید در پیش‌زمینه باز باشد (`FLAG_KEEP_SCREEN_ON`).

### ساختار پروژه
```
app/src/main/java/com/khaviar/app/
  MainActivity.kt   # رابط کاربری Compose (ورود، واکی‌تاکی، چت، پروفایل)
  LanWalkie.kt      # کشف شبکه، ارسال/دریافت صدا و متن، پخش و ضبط
app/src/main/res/
  drawable/         # آیکون تطبیقی و مونوکروم
  mipmap-*/         # آیکون‌های قدیمی PNG
  values/styles.xml # تم تیره
```

### نسخه‌ها
- **2.1.0** — افزودن پیام متنی گروهی، شمارندهٔ پیام‌های خوانده‌نشده و دکمهٔ چت.
- **2.0.0** — بازطراحی کامل به واکی‌تاکی محلی روی وای‌فای + آیکون اختصاصی.

---

## English

**Khaviar Walkie** is a serverless LAN walkie-talkie and group chat Android app built with Kotlin and Jetpack Compose. Devices on the same Wi-Fi network discover each other over UDP broadcast/multicast (port 45871), stream push-to-talk voice as 16 kHz mono PCM datagrams, and exchange group text messages. A username is the only thing required to join; there are no accounts, passwords, or internet dependencies.

### Features
- Username-only join, auto-discovery of nearby users on the same Wi-Fi.
- Group push-to-talk: hold the large button to talk, release to send; half-duplex busy handling, speaking indicators, and an amplitude meter.
- Group text chat with sender names, timestamps, bubbles, and unread badge.
- Dark teal Compose UI, full RTL layout, custom adaptive + monochrome launcher icon.
- Min SDK 24, target/compile SDK 35, JDK 17.

### Build
```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Limitations
- Works only on a single trusted Wi-Fi network (client isolation blocks discovery).
- Traffic is unencrypted LAN UDP; this is a local, group-wide channel, not a private call.
- Debug-signed APK only; configure a release keystore before publishing.

## License
This project is provided as-is for personal/educational use.
