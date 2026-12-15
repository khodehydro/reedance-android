# کلیدهای ثابت Studio در همهٔ نسخه‌های اندروید

مرجع: `khodehydro/reedance-desktop`، شاخهٔ `arena/0bd4efcc-reedance-desktop` (کامیت `98273fa`)، فایل‌های `src/main/crypto/appkey.ts`، `docs/CRYPTO.md` و `docs/ANDROID_PACK_SPEC.md`.

**وضعیت (Android 0.1.4):** Studio فقط یک جفت کلید ثابت دارد و کلید آزمایشی جداگانه‌ای وجود ندارد. اندروید همان کلیدها را در کد اصلی دارد (`install/StudioEmbeddedKeys.kt`) و در **همهٔ** نسخه‌ها، یعنی `debug`، `fastDemo` و `release`، از آن‌ها استفاده می‌کند.

| ماده | مقدار |
| --- | --- |
| شناسهٔ کلید رمزنگاری | `enc-main` |
| کلید AES-256 (hex) | `54a096a2fab980c58aae27f6b92e2716ea5c55ad8de1644c37fc4717ed0f2000` |
| شناسهٔ کلید امضا | `sig-studio-embedded` |
| کلید عمومی Ed25519 (hex) | `a5ee7bee7a114353c169baf6a50ae3ceb25002418a71632ecf2b012e84ebd4e3` |

- seed خصوصی امضا در اپ نیست؛ اپ فقط امضا را با کلید عمومی تأیید می‌کند.
- **آهنگ‌ها:** امضای `latest.json` فقط با `sig-studio-embedded` پذیرفته می‌شود. هر شناسهٔ امضای دیگری رد می‌شود و `publicKeys` در `pack_distribution.json` دیگر خوانده نمی‌شود. بعد از تأیید امضا، اندازه و SHA-256 بسته و تگ GCM پیش از استخراج بررسی می‌شوند.
- فیلد قدیمی `studioQa` حذف شد.
- **حذف‌شده‌ها:**
  - `REEDANCE_ENC_MAIN_KEY` و فیلدهای `PACK_ENC_MAIN_KEY` و `PACK_ENC_TEST_KEY` در Gradle؛
  - کلید تستی قدیمی debug؛
  - `src/debug/assets/studio_embedded_pack.json`؛
  - مسیر دانلود مستقیم آزمایشی (`pack_direct_test.json`، HTTP، Gülüm 2).
- `gulum-2` و `leke` آهنگ‌های آزمایشی‌اند و بعداً حذف می‌شوند. اگر بسته یا مانیفست آن‌ها با کلید قدیمی ساخته شده باشد، دیگر نصب نمی‌شوند.

**محدودیت امنیتی:** این کلیدها راز نیستند و در مستندات عمومی Studio منتشر شده‌اند. کارشان دور نگه داشتن ابزارهای عمومی از قالب `.rdpack` است، نه اثبات هویت ناشر یا DRM. هر کسی که seed را دارد می‌تواند مانیفست امضا کند. اعتماد به یک دانلود مشخص از APK می‌آید: مانیفست آهنگ‌ها داخل APK است (`assets/packs/`). برای آهنگی که مانیفستش را از شبکه می‌گیرد (`manifestUrl`)، امنیت به کنترل همان آدرس وابسته است.
