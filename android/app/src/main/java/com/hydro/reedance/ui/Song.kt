package com.hydro.reedance.ui

import com.hydro.reedance.account.AccountServices
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import kotlinx.coroutines.flow.first
import com.hydro.reedance.comments.cleanCommentQuote
import com.hydro.reedance.install.Update
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import com.hydro.reedance.SongShortcut
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import com.hydro.reedance.comments.CommentServices
import com.hydro.reedance.comments.CommentThread
import com.hydro.reedance.comments.CommentThreadKind
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.isForeignLyric
import com.hydro.reedance.domain.foreignLyricIds
import com.hydro.reedance.domain.teachingVocabulary
import com.hydro.reedance.domain.lessonHighlights
import com.hydro.reedance.domain.LessonKinds
import com.hydro.reedance.domain.LessonAccess
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.SongEntryState
import com.hydro.reedance.domain.songEntryState
import com.hydro.reedance.domain.SongVoices

fun clock(ms: Long): String = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable fun SongPlaybackScreen(model: AppModel, songId: String, tab: Int, setTab: (Int) -> Unit, back: () -> Unit, download: () -> Unit, openReview: () -> Unit, premium: () -> Unit) {
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val loadedLesson by model.lesson.collectAsStateWithLifecycle()
    val lesson = loadedLesson?.takeIf { it.s("songId") == songId } ?: model.cachedLesson(songId)
    var loading by remember(songId) { mutableStateOf(true) }
    var loadError by remember(songId) { mutableStateOf(false) }
    var reload by remember(songId) { mutableIntStateOf(0) }
    val activeLineId = model.activeLineId.collectAsStateWithLifecycle()
    val playing by model.playing.collectAsStateWithLifecycle()
    val activePlayback by model.activePlayback.collectAsStateWithLifecycle()
    val linePractice by model.linePractice.collectAsStateWithLifecycle()
    val bookmarks by model.bookmarks.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val song = catalog.find { it.s("id") == songId } ?: JsonObject()
    val access = LessonAccess(premium = model.isPaidSong(songId, lesson), subscribed = subscribed)
    var subscriptionInfo by remember { mutableStateOf(false) }
    // The song quiz is an in-page tab (QUIZ_TAB); a locked Premium song opens the subscription info. The song pauses for its questions.
    val openQuiz = { if(access.locked) subscriptionInfo = true else { if(tab != QUIZ_TAB) model.pause(); setTab(QUIZ_TAB) } }
    var mode by rememberSaveable(songId) { mutableIntStateOf(0) }
    var singleLyric by rememberSaveable(songId) { mutableStateOf(false) }
    var autoScroll by rememberSaveable(songId) { mutableStateOf(true) }
    val setAutoScroll: (Boolean) -> Unit = { autoScroll = it }
    var selectedLineId by rememberSaveable(songId) { mutableStateOf<String?>(null) }
    var selectedWord by remember { mutableStateOf<JsonObject?>(null) }
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val collapseThreshold = with(LocalDensity.current) { 140.dp.roundToPx() }
    val compactController by remember(scroll, collapseThreshold) { derivedStateOf {
        scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > collapseThreshold
    } }
    val reducedMotion = LocalReducedMotion.current
    val motionDuration = if(reducedMotion) 0 else 180
    // Media offload (MEDIA_OFFLOAD_ANDROID_FA.md §9): what still works with the audio the learner removed.
    val features = rememberSongFeatures(model, lesson?.takeIf { it.s("songId") == songId })
    // Teacher voices (SONG_VOICES_FA.md §6): an in-page tab for a lesson that carries `voices`; packs without it are unchanged.
    val voices = remember(lesson, songId) { lesson?.takeIf { it.s("songId") == songId }?.let { data ->
        try { SongVoices.parse(data) } catch(_: RuntimeException) { null }
    } }
    val voicesTab = if(voices != null && lesson != null) key(songId) {
        rememberVoicesTab(model, lesson, voices, access) { subscriptionInfo = true }
    } else null
    val voiceTarget by model.voiceTarget.collectAsStateWithLifecycle()
    val available = lesson?.s("songId") == songId
    val entryState = songEntryState(available, loading, loadError)
    // The quiz tab replaces the lesson list; the header then keeps the compact player and the tabs.
    val quizOpen = tab == QUIZ_TAB && available && !access.locked
    LaunchedEffect(songId, reload) {
        loading = true; loadError = false
        try { model.openInstalled(songId) } catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch(_: Exception) { loadError = true }
        finally { loading = false }
    }
    LaunchedEffect(loadedLesson, features.songAudio) { if(loadedLesson?.s("songId") == songId && features.songAudio) model.preparePlayback() }
    // A saved tab index of a song with voices on a song without them falls back to the lyrics.
    LaunchedEffect(tab, voices, lesson) { if(tab == VOICES_TAB && lesson?.s("songId") == songId && voices == null) setTab(0) }
    // The notes tab exists only for a lesson with `notes` (Studio 1.0.74); a saved one on a song without falls back too.
    val hasNotes = lesson?.takeIf { it.s("songId") == songId }?.a("notes")?.isNotEmpty() == true
    LaunchedEffect(tab, hasNotes, lesson) { if(tab == NOTES_TAB && lesson?.s("songId") == songId && !hasNotes) setTab(0) }
    // A saved quiz tab on a locked Premium song falls back to the lyrics.
    LaunchedEffect(tab, access.locked) { if(tab == QUIZ_TAB && access.locked) setTab(0) }
    // A voice bookmark in the library: the voices tab, scrolled to its box (player and tab slots come first).
    LaunchedEffect(voiceTarget, voicesTab) {
        val target = voiceTarget?.takeIf { it.songId == songId } ?: return@LaunchedEffect
        val tabState = voicesTab ?: return@LaunchedEffect
        model.voiceTarget.value = null
        setTab(VOICES_TAB)
        tabState.open(target.boxId)
        if(target.play) tabState.playTake(0)
        val index = tabState.voices.indexOf(target.boxId).takeIf { it >= 0 } ?: return@LaunchedEffect
        val item = 2 + VOICES_ITEMS_BEFORE_BOXES + index
        snapshotFlow { scroll.layoutInfo.totalItemsCount }.first { it > item }
        scroll.animateScrollToItem(item)
    }
    val coverResult by produceState<Pair<String, String?>?>(null, songId, lesson) {
        value = songId to lesson?.let { model.songCoverPath(songId, it) }
    }
    val coverPath = coverResult?.takeIf { it.first == songId }?.second
    val lines = remember(lesson) { lesson?.a("lyrics").orEmpty() }
    // The lyrics help is an orange tip with ×: once closed it never comes back (DismissibleTip.kt) and its item goes away.
    val lyricTip = rememberTip(TipKeys.SongLyrics)
    val lyricListOffset = if(lyricTip.shown) 3 else 2 // Player, lesson tabs and (until closed) the lyrics tip precede the first line.
    val visibleLyricIndices = remember(lines, access) {
        lines.take(access.limit("lyrics")).mapIndexed { index, line -> line.s("id") to index }.toMap()
    }
    // Two sections: playback/lesson and the song's comments and discussion (assets/comments_config.json).
    val commentsContext = LocalContext.current
    val commentsOn = remember(commentsContext) { CommentServices.config(commentsContext).enabledFor(CommentThreadKind.SONG) }
    val commentThread = remember(songId) { CommentThread(CommentThreadKind.SONG, songId) }
    val songLikes = rememberContentLikes(commentThread, song.get("likeCount")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt)
    var section by rememberSaveable(songId) { mutableIntStateOf(0) }
    val showComments = commentsOn && section == 1
    val sectionFocus = androidx.compose.ui.platform.LocalFocusManager.current
    val sectionKeyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val sectionPager = rememberPagerState(initialPage = if(commentsOn) section else 0) { if(commentsOn) 2 else 1 }
    // Tapping the switch (or a line's reply bubble) scrolls the pager; a swipe that settles updates the section.
    LaunchedEffect(section, commentsOn) {
        val target = if(commentsOn) section else 0
        if(sectionPager.currentPage != target || sectionPager.currentPageOffsetFraction != 0f) {
            if(reducedMotion) sectionPager.scrollToPage(target) else sectionPager.animateScrollToPage(target)
        }
    }
    LaunchedEffect(sectionPager) {
        snapshotFlow { sectionPager.settledPage }.collect { page ->
            if(commentsOn) section = page
            // Back on Playback: the comment composer's keyboard goes away.
            if(page == 0) { sectionFocus.clearFocus(); sectionKeyboard?.hide() }
        }
    }
    // "Reply to this line": the lyric line handed to the composer as a quote.
    var replyLine by rememberSaveable(songId) { mutableStateOf<String?>(null) }
    var shareLineId by rememberSaveable(songId) { mutableStateOf<String?>(null) }
    BackHandler(showComments && LocalPageActive.current) { section = 0 }
    val draggingLyrics by scroll.interactionSource.collectIsDraggedAsState()
    val followLyrics = available && !showComments && tab == 0 && !singleLyric && autoScroll && playing && activePlayback?.songId == songId
    val currentListIndex = if(followLyrics) visibleLyricIndices[activeLineId.value]?.plus(lyricListOffset) else null
    val userDragging by rememberUpdatedState(draggingLyrics)
    // Smooth follow: each new line glides the list one step so the playing line rests ~1/3 from the top
    // (never parks it at the very top). After a manual drag, following resumes at the next line.
    LaunchedEffect(songId, currentListIndex, reducedMotion) {
        val index = currentListIndex ?: return@LaunchedEffect
        if(userDragging) return@LaunchedEffect
        val layout = scroll.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
        if(item == null) {
            // Far away (a seek): jump straight to the resting place.
            val anchor = ((layout.viewportEndOffset - layout.viewportStartOffset) * LyricAnchorFraction).toInt()
            scroll.scrollToItem(index)
            scroll.scrollBy(-anchor.toFloat())
            return@LaunchedEffect
        }
        val delta = lyricScrollDelta(item.offset, layout.viewportStartOffset, layout.viewportEndOffset) ?: return@LaunchedEffect
        val lineIndex = index - lyricListOffset
        val lineDuration = lines.getOrNull(lineIndex + 1)?.let { next -> next.n("startMs") - lines[lineIndex].n("startMs") }
        if(reducedMotion) scroll.scrollBy(delta)
        else scroll.animateScrollBy(delta, tween(lyricScrollDurationMs(lineDuration), easing = FastOutSlowInEasing))
    }
    val shortcutContext = LocalContext.current
    val supportsShortcut = remember(shortcutContext) { SongShortcut.supported(shortcutContext) }
    val shortcutLabel = tr("افزودن آهنگ به صفحهٔ اصلی گوشی", "Add song to home screen")
    val shortcutFailed = tr("افزودن میانبر ممکن نشد.", "Could not add the shortcut.")
    val shortcutTitle = lesson?.s("title").orEmpty().ifBlank { song.s("title") }
    var preparingShortcut by remember(songId) { mutableStateOf(false) }
    val shortcutPageActive by rememberUpdatedState(LocalPageActive.current)
    val showShortcut = available && supportsShortcut && shortcutTitle.isNotBlank()
    // Studio 1.0.26 `highlights`: the song's essentials (sheet, "Highlights only" filter, lyric marks). Absent → unchanged.
    val highlights = remember(lesson) { lesson?.lessonHighlights() }
    // The host serves another pack than the installed one (a HEAD request when the page opens; nothing offline).
    val hostChanges by model.songHostChanged.collectAsStateWithLifecycle()
    val installedVersion = song.get("installedVersion")?.asInt
    LaunchedEffect(songId, installedVersion) { if(installedVersion != null) model.checkSongHost(songId) }
    val update = songUpdate(song, hostChanges[songId])
    val installBusy by model.busy.collectAsStateWithLifecycle()
    val installTransfer by model.installTransfer.collectAsStateWithLifecycle()
    var updateTried by remember(songId) { mutableStateOf(false) }
    val highlightPrefs = remember(shortcutContext) { SongHighlightPrefs(shortcutContext) }
    var onlyHighlights by remember { mutableStateOf(highlightPrefs.onlyHighlights) }
    val setOnlyHighlights: (Boolean) -> Unit = { onlyHighlights = it; highlightPrefs.onlyHighlights = it }
    var showHighlights by rememberSaveable(songId) { mutableStateOf(false) }
    // The sentences tab's kind filter («همه» = "", else a `sentences[].kind`).
    var sentenceKind by rememberSaveable(songId) { mutableStateOf("") }
    var showGapGame by rememberSaveable(songId) { mutableStateOf(false) }
    var showEchoGame by rememberSaveable(songId) { mutableStateOf(false) }
    val highlightFilter = highlights != null && onlyHighlights
    val highlightedLexemes = remember(highlights) { highlights?.lexemeIds.orEmpty() }
    val wordsById = remember(lesson, access) { lesson?.teachingVocabulary().orEmpty().take(access.limit("vocabulary")).associateBy { it.s("lexemeId") } }
    Column(Modifier.fillMaxSize()) {
        HeaderSurface {
            Column {
                // The cover sits in the middle of the bar itself, not of the space the buttons leave: an unequal number
                // of them on the two ends (back here, shortcut / bookmark / ⋯ there) can never push it aside.
                Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                    SongArtwork(songId, song.s("title"), coverPath, Modifier.size(40.dp).clip(CircleShape).align(Alignment.Center),
                        coverUrl = song.s("coverUrl"))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        PressIconButton(back) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
                        Spacer(Modifier.weight(1f))
                        if(showShortcut) {
                            PressIconButton({
                                if(!preparingShortcut) {
                                    preparingShortcut = true
                                    scope.launch {
                                        try {
                                            val artwork = songShortcutArtwork(shortcutContext.applicationContext, songId, coverPath, song.s("coverUrl"))
                                            if(shortcutPageActive && !SongShortcut.request(shortcutContext, songId, shortcutTitle, artwork)) {
                                                model.showNotice(shortcutFailed)
                                            }
                                        } finally { preparingShortcut = false }
                                    }
                                }
                            }, enabled = !preparingShortcut) { AppIcon(UiIcons.AddToHome, shortcutLabel) }
                        }
                        // The bookmark before ⋯, so the menu sits at the far end of the bar (as on iOS).
                        BookmarkButton(bookmarks.any { it.songId == songId && it.itemType == "song" && it.itemId == songId }) {
                            model.toggleBookmark("song", songId, songId)
                        }
                        SongMediaMenu(model, songId, lesson?.takeIf { it.s("songId") == songId })
                    }
                }
                if(commentsOn) LessonSectionSwitch(sectionPager.targetPage, rememberCommentCount(commentThread), { section = it }, tr("پخش و درس", "Playback"),
                    Modifier.padding(start = CompactPlayerMargin, end = CompactPlayerMargin, bottom = 8.dp))
                AnimatedVisibility(available && (compactController || quizOpen) && !showComments,
                    enter = fadeIn(tween(motionDuration)) + expandVertically(tween(motionDuration)),
                    exit = fadeOut(tween(motionDuration)) + shrinkVertically(tween(motionDuration))) {
                    Column {
                        lesson?.takeIf { features.songAudio }?.let { data -> CompactSongController(model, data, { scope.launch { scroll.animateScrollToItem(0) } }) }
                        Box(Modifier.fillMaxWidth().padding(start = CompactPlayerMargin, end = CompactPlayerMargin, bottom = 8.dp)) {
                            LessonTabs(tab, { next ->
                                if(next != tab) {
                                    setTab(next)
                                    scroll.requestScrollToItem(2) // The first lesson item, after player and tab slots.
                                }
                            }, mode, { mode = it }, singleLyric, { singleLyric = !singleLyric }, openQuiz, compact = true,
                                autoScroll = autoScroll, onAutoScroll = setAutoScroll, voices = voicesTab != null, notes = hasNotes)
                        }
                    }
                }
            }
        }
        // Playback ⇄ Discussion: swipe between the two sections, or tap the switch above (kept in sync).
        val playbackPage: @Composable (Modifier) -> Unit = { modifier ->
            if(quizOpen) TabTinted(songTabTint(QUIZ_TAB)) { SongQuizTab(model, lesson!!, modifier.fillMaxWidth(), openReview) }
            else LazyColumn(state = scroll, modifier = modifier, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                if(entryState == SongEntryState.ERROR) {
                    item(key = "load-error") { Panel {
                        Text(tr("خواندن آهنگ ناموفق بود؛ فایل قبلی تغییری نکرده.", "Could not read the song. The existing download is unchanged."))
                        Action(tr("تلاش دوباره", "Retry")) { reload++ }
                    } }
                } else if(entryState == SongEntryState.LOADING) {
                    item(key = "loading") { Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                } else if(entryState == SongEntryState.NOT_INSTALLED) {
                    item(key = "song-not-downloaded") { Panel {
                        Text(tr("این آهنگ هنوز دانلود نشده.", "This song hasn’t been downloaded yet."))
                        Action(tr("دریافت آهنگ", "Get song"), icon = UiIcons.CloudDownloadFilled, onClick = download)
                    } }
                } else {
                    val data = lesson!!
                    item(key = "player", contentType = "player") {
                        // The audio was removed: a bar with «دانلود صوت» instead of a player (never a disabled one).
                        if(features.songAudio) PlayerPanel(model, data, coverPath, song.s("coverUrl"), songLikes) else SongAudioRemovedBar(model, songId, update == Update.AVAILABLE)
                    }
                    item(key = "tabs") {
                        // One list item (lyricListOffset counts it): the update card and the essentials entry share it.
                        if(!compactController) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            PackUpdateCard(PackContent.SONG, update, updateTried && installBusy,
                                installTransfer?.fraction?.takeIf { installTransfer?.phase == "download" }, updateTried && !installBusy) {
                                if(access.locked) subscriptionInfo = true
                                else { updateTried = true; model.installPackage(songId) }
                            }
                            // The update went through: the host's pack is installed («به‌روزرسانی» → «به‌روزه»).
                            if(updateTried && !installBusy && update == Update.UP_TO_DATE) UpToDateNote(Modifier.padding(horizontal = 4.dp))
                            LessonTabs(tab, setTab, mode, { mode = it }, singleLyric, { singleLyric = !singleLyric }, openQuiz,
                                autoScroll = autoScroll, onAutoScroll = setAutoScroll, voices = voicesTab != null, notes = hasNotes)
                            // "Listen and fill in" (LyricGapGameSheet.kt) and "Listen and say" (LyricEchoSheet.kt): only when
                            // the pack has gapFill / echo lines (ANDROID_PACKS_HANDOFF_FA.md §B8, §B9); the app makes none.
                            // Both play the song's own lines: while its audio is removed the entry says so and downloads it.
                            // A locked Premium song (P10) opens neither: the lock comes before the missing audio.
                            val gamesNeedAudio = !features.songAudio && !access.locked
                            val hasGapGame = data.has("gapFill")
                            val hasEchoGame = data.obj("echo").strings("lineIds").isNotEmpty()
                            // The essentials and both games side by side in one short row (SongPracticeTiles.kt).
                            SongPracticeTiles(listOf(highlights != null, hasGapGame, hasEchoGame).count { it }) {
                            highlights?.let { SongHighlightsEntry(it) { showHighlights = true } }
                            if(hasGapGame) GapGameEntry(gamesNeedAudio) {
                                when {
                                    access.locked -> subscriptionInfo = true
                                    features.songAudio -> { model.pause(); showGapGame = true }
                                    else -> model.restoreSongMedia(songId)
                                }
                            }
                            if(hasEchoGame) EchoGameEntry(gamesNeedAudio) {
                                when {
                                    access.locked -> subscriptionInfo = true
                                    features.songAudio -> { model.pause(); showEchoGame = true }
                                    else -> model.restoreSongMedia(songId)
                                }
                            }
                            }
                        }
                    }
                    // The open tab's items in its chip's colour (ColorTabs.kt): voices orange, words purple, …
                    with(TintedLazyListScope(this, songTabTint(tab))) {
                    if(tab in listOf(GRAMMAR_TAB, WORDS_TAB, SENTENCES_TAB) && highlights != null) item(key = "highlights-only") { HighlightsOnlyChip(onlyHighlights, setOnlyHighlights) }
                    val openWord: (JsonObject) -> Unit = { selectedWord = it }
                    val unlock = { subscriptionInfo = true }
                    when(tab) {
                        0 -> {
                            if(lyricTip.shown) item(key = "lyric-help") {
                                val tipText = if(singleLyric) tr("برای معنی روی واژه بزن.", "Tap a word to see its meaning.") else if(commentsOn) tr("روی واژه برای معنی، روی کارت برای نکات خط، روی پخش برای شنیدن، روی لاک‌پشت برای پخش آهسته، روی تکرار برای تکرار پشت‌سرهم خط، روی حباب برای پاسخ به خط و روی اشتراک برای ساختن تصویر خط بزن.", "Tap a word for its meaning, the card for line notes, play to listen, the turtle to hear it slowly, repeat to loop it, the bubble to reply to the line, or share to make an image of it.") else tr("روی واژه برای معنی، روی کارت برای نکات خط و روی دکمهٔ پخش برای شنیدن، روی لاک‌پشت برای پخش آهسته، روی تکرار برای تکرار پشت‌سرهم خط و روی اشتراک برای ساختن تصویر خط بزن.", "Tap a word for its meaning, the card for line notes, play to listen, the turtle to hear it slowly, repeat to loop it, or share to make an image of the line.")
                                TipBox(tipText, lyricTip::close, Modifier.animateItem(fadeInSpec = null, placementSpec = if(reducedMotion) null else tween(220),
                                    fadeOutSpec = if(reducedMotion) null else tween(180)))
                            }
                            val visibleLines = lines.take(access.limit("lyrics"))
                            val practiceLine: (String, Boolean) -> Unit = { id, slow ->
                                val index = lines.indexOfFirst { it.s("id") == id }
                                if(index >= 0) model.practiceLine(songId, id, lines[index].n("startMs"), lyricLineEndMs(lines, index), slow)
                            }
                            val renderLine: @Composable (JsonObject) -> Unit = { line ->
                                val lineId = line.s("id")
                                val foreign = data.isForeignLyric(line)
                                val active by remember(activeLineId, lineId) { derivedStateOf { activeLineId.value == lineId } }
                                LyricLine(line, mode, active, songLanguage = lesson?.s("targetLanguage").orEmpty(), single = singleLyric, playing = playing && active && activePlayback?.songId == songId,
                                    highlighted = highlightedLexemes, // LyricLine never bolds a foreign line (isBoldLyricToken).
                                    onPlay = {
                                        if(playing && active && activePlayback?.songId == songId) model.pause()
                                        else model.playFromLine(songId, line.n("startMs"))
                                    }, onLine = if(!singleLyric && !foreign && lineId in visibleLyricIndices) ({ selectedLineId = lineId }) else null,
                                    onReply = if(commentsOn && !singleLyric && lineId in visibleLyricIndices) ({ replyLine = line.s("text"); section = 1 }) else null,
                                    onShare = if(!singleLyric && lineId in visibleLyricIndices) ({ shareLineId = lineId }) else null,
                                    onSlow = if(!singleLyric && lineId in visibleLyricIndices) ({ practiceLine(lineId, true) }) else null,
                                    onLoop = if(!singleLyric && lineId in visibleLyricIndices) ({ practiceLine(lineId, false) }) else null,
                                    practice = if(linePractice?.lineId == lineId) linePractice?.mode ?: 0 else 0,
                                    onToken = if(foreign) null else { token ->
                                    if(access.locked && token.s("lexemeId") !in wordsById) subscriptionInfo = true
                                    else selectedWord = wordsById[token.s("lexemeId")] ?: JsonObject().apply {
                                        addProperty("lemma", token.s("surface")); addProperty("translationFa", token.s("translationFa")); addProperty("translationEn", token.s("translationEn"))
                                        add("example", JsonObject().apply {
                                            addProperty("text", line.s("text"))
                                            addProperty("translationFa", line.s("translationFa"))
                                            addProperty("translationEn", line.s("translationEn"))
                                        })
                                    }
                                })
                            }
                            if(singleLyric) {
                                item(key = "single-lyric", contentType = "single-lyric") {
                                    TimedLyricBox(model, songId, lines, visibleLines, renderLine)
                                }
                                items(lines.drop(access.limit("lyrics")), key = { "locked-lyric-${it.s("id")}" }, contentType = { "lyric" }) { line ->
                                    LockedLessonItem(onUnlock = { subscriptionInfo = true }) { renderLine(line) }
                                }
                            } else {
                                itemsIndexed(lines, key = { _, line -> "lyric-${line.s("id")}" }, contentType = { _, _ -> "lyric" }) { index, line ->
                                    val lineContent: @Composable () -> Unit = {
                                        if(index < access.limit("lyrics")) renderLine(line)
                                        else LockedLessonItem(onUnlock = { subscriptionInfo = true }) { renderLine(line) }
                                    }
                                    // A Premium invitation between the lines, for learners without a subscription: after
                                    // the 6th, 12th and 18th line, never more (ui/Premium.kt: lyricPromoAfterLine).
                                    if(!subscribed && lyricPromoAfterLine(index)) Column(Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(20.dp)) {
                                        lineContent()
                                        LyricPremiumPromo { subscriptionInfo = true }
                                    } else lineContent()
                                }
                            }
                            if(lines.size > access.limit("lyrics")) item(key = "lyrics-preview") { PremiumPreview() }
                        }
                        GRAMMAR_TAB -> if(highlightFilter) {
                            val notes = highlights!!.grammar
                            if(notes.isEmpty()) item(key = "grammar-highlights-empty") { HighlightsEmptyNote() }
                            itemsIndexed(notes, key = { _, it -> "grammar-highlight-${it.id}" }, contentType = { _, _ -> "note" }) { index, item ->
                                HighlightedLessonCard(model, data, index + 1, item, access, unlock, openWord)
                            }
                        } else { itemsIndexed(data.a("grammar"), key = { _, it -> "grammar-${it.s("id")}" }, contentType = { _, _ -> "note" }) { index, note ->
                                val content: @Composable () -> Unit = { LearningNote(note, audio = { SongCardAudio(model, data, note, "grammar", access, { subscriptionInfo = true }, index < access.limit("grammar"), tonal = true) }) { ShareableSaveAction(model, data, note, "grammar", note.s("id"), !access.locked) } }
                                if(index < access.limit("grammar")) content() else LockedLessonItem(onUnlock = { subscriptionInfo = true }) { content() }
                            }
                            if(data.a("grammar").size > access.limit("grammar")) item(key = "grammar-preview") { PremiumPreview() }
                        }
                        WORDS_TAB -> if(highlightFilter) {
                            // Tables are hidden while only the highlighted words are shown.
                            val words = highlights!!.vocabulary
                            if(words.isEmpty()) item(key = "word-highlights-empty") { HighlightsEmptyNote() }
                            itemsIndexed(words, key = { _, it -> "word-highlight-${it.id}" }, contentType = { _, _ -> "word" }) { index, item ->
                                HighlightedLessonCard(model, data, index + 1, item, access, unlock, openWord)
                            }
                        } else {
                            if(!access.locked) items(data.a("vocabularyTables"), contentType = { "table" }) { Panel { LearningTable(it) } }
                            itemsIndexed(data.teachingVocabulary(), key = { _, it -> "word-${it.s("lexemeId")}" }, contentType = { _, _ -> "word" }) { index, word ->
                                val content: @Composable () -> Unit = { Panel {
                                    WordLearningContent(word, showTables = !access.locked, onRelatedWord = { id ->
                                        openRelatedSongWord(data, id, access, { subscriptionInfo = true }) { selectedWord = it }
                                    })
                                    CardFooter({ SongCardAudio(model, data, word, "vocabulary", access, { subscriptionInfo = true }, index < access.limit("vocabulary"), tonal = true) }) {
                                        ShareableSaveAction(model, data, word, "vocabulary", word.s("lexemeId"), !access.locked)
                                    }
                                } }
                                if(index < access.limit("vocabulary")) content() else LockedLessonItem(onUnlock = { subscriptionInfo = true }) { content() }
                            }
                            if(data.teachingVocabulary().size > access.limit("vocabulary") || (access.locked && data.a("vocabularyTables").isNotEmpty())) item(key = "words-preview") { PremiumPreview() }
                        }
                        VOICES_TAB -> voicesTab?.let { voicesItems(it) }
                        SENTENCES_TAB -> if(highlightFilter) {
                            val picks = highlights!!.sentences
                            if(picks.isEmpty()) item(key = "sentence-highlights-empty") { HighlightsEmptyNote() }
                            itemsIndexed(picks, key = { _, it -> "sentences-highlight-${it.id}" }, contentType = { _, _ -> "phrase" }) { index, item ->
                                HighlightedLessonCard(model, data, index + 1, item, access, unlock, openWord)
                            }
                        } else {
                            // One list (Studio 1.0.74): useful sentences, idioms, expressions, phrasal verbs and slang,
                            // with «همه» and a chip per kind present (and its count). Lines in another language are skipped.
                            val foreignIds = data.foreignLyricIds()
                            val all = data.a("sentences").filterNot { it.s("lineId") in foreignIds }
                            val kinds = LessonKinds.sentenceKindsIn(all)
                            val kind = sentenceKind.takeIf { selected -> kinds.any { it.first == selected } }.orEmpty()
                            if(kinds.size > 1) item(key = "sentence-kinds") {
                                SentenceKindChips(kinds, all.size, kind) { sentenceKind = it }
                            }
                            // The free/locked split follows the whole list's order, whichever kind is shown.
                            val cards = all.withIndex().filter { kind.isEmpty() || it.value.s("kind") == kind }
                            items(cards, key = { "sentences-${it.value.s("id")}" }, contentType = { "phrase" }) { (index, item) ->
                                val content: @Composable () -> Unit = { Panel {
                                    PhraseLearningContent(item)
                                    CardFooter({ SongCardAudio(model, data, item, "sentences", access, unlock, index < access.limit("sentences"), tonal = true) }) {
                                        ShareableSaveAction(model, data, item, "sentences", item.s("id"), !access.locked)
                                    }
                                } }
                                if(index < access.limit("sentences")) content() else LockedLessonItem(onUnlock = unlock) { content() }
                            }
                            if(all.size > access.limit("sentences")) item(key = "sentences-preview") { PremiumPreview() }
                        }
                        NOTES_TAB -> {
                            // «نکته‌ها» (Studio 1.0.74): culture, colloquial speech, pronunciation… never grammar, never
                            // highlights. A note with `lineIds` plays those lines; one without is about the whole song.
                            val notes = data.a("notes")
                            itemsIndexed(notes, key = { _, it -> "notes-${it.s("id")}" }, contentType = { _, _ -> "note" }) { index, note ->
                                val open = index < access.limit("notes")
                                val content: @Composable () -> Unit = { Panel {
                                    LessonNoteContent(note)
                                    if(note.strings("lineIds").isNotEmpty()) SongCardAudio(model, data, note, "notes", access, unlock, open)
                                    CardFooter(null) { ShareableSaveAction(model, data, note, "notes", note.s("id"), !access.locked) }
                                } }
                                if(open) content() else LockedLessonItem(onUnlock = unlock) { content() }
                            }
                            if(notes.size > access.limit("notes")) item(key = "notes-preview") { PremiumPreview() }
                        }
                    }
                    }
                    item(key = "telegram-channel") { SongTelegramCard() }
                }
            }
        }
        if(commentsOn) HorizontalPager(sectionPager, Modifier.weight(1f).fillMaxWidth(), beyondViewportPageCount = 1,
            key = { it }, pageNestedScrollConnection = rememberPagerHandoff(sectionPager)) { page ->
            if(page == 0) playbackPage(Modifier.fillMaxSize())
            else {
                CommentsPane(commentThread, Modifier.fillMaxSize(), lineQuote = replyLine, onLineQuote = { replyLine = it },
                    onOpenQuote = { quote ->
                        // A quote in a comment: back to the lyric list at that line (when it is still in the lesson).
                        val index = lines.take(access.limit("lyrics")).indexOfFirst { cleanCommentQuote(it.s("text")) == quote }
                        if(index >= 0) {
                            section = 0; setTab(0); singleLyric = false
                            scope.launch {
                                val target = index + lyricListOffset
                                snapshotFlow { scroll.layoutInfo.totalItemsCount }.first { it > target }
                                scroll.animateScrollToItem(target)
                                selectedLineId = null
                            }
                        }
                    })
            }
        } else playbackPage(Modifier.weight(1f))
    }
    if(subscriptionInfo) AlertDialog(
        onDismissRequest = { subscriptionInfo = false },
        title = { Text(tr("اشتراک پریمیوم", "Premium subscription")) },
        text = { Text(tr("خرید اشتراک هنوز به فروشگاه متصل نشده؛ در این نسخه پرداختی انجام نمی‌شه.", "Subscription checkout is not connected yet. No payment is taken in this version.")) },
        confirmButton = { PressTextButton({ subscriptionInfo = false; premium() }) { Text(tr("دیدن امکانات پریمیوم", "Explore Premium")) } },
        dismissButton = { PressTextButton({ subscriptionInfo = false }) { Text(tr("بعداً", "Later")) } }
    )
    if(LocalPageActive.current && lesson != null) {
        lines.take(access.limit("lyrics")).firstOrNull { it.s("id") == selectedLineId }?.let { line ->
            key(songId, selectedLineId) { LineLearningSheet(model, lesson, line, access, onUnlock = { subscriptionInfo = true }, onWord = {
                selectedLineId = null; selectedWord = it
            }) { selectedLineId = null } }
        }
    }
    if(LocalPageActive.current && lesson != null) {
        lines.take(access.limit("lyrics")).firstOrNull { it.s("id") == shareLineId }?.let { line ->
            key(songId, shareLineId) { LyricShareDialog(model, lesson, song, line) { shareLineId = null } }
        }
    }
    if(LocalPageActive.current && lesson != null && showGapGame && !access.locked) key(songId) {
        LyricGapGameSheet(model, lesson) { showGapGame = false }
    }
    if(LocalPageActive.current && lesson != null && showEchoGame && !access.locked) key(songId) {
        LyricEchoSheet(model, lesson) { showEchoGame = false }
    }
    if(LocalPageActive.current && lesson != null && showHighlights) highlights?.let { picks ->
        key(songId) { SongHighlightsSheet(model, lesson, picks, access, onUnlock = { showHighlights = false; subscriptionInfo = true },
            onWord = { showHighlights = false; selectedWord = it }) { showHighlights = false } }
    }
    if(LocalPageActive.current) selectedWord?.let { word ->
        SongWordLearningSheet(model, lesson, word, access, onUnlock = { selectedWord = null; subscriptionInfo = true },
            onOpen = { selectedWord = it }, onDismiss = { selectedWord = null }) {
            if(word.s("lexemeId").isNotEmpty()) ShareableSaveAction(model, lesson, word, "vocabulary", word.s("lexemeId"), !access.locked)
        }
    }
}
@Composable internal fun LockedLessonItem(onUnlock: () -> Unit, content: @Composable () -> Unit) {
    val hasNativeBlur = android.os.Build.VERSION.SDK_INT >= 31
    Box {
        Box(Modifier.clearAndSetSemantics { }.then(if(hasNativeBlur) Modifier.blur(8.dp) else Modifier)) { content() }
        Box(Modifier.matchParentSize().background(Color.White.copy(alpha = if(hasNativeBlur) .38f else .94f)).clickable(onClick = onUnlock), contentAlignment = Alignment.Center) {
            Text(tr("ادامه با اشتراک", "Unlock with Premium"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable fun SaveAction(model: AppModel, type: String, id: String, share: (() -> Unit)? = null) {
    val bookmarks by model.bookmarks.collectAsStateWithLifecycle()
    val lesson by model.lesson.collectAsStateWithLifecycle()
    val reviews by model.reviews.collectAsStateWithLifecycle()
    val songId = lesson?.s("songId").orEmpty()
    val saved = bookmarks.any { it.songId == lesson?.s("songId") && it.itemType == type && it.itemId == id }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically) {
        if(share != null) RoundCardButton(share) {
            AppIcon(UiIcons.Share, tr("اشتراک‌گذاری کارت", "Share card"), Modifier.size(20.dp))
        }
        // A word card has two marks, apart: the bookmark saves it to the library, the box puts it into Leitner.
        if(type == "vocabulary" && songId.isNotEmpty()) LeitnerButton(reviews.any { it.songId == songId && it.lexemeId == id }) {
            model.toggleLeitner(songId, id)
        }
        ItemBookmarkButton(saved, { model.toggleBookmark(type, id) })
    }
}
private val PlayerCoverSize = 52.dp
private val PlayerCoverRadius = 12.dp
private val PlayerCoverShape = RoundedCornerShape(PlayerCoverRadius)

@Composable private fun PlayerPanel(model: AppModel, data: JsonObject, coverPath: String?, coverUrl: String, likes: ContentLikeState) {
    val playing by model.playing.collectAsStateWithLifecycle()
    val position by model.position.collectAsStateWithLifecycle()
    val duration by model.duration.collectAsStateWithLifecycle()
    val repeat by model.repeat.collectAsStateWithLifecycle()
    val muted by model.muted.collectAsStateWithLifecycle()
    var dragging by remember(data.s("songId")) { mutableStateOf<Float?>(null) }
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface, contentColor = colors.onSurface) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Small rounded song cover beside the title and artist (same card height as before). The song's own
            // title is always left-aligned (LTR), so the row is LTR too and the cover sits right next to it.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SongArtwork(data.s("songId"), data.s("title"), coverPath,
                        Modifier.size(PlayerCoverSize).clip(PlayerCoverShape).background(colors.surfaceContainerHigh), coverUrl = coverUrl,
                        cornerRadius = PlayerCoverRadius)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Foreign(data.s("title"), large = true)
                        Text(data.s("artist"), style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
                    }
                    // Like after downloading too: same likes as the download page; fits the cover height.
                    PlaybackLikeButton(likes)
                }
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column {
                    // The app's seek bar: the blue capsule track with a round thumb.
                    WaveSeekBar(value = dragging ?: position.toFloat(), duration = duration.toFloat(), playing = playing, ink = colors.primary, capsule = true,
                        interpolate = dragging == null, onValueChange = { dragging = it }, onValueChangeFinished = { dragging?.let { model.seek(it.toLong()) }; dragging = null })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(clock(dragging?.toLong() ?: position), fontSize = 11.sp, color = colors.onSurfaceVariant)
                        Text(clock(duration), fontSize = 11.sp, color = colors.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        PressIconButton(model::toggleRepeat, Modifier.size(48.dp).background(if(repeat) colors.surfaceContainerHigh else Color.Transparent, CircleShape)) {
                            AppIcon(UiIcons.Repeat, tr("تکرار", "Repeat"), Modifier.size(18.dp), tint = colors.onSurface)
                        }
                        PressIconButton({ model.seek(position - 10000) }, Modifier.size(48.dp)) {
                            AppIcon(UiIcons.Replay10, tr("۱۰ ثانیه عقب", "Back 10 seconds"), Modifier.size(18.dp), tint = colors.onSurface)
                        }
                        PressIconButton(model::togglePlay, Modifier.size(48.dp).background(colors.surfaceContainerHigh, CircleShape)) {
                            AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, tr("پخش یا مکث", "Play or pause"), Modifier.size(24.dp), tint = colors.onSurface)
                        }
                        PressIconButton({ model.seek(position + 10000) }, Modifier.size(48.dp)) {
                            AppIcon(UiIcons.Forward10, tr("۱۰ ثانیه جلو", "Forward 10 seconds"), Modifier.size(18.dp), tint = colors.onSurface)
                        }
                        PressIconButton(model::toggleMute, Modifier.size(48.dp)) {
                            AppIcon(if(muted) UiIcons.Mute else UiIcons.Volume, tr("بی‌صدا", "Mute"), Modifier.size(18.dp), tint = colors.onSurface)
                        }
                    }
                }
            }
        }
    }
}

/** Same side margin as the section switch above the mini player and the lesson tabs under it. */
private val CompactPlayerMargin = 20.dp

/** Pinned compact controls appear as the full controller scrolls out of view. */
@Composable private fun CompactSongController(model: AppModel, data: JsonObject, expand: () -> Unit) {
    val playing by model.playing.collectAsStateWithLifecycle()
    val position by model.position.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxWidth().padding(horizontal = CompactPlayerMargin, vertical = 4.dp), shape = InsetControlShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onSurface) {
        Box {
            // The mini player keeps the expanded player's reading order: the title and time on the left, the buttons on
            // the right — in Persian too, where the row would otherwise mirror them (the song's own text is LTR).
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable(onClick = expand).padding(horizontal = 8.dp)) {
                        Text(data.s("title"), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                        Text(clock(position), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                    PressIconButton({ model.seek(position - 10000) }) {
                        AppIcon(UiIcons.Replay10, tr("۱۰ ثانیه عقب", "Back 10 seconds"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
                    }
                    PressIconButton(model::togglePlay) {
                        AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, tr("پخش یا مکث", "Play or pause"), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

/** The sentences tab's filter: «همه» and each kind present, in the desktop's order, with its count. */
@Composable private fun SentenceKindChips(kinds: List<Pair<String, Int>>, total: Int, selected: String, onSelect: (String) -> Unit) {
    val fa = LearningLanguage.persian
    val digits: (Int) -> String = { n -> if(fa) n.toString().map { "۰۱۲۳۴۵۶۷۸۹"[it - '0'] }.joinToString("") else n.toString() }
    val tint = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ColorChip(PillOption(tr("همه", "All")), tint, selected.isEmpty(), { onSelect("") }, count = digits(total))
        kinds.forEach { (kind, count) ->
            ColorChip(PillOption(LessonKinds.sentenceLabel(kind, fa)), tint, selected == kind, { onSelect(kind) }, count = digits(count))
        }
    }
}
