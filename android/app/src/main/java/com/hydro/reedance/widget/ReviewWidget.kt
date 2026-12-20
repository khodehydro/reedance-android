package com.hydro.reedance.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import com.hydro.reedance.MainActivity
import com.hydro.reedance.R
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.ReviewGrade
import com.hydro.reedance.domain.TARGET_LANGUAGES
import com.hydro.reedance.domain.isEssentialSongId
import com.hydro.reedance.domain.isReeViewSongId
import com.hydro.reedance.domain.reeViewMovieId
import com.hydro.reedance.domain.reeViewReviewLesson
import com.hydro.reedance.domain.teachingVocabulary
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Home-screen Review widget. It reads and writes the same Room database as the app, so:
 *  - an answer in the widget moves the card (box up, or back to box one) even when the app is closed;
 *  - an answer in the app, a newly saved word or a new install shows in the widget at once
 *    (see [ReviewWidgets.watch], started with the database);
 *  - a card that falls due later wakes the widget with an inexact alarm (no exact-alarm permission).
 */
class ReviewWidgetProvider: AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        ReviewWidgets.async(this) { ReviewWidgets.render(context, appWidgetIds) }
    }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        ReviewWidgets.async(this) { ReviewWidgets.render(context, intArrayOf(appWidgetId)) }
    }
    override fun onDeleted(context: Context, appWidgetIds: IntArray) = ReviewWidgets.forget(context, appWidgetIds)
    override fun onDisabled(context: Context) = ReviewWidgets.cancelWake(context)
}

/** Taps inside the widget. Not exported: only the widget's own PendingIntents can reach it. */
class ReviewWidgetActionReceiver: BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReviewWidgets.async(this) { ReviewWidgets.handle(context, intent) }
    }
}

internal object ReviewWidgets {
    private const val ACTION_SELECT = "com.hydro.reedance.widget.REVIEW_SELECT_LANGUAGE"
    private const val ACTION_REVEAL = "com.hydro.reedance.widget.REVIEW_REVEAL"
    private const val ACTION_GRADE = "com.hydro.reedance.widget.REVIEW_GRADE"
    private const val ACTION_WAKE = "com.hydro.reedance.widget.REVIEW_WAKE"
    const val ACTION_OPEN_REVIEW = "com.hydro.reedance.action.OPEN_REVIEW"
    const val EXTRA_LANGUAGE = "language"
    private const val EXTRA_WIDGET = "widget"
    private const val EXTRA_SONG = "song"
    private const val EXTRA_LEXEME = "lexeme"
    private const val EXTRA_STAGE = "stage"
    private const val EXTRA_DUE = "due"
    private const val EXTRA_KNOW = "know"
    private const val PREFS = "review_widget"
    /** Below this height (dp) the Leitner boxes, the stage and the reading are hidden. */
    private const val COMPACT_BELOW_DP = 170

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val renderLock = Mutex()
    @Volatile private var content: LocalContentRepository? = null
    private val watching = java.util.concurrent.atomic.AtomicBoolean(false)

    fun async(receiver: BroadcastReceiver, block: suspend () -> Unit) {
        val pending = receiver.goAsync()
        scope.launch {
            try { withTimeout(9_000) { block() } }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(_: Exception) { }
            finally { pending.finish() }
        }
    }

    private fun ids(context: Context): IntArray = AppWidgetManager.getInstance(context)
        .getAppWidgetIds(ComponentName(context, ReviewWidgetProvider::class.java))

    /**
     * Real-time link: Room re-emits after every committed change to ReviewCard or InstalledPackage (from the app
     * or from the widget), and DataStore after a theme / language change. Started once per process with the database.
     */
    fun watchIfPlaced(context: Context, database: LearningDatabase) {
        try { if(ids(context.applicationContext).isNotEmpty()) watch(context, database) } catch(_: Exception) { }
    }

    /** The language of an "open Review" tap from the widget, or null for any other intent. */
    fun reviewLanguage(intent: Intent?): String? = intent?.takeIf { it.action == ACTION_OPEN_REVIEW }
        ?.getStringExtra(EXTRA_LANGUAGE)?.takeIf { code -> TARGET_LANGUAGES.any { it.code == code } }

    fun watch(context: Context, database: LearningDatabase) {
        if(!watching.compareAndSet(false, true)) return
        val app = context.applicationContext
        val dao = database.learning()
        val look = SettingsRepository(app).flow.map { Triple(it.theme, it.language, it.targetLanguage) }.distinctUntilChanged()
        scope.launch {
            // The subscription and the recorded tiers too: Premium cards leave the widget at the end and come back on renewal.
            combine(dao.reviews(), dao.installedIds(), look, com.hydro.reedance.domain.PremiumEntitlement.active,
                com.hydro.reedance.install.ContentAccessStore.get(app).changes) { _, _, _, _, _ -> Unit }.collectLatest {
                delay(250) // coalesce bursts (e.g. a quiz saving several missed words)
                try { if(ids(app).isNotEmpty()) render(app, ids(app)) }
                catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { }
            }
        }
    }

    suspend fun handle(context: Context, intent: Intent) {
        val app = context.applicationContext
        val widget = intent.getIntExtra(EXTRA_WIDGET, AppWidgetManager.INVALID_APPWIDGET_ID)
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        when(intent.action) {
            ACTION_SELECT -> {
                val language = intent.getStringExtra(EXTRA_LANGUAGE)?.takeIf { code -> TARGET_LANGUAGES.any { it.code == code } } ?: return
                prefs.edit().putString("language_$widget", language).remove("revealed_$widget").commit()
                render(app, intArrayOf(widget))
            }
            ACTION_REVEAL -> {
                val key = intent.getStringExtra(EXTRA_SONG) ?: return
                val revealed = prefs.getString("revealed_$widget", null)
                prefs.edit().apply { if(revealed == key) remove("revealed_$widget") else putString("revealed_$widget", key) }.commit()
                render(app, intArrayOf(widget))
            }
            ACTION_GRADE -> {
                val song = intent.getStringExtra(EXTRA_SONG) ?: return
                val lexeme = intent.getStringExtra(EXTRA_LEXEME) ?: return
                val grade = if(intent.getBooleanExtra(EXTRA_KNOW, false)) ReviewGrade.Know else ReviewGrade.DontKnow
                val changed = LearningDatabase.get(app).gradeReview(lexeme, song, intent.getIntExtra(EXTRA_STAGE, -1),
                    intent.getLongExtra(EXTRA_DUE, Long.MIN_VALUE), grade)
                prefs.edit().remove("revealed_$widget").commit()
                if(changed) try { ActivityRepository(app).complete() } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { }
                render(app, ids(app))
            }
            ACTION_WAKE -> render(app, ids(app))
        }
    }

    fun forget(context: Context, widgets: IntArray) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        widgets.forEach { prefs.remove("language_$it").remove("revealed_$it") }
        prefs.apply()
    }

    fun cancelWake(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(wakeIntent(context))
    }

    /** Draws [widgets] from the database. Safe to call from any thread, app open or closed. */
    suspend fun render(context: Context, widgets: IntArray) = renderLock.withLock {
        if(widgets.isEmpty()) return@withLock
        val app = context.applicationContext
        val database = LearningDatabase.get(app)
        watch(app, database) // a widget exists now: keep it in step with the database from here on
        val dao = database.learning()
        val repository = content ?: LocalContentRepository(app, dao).also { content = it }
        val settings = SettingsRepository(app).flow.first()
        val fa = settings.language == "fa"
        val dark = when(settings.theme) {
            "dark" -> true
            "light" -> false
            else -> null // "system": the layout's values-night resources follow the launcher
        }
        val cards = dao.reviews().first()
        val subscribed = com.hydro.reedance.domain.PremiumEntitlement.active.value
        val access = com.hydro.reedance.install.ContentAccessStore.get(app)
        val songs = buildMap {
            for(songId in cards.map { it.songId }.distinct()) {
                // Premium content without the subscription: its cards wait (PREMIUM_ACCESS_ANDROID_FA.md §9.2); a word
                // that is also in an open song still shows through that song.
                // A word the learner typed in belongs to no pack: it is never paid content (data/ManualWordsStore).
                val manual = isManualSongId(songId)
                val accessKey = if(isReeViewSongId(songId)) com.hydro.reedance.domain.reeViewAccessKey(reeViewMovieId(songId)) else songId
                if(!manual && !com.hydro.reedance.domain.isContentOpen(access.tierOf(accessKey), subscribed)) continue
                // 504 Essential Words cards come from the bundled lessons, not from an installed pack.
                val lesson = try { when {
                    manual -> manualWordsLesson(ManualWordsStore.get(app).words.value, settings.targetLanguage)
                    isEssentialSongId(songId) -> VocabStore.lesson(app, songId)?.source
                    // A ReeView film's words come from its installed pack (REEVIEW_ANDROID_FA.md §9.3).
                    isReeViewSongId(songId) -> com.hydro.reedance.install.ReeViewInstaller(app).installed(reeViewMovieId(songId))?.film?.let(::reeViewReviewLesson)
                    else -> repository.installedLesson(songId)
                } }
                catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null } ?: continue
                put(songId, WidgetSong(lesson.s("targetLanguage"), lesson.teachingVocabulary().associate { word ->
                    word.s("lexemeId") to WidgetWord(word.s("lemma"),
                        listOf(word.s("ipa"), word.s("reading")).firstOrNull { it.isNotBlank() }.orEmpty(),
                        word.tr("translation", LearningLanguage.persian))
                }))
            }
        }
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val manager = AppWidgetManager.getInstance(app)
        val now = System.currentTimeMillis()
        var wakeAt: Long? = null
        val text = WidgetText(app) // one per render: the size variants share their text bitmaps
        for(widget in widgets) {
            val deck = buildReviewWidgetDeck(cards, songs, prefs.getString("language_$widget", null),
                settings.targetLanguage, now, TARGET_LANGUAGES.map { it.code })
            wakeAt = listOfNotNull(wakeAt, deck.wakeAt).minOrNull()
            val revealed = deck.current != null && prefs.getString("revealed_$widget", null) == deck.current.key
            val options = manager.getAppWidgetOptions(widget)
            val look = WidgetLook(text, fa, dark, widthDp(options, app), app)
            val views = if(Build.VERSION.SDK_INT >= 31) RemoteViews(mapOf(
                SizeF(180f, 100f) to views(app, widget, deck, revealed, look, compact = true),
                SizeF(180f, COMPACT_BELOW_DP.toFloat()) to views(app, widget, deck, revealed, look, compact = false)))
            else views(app, widget, deck, revealed, look, compact(options, app))
            manager.updateAppWidget(widget, views)
        }
        scheduleWake(app, wakeAt)
    }

    private fun compact(options: Bundle?, context: Context): Boolean {
        val portrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        val height = options?.getInt(if(portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) ?: 0
        return height in 1 until COMPACT_BELOW_DP
    }

    /** The widget's width (dp) as the launcher reports it: text bitmaps are drawn to fit it. */
    private fun widthDp(options: Bundle?, context: Context): Float {
        val portrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        val width = options?.getInt(if(portrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH) ?: 0
        return if(width > 0) width.toFloat() else 250f
    }

    /**
     * Everything a text bitmap depends on. [dark] null = the app follows the system: on Android 12+ each text gets a
     * day and a night bitmap (RemoteViews picks one, like the values-night backgrounds); older launchers get the
     * bitmap for the system's current mode.
     */
    private class WidgetLook(val text: WidgetText, val fa: Boolean, val dark: Boolean?, widthDp: Float, context: Context) {
        private val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        /** The palettes to draw: one, or day + night. */
        val inks: List<Palette> = when {
            dark != null -> listOf(if(dark) Palette.Dark else Palette.Light)
            Build.VERSION.SDK_INT >= 31 -> listOf(Palette.Light, Palette.Dark)
            else -> listOf(if(systemDark) Palette.Dark else Palette.Light)
        }
        // Layout widths in dp (widget_review.xml): 10 dp padding, 46 dp sidebar, 10 dp gap; card padding 12 dp.
        val main: Float = (widthDp - 76f).coerceAtLeast(110f)
        val card: Float = main - 24f
        val chip: Float = (main + 4f) / 5f - 4f
        val answer: Float = (main + 6f) / 2f - 6f
    }

    /** Shows a text bitmap (day / night when the app follows the system) and gives the view its spoken text. */
    private fun RemoteViews.textImage(id: Int, look: WidgetLook, description: CharSequence, draw: (Palette) -> android.graphics.Bitmap) {
        val bitmaps = look.inks.map(draw)
        if(bitmaps.size == 2 && Build.VERSION.SDK_INT >= 31 && bitmaps[0] !== bitmaps[1])
            setIcon(id, "setImageIcon", Icon.createWithBitmap(bitmaps[0]), Icon.createWithBitmap(bitmaps[1]))
        else setImageViewBitmap(id, bitmaps[0])
        setContentDescription(id, description)
    }

    private fun views(context: Context, widget: Int, deck: ReviewWidgetDeck, revealed: Boolean, look: WidgetLook,
        compact: Boolean): RemoteViews = RemoteViews(context.packageName, R.layout.widget_review).apply {
        val fa = look.fa
        val text = look.text
        // Persian digits in the Persian widget, like the app (PersianDigits).
        fun t(persian: String, english: String) = if(fa) com.hydro.reedance.domain.PersianDigits.localize(persian) else english
        val palette = look.dark?.let { if(it) Palette.Dark else Palette.Light }
        palette?.let { p ->
            setInt(android.R.id.background, "setBackgroundResource", p.background)
            setInt(R.id.widget_flags, "setBackgroundResource", p.sidebar)
            for(id in listOf(R.id.widget_idle_know, R.id.widget_idle_dont_know)) setInt(id, "setBackgroundResource", p.chip)
        }

        // Sidebar: one flag per language that has cards; the shown language carries the blue ring.
        val flags = listOf(R.id.widget_flag_0, R.id.widget_flag_1, R.id.widget_flag_2, R.id.widget_flag_3,
            R.id.widget_flag_4, R.id.widget_flag_5, R.id.widget_flag_6)
        val shown = deck.languages.ifEmpty { listOf(deck.language) }
        flags.forEachIndexed { index, id ->
            val language = TARGET_LANGUAGES.firstOrNull { it.code == shown.getOrNull(index) }
            if(language == null) { setViewVisibility(id, android.view.View.GONE); return@forEachIndexed }
            val selected = language.code == deck.language
            setViewVisibility(id, android.view.View.VISIBLE)
            setImageViewResource(id, language.flag)
            setInt(id, "setBackgroundResource", if(selected) R.drawable.widget_review_flag_ring else 0)
            setInt(id, "setImageAlpha", if(selected) 255 else 120)
            setContentDescription(id, if(fa) language.fa else language.en)
            setOnClickPendingIntent(id, broadcast(context, widget, ACTION_SELECT, language.code) { putExtra(EXTRA_LANGUAGE, language.code) })
        }

        val languageName = TARGET_LANGUAGES.firstOrNull { it.code == deck.language }?.let { if(fa) it.fa else it.en }.orEmpty()
        val badge = when {
            deck.dueCount > 0 -> t("${deck.dueCount} آماده", "${deck.dueCount} due")
            deck.total > 0 -> "✓"
            else -> "0"
        }
        // The badge first: the title gets the rest of the header row.
        val badgeWidth = text.dp(text.bitmap(badge, 11f, Palette.Light.accentText).width) + 18f
        textImage(R.id.widget_badge, look, badge) { p -> text.bitmap(badge, 11f, p.accentText, heightDp = 22f) }
        val title = if(compact || languageName.isBlank()) t("مرور لغت", "Review") else t("مرور $languageName", "$languageName review")
        textImage(R.id.widget_title, look, title) { p ->
            text.bitmap(title, 15f, p.text, text.typeface(WidgetText.Weight.Black), widthDp = look.main - badgeWidth - 4f, heightDp = 24f, center = false)
        }
        val openApp = PendingIntent.getActivity(context, widget, Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_REVIEW).setData(Uri.parse("reedance-widget://review/$widget/${deck.language}"))
            .putExtra(EXTRA_LANGUAGE, deck.language)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        setOnClickPendingIntent(R.id.widget_header, openApp)

        // Leitner boxes 1..5 with their card counts; the current card's box is filled blue.
        val boxes = listOf(R.id.widget_box_1, R.id.widget_box_2, R.id.widget_box_3, R.id.widget_box_4, R.id.widget_box_5)
        setViewVisibility(R.id.widget_boxes, if(compact || deck.total == 0) android.view.View.GONE else android.view.View.VISIBLE)
        boxes.forEachIndexed { index, id ->
            val box = index + 1
            val active = deck.current?.stage == box
            val label = text.boxLabel(deck.boxes[index], persian = fa, name = t("خانهٔ $box", "Box $box"))
            setInt(id, "setBackgroundResource", if(active) R.drawable.widget_review_chip_active else palette?.chip ?: R.drawable.widget_review_chip)
            textImage(id, look, t("خانهٔ $box: ${deck.boxes[index]} واژه", "Box $box: ${deck.boxes[index]} words")) { p ->
                text.bitmap(label, 13f, if(active) android.graphics.Color.WHITE else p.text, widthDp = look.chip, heightDp = 38f,
                    maxLines = 2, lineSpacing = .9f)
            }
            setOnClickPendingIntent(id, openApp)
        }

        val card = deck.current
        val gone = android.view.View.GONE
        val visible = android.view.View.VISIBLE
        setViewVisibility(R.id.widget_card, if(card != null) visible else gone)
        setViewVisibility(R.id.widget_answers, if(card != null) visible else gone)
        setViewVisibility(R.id.widget_empty, if(card == null) visible else gone)
        if(card == null) {
            setTextViewText(R.id.widget_empty_emoji, if(deck.total > 0) "🎉" else "📚")
            val empty = when {
                deck.total == 0 -> t("در اپ، لغت‌های آهنگ رو نشان کن تا اینجا مرورشون کنی.", "Save song words in the app to review them here.")
                deck.nextDueAt != null -> t("همه رو مرور کردی!\nمرور بعدی: ${nextReviewLabel(deck.nextDueAt, System.currentTimeMillis(), true)}",
                    "All caught up!\nNext review: ${nextReviewLabel(deck.nextDueAt, System.currentTimeMillis(), false)}")
                else -> t("همه رو مرور کردی!", "All caught up!")
            }
            textImage(R.id.widget_empty_text, look, empty) { p ->
                text.bitmap(empty, 13f, p.subtle, text.typeface(WidgetText.Weight.Regular), widthDp = look.main, maxLines = 3)
            }
            setOnClickPendingIntent(R.id.widget_empty, openApp)
            return@apply
        }

        // Texts on the blue card are white in both themes.
        val stage = t("خانهٔ ${card.stage}", "BOX ${card.stage}")
        textImage(R.id.widget_stage, look, stage) { text.bitmap(stage, 10f, 0xBFFFFFFF.toInt()) }
        setViewVisibility(R.id.widget_stage, if(compact) gone else visible)
        val lemma = card.word.lemma
        textImage(R.id.widget_word, look, lemma) {
            text.bitmap(lemma, if(compact) 20f else 24f, android.graphics.Color.WHITE, text.wordTypeface(deck.language, lemma), widthDp = look.card)
        }
        val reading = card.word.reading
        if(!compact && reading.isNotBlank()) textImage(R.id.widget_reading, look, reading) {
            text.bitmap(reading, 12f, 0xE0FFFFFF.toInt(),
                if(text.hasIpa(reading)) android.graphics.Typeface.DEFAULT else text.typeface(WidgetText.Weight.Regular), widthDp = look.card)
        }
        setViewVisibility(R.id.widget_reading, if(compact || reading.isBlank()) gone else visible)
        if(revealed) textImage(R.id.widget_meaning, look, card.word.meaning) {
            text.bitmap(card.word.meaning, 14f, android.graphics.Color.WHITE, widthDp = look.card, maxLines = 2)
        }
        setViewVisibility(R.id.widget_meaning, if(revealed) visible else gone)
        val hint = t("👁 برای دیدن معنی بزن", "👁 Tap to see the meaning")
        if(!revealed) textImage(R.id.widget_hint, look, hint) {
            text.bitmap(hint, 12f, 0xCCFFFFFF.toInt(), text.typeface(WidgetText.Weight.Regular), widthDp = look.card)
        }
        setViewVisibility(R.id.widget_hint, if(revealed) gone else visible)
        val reveal = broadcast(context, widget, ACTION_REVEAL, card.key) { putExtra(EXTRA_SONG, card.key) }
        setOnClickPendingIntent(R.id.widget_card, reveal)
        setContentDescription(R.id.widget_card, if(revealed) "${card.word.lemma}: ${card.word.meaning}" else card.word.lemma)

        // Like the Review screen: answer after seeing the meaning. Before that, the (dimmed) buttons reveal it.
        val dontKnow = t("😞 بلد نیستم", "😞 Don't know")
        val know = t("😆 بلدم", "😆 I know it")
        // Only the buttons on screen are drawn: the answer pair once the meaning shows, the dimmed pair before.
        if(revealed) {
            textImage(R.id.widget_dont_know, look, dontKnow) { p -> text.bitmap(dontKnow, 13f, p.dontKnow, widthDp = look.answer, heightDp = 34f) }
            textImage(R.id.widget_know, look, know) { p -> text.bitmap(know, 13f, p.know, widthDp = look.answer, heightDp = 34f) }
        } else {
            textImage(R.id.widget_idle_dont_know, look, dontKnow) { p -> text.bitmap(dontKnow, 13f, p.subtle, widthDp = look.answer, heightDp = 34f) }
            textImage(R.id.widget_idle_know, look, know) { p -> text.bitmap(know, 13f, p.subtle, widthDp = look.answer, heightDp = 34f) }
        }
        setViewVisibility(R.id.widget_dont_know, if(revealed) visible else gone)
        setViewVisibility(R.id.widget_know, if(revealed) visible else gone)
        setViewVisibility(R.id.widget_idle_dont_know, if(revealed) gone else visible)
        setViewVisibility(R.id.widget_idle_know, if(revealed) gone else visible)
        setOnClickPendingIntent(R.id.widget_idle_dont_know, reveal)
        setOnClickPendingIntent(R.id.widget_idle_know, reveal)
        for((id, knows) in listOf(R.id.widget_dont_know to false, R.id.widget_know to true)) {
            setOnClickPendingIntent(id, broadcast(context, widget, ACTION_GRADE, "${card.key}|$knows") {
                putExtra(EXTRA_SONG, card.songId); putExtra(EXTRA_LEXEME, card.lexemeId)
                putExtra(EXTRA_STAGE, card.stage); putExtra(EXTRA_DUE, card.dueAt); putExtra(EXTRA_KNOW, knows)
            })
        }
    }

    /** Each action gets a unique data URI, so PendingIntents of different widgets and cards never overwrite each other. */
    private fun broadcast(context: Context, widget: Int, action: String, key: String, extras: Intent.() -> Unit): PendingIntent =
        PendingIntent.getBroadcast(context, widget, Intent(context, ReviewWidgetActionReceiver::class.java).setAction(action)
            .setData(Uri.Builder().scheme("reedance-widget").authority("review").appendPath(widget.toString())
                .appendPath(action.substringAfterLast('.')).appendPath(key).build())
            .putExtra(EXTRA_WIDGET, widget).apply(extras),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun wakeIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(context, 0,
        Intent(context, ReviewWidgetActionReceiver::class.java).setAction(ACTION_WAKE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Inexact (battery-friendly) wake when the next card falls due; updatePeriodMillis is the 30-minute backstop. */
    private fun scheduleWake(context: Context, at: Long?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        if(at == null) alarms.cancel(wakeIntent(context))
        else alarms.set(AlarmManager.RTC, at + 1_000, wakeIntent(context))
    }

    private enum class Palette(val background: Int, val sidebar: Int, val chip: Int, val text: Int, val subtle: Int,
        val accentText: Int, val know: Int, val dontKnow: Int) {
        Light(R.drawable.widget_review_bg_light, R.drawable.widget_review_sidebar_light, R.drawable.widget_review_chip_light,
            0xFF171719.toInt(), 0xFF6E6E78.toInt(), 0xFF3557F5.toInt(), 0xFF1E9E3E.toInt(), 0xFFD93025.toInt()),
        Dark(R.drawable.widget_review_bg_dark, R.drawable.widget_review_sidebar_dark, R.drawable.widget_review_chip_dark,
            0xFFF2F2F2.toInt(), 0xFFA1A1A8.toInt(), 0xFF9DB0FF.toInt(), 0xFF4CD964.toInt(), 0xFFFF6B60.toInt()),
    }
}
