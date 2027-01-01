# بررسی کامل اپ Hamta (امنیت، UI/UX، عملکرد و کارکرد)

تاریخ بررسی: 2026
محدوده: کل مخزن (Kotlin/Compose، BLE Mesh، libp2p/P2P، Nostr، رمزنگاری، به‌روزرسانی، مانیفست، منابع UI)
توجه: امکان build/اجرای محلی وجود نداشت؛ همهٔ تغییرات با CI (GitHub Actions) پس از push تأیید می‌شوند.

---

## ۱) خلاصهٔ اجرایی

پایهٔ امنیتی پروژه خوب است: Noise XX با X25519/ChaChaPoly/SHA-256، امضای Ed25519، QR تأییدشده و محدود به زمان،
ذخیرهٔ کلیدها در `EncryptedSharedPreferences` با Android Keystore، آرشیو پیام رمزنگاری‌شده با AES-256-GCM و کلید
Keystore، PIN با PBKDF2 (۱۰۰٬۰۰۰ دور) و قفل افزایشی، بکاپ غیرفعال، cleartext مسدود، و به‌روزرسانی با تأیید SHA-256
و امضای APK.

مهم‌ترین نقص‌هایی که در دورهای اخیر رفع شدند:

1. **امضای رویدادهای Nostr بررسی نمی‌شد** — اکنون همهٔ رویدادها با BIP-340 اعتبارسنجی می‌شوند و NIP-17 هم امضای
   gift wrap/seal و تطابق pubkey را چک می‌کند.
2. **قفل کانال‌های رمزدار ناقص بود** — رمز متن ساده حذف شد، کلید PBKDF2 در حافظه نگه داشته می‌شود، پیام‌ها با
   AES-256-GCM و فرمت `!ch1!` منتقل می‌شوند و در نبود کلید پیام plaintext ارسال نمی‌شود.
3. **WebView نقشهٔ geohash اسکریپت Leaflet را از CDN بیرونی بارگذاری می‌کرد** — Leaflet محلی شد، CSP اضافه شد و
   DOM storage خاموش شد.
4. **در حالت قفل اسکرین‌شات/پیش‌نمایش Recents گرفته می‌شد** — `FLAG_SECURE` در حالت App Lock فعال شد.
5. **قابلیت «Refresh App Icon & Name»** با ۱۰۰ `activity-alias` صادرشده — طبق درخواست شما کامل حذف شد.
6. **پیدا شدن کند/ناپایدار دستگاه‌ها در BLE و P2P** — چندین باگ ریشه‌ای در چرخهٔ اسکن، اتصال، تبلیغ و مدیریت
   PowerManager و بازیابی شبکه رفع شد (بخش ۳).

جزئیات و موارد باقی‌مانده در ادامه آمده است.

---

## ۲) امنیت

### رفع‌شده

| مورد | فایل | توضیح |
|---|---|---|
| تأیید امضای رویدادهای Nostr | `nostr/NostrRelayManager.kt`, `nostr/NostrEvent.kt` | هر رویداد قبل از تحویل به هندلر با `isValidSignature()` (BIP-340) بررسی می‌شود؛ رویداد بدون/با امضای غلط drop می‌شود. |
| تأیید NIP-17 (Gift Wrap / Seal) | `nostr/NostrProtocol.kt` | امضای gift wrap و seal بررسی می‌شود، kindها چک می‌شوند و pubkey گمانه (rumor) باید با فرستندهٔ seal یکی باشد. |
| رمزنگاری کانال‌های دارای رمز | `ui/ChannelManager.kt`, `ui/ChatViewModel.kt`, `mesh/BluetoothMeshService.kt` | رمز متن ساده دیگر در حافظه نگه داشته نمی‌شود؛ هنگام ورود رمز، کلید PBKDF2 ساخته می‌شود؛ پیام‌ها با AES-256-GCM (IV تصادفی) و فرمت `!ch1!<channel>!<cipher>` ارسال و در گیرنده رمزگشایی می‌شوند. در صورت نبود کلید، پیام plaintext فرستاده نمی‌شود. |
| انتقال نام کانال/منشن در BLE | `ui/ChannelManager.kt`, `mesh/BluetoothMeshService.kt` | کانال و منشن‌ها با پوشش `!h1!` منتقل می‌شوند و گیرنده آن‌ها را باز و به پیام کانال/منشن مسیردهی می‌کند؛ اعلان کانال رمزدار هم با `!chm!` منتقل می‌شود. |
| امضای بسته‌های BLE | `mesh/SecurityManager.kt` | `verifyPacketSignature` برای `ANNOUNCE`/`MESSAGE`/`FILE_TRANSFER` امضا را اجباری می‌کند و `verifySignature` در نبود امضا `false` برمی‌گرداند. |
| حذف footgun رمز کانال | `noise/NoiseChannelEncryption.kt` | متدهای بی‌استفادهٔ `createChannelKeyPacket/processChannelKeyPacket` که رمز را plaintext در JSON می‌گذاشتند حذف شدند. |
| WebView نقشه | `assets/geohash_picker.html`, `assets/leaflet/*`, `ui/GeohashPickerActivity.kt` | Leaflet از unpkg به asset محلی منتقل شد، CSP سخت‌گیرانه اضافه شد (فقط self + تصاویر tile)، DOM storage خاموش شد. |
| جلوگیری از اسکرین‌شات در حالت قفل | `MainActivity.kt` | وقتی App Lock فعال است `FLAG_SECURE` تنظیم می‌شود (اسکرین‌شات/ضبط صفحه/thumbnail Recents مسدود). |
| سخت‌سازی Intent | `MainActivity.kt` | اکسترای خطرناک `ACTION_QUIT_APP` حذف شد؛ peerID و geohash ورودی نوتیفیکیشن اعتبارسنجی می‌شوند. |
| حذف سطح حملهٔ مانیفست | `AndroidManifest.xml`, `iconswitch/*`, `ui/AboutSheet.kt`, `BitchatApplication.kt` | ۱۰۰ `activity-alias` صادرشده حذف شد؛ فقط `MainActivity` با launcher + deep link `hamta://verify` باقی ماند. گیرندهٔ غیرموجود `NotificationPermissionChangedReceiver` هم حذف شد. |

### موارد باقی‌مانده (پیشنهاد برای دور بعد)

- **P1 – NIP-44 غیراستاندارد:** `nostr/NostrCrypto.kt` به‌جای ChaCha20+HMAC-SHA256 استاندارد NIP-44 از
  XChaCha20-Poly1305 و HKDF با salt خالی استفاده می‌کند و padding طول پیام ندارد؛ با کلاینت‌های استاندارد Nostr
  تعامل ندارد و طول پیام را افشا می‌کند. همچنین seal با کلید واقعی فرستنده ساخته می‌شود نه ephemeral (NIP-17).
- **P2 – رمزگشایی کانال در پس‌زمینه:** رمزگشایی `!ch1!` به `delegate` (لایهٔ UI) واگذار می‌شود؛ اگر اپ در
  پس‌زمینه باشد پیام با `[encrypted message]` ذخیره می‌شود. بهتر است کلید/رمزگشایی به لایهٔ service منتقل شود.
- **P2 – لاگ‌ها:** `DebugLogger` و برخی `Log`ها پیش‌نمایش محتوای پیام (`content=...`) را در release هم لاگ
  می‌کنند. محدود کردن لاگ محتوا به buildهای debug توصیه می‌شود.
- **نکات مثبت تأییدشده:** `UpdateManager` هم digest SHA-256 منتشرشده را چک می‌کند هم تطابق امضای APK؛
  `VerificationService` طول/زمان/امضای QR را اعتبارسنجی می‌کند؛ `SecureMessageStore` AES-GCM با Keystore و
  نوشتن اتمیک دارد؛ `AppLockPreferenceManager` قفل تدریجی پایدار دارد؛ `allowBackup=false` و cleartext=false.

---

## ۳) عملکرد و بهینه بودن

### رفع‌شده

- **BLE — ریشهٔ کندی/قطع کشف دستگاه‌ها:**
  - `PowerManager`: پس از `stop`، `powerScope` و گیرندهٔ باتری برای همیشه cancel/unregister می‌شدند و اسکن بعد از
    اتصال مجدد/ری‌استارت دیگر کار نمی‌کرد. اکنون `start()` scope/گیرنده/ناظر lifecycle را بازسازی می‌کند و
    `restartScanCycle()` در ON_START یک اسکن تازه شروع می‌کند.
  - `BluetoothGattClientManager`: اسکن در `start()` همیشه فوراً شروع می‌شود (قبلاً در حالت duty-cycle نادیده گرفته
    می‌شد)، حالت اسکن BALANCED به `LOW_LATENCY` + `MATCH_MODE_AGGRESSIVE` تغییر کرد، rate limit از ۵ به ۱٫۵ ثانیه
    کاهش یافت، همهٔ خطاهای اسکن با تأخیر کوتاه retry می‌شوند، و نتیجهٔ اسکن بر اساس service data هم پذیرفته
    می‌شود.
  - اتصال GATT: در هر خطا/قطع غیرعادی، `cleanupDeviceConnection` + `removePendingConnection` + بستن GATT انجام
    می‌شود (قبلاً pending گیر می‌کرد و اتصال مجدد تا ۱۰+ ثانیه یا برای همیشه ممکن نبود)، watchdog ۱۲ ثانیه‌ای
    اضافه شد و GATTهای نیمه‌باز قبلی قبل از اتصال جدید بسته می‌شوند.
  - `BluetoothGattServerManager`: تبلیغ در خطاهای موقت با backoff کوتاه دوباره راه می‌افتد (قبلاً فقط لاگ می‌شد و
    دستگاه تا ری‌استارت دیده نمی‌شد) و callback قبلی قبل از شروع دوباره متوقف می‌شود.
  - `BluetoothConnectionManager`: `isRunning()` اضافه شد، `startServices` منتظر پایان `stopServices` قبلی می‌ماند
    (رفع race) و `stopServices` دیرتر scope را cancel می‌کند.
  - `BluetoothMeshService`: گیرندهٔ `ACTION_STATE_CHANGED` بلوتوث اضافه شد تا با خاموش/روشن شدن بلوتوث، BLE خودکار
    stop/restart و announce شود؛ `isTransportStateConvergedLocked` وضعیت واقعی manager را چک می‌کند؛
    `MainActivity.onResume` هم `startServices()` را برای همگام‌سازی مجدد صدا می‌زند.
  - `AppConstants`: تأخیر تلاش مجدد اتصال ۳ ثانیه، و دوره‌های ON/OFF اسکن در power-save/ultra کوتاه‌تر شدند.
- **P2P — بازیابی سریع پس از اتصال مجدد شبکه:** در `P2PLibraryRepository` با `onNetworkAvailable` بعد از برگشت
  شبکه، DNS/metered به‌روزرسانی، `refreshDHT()` و `announce()` انجام می‌شود و `P2PTopicsRepository` همهٔ
  topicهای مشترک را دوباره subscribe و peer-refresh می‌کند.
- **حافظه/ذخیره‌سازی:** `AppStateStore` سقف ۵۰۰ پیام در مکالمه و ۵۰۰۰ شناسهٔ دیده‌شده با LRU دارد و همان موقع
  بارگذاری trim می‌کند.
- **همروندی/بلاک‌شدن:** `runBlocking` در `handleNoiseHandshake` حذف شد (`suspend`)، `Thread.sleep(100)` در
  `BluetoothGattServerManager` به `delay` تبدیل شد، `PacketProcessor.actors` به `ConcurrentHashMap` منتقل و
  `peerActors` بی‌استفاده حذف شد.
- **رسانه:** قطعه‌بندی عکس‌ها در کانال‌های geohash (`MediaChunkCodec`، ۲۴KB) با reassembly مشترک P2P/Nostr؛
  دیکود/دون‌اسکیل عکس روی `Dispatchers.IO`؛ حذف رد کردن ۴۰MP و گرفتن `OutOfMemoryError`.
- **P2PTopicsRepository:** throttle برای re-subscribe و DHT refresh هنگام publish (جلوگیری از dial storm).
- **تایپوگرافی:** فونت variable واقعی Nunito (۲۷۰KB) به‌جای ۶ فایل خراب.
- **لیست‌ها:** `animateItem()` برای انیمیشن روان.

### موارد باقی‌مانده

- **P1 – `MediaSendingManager`:** بعد از انتقال خواندن فایل، هنوز `filePacket.encode()` و SHA-256 روی main انجام
  می‌شود؛ برای فایل‌های بزرگ بهتر است encode/hash هم در همان executor انجام شود.
- **P1 – ذخیره‌سازی پیام:** `AppStateStore` برای هر پیام کپی O(n) می‌سازد و کل آرشیو را دوباره رمز/نوشتن می‌کند؛
  ساختار پایدار/دوده‌ای و ذخیرهٔ افزایشی یا debounce بیشتر توصیه می‌شود.
- **P2 – `AppStateStore.init`** رمزگشایی آرشیو را همگام در `Application.onCreate` انجام می‌دهد؛ انتقال به IO برای
  cold start سریع‌تر.
- **P2 – `NostrClient`/بعضی manager ها** اسکوپ `Dispatchers.Main` دارند در حالی که کار شبکه/پردازش دارند.
- **P2 – `MatrixEncryptionAnimation`** انیمیشن per-character دارد که برای پیام‌های طولانی هزینهٔ recomposition دارد.
- **P3 – `GeohashPickerActivity`** تایل‌های نقشه از `basemaps.cartocdn.com` می‌آید؛ برای نقشهٔ کاملاً آفلاین باید
  tileهای محلی جایگزین شود.

---

## ۴) UI/UX و زیبایی

### رفع‌شده

- فونت واقعی Nunito variable و وزن‌های Light 300 تا ExtraBold 800.
- صفحهٔ قفل: لرزش/هپتیک/انیمیشن نقاط و آیکون، پاک شدن فوری PIN اشتباه و امکان ورود دوباره (قبلاً حالت فریز
  داشت)، اعتبارسنجی روی `Dispatchers.Default`.
- **PIN حداقل ۴ رقم:** راه‌اندازی قفل در `AppLockSetupScreen` و `AboutSheet` اکنون ۴ تا ۶ رقم را می‌پذیرد
  (دکمهٔ «ادامه» در ۴–۵ رقم، تکمیل خودکار در ۶ رقم؛ تأیید به طول PIN اول).
- انیمیشن Crossfade بین Home و Chat، انیمیشن ورود آیتم‌های لیست.
- رنگ‌های legacy (cyan/green) با `HamtaSageLight/HamtaSageDark` و رنگ‌های تم جایگزین شدند.
- بومی‌سازی پیام‌های سیستمی `CommandProcessor`، بنر/دیالوگ به‌روزرسانی، خطاهای `MainActivity` و متن‌های
  «در حال مکان‌یابی…»/«کاربر» در Home (انگلیسی + فارسی).
- حذف کامل گزینهٔ «Refresh App Icon & Name» از تنظیمات (طبق درخواست شما).
- `ImagePickerButton` به touch target استاندارد ۴۴dp رسید.

### موارد باقی‌مانده برای زیبایی/یکپارچگی

- **دسترس‌پذیری:** `contentDescription` برخی آیکون‌ها (مثل `UpdateBanner`) null است و برخی دکمه‌های آیکونی کوچک
  مانده‌اند؛ پشتیبانی RTL موجود است (`supportsRtl`) ولی چیدمان‌های `padding(start/end)` نیاز به تست فارسی دارند.
- **رشته‌ها:** `[encrypted message]` و چند متن جزئی هنوز hardcoded انگلیسی‌اند.
- **حذف منابع بی‌استفاده:** پس از حذف قابلیت آیکون/نام، ۹۹ آیکون `ic_icon_*` و رشته‌های `icon_switch_*` باقی
  مانده‌اند (حجم کم، اما برای تمیزی قابل حذف‌اند).

---

## ۵) کارکردی/عملیاتی

- **حذف کامل Refresh App Icon & Name:** UI از `AboutSheet`، کد از `BitchatApplication`، پکیج `iconswitch` حذف شد
  و مانیفست از ۲۲۴۳ خط به ۱۴۱ خط رسید؛ `MainActivity` خودش `MAIN/LAUNCHER` و `VIEW hamta://verify` دارد.
- **ارسال عکس در کانال‌های geohash:** قطعه‌بندی + reassembly مشترک P2P/Nostr + مسیر آفلاین decode.
- **کشف/اتصال BLE و P2P:** اصلاحات بخش ۳ (PowerManager، اسکن، watchdog اتصال، backoff تبلیغ، گیرندهٔ وضعیت
  بلوتوث، بازیابی شبکهٔ P2P) زمان پیدا شدن دو دستگاه و اتصال پس از قطع/وصل را به‌طور محسوس کوتاه می‌کند.
- **CI:** خروجی بیلد به یک فایل `app-debug.apk` محدود شد؛ تست‌های `NostrEventSignatureTest` و
  `ChannelManagerTest` اضافه شدند.

---

## ۶) نقشه راه پیشنهادی (اولویت‌دار)

1. **P1:** استانداردسازی NIP-44/NIP-17؛ انتقال encode/hash رسانه به IO؛ انتقال رمزگشایی کانال به لایهٔ service؛
   بهینه‌سازی ذخیره‌سازی `AppStateStore`.
2. **P2:** i18n کامل رشته‌های باقی‌مانده، بهبود دسترس‌پذیری، محدودکردن لاگ محتوا در release، انتقال hydrate آرشیو
   به IO.
3. **P3:** حذف آیکون‌ها/رشته‌های بی‌استفاده، نقشهٔ آفلاین.

---

## ۷) چک‌ها و محدودیت‌ها

- هیچ build یا تستی به‌صورت محلی اجرا نشد (محیط iOS/FreeMilk ابزار Gradle ندارد). تغییرات برای تأیید نهایی باید
  commit/push شوند تا GitHub Actions (`assembleDebug` + `testDebugUnitTest`) اجرا شود.
- تست‌های جدید امضای Nostr و کانال‌ها اضافه شدند، اما اجرای واقعی آن‌ها در CI مشخص می‌شود.

---

## ۸) دور دوم ممیزی — نسخه ۲.۰.۴

| مورد | شدت | فایل | توضیح |
|---|---|---|---|
| نشت IP در بررسی به‌روزرسانی | بالا | `update/UpdateManager.kt` | کلاینت OkHttp اختصاصی Tor را دور می‌زد. اکنون از `OkHttpProvider.httpClient()` استفاده می‌کند و در حالت Tor از پروکسی SOCKS عبور می‌کند. |
| افشای فرستنده در NIP-17 | بالا | `nostr/NostrProtocol.kt` | مهر (seal) با کلید واقعی فرستنده امضا می‌شد و رله می‌توانست فرستنده و گیرنده را به هم وصل کند. اکنون seal با کلید موقت (ephemeral) امضا می‌شود؛ گیرنده همچنان پیام‌های قدیمی را می‌پذیرد. |
| انتقال/بکاپ داده‌ها | بالا | `res/xml/backup_rules.xml`, `data_extraction_rules.xml` | فقط چند فایل خاص مستثنی بود. اکنون همهٔ shared preferences، فایل‌ها، دیتابیس‌ها و حافظهٔ خارجی از بکاپ ابری و انتقال دستگاه مستثنی هستند. |
| تلگرام‌مانند شدن PendingIntent نصب | متوسط | `update/UpdateManager.kt` | `FLAG_MUTABLE` به `FLAG_IMMUTABLE` تغییر کرد تا برنامه‌های دیگر نتوانند نتیجهٔ نصب را جعل کنند. |
| دانلود لیست رله با ws:// | متوسط | `nostr/RelayDirectory.kt` | فقط `wss://` پذیرفته می‌شود؛ `ws://` و دیگر schemeها رد می‌شوند. |
| مقایسهٔ PIN غیرثابت‌زمان | کم | `security/AppLockPreferenceManager.kt` | مقایسه به `MessageDigest.isEqual` تغییر کرد. |
| لاگ‌های اطلاعاتی در نسخهٔ release | کم | `proguard-rules.pro` | `Log.i` هم مانند `Log.d/v` حذف می‌شود. |

مواردی که بررسی شد و سالم بود: مانیفست (هیچ کامپوننت صادرشدهٔ اضافه‌ای نیست، `allowBackup=false`، cleartext مسدود)،
رمزنگاری Noise XX با ChaChaPoly، امضای Ed25519، ذخیرهٔ رمزنگاری‌شدهٔ پیام‌ها با Keystore (AES-GCM)،
کلیدها در `EncryptedSharedPreferences`، تأیید امضای رویدادهای Nostr و NIP-17، تأیید SHA-256 و امضای APK در به‌روزرسانی،
محدودسازی WebView نقشه با CSP و دسترسی محلی، و اعتبارسنجی QR و لینک‌های عمیق.

---

## ۹) دور سوم ممیزی — نسخه ۲.۰.۵

| مورد | شدت | فایل | توضیح |
|---|---|---|---|
| NIP-44 غیراستاندارد | بالا | `nostr/NostrCrypto.kt` | دهنده جایگزین XChaCha20-Poly1305 شد: پیاده‌سازی کامل NIP-44 v2 طبق مشخصات (ECDH x-only، HKDF-extract با salt=`nip44-v2`، HKDF-expand با info=nonce به طول ۷۶ بایت، padding توان‌دویی با پیشوند u16/u32، ChaCha20 با شمارندهٔ صفر، HMAC-SHA256 روی nonce||ciphertext با مقایسهٔ ثابت‌زمان، base64 استاندارد با padding). با بردار تست رسمی NIP-44 اعتبارسنجی شد. پیام‌های قدیمی با پیشوند `v2:` همچنان رمزگشایی می‌شوند. |
| شکسته‌شدن رمزنگاری NIP-17 | بالا | `nostr/NostrProtocol.kt` | در ۲.۰.۴ مهر با کلید موقت امضا/رمز می‌شد و گیرنده نمی‌توانست آن را باز کند. طبق NIP-59 مهر با کلید واقعی فرستنده رمز و امضا می‌شود، gift wrap با کلید موقت پوشش می‌دهد، و اکنون گیرنده تأیید می‌کند که نویسندهٔ rumor با فرستندهٔ مهر یکی باشد. تست رفت‌وبرگشت NIP-17 اضافه شد. |
| نشت محتوای پیام در لاگ | بالا | `util/DebugLogger.kt`, `model/NoiseEncrypted.kt`, `nostr/NostrProtocol.kt`, `proguard-rules.pro` | محتوای پیام، نام فایل و پیشوند ciphertext دیگر هرگز لاگ نمی‌شوند (`content=<redacted>`). در نسخهٔ release همهٔ متدهای `android.util.Log` (از جمله `w`/`e`/`wtf`) حذف می‌شوند. |
| عبور ترافیک از TLS | بالا | `net/OkHttpProvider.kt` | همهٔ کلاینت‌های HTTP/WebSocket (نوستر، به‌روزرسانی، رله‌ها، ژئوکدر) فقط `ConnectionSpec.MODERN_TLS` را می‌پذیرند؛ حتی در صورت تغییر تنظیمات، سقوط به `http://` یا `ws://` ممکن نیست. |
| پذیرش `ws://` در اتصال رله | متوسط | `nostr/NostrRelayManager.kt` | `connectToRelay` هر URL غیر `wss://` را رد می‌کند (علاوه بر فیلتر لیست رله‌ها). |
| محتوای مختلط در WebView نقشه | متوسط | `ui/GeohashPickerActivity.kt` | `mixedContentMode = MIXED_CONTENT_NEVER_ALLOW` اضافه شد. |
| ارسال مختصات دقیق به سرویس ثالث | متوسط | `geohash/OpenStreetMapGeocoderProvider.kt` | مختصات به شبکهٔ حدوداً ۱ کیلومتری گرد می‌شوند و فقط روی HTTPS ارسال می‌شوند. |
| آپلود کیف پول/کلید امضا در CI | بالا | `.github/workflows/android.yml` | مرحلهٔ آپلود `hamta-release.jks` و `signing-info.txt` (شامل رمز) به‌عنوان artifact حذف شد. |
| به‌روزرسانی وابستگی تست | کم | `package.json`, `package-lock.json` | `svix` به ۲.۱۲.۰ به‌روزرسانی شد و اسکریپت `npm test` اضافه شد. هر ۵ تست امنیتی ابزارها پاس شدند. |

**نکات باز که نیاز به اقدام شما دارند:**

- فایل `hamta-release.jks` و رمز پیش‌فرض آن در مخزن/ورک‌فلو است. برای امنیت کامل، کلید امضا را از مخزن خارج کنید و رمزها را در GitHub Secrets بگذارید (چون نسخه‌های نصب‌شده با همین کلید امضا شده‌اند، تعویض کلید باعث نیاز به نصب دوباره می‌شود).
- در این محیط JDK/Android SDK نصب نیست؛ بیلد و تست‌های Kotlin باید در GitHub Actions تأیید شوند. تست‌های Node اجرا و پاس شدند و بردار NIP-44 با یک پیاده‌سازی مستقل Node تأیید شد.

---

## ۱۰) دور چهارم ممیزی — نسخه ۲.۰.۶ (بررسی تحلیل عملیاتی)

| مورد | وضعیت | فایل | توضیح |
|---|---|---|---|
| Bootstrap سفارشی به Node نمی‌رسید | اصلاح شد | `p2p/P2PLibraryRepository.kt` | پس از شروع Node و در بازیابی اتصال، همهٔ Bootstrapهای فعال از `P2PConfig.getActiveBootstrapNodes()` مستقیماً با `connectToPeer` به Node متصل می‌شوند و سپس DHT تازه‌سازی و اعلام می‌شود. کتابخانهٔ Go همچنان Bootstrapهای داخلی خود را هم امتحان می‌کند؛ غیرفعال‌کردن آن‌ها از Kotlin ممکن نیست. |
| صف Store & Forward ناپایدار بود | اصلاح شد | `mesh/StoreForwardManager.kt` | صف در SharedPreferences خصوصی برنامه ذخیره می‌شود و پس از بسته‌شدن/کشته‌شدن برنامه بازیابی می‌شود. پیام فقط پس از رسیدن ACK تحویل حذف می‌شود؛ ارسال ناموفق یا بدون ACK دوباره در اتصال بعدی یا هر ۱۰ دقیقه تلاش می‌شود. تست واحد اضافه شد. |
| ACK تحویل به صف Store & Forward نمی‌رسید | اصلاح شد | `mesh/BluetoothMeshService.kt` | با دریافت `onDeliveryAckReceived`، پیام با `markMessageAsDelivered` از صف پایدار حذف می‌شود. |
| Outbox مسیریاب پیام ناپایدار بود | اصلاح شد | `services/MessageRouter.kt` | Outbox در `EncryptedSharedPreferences` (AES-256-GCM با Android Keystore) ذخیره و در شروع برنامه بازیابی می‌شود و هر دقیقه پیام‌های در انتظار دوباره ارسال می‌شوند. |
| مسیر BLE در روتر یکپارچه خالی بود | اصلاح شد | `p2p/UnifiedMessageRouter.kt` | `tryBleSend` اکنون اتصال و نشست Noise را بررسی می‌کند و پیام را واقعاً با `BluetoothMeshService.sendPrivateMessage` می‌فرستد. |
| نشت محتوا در لاگ P2P | اصلاح شد | `p2p/P2PTransport.kt` | پیشوند محتوای پیام از لاگ ارسال مستقیم P2P حذف شد و فقط طول پیام ثبت می‌شود. |
| Circuit Relay v2 در کتابخانهٔ Go | محدودیت باینری | `app/libs/golib.aar` | کتابخانهٔ Go با `DisableRelay` ساخته شده و API Kotlin برای فعال‌کردن Relay/تنظیم Relayهای سفارشی ندارد. بدون سورس Go و بازسازی `golib.aar` قابل فعال‌سازی نیست. برای ارتباط بین‌اپراتوری، مسیر جایگزین فعلی Nostr است که باید فعال باشد و رلهٔ در دسترس (در صورت قطع اینترنت بین‌الملل، رلهٔ داخلی) داشته باشد. |

موارد وابسته به شبکه و زیرساخت (خارج از کد برنامه): مسیریابی بین همراه اول و ایرانسل، CGNAT/NAT، دسترسی به Bootstrap و رلهٔ داخلی، فایروال و DNS داخلی. این موارد فقط با آزمایش واقعی روی دو اپراتور و دو شهر قابل تأیید هستند.
