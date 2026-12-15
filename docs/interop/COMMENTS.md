# نظرها و بحث (آهنگ و فیلم ری‌ویو) — سمت اندروید

## از Android 0.1.7 (کد ۸) — مرحلهٔ آزمایشی، بدون سرور

### کجا دیده می‌شود
- **صفحهٔ آهنگ:** یک کنترل سگمنتی به سبک iOS زیر هدر دارد با دو بخش: «پخش و درس» و «نظرها و بحث» (با شمار نظرها). دکمهٔ بازگشت در بخش نظرها اول به بخش پخش برمی‌گردد. دنبال‌کردن خودکار لیریک در بخش نظرها متوقف است. جای اسکرول و تب درس هنگام برگشت حفظ می‌شود. بین دو بخش می‌شود **سوایپ** کرد (`HorizontalPager`؛ کنترل سگمنتی همراه انگشت جابه‌جا می‌شود و با زدن روی آن هم صفحه می‌لغزد). برگشت به بخش پخش کیبورد نظر را می‌بندد.
- کد: `ui/Comments.kt` (`CommentsPane`، `LessonSectionSwitch`) و `ui/SegmentedControl.kt`.

### هر نظر
نام نمایشی و آواتار حرف اول، تاریخ شمسی، متن (راست‌به‌چپ و چپ‌به‌راست درست چیده می‌شود)، «پاسخ»، پسند ♥ با شمار، و منوی ⋯ (یا نگه‌داشتن انگشت) با این گزینه‌ها: پاسخ، کپی متن، گزارش (با دلیل) و حذف نظر خود.
- **پاسخ‌ها یک سطح‌اند.** پاسخ به یک پاسخ در همان رشته می‌ماند و «در پاسخ به X» می‌گیرد. بعد از `visibleReplies` پاسخ، دکمهٔ «مشاهدهٔ N پاسخ دیگر» می‌آید.
- **نظری که گزارش شده** برای گزارش‌دهنده جمع می‌شود و دکمهٔ «نمایش» دارد.
- **تاریخ:** تا ۷ روز به شکل نسبی (همین حالا، ۵ دقیقه پیش، ۳ ساعت پیش، ۲ روز پیش)، بعد از آن مثل «۱ آبان». سال فقط وقتی سال جاری نباشد نشان داده می‌شود. TalkBack تاریخ کامل را می‌خواند. تبدیل در `comments/JalaliDate.kt` است (الگوریتم jalaali-js، بدون کتابخانه). در رابط انگلیسی ماه‌ها لاتین‌اند، مثل «1 Aban».
- **نام نمایشی** یک بار، پیش از اولین نظر، پرسیده می‌شود. با زدن آواتار کنار ورودی عوض می‌شود.

### پاسخ به یک خط از لیریک

- در حالت لیستی لیریک، کنار هر خط یک دکمهٔ حباب هست. با زدن آن، بخش «نظرها و بحث» باز می‌شود، همان خط
  به‌صورت نقل‌قول بالای جعبهٔ نوشتن می‌آید (با «لغو») و کیبورد باز می‌شود؛ کاربر فقط نظرش را می‌نویسد.
- **قالب ذخیره (متن ساده، برای سرور/پنل هم همین):** خط اول `> ` + متن خط (یک خط، حداکثر ۲۰۰ نویسه، بیشتر از آن با «…»)،
  بعد یک newline و بعد متن نظر. مثال: `> The sun goes down\nاین خط خیلی قشنگه`. API فقط `text` می‌گیرد و چیزی
  اضافه لازم نیست؛ حداقل/حداکثر طول (`minLength`/`maxLength`) فقط روی متن نظر اعمال می‌شود (سرور باید ~۲۰۵ نویسه جا برای نقل‌قول بگذارد).
- در نمایش، نقل‌قول به شکل یک کادر با نوار آبی کنار آن و جهت متن خودش (انگلیسی چپ‌به‌راست) دیده می‌شود. روی صفحهٔ
  آهنگ، زدن روی نقل‌قول به همان خط در لیست لیریک برمی‌گردد. «کپی متن» فقط متن نظر را کپی می‌کند.
- کد: `quoteCommentText` / `splitCommentQuote` / `cleanCommentQuote` در `comments/Comments.kt`، تست در `CommentsTest.kt`.

### تنظیم از بیرون: `assets/comments_config.json`
سرور بعداً همین JSON را می‌فرستد. کلید ناشناخته نادیده گرفته می‌شود. مقدار نامعتبر یا کلید نبودن، پیش‌فرض را نگه می‌دارد.

| کلید | پیش‌فرض | اثر |
|---|---|---|
| `enabled` | `true` | خاموش‌کردن کامل؛ در این حالت کنترل سگمنتی دیده نمی‌شود |
| `sections.songs` / `sections.reeview` | `true` | روشن یا خاموش برای هر بخش (ری‌ویو: یک بحث برای هر فیلم، `reeview:<movieId>`) |
| `showDates` | `true` | نمایش تاریخ نظرها |
| `dateStyle` | `relative` | `relative` یا `date` (۱۰ آذر ۱۴۰۵) یا `datetime` (همراه ساعت) |
| `allowLikes` / `showLikeCounts` | `true` | پسندیدن / نمایش شمار پسند |
| `allowReplies` / `allowReports` / `allowDelete` | `true` | پاسخ / گزارش / حذف نظر خود |
| `showAvatars` | `true` | دایرهٔ حرف اول |
| `visibleReplies` | `2` | تعداد پاسخ‌های بازِ هر نظر (۰ تا ۵۰) |
| `minLength` / `maxLength` | `2` / `500` | طول نظر (۱ تا ۲۰ / ۲۰ تا ۵۰۰۰) |
| `maxNameLength` | `24` | طول نام نمایشی |
| `showLocalNotice` | `true` | پیام «نسخهٔ آزمایشی: فقط روی همین دستگاه» |
| `demoSamples` | `true` | نظرهای نمونه، فقط در نسخه‌های دمو (`debug` و `fastDemo`) |

### ذخیره در این مرحله
- **`LocalCommentRepository`** همه‌چیز را در `files/comments/local.json` نگه می‌دارد. نوشتن روی IO و اتمیک است (فایل موقت، سپس rename). فایل خراب با فهرست خالی شروع می‌شود.
- **نسخه‌های دمو** هر رشته را یک بار با چند نظر و پاسخ نمونه پر می‌کنند. این نمونه‌ها قطعی‌اند و بعد از حذف برنمی‌گردند. Release نمونه ندارد.
- **شناسهٔ کاربر** یک UUID تصادفی است و نام نمایشی در SharedPreferences `comment_profile` ذخیره می‌شود.
- **منطق خالص** (مرتب‌سازی، پسند، گزارش، حذف، نمونه‌ها و JSON) در `comments/LocalCommentStore.kt` و `comments/Comments.kt` است و `CommentsTest.kt` آن را آزمایش می‌کند.

### اتصال به سرور (بعداً)
- فقط کافی است یک پیاده‌سازی دیگر از `CommentRepository` در `CommentServices.repository` جایگزین شود. رابط کاربری تغییری نمی‌خواهد.
- `isLocal = false` پیام آزمایشی را پنهان می‌کند.

```kotlin
interface CommentRepository {
    val isLocal: Boolean
    fun observe(thread: CommentThread): Flow<List<Comment>>          // song:<songId> | reeview:<movieId>
    suspend fun post(thread, author, text, replyTo: Comment?): Comment // replyTo یک پاسخ است ⇒ parentId = والدِ آن
    suspend fun setLiked(thread, commentId, liked: Boolean)          // idempotent
    suspend fun report(thread, commentId, reason)                    // spam | abuse | inappropriate | misleading | other
    suspend fun delete(thread, commentId)                            // فقط نظر خود؛ حذف ریشه پاسخ‌ها را هم می‌برد
}
```

**جدول پیشنهادی برای سرور** (مثلاً Supabase/Postgres):
- `comments(id uuid, thread text, parent_id uuid null, author_id, author_name, text, created_at timestamptz, like_count int, hidden bool)`
- `comment_likes(comment_id, user_id)` با کلید یکتا
- `comment_reports(comment_id, user_id, reason, created_at)`

**قاعده‌ها:**
- `parent_id` فقط به نظر ریشه اشاره کند.
- طول متن را سرور هم بسنجد.
- `created_at` را سرور بگذارد. اپ زمان را میلی‌ثانیهٔ epoch می‌گیرد و خودش به شمسی تبدیل می‌کند.
- نظرهای گزارش‌شده با `hidden` از فهرست عمومی کنار بروند.
