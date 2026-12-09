package com.hydro.reedance.ui

import android.app.Activity
import android.media.MediaPlayer
import android.media.PlaybackParams
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.LearningLanguage
import com.hydro.reedance.data.obj
import com.hydro.reedance.data.s
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

@Composable internal fun SongStoryScreen(model: AppModel, songId: String, back: () -> Unit) {
    val lesson by produceState(model.cachedLesson(songId), model, songId) {
        try { value = model.lessonForReview(songId) }
        catch(cancelled: CancellationException) { throw cancelled }
        catch(_: Exception) { value = null }
    }
    val story = remember(lesson, songId) { lessonStory(lesson, songId) }
    if(story == null) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            PressIconButton(back) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
            Text(tr("داستان در دسترس نیست.", "Story unavailable."))
        }
        return
    }
    val source = lesson ?: return
    val hasAudio = source.obj("media").obj("storyAudio").s("path").isNotBlank()
    key(songId, story, source) {
        StoryReader(story, hasAudio, { model.storyAudio(source) }, model::pause, back)
    }
}

@Composable private fun StoryReader(story: LessonStory, hasAudio: Boolean, audioFile: suspend () -> File?,
    pauseSong: () -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    // Text size and paper colour persist across stories and restarts; everything else starts fresh.
    val readerPrefs = remember(context) { StoryReaderPrefs(context) }
    var paperIndex by rememberSaveable { mutableIntStateOf(readerPrefs.paperIndex) }
    var meaningMode by rememberSaveable { mutableIntStateOf(0) }
    val fa = LearningLanguage.persian
    val hasMeaning = story.pages.flatten().any { it.meaning(fa).isNotBlank() || it.words.isNotEmpty() }
    var fontIndex by rememberSaveable { mutableIntStateOf(readerPrefs.fontIndex) }
    LaunchedEffect(fontIndex, paperIndex) { readerPrefs.save(fontIndex, paperIndex) }
    var speedIndex by rememberSaveable { mutableIntStateOf(1) }
    val speeds = listOf(.75f, 1f, 1.25f, 1.5f)
    val speed by rememberUpdatedState(speeds[speedIndex])
    val papers = listOf(Color.White, Color(0xFFF3E6C8), Color(0xFF18191C))
    val ink = if(paperIndex == 2) Color.White else Color(0xFF252322)
    val nextPaper = (paperIndex + 1) % papers.size
    val paperNames = listOf(tr("سفید", "White"), tr("کاهی", "Sepia"), tr("خاکستری تیره", "Dark gray"))
    val lines = remember(story) { story.pages.flatten() }
    val synced = hasAudio && lines.isNotEmpty() && lines.all { it.startMs != null && it.endMs != null }
    var pageStarts by remember(story) { mutableStateOf(listOf(0)) }
    var readingAnchor by rememberSaveable { mutableIntStateOf(0) }
    val pager = rememberPagerState { pageStarts.size }
    fun applyPagination(starts: List<Int>) {
        if(pageStarts == starts) return
        val target = storyPageForLine(starts, readingAnchor).coerceAtLeast(0)
        pageStarts = starts
        pager.requestScrollToPage(target)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { settled ->
            if(!pager.isScrollInProgress && storyPageForLine(pageStarts, readingAnchor) != settled) {
                pageStarts.getOrNull(settled)?.let { readingAnchor = it }
            }
        }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    SideEffect {
        // The paper draws edge-to-edge; only the content is inset below.
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = paperIndex != 2
                isAppearanceLightNavigationBars = paperIndex != 2
            }
        }
    }
    val page = pager.settledPage.coerceIn(0, pageStarts.lastIndex)
    var request by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var position by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var pendingSeek by remember { mutableStateOf<Int?>(null) }
    var seeking by remember { mutableStateOf(false) }
    var resumeAfterSeek by remember { mutableStateOf(false) }
    fun pause() {
        resumeAfterSeek = false
        pendingSeek = null
        val current = player
        if(current == null) request = false else if(playing) {
            current.pause()
            if(!seeking) position = current.currentPosition
        }
        playing = false
    }
    fun play(current: MediaPlayer) {
        try {
            pauseSong()
            current.playbackParams = PlaybackParams().allowDefaults().setSpeed(speed)
            current.start()
            playing = true
        } catch(_: RuntimeException) {
            failed = true
            request = false
            playing = false
        }
    }
    fun seek(current: MediaPlayer, target: Int) {
        position = target
        if(seeking) { pendingSeek = target; return }
        seeking = true
        current.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST)
    }
    fun playLine(target: Int) {
        failed = false
        resumeAfterSeek = true
        position = target
        val current = player
        if(current == null) {
            pendingSeek = target
            request = true
        } else seek(current, target)
    }
    val active = if(synced) activeStoryLine(lines, position) else -1
    LaunchedEffect(pager, synced, reduced) {
        if(!synced) return@LaunchedEffect
        snapshotFlow { if(playing) activeStoryLine(lines, position) else -1 }.collect { line ->
            if(line < 0 || pager.isScrollInProgress) return@collect
            val target = storyPageForLine(pageStarts, line)
            if(target < 0) return@collect
            readingAnchor = line
            if(target != pager.settledPage) {
                if(reduced) pager.scrollToPage(target) else pager.animateScrollToPage(target)
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { pause() }
    LaunchedEffect(player, playing) {
        val current = player ?: return@LaunchedEffect
        while(playing && player === current) {
            if(!seeking) position = current.currentPosition
            delay(if(synced) 50 else 100)
        }
    }
    LaunchedEffect(speedIndex) { if(playing) player?.let(::play) }
    LaunchedEffect(request) {
        if(!request) return@LaunchedEffect
        var audio: MediaPlayer? = null
        try {
            val file = checkNotNull(audioFile())
            val prepared = MediaPlayer().also { audio = it }
            prepared.setDataSource(file.absolutePath)
            val ready = CompletableDeferred<Boolean>()
            prepared.setOnPreparedListener { ready.complete(true) }
            prepared.setOnErrorListener { _, _, _ ->
                ready.complete(false)
                failed = true
                request = false
                true
            }
            prepared.prepareAsync()
            check(withTimeoutOrNull(8_000) { ready.await() } == true)
            duration = prepared.duration.coerceAtLeast(0)
            prepared.setOnCompletionListener {
                position = duration
                playing = false
            }
            prepared.setOnSeekCompleteListener { current ->
                seeking = false
                val next = pendingSeek
                pendingSeek = null
                if(next != null) seek(current, next)
                else {
                    position = current.currentPosition
                    if(resumeAfterSeek && !playing) play(current)
                    resumeAfterSeek = false
                }
            }
            player = prepared
            val target = pendingSeek
            pendingSeek = null
            if(target != null) seek(prepared, target) else play(prepared)
            awaitCancellation()
        } catch(cancelled: CancellationException) {
            throw cancelled
        } catch(_: Exception) {
            failed = true
            request = false
        } finally {
            player = null
            playing = false
            position = 0
            duration = 0
            dragging = null
            pendingSeek = null
            seeking = false
            resumeAfterSeek = false
            audio?.release()
        }
    }

    Surface(color = papers[paperIndex], contentColor = ink, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                Text(story.title, Modifier.padding(horizontal = 52.dp), fontFamily = FontFamily.Serif,
                    style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                PressIconButton(back, Modifier.align(Alignment.CenterStart)) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
            }
            StoryViewport(lines, meaningMode, fontIndex, fa, ink, ::applyPagination,
                Modifier.fillMaxWidth().weight(1f).background(papers[paperIndex])) {
                HorizontalPager(pager, modifier = Modifier.fillMaxSize()) { index ->
                    val paper = papers[paperIndex]
                    val pageTurn = Modifier.drawWithContent {
                        drawContent()
                        val offset = pager.currentPage - index + pager.currentPageOffsetFraction
                        val strength = kotlin.math.sin(kotlin.math.abs(offset).coerceIn(0f, 1f) * Math.PI).toFloat()
                        if(!reduced && strength > .001f && size.width > 0f) {
                            val rightEdge = if(rtl) offset < 0f else offset > 0f
                            val width = minOf(42.dp.toPx(), size.width)
                            val edge = if(rightEdge) size.width else 0f
                            val inner = if(rightEdge) edge - width else width
                            drawRect(
                                brush = Brush.linearGradient(
                                    listOf(Color.Black.copy(alpha = .19f * strength), Color.Transparent),
                                    start = Offset(edge, 0f), end = Offset(inner, 0f)
                                ),
                                topLeft = Offset(minOf(edge, inner), 0f),
                                size = androidx.compose.ui.geometry.Size(width, size.height)
                            )
                        }
                    }
                    Box(Modifier.fillMaxSize().then(pageTurn)) {
                        Surface(color = paper, contentColor = ink, modifier = Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(StoryPagePadding),
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(StoryLineSpacing)) {
                                    StoryPageText(lines.subList(pageStarts[index], pageStarts.getOrElse(index + 1) { lines.size }),
                                        meaningMode, fontIndex, fa, ink, active - pageStarts[index], reduced,
                                        if(paperIndex == 2) Color(0xFFA8C7FF) else Color(0xFF345C9C),
                                        if(synced) ::playLine else null)
                                }
                            }
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PressTextButton({ scope.launch { pager.animateScrollToPage(page - 1) } }, enabled = page > 0 && !pager.isScrollInProgress) {
                        Text(tr("قبلی", "Previous"), color = ink.copy(alpha = if(page > 0) 1f else .4f))
                    }
                    Text("${page + 1} / ${pageStarts.size}", style = MaterialTheme.typography.labelMedium)
                    PressTextButton({ scope.launch { pager.animateScrollToPage(page + 1) } }, enabled = page < pageStarts.lastIndex && !pager.isScrollInProgress) {
                        Text(tr("بعدی", "Next"), color = ink.copy(alpha = if(page < pageStarts.lastIndex) 1f else .4f))
                    }
                }
                if(hasAudio) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    PressIconButton({
                        when {
                            playing || resumeAfterSeek || (request && player == null) -> pause()
                            seeking -> resumeAfterSeek = true
                            player != null -> player?.let(::play)
                            else -> { failed = false; request = true }
                        }
                    }) {
                        val stop = playing || resumeAfterSeek || (request && player == null)
                        if(request && player == null) CircularProgressIndicator(Modifier.size(20.dp), color = ink, strokeWidth = 2.dp)
                        else AppIcon(if(stop) UiIcons.PauseFilled else UiIcons.PlayFilled,
                            if(stop) tr("مکث روایت", "Pause narration") else tr("پخش روایت", "Play narration"), tint = ink)
                    }
                    Box(Modifier.weight(1f)) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            WaveSeekBar(
                                value = dragging ?: position.toFloat(), duration = duration.toFloat(), playing = playing,
                                onValueChange = { dragging = it },
                                onValueChangeFinished = {
                                    dragging?.toInt()?.coerceIn(0, duration)?.let { target ->
                                        player?.let { seek(it, target) }
                                    }
                                    dragging = null
                                },
                                ink = ink, enabled = duration > 0 && player != null
                            )
                        }
                    }
                    PressTextButton({ speedIndex = (speedIndex + 1) % speeds.size }) { Text("${speeds[speedIndex]}×", color = ink) }
                }
                if(failed) AlertDialog(
                    onDismissRequest = { failed = false },
                    title = { Text(tr("صدا در دسترس نیست", "Narration unavailable")) },
                    text = { Text(tr("فایل صوتی داستان قابل پخش نیست.", "The packaged story audio could not be played.")) },
                    confirmButton = { PressTextButton({ failed = false }) { Text(tr("باشه", "OK")) } }
                )
                val smaller = tr("کوچک کردن نوشته", "Decrease text size")
                val larger = tr("بزرگ کردن نوشته", "Increase text size")
                val changePaper = tr("رنگ بعدی کاغذ", "Next paper color")
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReaderCircle("−", smaller, ink, papers[paperIndex], fontIndex > 0) { fontIndex-- }
                        ReaderCircle("+", larger, ink, papers[paperIndex], fontIndex < 2) { fontIndex++ }
                        Spacer(Modifier.weight(1f))
                        if(hasMeaning) {
                            val labels = listOf(tr("متن اصلی", "Original"), tr("ترجمهٔ خطی", "Line by line"), tr("کلمه‌به‌کلمه", "Word by word"))
                            val icons = listOf(UiIcons.Original, UiIcons.Lines, UiIcons.WordMode)
                            val meaningLabel = tr("حالت معنی", "Translation mode")
                            ReaderCircle(null, "$meaningLabel: ${labels[meaningMode]}", ink, papers[paperIndex], icon = icons[meaningMode]) {
                                meaningMode = (meaningMode + 1) % labels.size
                            }
                        }
                        ReaderCircle(null, "$changePaper: ${paperNames[nextPaper]}", ink, papers[nextPaper]) { paperIndex = nextPaper }
                    }
                }
            }
        }
    }
}

private val StoryPagePadding = 24.dp
private val StoryLineSpacing = 12.dp

internal fun storyPageStarts(heights: List<Int>, availableHeight: Int, spacing: Int): List<Int> = buildList {
    add(0)
    var used = 0
    heights.forEachIndexed { index, height ->
        if(index > last() && used + spacing + height > availableHeight) {
            add(index)
            used = 0
        }
        used += if(index == last()) height else spacing + height
    }
}

@Composable private fun StoryViewport(lines: List<StoryLine>, mode: Int, font: Int, fa: Boolean,
    ink: Color, onPages: (List<Int>) -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    SubcomposeLayout(modifier) { constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val padding = StoryPagePadding.roundToPx() * 2
        val readingWidth = (minOf(width, 620.dp.roundToPx()) - padding).coerceAtLeast(0)
        // Measure the same content used in the reader, without placing a duplicate on screen.
        val probes = subcompose("measure") {
            lines.forEach { line -> Box { StoryPageText(listOf(line), mode, font, fa, ink) } }
        }
        val heights = probes.map { it.measure(Constraints.fixedWidth(readingWidth)).height }
        val starts = storyPageStarts(heights, (height - padding).coerceAtLeast(1), StoryLineSpacing.roundToPx())
        val reader = subcompose("reader") {
            SideEffect { onPages(starts) }
            content()
        }.single().measure(Constraints.fixed(width, height))
        layout(width, height) { reader.placeRelative(0, 0) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun StoryPageText(lines: List<StoryLine>, mode: Int, size: Int, fa: Boolean, ink: Color,
    activeIndex: Int = -1, reduced: Boolean = true, accent: Color = Color.Transparent, onPlayLine: ((Int) -> Unit)? = null) {
    val font = listOf(17, 21, 26)[size].sp
    val lineHeight = listOf(26, 32, 39)[size].sp
    val glossSize = listOf(13, 15, 18)[size].sp
    val playLabel = tr("پخش از این سطر", "Play from this line")
    val songWordLabel = tr("واژهٔ آهنگ", "Song word")
    lines.forEachIndexed { index, line ->
        val target = accent.copy(alpha = if(index == activeIndex) .18f else 0f)
        val highlight = if(reduced) target else animateColorAsState(target, tween(180), label = "Narration line").value
        val start = line.startMs
        val interaction = if(start != null && onPlayLine != null) Modifier.clickable(
            role = Role.Button, onClickLabel = playLabel) { onPlayLine(start) } else Modifier
        Column(Modifier.fillMaxWidth().background(highlight, RoundedCornerShape(8.dp)).then(interaction), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if(mode == 2 && line.words.isNotEmpty()) {
                // The supported story source languages are left-to-right, even in the Persian UI.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        line.words.forEach { word ->
                            // Studio 1.0.30: a word borrowed from the song is bold; its meaning below is not.
                            Column(if(word.fromSong) Modifier.semantics { stateDescription = songWordLabel } else Modifier,
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(word.text, fontFamily = FontFamily.Serif, fontSize = font, textAlign = TextAlign.Center,
                                    fontWeight = if(word.fromSong) FontWeight.Bold else null)
                                if(word.meaning(fa).isNotBlank()) Text(word.meaning(fa), fontSize = glossSize,
                                    color = ink.copy(alpha = .77f), textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            } else {
                // Song words bold inside the full line (same walk as the studio). Measured by StoryViewport through this
                // same composable, so pagination accounts for the wider bold glyphs.
                val styled = remember(line) {
                    buildAnnotatedString {
                        append(line.text)
                        storyBoldRanges(line).forEach { addStyle(SpanStyle(fontWeight = FontWeight.Bold), it.first, it.last + 1) }
                    }
                }
                Text(styled, fontFamily = FontFamily.Serif, fontSize = font, lineHeight = lineHeight, textAlign = TextAlign.Center)
                if(mode == 1 && line.meaning(fa).isNotBlank()) Text(line.meaning(fa), fontSize = glossSize,
                    color = ink.copy(alpha = .77f), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable private fun ReaderCircle(symbol: String?, label: String, ink: Color, fill: Color,
    enabled: Boolean = true, icon: Int? = null, onClick: () -> Unit) {
    PressIconButton(onClick, enabled = enabled) {
        Surface(Modifier.size(38.dp), shape = CircleShape, color = fill,
            border = androidx.compose.foundation.BorderStroke(1.dp, ink.copy(alpha = if(enabled) .65f else .25f))) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.semantics { contentDescription = label }) {
                if(icon != null) AppIcon(icon, null, Modifier.size(20.dp), tint = ink)
                if(symbol != null) Text(symbol, color = ink.copy(alpha = if(enabled) 1f else .35f), fontSize = 22.sp,
                    modifier = Modifier.clearAndSetSemantics {})
            }
        }
    }
}
