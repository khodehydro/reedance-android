package com.hydro.reedance.ui

import android.content.Context
import android.net.Uri
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.google.gson.JsonObject
import com.hydro.reedance.comments.CommentThread
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.preparePracticeQuestions
import com.hydro.reedance.domain.reeViewBookmarkItem
import com.hydro.reedance.domain.reeViewCardKey
import com.hydro.reedance.domain.reeViewCardLesson
import com.hydro.reedance.domain.reeViewFilmId
import com.hydro.reedance.domain.reeViewLineAt
import com.hydro.reedance.domain.reeViewLineForLexeme
import com.hydro.reedance.install.InstalledReeView
import com.hydro.reedance.install.ReeViewFilm
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

// The card tabs (REEVIEW_ANDROID_FA.md §10.5), in this order; an empty one is hidden, except sentences. Word by word is
// not a tab of its own: it is the third view of the sentences, like a song's lyrics. Studio 1.0.74: grammar, sentences &
// expressions and notes are three tabs (they used to share «گرامر و نکته‌ها»).
private const val TabLines = "lines"
private const val TabVocabulary = "vocabulary"
private const val TabGrammar = "grammar"
private const val TabSentences = "sentences"
private const val TabNotes = "notes"
private const val TabPractice = "practice"

/** «هر دو» / «فقط زبان فیلم» / «خاموش» (§10.4), kept across films and launches. */
private const val SubtitleBoth = 0
private const val SubtitleFilm = 1
private const val SubtitleOff = 2

private class ReeViewSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("reeview_settings", Context.MODE_PRIVATE)
    var subtitles: Int
        get() = prefs.getInt("subtitles", SubtitleBoth).coerceIn(SubtitleBoth, SubtitleOff)
        set(value) { prefs.edit().putInt("subtitles", value).apply() }
    /** The sentences' view, like a song's lyrics: [LinesOriginal], [LinesTranslation] or [LinesWordByWord]. */
    var lines: Int
        get() = prefs.getInt("lines", LinesTranslation).coerceIn(LinesOriginal, LinesWordByWord)
        set(value) { prefs.edit().putInt("lines", value).apply() }
}

/** «متن اصلی» / «ترجمهٔ خطی» / «کلمه‌به‌کلمه»: the three views of the sentences (the song lyrics' modes). */
private const val LinesOriginal = 0
private const val LinesTranslation = 1
private const val LinesWordByWord = 2

/** The card's video player and what the page reads of it (sampled every 100 ms while the page is shown). */
@Stable
private class ReeViewVideo(val player: ExoPlayer, clipDurationMs: Long) {
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(clipDurationMs)
    var playing by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var speed by mutableFloatStateOf(1f)
    var repeat by mutableStateOf(false)
    /** The clip played to its end (not while repeating): the picture offers «دوباره» and «صحنهٔ بعد». */
    var ended by mutableStateOf(false)
    /** The [ClipPlaybackOwner] stop: a sentence or a song clip that starts pauses the video. */
    val pause: () -> Unit = { player.pause() }

    fun play(beforePlay: () -> Unit) {
        ClipPlaybackOwner.claim(pause)
        beforePlay()
        if(player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        if(player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }
    fun seek(ms: Long) { val target = ms.coerceIn(0, duration); player.seekTo(target); position = target }
    fun changeSpeed() {
        speed = when(speed) { 1f -> 1.25f; 1.25f -> .75f; else -> 1f }
        player.setPlaybackSpeed(speed)
    }
    fun toggleRepeat() { repeat = !repeat; player.repeatMode = if(repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
}

/**
 * One ExoPlayer for the card's clip (§10.4): film audio attributes with audio focus, paused when the app goes to the
 * background (ReeView never plays in the background and is not in the app's MediaSession), released with the page.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable private fun rememberReeViewVideo(clip: File, clipDurationMs: Long, startMs: Long): ReeViewVideo {
    val context = LocalContext.current.applicationContext
    val video = remember(clip) {
        val player = ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            setMediaItem(MediaItem.fromUri(Uri.fromFile(clip)))
            if(startMs > 0) seekTo(startMs)
            prepare()
        }
        ReeViewVideo(player, clipDurationMs).also { it.position = startMs }
    }
    DisposableEffect(video) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { video.playing = isPlaying }
            override fun onPlaybackStateChanged(playbackState: Int) { video.ended = playbackState == Player.STATE_ENDED }
            override fun onPlayerError(error: PlaybackException) { video.failed = true }
        }
        video.player.addListener(listener)
        onDispose {
            video.player.removeListener(listener)
            ClipPlaybackOwner.release(video.pause)
            video.player.release()
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(video, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if(event == Lifecycle.Event.ON_PAUSE) video.player.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return video
}

/**
 * A card's page (§10.4–10.6), laid out like the song playback page: the video card in place of the song controller, a
 * compact controller and the tabs pinned under the header once it scrolls away, and the tab content under it.
 */
@Composable internal fun ReeViewCardScreen(model: AppModel, film: ReeViewFilm, installed: InstalledReeView, card: JsonObject,
    progress: ReeViewProgress, back: () -> Unit, next: (() -> Unit)?, openPremium: () -> Unit, thread: CommentThread?, onProgress: () -> Unit) {
    // No screenshots or recordings of the film while a card is open (release builds); the flag goes with the page.
    SecureWindow(ScreenshotLockEnabled && LocalPageActive.current)
    val context = LocalContext.current
    val movieId = film.movieId
    val cardId = card.s("id")
    val cards = remember(installed) { installed.film.a("cards") }
    val number = cards.indexOfFirst { it.s("id") == cardId } + 1
    val clipFile = installed.clips[cardId]
    if(clipFile == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PressIconButton(back) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
            // Media offload: the learner removed the film's videos; they come back from the film page (§8).
            Text(tr("ویدئوی این صحنه حذف شده. از صفحهٔ فیلم «دانلود ویدئوها» رو بزن.", "This scene's video was removed. Tap «Download videos» on the film page."))
        }
        return
    }
    val clipInfo = card.obj("clip")
    val lesson = remember(installed, card) { reeViewCardLesson(installed.film, card) }
    val lines = remember(card) { card.a("lines") }
    val speakers = remember(installed) { installed.film.a("speakers").associateBy { it.s("id") } }
    val vocabulary = remember(card) { card.a("vocabulary") }
    val wordsById = remember(vocabulary) { vocabulary.associateBy { it.s("lexemeId") } }
    val grammar = remember(card) { card.a("grammar") }
    val expressions = remember(card) { card.a("sentences") }
    val notes = remember(card) { card.a("notes") }
    val questions = remember(lesson) { preparePracticeQuestions(lesson) }
    val bookmarks by model.bookmarks.collectAsStateWithLifecycle()
    val filmId = reeViewFilmId(movieId)
    val settings = remember(context) { ReeViewSettings(context) }
    var subtitles by remember { mutableIntStateOf(settings.subtitles) }
    var savedPosition by rememberSaveable(cardId) { mutableLongStateOf(0L) }
    val video = rememberReeViewVideo(clipFile, clipInfo.n("durationMs"), savedPosition)
    val playVideo = { video.play(model::pause) }
    // Watched at 90 % of the clip or at its end (§10.4, §11), once per visit.
    var watchedNow by remember(cardId) { mutableStateOf(false) }
    LaunchedEffect(video) {
        while(true) {
            val player = video.player
            video.position = player.currentPosition.coerceAtLeast(0)
            player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { video.duration = it }
            savedPosition = video.position
            val ended = player.playbackState == Player.STATE_ENDED
            if(!watchedNow && video.duration > 0 && (ended || video.playing && video.position * 10 >= video.duration * 9)) {
                watchedNow = true
                progress.markWatched(movieId, cardId)
                onProgress()
            }
            delay(100)
        }
    }
    // Sentence audio (§10.6): one sentence at a time, never with the video or a song.
    var sentence by remember { mutableStateOf<ReeViewSentence?>(null) }
    var plays by remember { mutableIntStateOf(0) }
    var audioFailed by remember { mutableStateOf(false) }
    if(LocalPageActive.current) sentence?.let { current ->
        ReeViewSentenceAudio(current, beforePlay = { model.pause(); video.player.pause() },
            onEnd = { if(sentence == current) sentence = null },
            onError = { if(sentence == current) { sentence = null; audioFailed = true } })
    }
    fun hear(line: JsonObject, speed: Float = 1f) {
        audioFailed = false
        plays++
        sentence = ReeViewSentence(line.s("id"), clipFile, line.n("startMs"), line.n("endMs"), speed, plays)
    }
    fun toggle(line: JsonObject) { if(sentence?.lineId == line.s("id") && sentence?.speed == 1f) sentence = null else hear(line) }
    // The turtle (like a song's lyric line): once at three quarters of the speed; tapping it again stops it.
    fun slow(line: JsonObject) { if(sentence?.lineId == line.s("id") && sentence?.speed != 1f) sentence = null else hear(line, .75f) }
    var focusLine by remember(cardId) { mutableStateOf<String?>(null) }
    val videoLine = if(video.playing) reeViewLineAt(lines, video.position)?.s("id") else null
    val highlighted = sentence?.lineId ?: videoLine ?: focusLine
    var linesMode by remember { mutableIntStateOf(settings.lines) }
    // A word's sheet (tapped in a sentence or a related word) with the sentence it came from, and a sentence's sheet.
    var sheetWord by remember { mutableStateOf<JsonObject?>(null) }
    var sheetWordLine by remember { mutableStateOf<JsonObject?>(null) }
    var sheetLineId by remember(cardId) { mutableStateOf<String?>(null) }
    // What a sentence teaches (grammar, notes, sentences & expressions that name it; its vocabulary words): its sheet's
    // four tabs, like a song line's.
    val lineLearning = remember(card) {
        lines.associate { line ->
            val id = line.s("id")
            id to ReeViewLineLearning(
                grammar.filter { id in it.strings("lineIds") },
                notes.filter { id in it.strings("lineIds") },
                expressions.filter { it.s("lineId") == id },
                line.a("tokens").mapNotNull { token -> token.s("lexemeId").takeIf { it.isNotBlank() }?.let { wordsById[it] } }.distinct())
        }
    }
    fun openToken(line: JsonObject, token: JsonObject) {
        sheetWordLine = line
        sheetWord = token.s("lexemeId").takeIf { it.isNotBlank() }?.let { wordsById[it] } ?: JsonObject().apply {
            // A word outside the card's vocabulary: its own meaning, and the sentence as the example (like a song's lyric).
            addProperty("lemma", token.s("surface"))
            addProperty("translationFa", token.s("translationFa"))
            addProperty("translationEn", token.s("translationEn"))
            add("example", JsonObject().apply {
                addProperty("text", line.s("text"))
                addProperty("translationFa", line.s("translationFa"))
                addProperty("translationEn", line.s("translationEn"))
            })
        }
    }

    val tabs = remember(card, questions) {
        buildList {
            add(TabLines)
            if(vocabulary.isNotEmpty()) add(TabVocabulary)
            if(grammar.isNotEmpty()) add(TabGrammar)
            if(expressions.isNotEmpty()) add(TabSentences)
            if(notes.isNotEmpty()) add(TabNotes)
            if(questions.isNotEmpty()) add(TabPractice)
        }
    }
    var tab by rememberSaveable(cardId) { mutableStateOf(TabLines) }
    // A saved tab the card no longer has (an update removed its notes) shows the sentences.
    val shownTab = if(tab in tabs) tab else TabLines
    val tabOptions = tabs.map { key ->
        when(key) {
            TabLines -> PillOption(tr("جمله‌ها", "Sentences"), UiIcons.Lines, filledIcon = UiIcons.LinesFilled, color = TabTint.Sentences)
            TabVocabulary -> PillOption(tr("واژگان", "Vocabulary"), UiIcons.Words, filledIcon = UiIcons.WordsFilled, color = TabTint.Words)
            TabGrammar -> PillOption(tr("گرامر", "Grammar"), UiIcons.Notes, filledIcon = UiIcons.NotesFilled, color = TabTint.Grammar)
            TabSentences -> PillOption(tr("جمله‌ها و اصطلاحات", "Sentences & expressions"), UiIcons.Phrases, filledIcon = UiIcons.PhrasesFilled, color = TabTint.Expressions)
            TabNotes -> PillOption(tr("نکته‌ها", "Notes"), UiIcons.Bulb, filledIcon = UiIcons.Bulb, color = TabTint.Notes)
            else -> PillOption(tr("تمرین", "Practice"), UiIcons.Quiz, filledIcon = UiIcons.QuizFilled, color = TabTint.Questions)
        }
    }
    // The «جملهٔ N» chips of an item that names sentences of the card (null when it names none).
    val lineChips: (List<String>) -> (@Composable () -> Unit)? = { ids ->
        val linked = ids.mapNotNull { id -> lines.indexOfFirst { it.s("id") == id }.takeIf { it >= 0 } }
        if(linked.isEmpty()) null else {
            val content: @Composable () -> Unit = {
                ReeViewLineChips(linked, lines, sentence?.lineId) { line -> focusLine = line.s("id"); hear(line) }
            }
            content
        }
    }
    val practising = shownTab == TabPractice
    LaunchedEffect(practising) { if(practising) { video.player.pause(); sentence = null } }
    // Scene ⇄ the film's discussion (one thread per film, the same as on the film page), like a song's page.
    var section by rememberSaveable(cardId) { mutableIntStateOf(0) }
    val discussion = thread != null && section == 1
    LaunchedEffect(discussion) { if(discussion) { video.player.pause(); sentence = null } }
    // ReeView is a main tab that stays composed: the film never plays while another page is on screen.
    val pageActive = LocalPageActive.current
    LaunchedEffect(pageActive) { if(!pageActive) { video.player.pause(); sentence = null } }
    val reducedMotion = LocalReducedMotion.current
    val linesTip = rememberTip(TipKeys.ReeViewLines)
    val sectionFocus = LocalFocusManager.current
    val sectionKeyboard = LocalSoftwareKeyboardController.current
    val sectionPager = rememberPagerState(initialPage = if(thread != null) section else 0) { if(thread != null) 2 else 1 }
    // Tapping the switch scrolls the pager; a swipe that settles updates the section.
    LaunchedEffect(section, thread) {
        val target = if(thread != null) section else 0
        if(sectionPager.currentPage != target || sectionPager.currentPageOffsetFraction != 0f) {
            if(reducedMotion) sectionPager.scrollToPage(target) else sectionPager.animateScrollToPage(target)
        }
    }
    LaunchedEffect(sectionPager) {
        snapshotFlow { sectionPager.settledPage }.collect { page ->
            if(thread != null) section = page
            // Back on the scene: the comment composer's keyboard goes away.
            if(page == 0) { sectionFocus.clearFocus(); sectionKeyboard?.hide() }
        }
    }
    BackHandler(discussion && LocalPageActive.current) { section = 0 }
    // The scene after this one, when it is open to this user: offered under the picture, on it when the clip ends,
    // in the pinned controller and at the end of the page.
    val nextCard = if(next != null) cards.getOrNull(number) else null

    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val collapseThreshold = with(LocalDensity.current) { 140.dp.roundToPx() }
    val compact by remember(scroll, collapseThreshold) { derivedStateOf {
        scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > collapseThreshold
    } }
    val motion = if(LocalReducedMotion.current) 0 else 180
    val firstContentItem = 3 // Video card, context and the tab slot come first.
    val selectTab: (Int) -> Unit = { index ->
        val key = tabs[index]
        if(key != shownTab) {
            tab = key
            if(key != TabPractice && compact) scroll.requestScrollToItem(firstContentItem)
        }
    }
    // Learning content is Persian whatever the app language (as in songs, LearningLanguage.persian): only the buttons
    // follow the app. English is a fallback for a missing Persian field only.
    val cardTitle = learningFa(card, "title")
    val sceneLabel = tr("صحنهٔ ${reeViewNumber(number)} از ${reeViewNumber(cards.size)}", "Scene $number of ${cards.size}")

    // The film's cover across the top of the scene, under a clear header, while the scene's own page is shown.
    val overCover = !compact && !practising && !discussion
    Box(Modifier.fillMaxSize()) {
        // The cover fades out as the discussion slides in (and back), following the finger.
        if(!practising) Box(Modifier.graphicsLayer {
            alpha = if(thread == null) 1f else (1f - (sectionPager.currentPage + sectionPager.currentPageOffsetFraction)).coerceIn(0f, 1f)
        }) {
            ReeViewBackdrop(film, installed, height = 500.dp) {
                if(scroll.firstVisibleItemIndex > 0) Float.MAX_VALUE else scroll.firstVisibleItemScrollOffset.toFloat()
            }
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            ReeViewHeaderSurface(solid = !overCover) {
                Column {
                    Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                        .padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        ReeViewHeaderButton(overCover) { PressIconButton(back) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) } }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            ReeViewCover(film, installed, Modifier.size(40.dp).clip(CircleShape), label = false)
                        }
                        // Likes of the film (the same as on its page), like the song playback page.
                        if(thread != null) LikePill(rememberContentLikes(thread, null)) else Spacer(Modifier.width(48.dp))
                    }
                    if(thread != null) LessonSectionSwitch(sectionPager.targetPage, rememberCommentCount(thread), { section = it }, tr("صحنه", "Scene"),
                        Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
                    AnimatedVisibility((compact || practising) && !discussion,
                        enter = fadeIn(tween(motion)) + expandVertically(tween(motion)),
                        exit = fadeOut(tween(motion)) + shrinkVertically(tween(motion))) {
                        Column {
                            if(!practising) CompactVideoController(video, cardTitle, playVideo, next) { scope.launch { scroll.animateScrollToItem(0) } }
                            Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp)) {
                                LessonTabRow(tabOptions, tabs.indexOf(shownTab), selectTab, compact = true)
                            }
                        }
                    }
                }
            }
            // Scene ⇄ the film's discussion: swipe between them like a song's playback page, or tap the switch (kept in sync).
            val scenePage: @Composable (Modifier) -> Unit = { modifier ->
                if(practising) Box(modifier.fillMaxWidth()) { TabTinted(reeViewTabTint(TabPractice)) {
                    var round by remember(cardId) { mutableIntStateOf(0) }
                    var lastScore by remember(cardId) { mutableStateOf<Pair<Int, Int>?>(null) }
                    key(round) {
                        LessonPracticeSession(model, questions, reeViewCardKey(movieId, cardId),
                            onFinished = { correct, total ->
                                lastScore = correct to total
                                progress.practiced(movieId, cardId, correct, total, card.a("questions").size)
                                onProgress()
                            }, onGrade = model::recordReeView,
                            // «بشنو و پر کن» and every question tied to a sentence: that sentence from the scene's clip.
                            questionAudio = { entry ->
                                val line = lines.firstOrNull { it.s("id") == entry.question.s("lineId") }
                                if(line != null) ReeViewQuestionAudio(sentence?.lineId == line.s("id") && sentence?.speed == 1f,
                                    sentence?.lineId == line.s("id") && sentence?.speed != 1f, { toggle(line) }) { slow(line) }
                            }) {
                            lastScore?.let { (correct, total) ->
                                Text(tr("نتیجهٔ این صحنه: ${reeViewNumber(correct)} از ${reeViewNumber(total)}", "This scene: $correct of $total"),
                                    style = MaterialTheme.typography.labelLarge)
                            }
                            PressOutlinedButton({ round++ }) { Text(tr("تمرین دوباره", "Practise again")) }
                            if(next != null) Action(tr("صحنهٔ بعد", "Next scene"), onClick = next)
                            PressTextButton({ tab = TabLines }) { Text(tr("برگشت به جمله‌ها", "Back to sentences")) }
                        }
                    }
                } } else LazyColumn(modifier, state = scroll, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    item(key = "player", contentType = "player") {
                        ReeViewVideoCard(video, clipInfo, lines, speakers, subtitles, { subtitles = it; settings.subtitles = it },
                            cardTitle, "${tr(film.titleFa, film.titleEn)} · $sceneLabel", playVideo, next)
                    }
                    item(key = "context") {
                        val contextText = learningFa(card, "context")
                        if(contextText.isNotBlank()) PersianText(contextText, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    item(key = "tabs") { if(!compact) LessonTabRow(tabOptions, tabs.indexOf(shownTab), selectTab) }
                    // The open tab's items in its chip's colour (ColorTabs.kt).
                    with(TintedLazyListScope(this, reeViewTabTint(shownTab))) {
                    when(shownTab) {
                        TabLines -> {
                            item(key = "lines-tools") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ReeViewLinesModes(linesMode) { linesMode = it; settings.lines = it }
                                    // The same orange tip as the song page: closed with × for good (DismissibleTip.kt).
                                    AnimatedVisibility(linesTip.shown, enter = EnterTransition.None,
                                        exit = if(reducedMotion) ExitTransition.None else fadeOut(tween(180)) + shrinkVertically(tween(220))) {
                                        TipBox(tr("روی هر کلمه برای معنی، روی کارت برای نکته‌های جمله، روی دکمهٔ پخش برای شنیدن جمله و روی لاک‌پشت برای پخش آهسته بزن.",
                                            "Tap a word for its meaning, the card for the sentence's notes, play to hear it, or the turtle to hear it slowly."),
                                            linesTip::close)
                                    }
                                    if(audioFailed) ClipPlaybackError()
                                }
                            }
                            itemsIndexed(lines, key = { _, line -> "line:" + line.s("id") }) { index, line ->
                                val lineId = line.s("id")
                                val teaches = lineLearning[lineId]?.isEmpty == false
                                ReeViewLineCard(index + 1, lines.size, line, speakerName(speakers[line.s("speakerId")]), linesMode, wordsById,
                                    highlighted = highlighted == lineId, playing = sentence?.lineId == lineId && sentence?.speed == 1f,
                                    slowPlaying = sentence?.lineId == lineId && sentence?.speed != 1f,
                                    onPlay = { toggle(line) }, onSlow = { slow(line) }, onToken = { openToken(line, it) },
                                    onLine = if(teaches) ({ sheetLineId = lineId }) else ({ toggle(line) }))
                            }
                        }
                        TabVocabulary -> {
                            itemsIndexed(vocabulary, key = { index, word -> "word:$index:" + word.s("lexemeId") }) { _, word ->
                                val line: JsonObject? = remember(card, word) { reeViewLineForLexeme(card, word.s("lexemeId")) }
                                Panel {
                                    WordLearningContent(word, onRelatedWord = { id -> wordsById[id]?.let { sheetWord = it } })
                                    val hearLine: @Composable () -> Unit = {
                                        if(line != null) HearSentenceButton(sentence?.lineId == line.s("id") && sentence?.speed == 1f) { toggle(line) }
                                    }
                                    val hearSentence = hearLine.takeIf { line != null }
                                    CardFooter(audio = hearSentence) {
                                        ReeViewSave(model, bookmarks, filmId, "vocabulary", word.s("lexemeId"))
                                    }
                                }
                            }
                        }
                        // Grammar, sentences & expressions and notes: an item that names sentences has their «جملهٔ N» chips
                        // (they play it); one without (a note about the whole scene) has none.
                        TabGrammar -> items(grammar, key = { "grammar:" + it.s("id") }) { item ->
                            LearningNote(item, fitTablesWhenPossible = true, audio = lineChips(item.strings("lineIds")),
                                save = { ReeViewSave(model, bookmarks, filmId, "grammar", reeViewBookmarkItem(cardId, item.s("id"))) })
                        }
                        TabSentences -> items(expressions, key = { "sentence:" + it.s("id") }) { item ->
                            Panel {
                                PhraseLearningContent(item)
                                CardFooter(audio = lineChips(listOf(item.s("lineId")).filter(String::isNotBlank))) {
                                    ReeViewSave(model, bookmarks, filmId, "sentences", reeViewBookmarkItem(cardId, item.s("id")))
                                }
                            }
                        }
                        TabNotes -> items(notes, key = { "note:" + it.s("id") }) { item ->
                            Panel {
                                LessonNoteContent(item)
                                CardFooter(audio = lineChips(item.strings("lineIds"))) {
                                    ReeViewSave(model, bookmarks, filmId, "reeview-note", reeViewBookmarkItem(cardId, item.s("id")))
                                }
                            }
                        }
                    }
                    }
                    if(next != null && nextCard != null) item(key = "next") {
                        ReeViewUpNext(nextCard, installed.clips[nextCard.s("id")], number + 1, next)
                    }
                }
            }
            if(thread != null) HorizontalPager(sectionPager, Modifier.weight(1f).fillMaxWidth(), beyondViewportPageCount = 1,
                key = { it }, pageNestedScrollConnection = rememberPagerHandoff(sectionPager)) { page ->
                if(page == 0) scenePage(Modifier.fillMaxSize()) else CommentsPane(thread, Modifier.fillMaxSize())
            } else scenePage(Modifier.weight(1f))
        }
    }
    // A sentence's sheet, like a song line's «یادگیری این خط»: the sentence, its play button and four tabs.
    sheetLineId?.let { id ->
        val line = lines.firstOrNull { it.s("id") == id }
        val learning = lineLearning[id]
        if(line != null && learning != null) ReeViewLineSheet(line, learning, playing = sentence?.lineId == id && sentence?.speed == 1f, play = { toggle(line) },
            dismiss = { sheetLineId = null },
            save = { type, item -> ReeViewSave(model, bookmarks, filmId, type, item) },
            itemKey = { item -> reeViewBookmarkItem(cardId, item) })
    }
    sheetWord?.let { word ->
        ReedanceBottomSheet({ sheetWord = null; sheetWordLine = null }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WordLearningContent(word, onRelatedWord = { id -> wordsById[id]?.let { sheetWord = it } })
                val line = sheetWordLine
                val hearLine: @Composable () -> Unit = {
                    if(line != null) HearSentenceButton(sentence?.lineId == line.s("id") && sentence?.speed == 1f) { toggle(line) }
                }
                CardFooter(audio = hearLine.takeIf { line != null }) {
                    if(word.s("lexemeId").isNotBlank()) ReeViewSave(model, bookmarks, filmId, "vocabulary", word.s("lexemeId"))
                }
            }
        }
    }
}

private fun speakerName(speaker: JsonObject?): Pair<String, String> {
    val name = speaker?.s("name").orEmpty()
    return speaker?.s("nameFa").orEmpty().ifBlank { name } to name
}

/** The video card in place of the song controller: the scene, its subtitles, a seek bar with sentence marks and the controls. */
@Composable private fun ReeViewVideoCard(video: ReeViewVideo, clip: JsonObject, lines: List<JsonObject>, speakers: Map<String, JsonObject>,
    subtitles: Int, setSubtitles: (Int) -> Unit, title: String, subtitle: String, play: () -> Unit, next: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val ratio = (clip.n("width").toFloat() / clip.n("height").toFloat()).takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
    val playPause = tr("پخش یا مکث", "Play or pause")
    val sceneVideo = tr("ویدئوی صحنه", "Scene video")
    Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface, contentColor = colors.onSurface) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(InsetControlShape).background(Color.Black)
                .clickable(onClickLabel = playPause, role = Role.Button) { if(video.playing) video.player.pause() else play() }
                .semantics { contentDescription = sceneVideo }) {
                AndroidView(factory = { context ->
                    SurfaceView(context).apply { setSecure(ScreenshotLockEnabled) }.also { video.player.setVideoSurfaceView(it) }
                }, modifier = Modifier.matchParentSize(), onRelease = { view -> video.player.clearVideoSurfaceView(view) })
                if(video.failed) Text(tr("این گوشی ویدئوی این صحنه رو پخش نمی‌کنه. صدای جمله‌ها رو از تب «جمله‌ها» بشنو.",
                    "This phone can't play this scene's video. Hear the sentences in the Sentences tab."),
                    Modifier.align(Alignment.Center).padding(16.dp), color = Color.White, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium)
                else if(video.ended && !video.playing) ReeViewEndOverlay(play, next, Modifier.matchParentSize())
                else if(!video.playing) Surface(Modifier.align(Alignment.Center).size(56.dp), shape = CircleShape,
                    color = Color.Black.copy(alpha = .5f), contentColor = Color.White) {
                    Box(contentAlignment = Alignment.Center) { AppIcon(UiIcons.PlayFilled, null, Modifier.size(26.dp)) }
                }
                if(subtitles != SubtitleOff && !video.failed && !video.ended) reeViewLineAt(lines, video.position)?.let { line ->
                    SubtitleOverlay(line, subtitles == SubtitleBoth, Modifier.align(Alignment.BottomCenter))
                }
            }
            // The scene's title, and «صحنهٔ بعد» beside it: always in reach under the picture, without scrolling.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if(next != null) NextScenePill(next)
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column {
                    ReeViewSeekBar(video.position, video.duration, remember(lines) { lines.map { it.n("startMs") } }, video::seek)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(clock(video.position), fontSize = 11.sp, color = colors.onSurface)
                        Text(clock(video.duration), fontSize = 11.sp, color = colors.onSurface)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        val subtitleLabel = when(subtitles) {
                            SubtitleBoth -> tr("زیرنویس: هر دو", "Subtitles: both")
                            SubtitleFilm -> tr("زیرنویس: فقط زبان فیلم", "Subtitles: film only")
                            else -> tr("زیرنویس: خاموش", "Subtitles: off")
                        }
                        PressIconButton({ setSubtitles((subtitles + 1) % 3) }, Modifier.size(48.dp)
                            .background(if(subtitles != SubtitleOff) colors.surfaceContainerHigh else Color.Transparent, CircleShape)
                            .semantics { stateDescription = subtitleLabel }) {
                            AppIcon(when(subtitles) { SubtitleBoth -> UiIcons.Lines; SubtitleFilm -> UiIcons.Original; else -> UiIcons.EyeClosed },
                                subtitleLabel, Modifier.size(18.dp), tint = colors.onSurface)
                        }
                        PressIconButton({ video.seek(video.position - 5_000) }, Modifier.size(48.dp)) {
                            AppIcon(UiIcons.Replay5, tr("۵ ثانیه عقب", "Back 5 seconds"), Modifier.size(18.dp), tint = colors.onSurface)
                        }
                        PressIconButton({ if(video.playing) video.player.pause() else play() }, Modifier.size(48.dp).background(colors.surfaceContainerHigh, CircleShape)) {
                            AppIcon(if(video.playing) UiIcons.PauseFilled else UiIcons.PlayFilled, playPause, Modifier.size(24.dp), tint = colors.onSurface)
                        }
                        PressIconButton(video::toggleRepeat, Modifier.size(48.dp).background(if(video.repeat) colors.surfaceContainerHigh else Color.Transparent, CircleShape)) {
                            AppIcon(UiIcons.Repeat, tr("تکرار صحنه", "Repeat scene"), Modifier.size(18.dp), tint = colors.onSurface)
                        }
                        val speedText = when(video.speed) { .75f -> tr("۰٫۷۵×", "0.75×"); 1.25f -> tr("۱٫۲۵×", "1.25×"); else -> tr("۱×", "1×") }
                        val speedLabel = tr("سرعت پخش $speedText", "Playback speed $speedText")
                        Box(Modifier.size(48.dp).clip(CircleShape).background(if(video.speed != 1f) colors.surfaceContainerHigh else Color.Transparent)
                            .clickable(role = Role.Button, onClick = video::changeSpeed).semantics { contentDescription = speedLabel },
                            contentAlignment = Alignment.Center) {
                            Text(speedText, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = colors.onSurface)
                        }
                    }
                }
            }
        }
    }
}

/** Over the picture (the clips carry no subtitles): the film line left to right, and its translation under it. */
@Composable private fun SubtitleOverlay(line: JsonObject, translation: Boolean, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = .62f), contentColor = Color.White) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(line.s("text"), color = Color.White, textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium.target().copy(textDirection = TextDirection.Ltr, fontWeight = FontWeight.SemiBold))
                }
                if(translation) {
                    val text = learningFa(line, "translation")
                    if(text.isNotBlank()) Text(text, color = Color.White.copy(alpha = .92f), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** Seek bar with a tick at the start of every sentence (§10.4). Always left to right, like the song's. */
@Composable private fun ReeViewSeekBar(position: Long, duration: Long, marks: List<Long>, seek: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var drag by remember { mutableStateOf<Float?>(null) }
    val total = duration.coerceAtLeast(1)
    val fraction = drag ?: (position.toFloat() / total).coerceIn(0f, 1f)
    val label = tr("نوار پیشرفت صحنه", "Scene progress")
    Canvas(Modifier.fillMaxWidth().height(28.dp)
        .semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
            setProgress { value -> seek((value.coerceIn(0f, 1f) * total).toLong()); true }
        }
        .pointerInput(total) { detectTapGestures { offset -> seek((offset.x / size.width).coerceIn(0f, 1f).times(total).toLong()) } }
        .pointerInput(total) {
            detectHorizontalDragGestures(
                onDragStart = { offset -> drag = (offset.x / size.width).coerceIn(0f, 1f) },
                onDragEnd = { drag?.let { seek((it * total).toLong()) }; drag = null },
                onDragCancel = { drag = null }) { change, _ ->
                change.consume()
                drag = (change.position.x / size.width).coerceIn(0f, 1f)
            }
        }) {
        val track = 4.dp.toPx()
        val y = size.height / 2
        drawRoundRect(colors.surfaceContainerHighest, Offset(0f, y - track / 2), Size(size.width, track), CornerRadius(track / 2))
        drawRoundRect(colors.onSurface, Offset(0f, y - track / 2), Size(size.width * fraction, track), CornerRadius(track / 2))
        val tick = 10.dp.toPx()
        marks.forEach { start ->
            val x = (start.toFloat() / total).coerceIn(0f, 1f) * size.width
            drawLine(if(x <= size.width * fraction) colors.surface else colors.onSurfaceVariant, Offset(x, y - tick / 2), Offset(x, y + tick / 2), 2.dp.toPx())
        }
        drawCircle(colors.onSurface, 7.dp.toPx(), Offset(size.width * fraction, y))
    }
}

/** «صحنهٔ بعد ›»: a small red pill beside the scene title. */
@Composable private fun NextScenePill(next: () -> Unit) {
    Surface(onClick = next, shape = CircleShape, color = ReeViewRed.copy(alpha = .12f), contentColor = ReeViewRed,
        modifier = Modifier.heightIn(min = 40.dp)) {
        Row(Modifier.padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("صحنهٔ بعد", "Next scene"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
            AppIcon(UiIcons.ChevronForward, null, Modifier.size(16.dp))
        }
    }
}

/** Over the picture when the clip has ended: watch it again, or go on to the next scene (when there is one). */
@Composable private fun ReeViewEndOverlay(again: () -> Unit, next: (() -> Unit)?, modifier: Modifier) {
    Box(modifier.background(Color.Black.copy(alpha = .55f)), contentAlignment = Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(onClick = again, shape = CircleShape, color = Color.White.copy(alpha = .18f), contentColor = Color.White) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppIcon(UiIcons.Repeat, null, Modifier.size(18.dp))
                    Text(tr("دوباره", "Again"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
            if(next != null) Surface(onClick = next, shape = CircleShape, color = ReeViewRed, contentColor = Color.White) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("صحنهٔ بعد", "Next scene"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    AppIcon(UiIcons.Skip, null, Modifier.size(18.dp))
                }
            }
        }
    }
}

/** At the end of the page: the next scene with its picture and title («بعدی»), instead of a bare button. */
@Composable private fun ReeViewUpNext(card: JsonObject, clip: File?, number: Int, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val title = learningFa(card, "title")
    val label = tr("صحنهٔ بعد", "Next scene")
    val frameMs = remember(card) { reeViewSceneFrameMs(card) }
    Surface(onClick = open, modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "$label، $title" },
        shape = GroupedCardShape, color = colors.surface, contentColor = colors.onSurface) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.width(120.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))) {
                ReeViewSceneThumb(clip, frameMs, Modifier.matchParentSize())
                Surface(Modifier.align(Alignment.Center).size(34.dp), shape = CircleShape, color = Color.Black.copy(alpha = .55f), contentColor = Color.White) {
                    Box(contentAlignment = Alignment.Center) { AppIcon(UiIcons.PlayFilled, null, Modifier.size(16.dp)) }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("$label · ${reeViewNumber(number)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = ReeViewRed)
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            AppIcon(UiIcons.ChevronForward, null, Modifier.size(18.dp), colors.onSurfaceVariant)
        }
    }
}

/** Pinned under the header once the video card scrolls away (like the song's compact controller). */
@Composable private fun CompactVideoController(video: ReeViewVideo, title: String, play: () -> Unit, next: (() -> Unit)?, expand: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), shape = InsetControlShape,
        color = colors.surfaceContainerLowest, contentColor = colors.onSurface) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = expand).padding(horizontal = 8.dp)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Text(clock(video.position), fontSize = 11.sp)
            }
            PressIconButton({ video.seek(video.position - 5_000) }) {
                AppIcon(UiIcons.Replay5, tr("۵ ثانیه عقب", "Back 5 seconds"), Modifier.size(18.dp))
            }
            PressIconButton({ if(video.playing) video.player.pause() else play() }) {
                AppIcon(if(video.playing) UiIcons.PauseFilled else UiIcons.PlayFilled, tr("پخش یا مکث", "Play or pause"), Modifier.size(20.dp))
            }
            if(next != null) PressIconButton(next) { AppIcon(UiIcons.Skip, tr("صحنهٔ بعد", "Next scene"), Modifier.size(20.dp)) }
        }
    }
}

/** The grammar, notes and sentences & expressions that name a sentence, and the vocabulary in it: its sheet's four tabs. */
private class ReeViewLineLearning(val grammar: List<JsonObject>, val notes: List<JsonObject>, val sentences: List<JsonObject>,
    val words: List<JsonObject>) {
    val isEmpty get() = grammar.isEmpty() && notes.isEmpty() && sentences.isEmpty() && words.isEmpty()
}

/** The three views of the sentences as the song page's lyric controls: the chosen one lit, each a tap away. */
@Composable private fun ReeViewLinesModes(mode: Int, select: (Int) -> Unit) {
    val modes = listOf(
        Triple(tr("متن اصلی", "Original"), UiIcons.Original, UiIcons.OriginalFilled),
        Triple(tr("ترجمهٔ خطی", "Line by line"), UiIcons.Lines, UiIcons.LinesFilled),
        Triple(tr("کلمه‌به‌کلمه", "Word by word"), UiIcons.WordMode, UiIcons.WordModeFilled))
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        modes.forEachIndexed { index, (label, icon, filled) ->
            val selected = mode == index
            LyricControl(if(selected) filled else icon, label, tr("نمایش جمله‌ها: ", "Sentences: ") + label, compact = false,
                modifier = Modifier.weight(1f).selectable(selected, role = Role.Tab) { select(index) }, active = selected)
        }
    }
}

/**
 * One sentence (§10.5 tab 1), like a song's lyric line: the play button at the start, the speaker, the film line as
 * words (a word opens its sheet; a card word is bold and blue), and — by the view — the translation or each word's
 * meaning under it. Tapping the card opens the sentence's sheet; the turtle (as on a song's lyric line) plays it at 0.75.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun ReeViewLineCard(number: Int, total: Int, line: JsonObject, speaker: Pair<String, String>, mode: Int,
    words: Map<String, JsonObject>, highlighted: Boolean, playing: Boolean, slowPlaying: Boolean, onPlay: () -> Unit, onSlow: () -> Unit,
    onToken: (JsonObject) -> Unit, onLine: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val name = speaker.first
    val text = line.s("text")
    val translation = learningFa(line, "translation")
    val tokens = remember(line) { line.a("tokens").filter { it.s("surface").isNotBlank() } }
    val playLabel = if(playing) tr("توقف جملهٔ ${reeViewNumber(number)}: $text", "Stop sentence $number: $text")
        else tr("پخش جملهٔ ${reeViewNumber(number)}: $text", "Play sentence $number: $text")
    val slowLabel = if(slowPlaying) tr("توقف پخش آهسته: $text", "Stop slow play: $text") else tr("پخش آهستهٔ این جمله: $text", "Play this sentence slowly: $text")
    val wordLabel = tr("معنی واژه", "Word meaning")
    val keyLabel = tr("واژهٔ مهم", "Key word")
    // tr() and reeViewNumber() are composable: resolved here, outside the semantics block.
    val learnLabel = tr("یادگیری این جمله", "Learn this sentence")
    val cardLabel = tr("جملهٔ ${reeViewNumber(number)} از ${reeViewNumber(total)}، $name", "Sentence $number of $total, $name")
    Surface(Modifier.fillMaxWidth().clip(GroupedCardShape)
        .clickable(onClickLabel = learnLabel, onClick = onLine)
        .semantics { contentDescription = cardLabel },
        shape = GroupedCardShape,
        color = if(highlighted) androidx.compose.ui.graphics.lerp(colors.surface, ReeViewRed, .08f) else colors.surface,
        border = if(highlighted) BorderStroke(1.5.dp, ReeViewRed.copy(alpha = .55f)) else null) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // The card's header: the speaker at the start, the turtle and «پخش» together at the end (one toolbar, like the
            // actions under a song's lyric line), so the film line keeps the card's full width.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(reeViewNumber(number), Modifier.background(colors.surfaceContainerHigh, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = colors.onSurfaceVariant)
                    if(name.isNotBlank()) Text(name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                        color = if(highlighted) ReeViewRed else colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                ReeViewSlowButton(slowPlaying, slowLabel, 36.dp, onSlow)
                // «پخش جمله»: the sentence's own sound from the clip, filled red while it plays.
                Surface(onClick = onPlay, shape = CircleShape, color = if(playing) ReeViewRed else ReeViewRed.copy(alpha = .12f),
                    contentColor = if(playing) Color.White else ReeViewRed,
                    modifier = Modifier.heightIn(min = 36.dp).semantics { contentDescription = playLabel }) {
                    Row(Modifier.padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, null, Modifier.size(15.dp))
                        Text(if(playing) tr("توقف", "Stop") else tr("پخش", "Play"), style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                if(tokens.isEmpty()) Foreign(text)
                else FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    val baseStyle = MaterialTheme.typography.titleMedium.target().copy(fontWeight = FontWeight.Normal, textDirection = TextDirection.Ltr)
                    val keyStyle = baseStyle.copy(fontWeight = FontWeight.Bold, color = colors.primary)
                    tokens.forEach { token ->
                        val key = token.s("lexemeId").let { it.isNotBlank() && it in words }
                        val meaning = learningFa(token, "translation")
                        Column(Modifier.clip(InsetControlShape).clickable(onClickLabel = wordLabel) { onToken(token) }
                            .then(if(key) Modifier.semantics { stateDescription = keyLabel } else Modifier)
                            .padding(horizontal = 3.dp, vertical = 6.dp),
                            // Word by word: each meaning centred under its own word (the column is as wide as the wider of the two).
                            horizontalAlignment = if(mode == LinesWordByWord) Alignment.CenterHorizontally else Alignment.Start) {
                            Text(token.s("surface"), style = if(key) keyStyle else baseStyle)
                            if(mode == LinesWordByWord && meaning.isNotBlank()) Text(meaning, style = MaterialTheme.typography.labelSmall,
                                color = colors.primary, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if(mode == LinesTranslation && translation.isNotBlank()) PersianText(translation,
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    if(mode != LinesOriginal && line.s("noteFa").isNotBlank()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top) {
                        AppIcon(UiIcons.Bulb, null, Modifier.size(16.dp).padding(top = 2.dp), PremiumGold)
                        PersianText(line.s("noteFa"), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/**
 * A sentence's sheet, like a song line's «یادگیری این خط»: the film line, its translation and play button, then
 * «گرامر» / «نکته‌ها» / «جمله‌ها و اصطلاحات» / «لغت‌ها» that swipe (starting at the first that has something), each in
 * its card tab's colour.
 */
@Composable private fun ReeViewLineSheet(line: JsonObject, learning: ReeViewLineLearning, playing: Boolean, play: () -> Unit,
    dismiss: () -> Unit, save: @Composable (type: String, item: String) -> Unit, itemKey: (String) -> String) {
    val labels = listOf(tr("گرامر", "Grammar"), tr("نکته‌ها", "Notes"), tr("جمله‌ها و اصطلاحات", "Sentences & expressions"), tr("لغت‌ها", "Words"))
    val tints = listOf(TabTint.Grammar, TabTint.Notes, TabTint.Expressions, TabTint.Words)
    val first = when {
        learning.grammar.isNotEmpty() -> 0
        learning.notes.isNotEmpty() -> 1
        learning.sentences.isNotEmpty() -> 2
        else -> 3
    }
    val pager = rememberPagerState(initialPage = first) { labels.size }
    val scope = rememberCoroutineScope()
    ReedanceBottomSheet(dismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.8f).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("یادگیری این جمله", "Learn this sentence"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                HearSentenceButton(playing, play)
            }
            Foreign(line.s("text"), large = true)
            PersianText(learningFa(line, "translation"), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExpandedPillTabs(labels.zip(tints) { label, tint -> PillOption(label, color = tint) }, pager.currentPage) { target -> scope.launch { pager.animateScrollToPage(target) } }
            HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f)) { page -> TabTinted(tints[page]) { // each page in its tab chip's colour (ColorTabs.kt)
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    when(page) {
                        0 -> items(learning.grammar, key = { "grammar:" + it.s("id") }) { item ->
                            LearningNote(item, fitTablesWhenPossible = true, save = { save("grammar", itemKey(item.s("id"))) })
                        }
                        1 -> items(learning.notes, key = { "note:" + it.s("id") }) { item ->
                            Panel {
                                LessonNoteContent(item)
                                CardFooter(audio = null) { save("reeview-note", itemKey(item.s("id"))) }
                            }
                        }
                        2 -> items(learning.sentences, key = { "sentence:" + it.s("id") }) { item ->
                            Panel {
                                PhraseLearningContent(item)
                                CardFooter(audio = null) { save("sentences", itemKey(item.s("id"))) }
                            }
                        }
                        else -> items(learning.words, key = { "word:" + it.s("lexemeId") }) { word ->
                            Panel {
                                WordLearningContent(word, onRelatedWord = null)
                                CardFooter(audio = null) { save("vocabulary", word.s("lexemeId")) }
                            }
                        }
                    }
                    val empty = when(page) {
                        0 -> learning.grammar.isEmpty()
                        1 -> learning.notes.isEmpty()
                        2 -> learning.sentences.isEmpty()
                        else -> learning.words.isEmpty()
                    }
                    if(empty) item(key = "empty") {
                        Text(tr("برای این جمله در این بخش چیزی نیست.", "Nothing for this sentence in this section."),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }}
        }
    }
}

/**
 * The turtle of a sentence: the same Uicons turtle as under a song's lyric line, in a round button; red while the
 * sentence plays slowly (tapping again stops it).
 */
@Composable private fun ReeViewSlowButton(running: Boolean, label: String, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = CircleShape, color = if(running) ReeViewRed else colors.surfaceContainerHigh,
        contentColor = if(running) Color.White else colors.onSurfaceVariant,
        modifier = Modifier.size(size).semantics { contentDescription = label }) {
        Box(contentAlignment = Alignment.Center) { AppIcon(UiIcons.Turtle, null, Modifier.size(if(size >= 44.dp) 20.dp else 18.dp)) }
    }
}

/** A practice question's sound: «شنیدن جمله» (red while it plays) and the turtle beside it. */
@Composable private fun ReeViewQuestionAudio(playing: Boolean, slowPlaying: Boolean, play: () -> Unit, slow: () -> Unit) {
    val slowLabel = if(slowPlaying) tr("توقف پخش آهسته", "Stop slow play") else tr("پخش آهسته", "Play slowly")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(onClick = play, shape = CircleShape, color = if(playing) ReeViewRed else ReeViewRed.copy(alpha = .12f),
            contentColor = if(playing) Color.White else ReeViewRed, modifier = Modifier.heightIn(min = 44.dp)) {
            Row(Modifier.padding(start = 14.dp, end = 18.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.VolumeFilled, null, Modifier.size(18.dp))
                Text(if(playing) tr("توقف", "Stop") else tr("شنیدن جمله", "Hear the sentence"), style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        ReeViewSlowButton(slowPlaying, slowLabel, 44.dp, slow)
    }
}

/** «شنیدن جمله»: the round speaker of a card's footer, red while its sentence plays. */
@Composable private fun HearSentenceButton(playing: Boolean, onClick: () -> Unit) {
    RoundCardButton(onClick) {
        AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.VolumeFilled, if(playing) tr("توقف صدا", "Stop audio") else tr("شنیدن جمله", "Hear the sentence"),
            Modifier.size(20.dp), tint = if(playing) ReeViewRed else LocalContentColor.current)
    }
}

/** «جملهٔ ۲» chips of a grammar item, sentence or expression, or note: each plays its sentence and marks it in the sentences tab. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun ReeViewLineChips(indices: List<Int>, lines: List<JsonObject>, playingId: String?, play: (JsonObject) -> Unit) {
    val colors = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        indices.forEach { index ->
            val line = lines[index]
            val playing = line.s("id") == playingId
            Surface(onClick = { play(line) }, shape = InsetControlShape,
                color = if(playing) ReeViewRed.copy(alpha = .14f) else colors.secondaryContainer,
                contentColor = if(playing) ReeViewRed else colors.onSecondaryContainer) {
                Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppIcon(if(playing) UiIcons.VolumeFilled else UiIcons.PlayFilled, null, Modifier.size(14.dp))
                    Text(tr("جملهٔ ${reeViewNumber(index + 1)}", "Sentence ${index + 1}"), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** Bookmark of a ReeView item under the film's id (§9.3); the library shows it with the film and scene titles. */
@Composable private fun ReeViewSave(model: AppModel, bookmarks: List<Bookmark>, filmId: String, type: String, id: String) {
    val saved = bookmarks.any { it.songId == filmId && it.itemType == type && it.itemId == id }
    val reviews by model.reviews.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
        // A word of the film has two marks, apart: the library bookmark and the Leitner box.
        if(type == "vocabulary") LeitnerButton(reviews.any { it.songId == filmId && it.lexemeId == id }) {
            model.toggleLeitner(filmId, id)
        }
        ItemBookmarkButton(saved) { model.toggleBookmark(type, id, filmId) }
    }
}

/**
 * A learning field of the film (`<key>Fa`, e.g. translationFa, contextFa, bodyFa): always the Persian one, whatever the app
 * language — Reedance teaches in Persian (LearningLanguage.persian). The English field only fills a missing Persian one.
 */
internal fun learningFa(item: JsonObject, key: String): String =
    if(LearningLanguage.persian) item.s("${key}Fa").ifBlank { item.s("${key}En") } else item.s("${key}En").ifBlank { item.s("${key}Fa") }

/** A scene tab's colour: its chip's, and its cards' (TabTinted). */
private fun reeViewTabTint(tab: String): Color = when(tab) {
    TabVocabulary -> TabTint.Words
    TabGrammar -> TabTint.Grammar
    TabSentences -> TabTint.Expressions
    TabNotes -> TabTint.Notes
    TabPractice -> TabTint.Questions
    else -> TabTint.Sentences
}
