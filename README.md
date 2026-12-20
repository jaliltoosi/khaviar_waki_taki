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
- **تماس گروهی انتخابی**: آغازکنندهٔ تماس خودش انتخاب می‌کند چه کسانی در تماس باشند.
  - فقط افراد انتخاب‌شده دعوت می‌شوند و فقط صدای اعضای پذیرفته‌شده را می‌شنوند/دریافت می‌کنند.
  - دعوت‌شدگان می‌توانند دعوت را بپذیرند یا رد کنند؛ تا پذیرش، تماس شروع نمی‌شود.
  - میزبان در طول تماس می‌تواند اعضا را کم یا اضافه کند و تماس را برای همه پایان دهد.
  - اعضا هر زمان می‌توانند از تماس خارج شوند؛ خروج آخرین عضو یا ماندن تنها میزبان، تماس را پایان می‌دهد.
  - در حین تماس گروهی، صدای کانال باز نادیده گرفته می‌شود تا تماس خصوصی بماند.
- **پیام متنی گروهی** به همهٔ افراد کانال، با نمایش فرستنده، ساعت، حباب‌های چت و شمارندهٔ پیام‌های خوانده‌نشده.
- **درباره ما**: دسترسی از صفحهٔ ورود، صفحهٔ اصلی و پروفایل؛ راست‌چین با نام برنامه‌نویس «محمد پارسا طوسی فر» و ایمیل `sarbazvatan1396@gmail.com` با امکان کپی یا ارسال ایمیل.
- **رابط کاربری مدرن و تیره** با رنگ‌های مینتی، راست‌به‌چپ کامل و آیکون اختصاصی (Adaptive Icon + Monochrome).
- بدون نیاز به اینترنت، حساب کاربری، یا تنظیم سرور.

### نحوهٔ کار فنی
- ارتباط روی پورت UDP **45871**.
- حضور: بسته‌های `K1|P|<id>|<name>` هر ۲ ثانیه به broadcast (`255.255.255.255`) و گروه multicast (`239.255.77.77`).
- صدای کانال باز: ضبط با `AudioRecord` (PCM 16-bit، 16kHz، mono، منبع `VOICE_COMMUNICATION`)، ارسال در بسته‌های ۲۰ میلی‌ثانیه‌ای (۶۴۰ بایت) با `K1|V|...` به‌صورت unicast به کاربران کشف‌شده و پخش با `AudioTrack`.
- متن: بسته‌های `K1|T|<id>|<name>|<msgId>|<timestamp>|<text>` با حذف پیام‌های تکراری.
- خداحافظی: `K1|B|<id>` هنگام خروج.
- کنترل تماس گروهی (همگی با پیشوند `K1|`):
  - `K1|C|<callId>|<hostId>|<hostName>|<revision>|<id:J,id:I,...>` — همگام‌سازی معتبر فهرست اعضا از میزبان به اعضا (`J` پذیرفته‌شده، `I` دعوت‌شده)؛ میزبان هر ۱٫۵ ثانیه آن را ارسال می‌کند.
  - `K1|A|<callId>|<userId>|<userName>` — پذیرش دعوت (از دعوت‌شده به میزبان، با تکرار تا تأیید میزبان).
  - `K1|D|<callId>|<userId>` — رد دعوت یا حذف عضو.
  - `K1|L|<callId>|<userId>` — خروج عضو از تماس.
  - `K1|E|<callId>` — پایان تماس از سوی میزبان.
  - `K1|G|<callId>|<senderId>|<senderName>|<sequence>|<pcm>` — صدای تماس گروهی، فقط unicast به اعضای پذیرفته‌شدهٔ همان تماس.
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
| نسخه | `2.2.0` (versionCode 13) |
| minSdk / targetSdk | 24 / 35 |
| زبان | Kotlin 2.0.21، Jetpack Compose (Material 3) |

### مجوزها
- `RECORD_AUDIO` — ضبط صدا هنگام نگه‌داشتن دکمهٔ صحبت (در زمان اجرا پرسیده می‌شود).
- `INTERNET`، `ACCESS_NETWORK_STATE`، `ACCESS_WIFI_STATE` — ارتباط UDP و تشخیص اتصال وای‌فای.
- `CHANGE_WIFI_MULTICAST_STATE` — فعال‌کردن MulticastLock.

### محدودیت‌ها و نکات امنیتی
- هر دو دستگاه باید روی **یک وای‌فای** باشند؛ در شبکه‌هایی با «جداسازی کلاینت» (AP/Client Isolation) یا وای‌فای مهمان، دستگاه‌ها همدیگر را نمی‌بینند.
- صدا و پیام‌ها روی شبکهٔ محلی **رمزنگاری نمی‌شوند**؛ برای شبکه‌های مورد اعتماد استفاده شود.
- در حین تماس گروهی فقط صدای اعضای پذیرفته‌شدهٔ همان تماس و فقط برای همان اعضا ارسال می‌شود؛ با این حال صدا و پیام‌ها روی شبکهٔ محلی **رمزنگاری نمی‌شوند** و هر کسی که بسته‌های شبکه را شنود کند می‌تواند آن‌ها را ببیند.
- کانال باز **گروهی** است؛ همهٔ افراد حاضر در کانال صدا و پیام‌ها را دریافت می‌کنند (مگر در حین تماس گروهی که صدای کانال نادیده گرفته می‌شود).
- APK فعلی با کلید debug امضا شده است؛ برای انتشار عمومی باید کلید release خودتان را تنظیم کنید.
- روی برخی گوشی‌ها (مانند MIUI) ممکن است لازم باشد حالت ذخیرهٔ باتری برای برنامه غیرفعال شود تا در پس‌زمینه متوقف نشود؛ با این حال برنامه برای کار کردن باید در پیش‌زمینه باز باشد (`FLAG_KEEP_SCREEN_ON`).

### ساختار پروژه
```
app/src/main/java/com/khaviar/app/
  MainActivity.kt   # رابط کاربری Compose (ورود، واکی‌تاکی، تماس گروهی، چت، پروفایل، درباره ما)
  LanWalkie.kt      # کشف شبکه، ارسال/دریافت صدا و متن، تماس گروهی، پخش و ضبط
app/src/main/res/
  drawable/         # آیکون تطبیقی و مونوکروم
  mipmap-*/         # آیکون‌های قدیمی PNG
  values/styles.xml # تم تیره
```

### نسخه‌ها
- **2.2.0** — افزودن تماس گروهی انتخابی (دعوت، پذیرش/رد، ویرایش اعضا، خروج/پایان تماس) و بخش «درباره ما» با ایمیل برنامه‌نویس.
- **2.1.0** — افزودن پیام متنی گروهی، شمارندهٔ پیام‌های خوانده‌نشده و دکمهٔ چت.
- **2.0.0** — بازطراحی کامل به واکی‌تاکی محلی روی وای‌فای + آیکون اختصاصی.

---

## English

**Khaviar Walkie** is a serverless LAN walkie-talkie and group chat Android app built with Kotlin and Jetpack Compose. Devices on the same Wi-Fi network discover each other over UDP broadcast/multicast (port 45871), stream push-to-talk voice as 16 kHz mono PCM datagrams, and exchange group text messages. A username is the only thing required to join; there are no accounts, passwords, or internet dependencies.

### Features
- Username-only join, auto-discovery of nearby users on the same Wi-Fi.
- Group push-to-talk: hold the large button to talk, release to send; half-duplex busy handling, speaking indicators, and an amplitude meter.
- Selective group calls: the initiator picks exactly who is invited; invitees accept or decline; only accepted members exchange call audio (`K1|G|...`); the host can edit members mid-call or end the call for everyone; members can leave at any time.
- Group text chat with sender names, timestamps, bubbles, and unread badge.
- About Us section (from login, main screen, and profile), right-aligned RTL, showing developer «محمد پارسا طوسی فر» and email `sarbazvatan1396@gmail.com` with copy and mailto actions.
- Dark teal Compose UI, full RTL layout, custom adaptive + monochrome launcher icon.
- Min SDK 24, target/compile SDK 35, JDK 17; version 2.2.0 (versionCode 13).

### Build
```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Limitations
- Works only on a single trusted Wi-Fi network (client isolation blocks discovery).
- Traffic is unencrypted LAN UDP; the open channel is group-wide, while call audio is unicast only between accepted call members.
- Debug-signed APK only; configure a release keystore before publishing.

## License
This project is provided as-is for personal/educational use.
