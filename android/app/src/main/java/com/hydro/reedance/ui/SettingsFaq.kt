package com.hydro.reedance.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One question and its answer, in Persian and English (the app's own words, never pack content). */
internal class Faq(val questionFa: String, val questionEn: String, val answerFa: String, val answerEn: String)

/** A topic of the FAQ: its badge and its questions. */
internal class FaqTopic(val key: String, val icon: Int, val tint: Color, val titleFa: String, val titleEn: String, val items: List<Faq>)

/**
 * Every question a learner can ask about the app, by topic (from a scan of all its screens): account, songs, learning,
 * ReeView, Premium, settings and problems. Kept in the app's colloquial Persian.
 */
internal val FaqTopics: List<FaqTopic> = listOf(
    FaqTopic("account", UiIcons.UserFilled, UiTint.Blue, "حساب و ورود", "Account and sign-in", listOf(
        Faq("چطوری وارد ری‌دنس بشم؟", "How do I sign in?",
            "با شمارهٔ موبایل ایرانی‌ات (۱۰ رقم که با ۹ شروع می‌شه). یه کد تأیید برات پیامک می‌شه؛ واردش کن تا حسابت ساخته بشه یا دوباره وارد بشی. رمز عبور لازم نیست.",
            "With your Iranian mobile number (10 digits starting with 9). A code is texted to you; enter it to create your account or sign back in. No password needed."),
        Faq("کد تأیید نیومد، چی کار کنم؟", "The code didn’t arrive. What now?",
            "چند لحظه صبر کن و شماره رو دوباره چک کن. وقتی شمارش معکوس تموم شد، «ارسال دوباره کد» رو بزن. هر کد مدت کوتاهی اعتبار داره؛ اگه تموم شد، کد تازه بگیر.",
            "Wait a moment and check the number. When the countdown ends, tap “Resend code”. Each code is valid for a short time; if it expires, get a new one."),
        Faq("کد دعوت چیه و حتماً لازمه؟", "What is an invite code? Do I need one?",
            "نه، اختیاریه. اگه دوستت ری‌دنس رو بهت معرفی کرده، موقع ورود کدش رو بزن تا دعوتش حساب بشه.",
            "No, it’s optional. If a friend introduced you to Reedance, enter their code when signing in so the invite counts for them."),
        Faq("با دعوت دوستام چی می‌گیرم؟", "What do I get for inviting friends?",
            "توی تب «حساب»، کد دعوت مخصوص خودت رو می‌بینی. برای هر دوستی که با کدت وارد ری‌دنس بشه، ۳ روز اشتراک پریمیوم هدیه می‌گیری و این روزها روی هم جمع می‌شن.",
            "Your own invite code is in the Account tab. For every friend who joins with it you get 3 days of Premium, and the days add up."),
        Faq("اسمم کنار نظرها رو چطوری عوض کنم؟", "How do I change the name shown on my comments?",
            "توی تب «حساب» یا موقع نوشتن نظر، «نام نمایشی» رو عوض کن. همین اسم کنار نظرها و پاسخ‌هات نشون داده می‌شه.",
            "Change your display name in the Account tab or while writing a comment. That name appears next to your comments and replies."),
        Faq("اگه از حسابم خارج بشم، آهنگ‌هام پاک می‌شن؟", "If I sign out, are my songs deleted?",
            "نه. آهنگ‌های دریافت‌شده روی گوشی می‌مونن؛ فقط برای ادامه باید دوباره با شمارهٔ موبایلت وارد بشی.",
            "No. Downloaded songs stay on the phone; you just sign in again with your number to continue.")
    )),
    FaqTopic("songs", UiIcons.MusicNoteFilled, UiTint.Orange, "آهنگ‌ها", "Songs", listOf(
        Faq("زبان آهنگ‌ها رو چطوری عوض کنم؟", "How do I change the song language?",
            "پرچم گوشهٔ هدر رو بزن و زبانی که می‌خوای باهاش یاد بگیری رو انتخاب کن. فعلاً فقط انگلیسی آماده‌ست و بقیهٔ زبان‌ها، مثل ترکی، به‌زودی میان.",
            "Tap the flag in the corner of the header and pick the language you want to learn. For now only English is ready; the others, like Turkish, are coming soon."),
        Faq("چطوری آهنگ دانلود کنم؟", "How do I download a song?",
            "از «خانه» (یا «همه ›» کنار آهنگ‌ها و آرتیست‌ها که «کشف» رو باز می‌کنه) آهنگ رو باز کن و «دریافت» رو بزن. بعد از دانلود، صفحهٔ پخش و درس آهنگ باز می‌شه. آهنگ‌های پریمیوم فقط با اشتراک دانلود می‌شن؛ بدون اشتراک «دریافت» صفحهٔ خرید اشتراک رو باز می‌کنه.",
            "Open the song from Home (or “All ›” beside songs and artists, which opens Explore) and tap “Get”. After the download, the song’s playback and lesson page opens. Premium songs download only with a subscription; without one, Get opens the subscription sheet."),
        Faq("دانلود کند یا ناموفقه، چی کار کنم؟", "The download is slow or fails. What should I do?",
            "اتصال اینترنت رو چک کن و اگه VPN روشنه خاموشش کن؛ دانلود با VPN معمولاً کندتر می‌شه. بعد دوباره «دریافت» رو بزن.",
            "Check your connection and turn off any VPN; downloads are usually slower through one. Then tap “Get” again."),
        Faq("فقط می‌خوام آهنگ گوش بدم، از کجا؟", "I just want to listen to music. Where?",
            "تب «پلیر» توی منوی پایین. «ری‌دنس» آهنگ‌هایی که دانلود کردی رو نشون می‌ده و «گوشی» آهنگ‌های خود گوشیت رو (یه بار اجازهٔ دسترسی به فایل‌های صوتی می‌خواد). روی هر آهنگ بزنی پخش می‌شه و بقیهٔ لیست پشتش میاد؛ پلیر پایین صفحه رو بزنی، پلیر کامل با پخش تصادفی و تکرار باز می‌شه.",
            "The “Player” tab in the bottom bar. “Reedance” lists the songs you’ve downloaded and “Phone” your phone’s own songs (it asks once for access to audio files). Tap a song to play it with the rest of the list after it; tap the player at the bottom for the full player with shuffle and repeat."),
        Faq("برای گوش دادن به آهنگ‌ها اینترنت لازمه؟", "Do I need the internet to listen?",
            "برای آهنگ‌هایی که دانلود کردی نه؛ آهنگ و درس‌هاش روی گوشی ذخیره می‌شن. دانلود آهنگ تازه، به‌روزرسانی و نظرها اینترنت می‌خوان.",
            "Not for songs you’ve downloaded; the song and its lessons are saved on the phone. New downloads, updates and comments need the internet."),
        Faq("«رایگان» و «پریمیوم» روی آهنگ‌ها یعنی چی؟", "What do “Free” and “Premium” on a song mean?",
            "آهنگ‌های رایگان کامل بازن. آهنگ‌های پریمیوم کامل پریمیومن و هیچ بخش رایگانی ندارن: برای دانلود، گوش دادن و درسشون حتماً اشتراک لازمه.",
            "Free songs are fully open. Premium songs are Premium as a whole, with no free part: you need a subscription to download, play and learn them."),
        Faq("معنی واژه‌ها و خط‌ها رو کجا ببینم؟", "Where do I see word and line meanings?",
            "توی صفحهٔ آهنگ روی هر واژه بزن تا معنیش بیاد، و روی کارت هر خط بزن تا نکته‌هاش باز بشه. حالت متن هم بین «متن اصلی»، «ترجمهٔ خطی» و «کلمه‌به‌کلمه» عوض می‌شه.",
            "On the song page, tap any word for its meaning and a line’s card for its notes. The text switches between Original, Line by line and Word by word."),
        Faq("تب‌های صفحهٔ آهنگ هر کدوم چی‌ان؟", "What are the tabs on a song page?",
            "«لیریک» متن آهنگ با ترجمه‌ست، «گرامر» الگوهای دستوری، «نکته‌ها» نکته‌های فرهنگی، محاوره، تلفظ و شنیدن (اگه آهنگ داشته باشه)، «لغت‌ها» واژه‌های مهم، «جمله‌ها و اصطلاحات» جمله‌های کاربردی، اصطلاح‌ها، فعل‌های عبارتی و عامیانه‌ها، «ویس‌ها» توضیح صوتی معلم (اگه آهنگ داشته باشه) و «آزمون» برای سنجیدن خودت.",
            "Lyrics is the text with translation, Grammar the grammar patterns, Notes the culture, colloquial, pronunciation and listening points (when the song has them), Words the key words, Sentences & expressions the useful sentences, idioms, phrasal verbs and slang, Voices the teacher’s audio explanations (when the song has them) and Quiz tests you."),
        Faq("تب «ویس‌ها» چطوری کار می‌کنه؟", "How does the Voices tab work?",
            "ویس‌ها یه فایل صوتیه که معلم همهٔ باکس‌های درس رو به ترتیب توضیح می‌ده. پلیر بالای باکس‌هاست؛ هر باکس رو که خوندی «متوجه شدم» رو بزن تا سؤال‌هاش باز بشه. سؤال‌های هر باکس یه بار پرسیده می‌شن و توی منوی ⋮ می‌تونی از نو شروع کنی.",
            "The teacher records one voice file that explains every box of the lesson in order. The player sits above the boxes; when you have read a box, tap “Got it” to open its questions. Each box’s questions are asked once, and you can start over from the ⋮ menu."),
        Faq("می‌تونم یه خط آهنگ رو استوری کنم؟", "Can I share a lyric line as a story?",
            "آره. روی دکمهٔ اشتراکِ همون خط بزن، رنگ پس‌زمینه رو انتخاب کن و بفرستش به استوری اینستاگرام یا برنامه‌های دیگه.",
            "Yes. Tap the line’s share button, pick a background colour and send it to an Instagram Story or other apps."),
        Faq("چطوری آهنگ رو به صفحهٔ اصلی گوشی اضافه کنم؟", "How do I add a song to my home screen?",
            "توی صفحهٔ آهنگ، «افزودن آهنگ به صفحهٔ اصلی گوشی» رو بزن؛ یه میانبر ساخته می‌شه که آهنگ رو مستقیم باز می‌کنه.",
            "On the song page, tap “Add song to home screen”; a shortcut that opens the song directly is created."),
        Faq("«نسخهٔ تازهٔ این آهنگ آماده‌ست» یعنی چی؟", "What does “A new version of this song is ready” mean?",
            "محتوای آهنگ به‌روز شده. «به‌روزرسانی» رو بزن؛ پیشرفت و نشانک‌هات حفظ می‌شن و اگه به‌روزرسانی نصفه بمونه، نسخهٔ فعلی سالم می‌مونه.",
            "The song’s content was updated. Tap Update; your progress and bookmarks are kept, and if it doesn’t finish your current version stays safe."),
        Faq("چرا از صفحهٔ پخش آهنگ اسکرین‌شات گرفته نمی‌شه؟", "Why can’t I screenshot the song playback page?",
            "برای محافظت از محتوای آهنگ‌ها، صفحهٔ پخش جلوی اسکرین‌شات و ضبط صفحه رو می‌گیره. برای فرستادن یه خط، از اشتراک‌گذاری همون خط استفاده کن. بقیهٔ صفحه‌ها آزادن.",
            "To protect the songs, the playback page blocks screenshots and recording. To send a line, use its share button. Every other page can be captured."),
        Faq("نظر یا سؤالم دربارهٔ آهنگ رو کجا بنویسم؟", "Where do I post a comment or question about a song?",
            "پایین صفحهٔ آهنگ «نظرها» هست؛ دربارهٔ یه خط خاص هم می‌تونی از حبابِ کنار همون خط بنویسی. نظرهای خودت رو می‌تونی حذف کنی و نظرهای نامناسب رو گزارش بدی.",
            "Comments are at the bottom of the song page; to talk about a specific line, use the bubble beside it. You can delete your own comments and report inappropriate ones.")
    )),
    FaqTopic("learn", UiIcons.BookOpenFilled, UiTint.Green, "یادگیری و تمرین", "Learning and practice", listOf(
        Faq("لایتنر چطوری کار می‌کنه؟", "How does Leitner work?",
            "واژه‌ها توی ۵ خانه مرور می‌شن. روی کارت بزن، معنی رو ببین و بگو بلد بودی یا نه. «بلدم» واژه رو به خانهٔ بعد می‌بره (با فاصلهٔ ۲، ۴، ۸ و ۱۶ روز)؛ «بلد نیستم» برش می‌گردونه به خانهٔ اول و فردا دوباره میاد.",
            "Words are reviewed in 5 stages. Tap the card, see the meaning, then say whether you knew it. “I know it” moves it on (2, 4, 8, 16 days); “Don’t know” sends it back to stage one, due tomorrow."),
        Faq("چطوری واژه به لایتنر اضافه کنم؟", "How do I add words to Leitner?",
            "توی تب «لغت‌ها»ی آهنگ واژه رو نشان کن، یا توی کتاب‌های واژه «افزودن به لایتنر» رو بزن؛ واژه همون لحظه به جعبهٔ اول میاد.",
            "Bookmark a word in a song’s Words tab, or tap “Add to Leitner” in a word book; it goes straight into the first box."),
        Faq("ویجت مرور لغت‌ها چیه؟", "What is the word review widget?",
            "یه ویجت برای صفحهٔ اصلی گوشی که واژه‌های لایتنر رو همون‌جا نشونت می‌ده؛ جوابی که توی ویجت بدی، حتی وقتی برنامه بسته‌ست، کارت رو جابه‌جا می‌کنه. از بخش ویجت‌های گوشی «مرور لغت‌ها»ی ری‌دنس رو اضافه کن.",
            "A home-screen widget that shows your Leitner words right there; answering in the widget moves the card even when the app is closed. Add Reedance’s “Word review” from your phone’s widgets."),
        Faq("«باشگاه» چیه؟", "What is the Gym?",
            "تمرین سریع با سؤال‌های آهنگ‌هایی که نصب کردی، دور به دور (سؤال‌های آهنگ‌های پریمیوم فقط با اشتراک). برای شروع، دست‌کم یه آهنگِ سؤال‌دار به زبان فعلی دانلود کن.",
            "Quick practice rounds with questions from the songs you’ve installed. Download at least one song with questions in the current language to start."),
        Faq("«املانویس» چطوری کار می‌کنه؟", "How does SpellPad work?",
            "واژه‌های مهم آهنگ‌ها رو حرف به حرف روی تخته با دست می‌نویسی. توی حالت «آسان» فقط چند حرف جاافتاده‌ن و توی «سخت» فقط حرف اول پیداست. اگه درست نوشتی و تشخیص داده نشد، «درست نوشتم؛ دست‌خطم رو یاد بگیر» رو بزن.",
            "You handwrite songs’ key words letter by letter on a board. Easy hides a few letters; Hard shows only the first. If you wrote it right but it wasn’t recognised, tap “I wrote it right — learn my handwriting”."),
        Faq("بازی‌ها از کجا واژه میارن؟", "Where do the games get their words?",
            "از آهنگ‌هایی که به زبان فعلی دانلود کردی. هر مرحله دست‌کم ۳ واژه لازم داره؛ با دانلود آهنگ‌های بیشتر واژه‌های تازه اضافه می‌شن. واژه‌های آهنگ‌های پریمیوم با اشتراک وارد بازی می‌شن.",
            "From the songs you’ve downloaded in the current language. Each round needs at least 3 words; more songs add more words. Premium songs’ words join with a subscription."),
        Faq("کتاب‌های ۵۰۴، ۱۱۰۰ و ۴۰۰۰ واژه کجان؟", "Where are the 504, 1100 and 4000 word books?",
            "توی تب «یادگیری»، بخش کتاب‌های واژه. ۴۰۰۰ واژه شش کتاب داره و هر کتاب درس به درس جلو می‌ره.",
            "In the Learn tab, under word books. 4000 Words has six books, each going lesson by lesson."),
        Faq("چیزهایی که ذخیره کردم رو کجا پیدا کنم؟", "Where do I find what I’ve saved?",
            "توی «کتابخانه» در تب «یادگیری»؛ لغت‌ها، گرامر، نکته‌ها، جمله‌ها و اصطلاحات و ویس‌ها جدا جدا هستن و می‌تونی جست‌وجو و مرتبشون کنی. نمودار تب «حساب» هم هر دسته رو باز می‌کنه.",
            "In the Library on the Learn tab: words, grammar, notes, sentences & expressions and voices separately, with search and sorting. The Account tab’s chart opens each kind too."),
        Faq("چند تا مورد می‌تونم نشان کنم؟", "How many items can I bookmark?",
            "بدون اشتراک تا ۳۰ مورد توی هر بخش؛ با اشتراک پریمیوم بی‌محدودیت.",
            "Up to 30 per section without a subscription; unlimited with Premium.")
    )),
    FaqTopic("reeview", UiIcons.FilmFilled, UiTint.Red, "ری‌ویو", "ReeView", listOf(
        Faq("ری‌ویو چیه؟", "What is ReeView?",
            "فیلم و انیمیشن‌هایی که صحنه به صحنه آموزش داده می‌شن: هر صحنه جمله‌ها، لغت‌ها، نکته‌ها و تمرین خودش رو داره.",
            "Films and animations taught scene by scene: each scene has its own sentences, words, notes and practice."),
        Faq("چطوری یه فیلم رو تماشا کنم؟", "How do I watch a film?",
            "از تب «ری‌ویو» یا بخش فیلم‌های «خانه» فیلم رو باز کن، «دریافت فیلم» رو بزن و بعد «شروع تماشا». هر وقت برگردی، از «ادامهٔ تماشا» همون‌جا ادامه می‌دی.",
            "Open the film from the ReeView tab or Home’s films, tap “Get the film”, then “Start watching”. Come back any time and “Continue watching” picks up where you left off."),
        Faq("زیرنویس و سرعت پخش رو چطوری عوض کنم؟", "How do I change subtitles and playback speed?",
            "توی صحنه، زیرنویس بین خاموش، فقط زبان فیلم و هر دو عوض می‌شه. سرعت پخش هم قابل تغییره و برای هر جمله دکمهٔ «آهسته» هست.",
            "In a scene, subtitles switch between off, film only and both. The playback speed can be changed, and each sentence has a Slow button."),
        Faq("فیلم‌های پریمیوم بدون اشتراک چطورن؟", "What about Premium films without a subscription?",
            "فیلم‌های «رایگان» کامل بازن. فیلم‌های پریمیوم کامل پریمیومن و بخش رایگان ندارن؛ برای دانلود و تماشای هر صحنه‌شون حتماً اشتراک لازمه.",
            "Free films are fully open. Premium films are Premium as a whole, with no free part; you need a subscription to download and watch any scene."),
        Faq("ویدئوی صحنه پخش نمی‌شه، چی کار کنم؟", "A scene’s video won’t play. What can I do?",
            "بعضی گوشی‌ها ویدئوی بعضی صحنه‌ها رو پخش نمی‌کنن. صدای جمله‌ها رو از تب «جمله‌ها» بشنو؛ اگه کارت‌ها باز نشدن، فیلم رو دوباره دانلود کن، پیشرفتت حفظ می‌شه.",
            "Some phones can’t play some scenes’ video. Listen to the sentences in the Sentences tab; if cards don’t open, download the film again, your progress is kept.")
    )),
    FaqTopic("premium", UiIcons.CrownFilled, UiTint.Amber, "اشتراک پریمیوم", "Premium", listOf(
        Faq("اشتراک پریمیوم چه چیزهایی رو باز می‌کنه؟", "What does Premium unlock?",
            "دانلود و آموزش کامل همهٔ آهنگ‌ها و فیلم‌های پریمیوم (که بدون اشتراک اصلاً باز نمی‌شن)، پخش آهنگ وقتی از برنامه بیرونی، متن شناور آهنگ و نشان کردن بی‌محدودیت.",
            "Downloading and fully learning every Premium song and film (they don’t open at all without one), playback while you’re outside the app, floating lyrics and unlimited bookmarks."),
        Faq("چطوری اشتراک بخرم؟", "How do I buy Premium?",
            "کارت «خرید اشتراک ری‌دنس» توی «خانه» یا «تهیهٔ پریمیوم» توی تب «حساب» رو بزن و طرح یک‌ماهه یا سه‌ماهه رو انتخاب کن. اگه پرداخت باز نشد، یعنی خرید توی این نسخه هنوز فعال نشده.",
            "Tap “Buy a Reedance subscription” on Home or “Get Premium” in the Account tab and pick the monthly or three-month plan. If payment doesn’t open, purchases aren’t active in this version yet."),
        Faq("می‌تونم قسطی بخرم؟", "Can I pay in installments?",
            "آره، فقط برای طرح سه‌ماهه و با اسنپ‌پی.",
            "Yes, for the three-month plan only, with SnappPay."),
        Faq("چند روز از اشتراکم مونده؟", "How many days of Premium do I have left?",
            "توی تب «حساب»، کارت اشتراک پریمیوم روزهای باقی‌مونده رو نشون می‌ده؛ روزهای هدیهٔ دعوت هم همون‌جا حساب می‌شن.",
            "The Premium card in the Account tab shows the days left; invite reward days are counted there too."),
        Faq("وقتی اشتراکم تموم بشه چی می‌شه؟", "What happens when my subscription ends?",
            "آهنگ‌های رایگان، پیشرفت و لایتنرت سر جاشون می‌مونن. آهنگ‌ها و فیلم‌های پریمیومی که دانلود کردی روی گوشی می‌مونن ولی تا تمدید اشتراک قفل می‌شن: نه پخش می‌شن، نه درسشون باز می‌شه و نه توی تمرین‌ها میان.",
            "Free songs, your progress and Leitner stay. Premium songs and films you downloaded stay on the phone but lock until you renew: they don’t play, their lessons don’t open and they leave the practice.")
    )),
    FaqTopic("settings", UiIcons.SystemFilled, UiTint.Purple, "تنظیمات", "Settings", listOf(
        Faq("حالت تیره یا روشن رو کجا عوض کنم؟", "Where do I switch dark or light mode?",
            "همین‌جا توی تنظیمات، بخش «ظاهر»: روشن، تیره یا هماهنگ با گوشی. ری‌ویو همیشه تیره‌ست.",
            "Right here in Settings, under Appearance: light, dark or follow the phone. ReeView is always dark."),
        Faq("زبان برنامه رو چطوری انگلیسی کنم؟", "How do I switch the app to English?",
            "تنظیمات ← «زبان رابط». این فقط زبان دکمه‌ها و نوشته‌های برنامه رو عوض می‌کنه؛ زبان آهنگ‌ها رو از پرچم هدر انتخاب کن.",
            "Settings → App language. It changes only the app’s buttons and text; pick the song language from the flag in the header."),
        Faq("نوشته‌ها خیلی ریز یا درشتن", "The text is too small or too big",
            "تنظیمات ← «اندازهٔ نوشته» رو بزن و کوچک، معمولی یا بزرگ رو انتخاب کن.",
            "Tap Settings → Text size and choose Small, Default or Large."),
        Faq("اکولایزر روی چی اثر می‌ذاره؟", "What does the equalizer affect?",
            "فقط صدای آهنگ‌ها. ده باند رو بالا و پایین بکش و «بیس» و «عمق» رو بچرخون؛ تغییرها همون لحظه شنیده می‌شن. فیلم‌های ری‌ویو، تلفظ واژه‌ها و تمرین‌ها دست نمی‌خورن.",
            "Songs only. Drag the ten bands and turn Bass and Depth; you hear changes right away. ReeView films, word sounds and practice stay as they are."),
        Faq("متن شناور آهنگ چیه و چطوری روشنش کنم؟", "What is floating lyrics and how do I turn it on?",
            "یه کارت کوچیک که متن آهنگ در حال پخش رو روی برنامه‌های دیگه نشون می‌ده. توی تنظیمات «متن شناور آهنگ» رو بزن، روشنش کن و اجازهٔ «نمایش روی برنامه‌های دیگه» رو بده. حالت متن و طرز کار با کارت (جابه‌جایی، قفل، بستن) هم توی همون صفحه‌ست. این امکان مخصوص اشتراک پریمیومه.",
            "A small card that shows the playing song’s lyrics over other apps. Tap Floating lyrics in Settings, turn it on and allow “Display over other apps”. The lyric mode and how to use the card (move, lock, close) are on that page too. It’s a Premium feature."),
        Faq("چرا وقتی از برنامه بیرون می‌رم آهنگ قطع می‌شه؟", "Why does the song stop when I leave the app?",
            "پخش آهنگ وقتی بیرون از برنامه‌ای یا صفحه خاموشه، مخصوص اشتراک پریمیومه.",
            "Playback outside the app or with the screen off is a Premium feature.")
    )),
    FaqTopic("help", UiIcons.QuestionFilled, UiTint.Gray, "مشکلات و پشتیبانی", "Problems and support", listOf(
        Faq("برنامه پیغام خطای اینترنت می‌ده", "The app shows a connection error",
            "اتصال اینترنت رو چک کن، VPN رو خاموش کن و دوباره امتحان کن. آهنگ‌های دانلودشده بدون اینترنت هم کار می‌کنن.",
            "Check your connection, turn off the VPN and try again. Downloaded songs work offline too."),
        Faq("پیشرفتم کجا ذخیره می‌شه؟", "Where is my progress saved?",
            "روی همین گوشی. اگه برنامه رو پاک کنی یا اطلاعاتش رو از تنظیمات گوشی پاک کنی، پیشرفت و آهنگ‌های دانلودشده هم پاک می‌شن.",
            "On this phone. Uninstalling the app or clearing its data in phone settings also removes your progress and downloaded songs."),
        Faq("امتیازی که به برنامه می‌دم کجا می‌ره؟", "Where does my app rating go?",
            "امتیاز ستاره‌ای توی تنظیمات فقط روی گوشی خودت می‌مونه و به فروشگاه فرستاده نمی‌شه.",
            "The star rating in Settings stays on your phone; it isn’t sent to a store."),
        Faq("سؤالم این‌جا نبود، با کی حرف بزنم؟", "My question isn’t here. Who can I ask?",
            "از «پشتیبانی در تلگرام» توی همین تنظیمات بهمون پیام بده.",
            "Message us via “Telegram support” right here in Settings.")
    ))
)

/**
 * Settings → «سؤال‌های پرتکرار»: an accordion in two levels. A topic row opens its questions (one topic at a time),
 * and a question opens its answer under it (one answer at a time); the arrow turns as it opens.
 */
@Composable internal fun SettingsFaqSection() {
    var openTopic by rememberSaveable { mutableStateOf("") }
    var openQuestion by rememberSaveable { mutableStateOf(-1) }
    SettingsSection(tr("سؤال‌های پرتکرار", "Frequently asked questions"),
        tr("روی هر موضوع بزن تا سؤال‌هاش باز بشه.", "Tap a topic to see its questions.")) {
        // ReeView's questions are about a tab that is hidden for now (ui/ReeViewVisibility.kt); they come back with it.
        val topics = remember { FaqTopics.filter { it.key != "reeview" || ReeViewVisible } }
        topics.forEachIndexed { index, topic ->
            if(index > 0) GroupedDivider()
            val expanded = openTopic == topic.key
            FaqTopicRow(topic, expanded) {
                openTopic = if(expanded) "" else topic.key
                openQuestion = -1
            }
            FaqExpand(expanded) {
                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    topic.items.forEachIndexed { itemIndex, faq ->
                        GroupedDivider()
                        val open = expanded && openQuestion == itemIndex
                        FaqQuestionRow(faq, open, topic.tint) { openQuestion = if(open) -1 else itemIndex }
                    }
                }
            }
        }
    }
}

@Composable private fun FaqTopicRow(topic: FaqTopic, expanded: Boolean, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val title = tr(topic.titleFa, topic.titleEn)
    val state = if(expanded) tr("باز", "Expanded") else tr("بسته", "Collapsed")
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = title, onClick = toggle)
        .semantics { stateDescription = state }
        .heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconBadge(topic.icon, topic.tint)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            fontWeight = if(expanded) FontWeight.Bold else null, color = colors.onSurface)
        Text(appNumber(topic.items.size), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        FaqArrow(expanded)
    }
}

@Composable private fun FaqQuestionRow(faq: Faq, open: Boolean, tint: Color, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val question = tr(faq.questionFa, faq.questionEn)
    val state = if(open) tr("باز", "Expanded") else tr("بسته", "Collapsed")
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = question, onClick = toggle)
        .semantics { stateDescription = state }
        .padding(start = GroupedRowInset, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(question, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold, color = if(open) tint else colors.onSurface)
            FaqArrow(open, small = true)
        }
        FaqExpand(open) {
            Text(tr(faq.answerFa, faq.answerEn), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant)
        }
    }
}

/** The accordion arrow: points down when closed, turns up when open. */
@Composable private fun FaqArrow(open: Boolean, small: Boolean = false) {
    val reduced = LocalReducedMotion.current
    val turn by animateFloatAsState(if(open) 180f else 0f, if(reduced) snap() else tween(220), label = "faq-arrow")
    AppIcon(UiIcons.ChevronDown, null, Modifier.size(if(small) 14.dp else 16.dp).rotate(turn),
        tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Opens and closes with a short slide (none with reduced motion). */
@Composable private fun FaqExpand(visible: Boolean, content: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    AnimatedVisibility(visible,
        enter = if(reduced) fadeIn(snap()) else expandVertically(tween(240)) + fadeIn(tween(240)),
        exit = if(reduced) fadeOut(snap()) else shrinkVertically(tween(200)) + fadeOut(tween(160))) { content() }
}
