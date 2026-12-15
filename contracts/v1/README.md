# قرارداد مشترک v1

دو ایجنت (Kotlin/Android و Electron/Windows) باید همین فایل‌ها را در این مخزن مصرف کنند؛ نسخهٔ وب (`src/`/`public/`) مدل محصول است، نه پیاده‌سازی قرارداد بسته. **این پوشه فعلاً مشخصات و fixture تست است، نه export تولیدی.**

- [مشخصات هنجاری: بسته، فرمت بایت، امضا، کلید، نسخه و نصب](../../docs/architecture/PACKAGE_V1.md)
- [شمای JSON خام ایجنت](draft.schema.json): **یک فایل `*.rddraft.json` حاوی محتوای تولیدشده از لیریک، بدون صوت و بدون زمان‌بندی**. [`fixtures/quiet-step.rddraft.json`](fixtures/quiet-step.rddraft.json) مثال کامل آن است.
- [شمای درس منتشرشده](lesson.schema.json): `lesson.json` **بعد از انتخاب صوت از سیستم و سینک دستی سطرها در ویندوز**، داخل `.rdpack`؛ raw draft هرگز با این schema به‌عنوان منتشرشده پذیرفته نمی‌شود. شمای draft برای تعریف‌های مشترک به `$id` محلی `urn:reedance:lesson:v1` در این فایل ارجاع می‌دهد؛ هر دو را بدون شبکه در validator ثبت کنید.
- [شمای envelope](manifest-envelope.schema.json) و [شمای payload](manifest-payload.schema.json) مربوط به `latest.json`
- [شمای کاتالوگ bootstrap در APK](bootstrap-catalog.schema.json)
- [`fixtures/`](fixtures/): نمونهٔ کوچکِ مشترک با کلیدهای **فقط تست** و آزمون مصرف‌کننده؛ هر دو تیم باید آن را پاس کنند.

JSON Schema تنها ساختار را چک می‌کند؛ اتصال صوت محلی به پروژه، تکمیل/بازبینی `startMs` همهٔ سطرها، مرجع‌های متقابل، نام فایل، حقوق، SHA و ضد-rollback در PACKAGE_V1 لازم‌اند. نمونهٔ صوت fixture **فایلی جدا از draft** است و generator تست، مرحلهٔ فرضیِ انتخاب آن در ویندوز را شبیه‌سازی می‌کند. `contracts/v1` را بدون هماهنگی دو تیم ناسازگار تغییر ندهید؛ یک فیلد/رفتار ناسازگار به `v2` و تست ارتقا نیاز دارد.

### قطعه‌های استودیو (`fragments/`)

`lesson.schema.json` همان شمای استودیو است به‌اضافهٔ سه قطعه‌ای که در [`fragments/`](fragments/) کپی شده‌اند: `highlights` (Studio 1.0.26)، بلوک اختیاری `release` (Studio 1.0.28) و `lexemeId` روی واژه‌های داستان (Studio 1.0.30). کلاس آهنگ (`lesson-class.fragment.json`، Studio 1.0.46) هم با `scripts/merge_class_fragment.py` ادغام شده است؛ نمونه‌ها `fixtures/class.lesson.json` و `fixtures/class-quiet-step.rddraft.json`. هیچ `additionalProperties:false` برداشته نشده است. نمونهٔ کامل خروجی Studio 1.0.31 در `android/app/src/test/resources/android-0.1.7-sample.lesson.json` است.

بازی‌های تمرینی (`lesson-practice.fragment.json`، اندروید 0.1.11) با `scripts/merge_practice_fragment.py` ادغام شده‌اند: نوع سؤال `speak` (تمرین گفتاری آفلاین) و کلید اختیاری ریشهٔ `gapFill` (بازی «گوش بده و کامل کن» با سه سطح). همان `speakQuestion` در `contracts/reeview/reeview.android.schema.json` هم ادغام شده است. جزئیات و قاعده‌های معنایی در `docs/interop/PRACTICE_GAMES_FA.md` است. **نسخه‌های قبلی اندروید بستهٔ دارای این فیلدها را رد می‌کنند**، پس استودیو باید آن‌ها را فقط برای اندروید 0.1.11 به بالا منتشر کند.

### داستان اختیاری درس

در نسخه‌هایی که داستان را پشتیبانی می‌کنند، `lesson.json` می‌تواند `story` داشته باشد: `title` نام داستان و `pages` آرایه‌ای از متن صفحه‌ها به زبان درس (`locale`). اندروید روایت را روی دستگاه می‌سازد؛ فایل صوتی جدیدی در بسته لازم نیست. بستهٔ بدون داستان همچنان معتبر است؛ قبل از انتشار بستهٔ دارای `story`، سازگاری نسخه‌های مصرف‌کننده را بررسی کنید، چون شمای قدیمی فیلد ناشناخته را رد می‌کند.

هر عضو `pages` می‌تواند متن ساده یا یک شیء با آرایهٔ `lines` باشد. هر خط `text` و در صورت وجود `meaningFa`/`meaningEn` دارد. برای حالت کلمه‌به‌کلمه، `words` را به ترتیب متن با `text` و معنی هر کلمه یا عبارت کوتاه پر کنید؛ همهٔ اجزای متن، حتی اجزای بدون معنی، در `words` قرار بگیرند. روایت در هر حالت از `text` اصلی خوانده می‌شود.

برگه‌های نمایش از روی اندازهٔ صفحه و انتخاب‌های خواننده ساخته می‌شوند؛ مرزهای `pages` فقط برای ساختاردهی محتوا هستند. داستان پیوستهٔ بدون ترجمه می‌تواند به‌جای `pages` یک فیلد `text` داشته باشد.

For `order` questions, supply the complete Persian sentence as `translationFa`,
keeping the clauses in the order represented by `chunks`. Android can also use
an existing Persian translation of the same complete sentence from the lesson.
It skips order questions without either source rather than guessing a translation
or exposing the answer in `explanationFa`. The packaged chunks remain the grading key.
