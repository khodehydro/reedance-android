package com.hydro.reedance.ui

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.random.Random

/** «املانویس» — spelling with the songs' key words, written by hand on a whiteboard (see SpellingPractice.kt). */
internal const val SpellingRoute = "spelling"

private val SpellingRight = Color(0xFF12A150)
private val SpellingRevealed = Color(0xFFE8590C)
private val SpellingWrong = Color(0xFFE5484D)

/** Per-word results (weak words come back first) and the learner's own handwritten letters. */
private class SpellingPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("spelling_progress", Context.MODE_PRIVATE)
    private val ink = context.applicationContext.getSharedPreferences("spelling_handwriting", Context.MODE_PRIVATE)
    private val options = context.applicationContext.getSharedPreferences("spelling_settings", Context.MODE_PRIVATE)

    /** «آسان» (default: some letters missing) or «سخت» (only the first letter shown), for every SpellPad. */
    var hard: Boolean
        get() = options.getBoolean("hard", false)
        set(value) { options.edit().putBoolean("hard", value).apply() }

    /** Personal templates per letter, newest last (see [LetterRecognizer.rank]). */
    fun handwriting(): Map<Char, List<List<LetterRecognizer.Point>>> = ink.all.mapNotNull { (key, value) ->
        val letter = key.singleOrNull() ?: return@mapNotNull null
        letter to (value as? String).orEmpty().split('|').mapNotNull { LetterRecognizer.decodeCloud(it) }
    }.toMap()

    /** Keeps the last [MAX_PERSONAL] samples of a letter. */
    fun learn(letter: Char, cloud: List<LetterRecognizer.Point>): Map<Char, List<List<LetterRecognizer.Point>>> {
        val key = letter.lowercaseChar().toString()
        val samples = (ink.getString(key, null)?.split('|').orEmpty().filter { it.isNotBlank() } + LetterRecognizer.encodeCloud(cloud))
            .takeLast(MAX_PERSONAL)
        ink.edit().putString(key, samples.joinToString("|")).apply()
        return handwriting()
    }

    fun stats(language: String): Map<String, SpellingStats> = prefs.all.mapNotNull { (key, value) ->
        if(key.startsWith("$language|")) key.removePrefix("$language|") to SpellingStats.decode(value as? String) else null
    }.toMap()

    fun record(language: String, word: SpellingWord, clean: Boolean) {
        val key = "$language|${word.key}"
        val next = SpellingStats.decode(prefs.getString(key, null)).after(clean, System.currentTimeMillis())
        prefs.edit().putString(key, next.encode()).apply()
    }
}

private const val MAX_PERSONAL = 6

/** A word of the round; its blanks follow the mode (easy: by [level] and [seed]; hard: all but the first letter). */
private class SpellingCard(val word: SpellingWord, val seed: Int, val level: Int) {
    fun blanks(hard: Boolean): List<Int> = spellingBlanks(word.word, seed, level, hard)
}

@Composable internal fun SpellingScreen(model: AppModel, explore: () -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val installed by model.installedIds.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val active = LocalPageActive.current
    val context = LocalContext.current
    val prefs = remember(context) { SpellingPrefs(context) }
    val language = settings.targetLanguage
    var round by remember(language) { mutableIntStateOf(0) }
    var cards by remember(language, installed, subscribed, round) { mutableStateOf<List<SpellingCard>?>(null) }
    var failed by remember(language, installed, subscribed, round) { mutableStateOf(false) }
    LaunchedEffect(active, language, installed, subscribed, round) {
        if(active && cards == null && !failed) {
            try {
                val words = model.spellingWords(language)
                val stats = prefs.stats(language)
                withContext(Dispatchers.Default) { LetterRecognizer.warmUp() }
                cards = pickSpellingRound(words, stats).map { word ->
                    SpellingCard(word, Random.nextInt(), stats[word.key]?.level ?: 0)
                }
            } catch(cancelled: CancellationException) { throw cancelled }
            catch(_: Exception) { failed = true }
        }
    }
    val current = cards
    when {
        failed || current?.isEmpty() == true -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Heading(studySectionTitle(SpellingRoute), if(failed) tr("بارگیری واژه‌ها ممکن نبود.", "Could not load the words.") else
                tr("واژه‌های مهمِ آهنگ‌ها اینجا تمرین می‌شوند: معنی فارسی و واژه با چند حرف جاافتاده را می‌بینی و حرف‌های جاافتاده را با دست روی تخته می‌نویسی. یک آهنگ با واژه‌های مهم (ساختار جدید) به زبان فعلی دانلود کن. فعلاً زبان‌های با الفبای لاتین پشتیبانی می‌شوند.",
                    "Practise the songs’ key words: see the Persian meaning and the word with some letters missing, and write the missing letters by hand on the board. Download a song with key words (new format) in your current language. Latin-alphabet languages are supported for now."))
            if(failed) Action(tr("تلاش دوباره", "Try again")) { round++ }
            else Action(tr("کشف آهنگ‌ها", "Explore songs"), onClick = explore)
        }
        current == null -> if(active) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else -> key(current) {
            SpellingSession(current, prefs, { card, clean -> prefs.record(language, card.word, clean) }) { round++ }
        }
    }
}

/** SpellPad limited to one set of words (a 504 Essential Words lesson): all of them, weakest first. */
@Composable internal fun WordSetSpelling(words: List<SpellingWord>, language: String) {
    val context = LocalContext.current
    val prefs = remember(context) { SpellingPrefs(context) }
    var round by remember(words) { mutableIntStateOf(0) }
    val cards by produceState<List<SpellingCard>?>(null, words, round) {
        value = null
        value = withContext(Dispatchers.Default) {
            val stats = withContext(Dispatchers.IO) { prefs.stats(language) }
            LetterRecognizer.warmUp()
            pickSpellingRound(words, stats, size = words.size).map { word ->
                SpellingCard(word, Random.nextInt(), stats[word.key]?.level ?: 0)
            }
        }
    }
    val current = cards
    if(current == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    else key(current) {
        SpellingSession(current, prefs, { card, clean -> prefs.record(language, card.word, clean) }) { round++ }
    }
}

@Composable private fun SpellingSession(cards: List<SpellingCard>, prefs: SpellingPrefs, record: (SpellingCard, Boolean) -> Unit, nextRound: () -> Unit) {
    var handwriting by remember { mutableStateOf<Map<Char, List<List<LetterRecognizer.Point>>>>(emptyMap()) }
    LaunchedEffect(prefs) { handwriting = withContext(Dispatchers.IO) { prefs.handwriting() } }
    var index by remember { mutableIntStateOf(0) }
    var clean by remember { mutableIntStateOf(0) }
    val missed = remember { mutableStateListOf<SpellingWord>() }
    // Easy / hard, kept for every SpellPad (songs, the books); switching starts the current word over.
    var hard by remember(prefs) { mutableStateOf(prefs.hard) }
    if(index >= cards.size) {
        SpellingSummary(cards.size, clean, missed, nextRound)
        return
    }
    key(index, hard) {
        SpellingWordPlay(cards[index], hard, { hard = it; prefs.hard = it }, index, cards.size, { handwriting },
            { letter, cloud -> handwriting = prefs.learn(letter, cloud) }) { wasClean ->
            record(cards[index], wasClean)
            if(wasClean) clean++ else missed += cards[index].word
            index++
        }
    }
}

private enum class BoardFeedback { IDLE, RIGHT, WRONG }

@Composable private fun SpellingWordPlay(card: SpellingCard, hard: Boolean, setHard: (Boolean) -> Unit, position: Int, total: Int,
    handwriting: () -> Map<Char, List<List<LetterRecognizer.Point>>>, learn: (Char, List<LetterRecognizer.Point>) -> Unit,
    done: (Boolean) -> Unit) {
    val word = card.word.word
    val blanks = remember(card, hard) { card.blanks(hard) }
    val haptics = LocalHapticFeedback.current
    var step by remember { mutableIntStateOf(0) }
    var tries by remember { mutableIntStateOf(0) }
    var wrongTotal by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf(BoardFeedback.IDLE) }
    val revealed = remember { mutableStateListOf<Int>() }
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    val live = remember { mutableStateListOf<Offset>() }
    var drawing by remember { mutableStateOf(false) }
    var inkVersion by remember { mutableIntStateOf(0) }
    // The last rejected letter: the learner may say it was right ("learn my handwriting").
    var rejected by remember { mutableStateOf<List<LetterRecognizer.Point>?>(null) }
    val finished = step >= blanks.size
    val expected = blanks.getOrNull(step)?.let { word[it] }
    // A pause after the pen lifts ends the letter (so two-stroke letters like t, x, k or i fit).
    LaunchedEffect(inkVersion) {
        if(inkVersion == 0 || strokes.isEmpty() || expected == null) return@LaunchedEffect
        delay(650)
        if(drawing) return@LaunchedEffect
        val points = strokes.flatMapIndexed { stroke, list -> list.map { LetterRecognizer.Point(it.x, it.y, stroke) } }
        val personal = handwriting()
        val ranking = withContext(Dispatchers.Default) { LetterRecognizer.rank(points, personal) }
        if(LetterRecognizer.acceptsRanking(ranking, expected)) {
            feedback = BoardFeedback.RIGHT
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            // A near miss (accepted, but not the first guess) is remembered so this hand is read better next time.
            if(ranking.firstOrNull()?.letter != expected.lowercaseChar()) LetterRecognizer.learn(points)?.let { learn(expected, it) }
            delay(260)
            strokes.clear(); tries = 0; hint = false; rejected = null; step++
        } else {
            feedback = BoardFeedback.WRONG
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            tries++; wrongTotal++
            rejected = points
            delay(520)
            strokes.clear()
            if(tries >= 2) hint = true
        }
        feedback = BoardFeedback.IDLE
    }
    LaunchedEffect(finished) {
        if(finished) {
            delay(1_400)
            done(spellingClean(blanks.size, wrongTotal, revealed.size))
        }
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp + LocalOverlayBottomInset.current),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SegmentedControl(listOf(SegmentOption(tr("آسان", "Easy"), color = UiTint.Green), SegmentOption(tr("سخت", "Hard"), color = UiTint.Red)), if(hard) 1 else 0,
                { setHard(it == 1) }, Modifier.width(150.dp), height = 34.dp)
            Box(Modifier.weight(1f)) { SpellingProgress(position, total) }
        }
        Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface, contentColor = colors.onSurface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                // The Persian meaning, never the whole word: only some letters are shown.
                val meaning = card.word.translationFa.ifBlank { card.word.translationEn }
                PersianText(meaning, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, textAlign = TextAlign.Center))
                SpellingSlots(word, blanks, step, revealed, feedback == BoardFeedback.WRONG)
                Text(when {
                    finished -> if(spellingClean(blanks.size, wrongTotal, revealed.size)) tr("آفرین! درست نوشتی.", "Well done!") else tr("این واژه دوباره می‌آید.", "This word will come back.")
                    feedback == BoardFeedback.WRONG -> tr("درست نبود یا تشخیص داده نشد؛ دوباره بنویس.", "Not right or not recognised — write it again.")
                    hint -> tr("راهنما روی تخته است؛ رویش بنویس.", "Trace the guide on the board.")
                    hard -> tr("حرف بعدی واژه را روی تخته بنویس؛ فقط حرف اول پیداست.", "Write the next letter on the board — only the first one is shown.")
                    else -> tr("حرف جاافتادهٔ مشخص‌شده را روی تخته بنویس.", "Write the highlighted missing letter on the board.")
                }, style = MaterialTheme.typography.bodySmall, color = if(feedback == BoardFeedback.WRONG) SpellingWrong else colors.onSurfaceVariant,
                    textAlign = TextAlign.Center)
                if(card.word.songTitle.isNotBlank()) Text(tr("از آهنگ «${card.word.songTitle}»", "From “${card.word.songTitle}”"),
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Whiteboard(strokes, live, feedback, ghost = if(hint && !finished) expected else null, enabled = !finished && feedback == BoardFeedback.IDLE,
                onDown = { drawing = true; rejected = null }, onUp = { drawing = false; inkVersion++ }, modifier = Modifier.fillMaxSize())
            // My handwriting was right: accept the letter and learn this way of writing it.
            val taught = rejected
            if(taught != null && expected != null && feedback == BoardFeedback.IDLE) Surface(onClick = {
                LetterRecognizer.learn(taught)?.let { learn(expected, it) }
                rejected = null; strokes.clear(); tries = 0; hint = false; step++
            }, modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp), shape = CircleShape,
                color = colors.primary.copy(alpha = .12f), contentColor = colors.primary) {
                Text(tr("درست نوشتم؛ دست‌خطم را یاد بگیر", "I wrote it right — learn my handwriting"),
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BoardTool(UiIcons.Eraser, tr("پاک کن", "Clear"), Modifier.weight(1f), enabled = strokes.isNotEmpty() && !finished) {
                strokes.clear(); live.clear()
            }
            BoardTool(UiIcons.Bulb, tr("راهنما", "Hint"), Modifier.weight(1f), enabled = !hint && !finished) { hint = true }
            BoardTool(UiIcons.Skip, tr("نشانم بده", "Show me"), Modifier.weight(1f), enabled = !finished && feedback == BoardFeedback.IDLE) {
                blanks.getOrNull(step)?.let { revealed += it }
                strokes.clear(); live.clear(); tries = 0; hint = false; rejected = null; step++
            }
        }
    }
}

@Composable private fun SpellingProgress(position: Int, total: Int) {
    val colors = MaterialTheme.colorScheme
    val fraction by animateFloatAsState((position + 1f) / total.coerceAtLeast(1), label = "spelling-progress")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(colors.surfaceContainerHigh)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(CircleShape).background(colors.primary))
        }
        Text("${position + 1} / $total", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
}

/** The word, left to right, with blanks; the blank to write now is outlined in the theme colour. */
@Composable private fun SpellingSlots(word: String, blanks: List<Int>, step: Int, revealed: List<Int>, wrong: Boolean) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val gap = if(word.length > 12) 2.dp else 4.dp
            val cell = ((maxWidth - gap * (word.length - 1)) / word.length).coerceIn(10.dp, 40.dp)
            val fontSize = with(density) { (cell * .66f).toSp() }
            Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                word.forEachIndexed { index, char ->
                    if(char == ' ') Spacer(Modifier.width(cell * .5f)) else SpellingCell(index, char, blanks, step, revealed, wrong, cell, fontSize)
                }
            }
        }
    }
}

@Composable private fun SpellingCell(index: Int, char: Char, blanks: List<Int>, step: Int, revealed: List<Int>, wrong: Boolean,
    cell: androidx.compose.ui.unit.Dp, fontSize: androidx.compose.ui.unit.TextUnit) {
    val colors = MaterialTheme.colorScheme
    val blank = blanks.indexOf(index)
    val filled = blank < 0 || blank < step
    val current = blank >= 0 && blank == step
    val ink = when {
        blank < 0 -> colors.onSurface
        index in revealed -> SpellingRevealed
        else -> SpellingRight
    }
    val border = when {
        current && wrong -> SpellingWrong
        current -> colors.primary
        blank >= 0 && !filled -> colors.outlineVariant
        else -> Color.Transparent
    }
    val pop by animateFloatAsState(if(filled) 1f else .4f, spring(dampingRatio = .45f, stiffness = 500f), label = "letter-pop")
    Box(Modifier.width(cell).height(cell * 1.3f).clip(RoundedCornerShape(10.dp))
        .background(if(current) colors.primary.copy(alpha = .10f) else if(blank >= 0 && !filled) colors.surfaceContainerHigh else Color.Transparent)
        .border(if(current) 2.dp else 1.dp, border, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center) {
        if(filled) Text(char.toString(), Modifier.graphicsLayer { scaleX = pop; scaleY = pop }, fontSize = fontSize,
            fontWeight = if(blank >= 0) FontWeight.Bold else FontWeight.Normal, color = ink,
            style = MaterialTheme.typography.titleLarge.target(), maxLines = 1)
    }
}

/**
 * Handwriting board: guide lines (top, x-height, baseline) for letter size, ink that turns green or red on the
 * answer, and an optional faint guide letter to trace. Only one letter is written at a time.
 */
@Composable private fun Whiteboard(strokes: SnapshotStateList<List<Offset>>, live: SnapshotStateList<Offset>, feedback: BoardFeedback,
    ghost: Char?, enabled: Boolean, onDown: () -> Unit, onUp: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val board = if(dark) Color(0xFF1C1C1E) else Color.White
    val ink = when(feedback) {
        BoardFeedback.RIGHT -> SpellingRight
        BoardFeedback.WRONG -> SpellingWrong
        BoardFeedback.IDLE -> if(dark) Color.White else Color(0xFF111111)
    }
    val guide = colors.outlineVariant
    val baseline = colors.primary.copy(alpha = .45f)
    val ghostColor = colors.primary.copy(alpha = .16f)
    val measurer = rememberTextMeasurer()
    val enabledState = rememberUpdatedState(enabled)
    val downState = rememberUpdatedState(onDown)
    val upState = rememberUpdatedState(onUp)
    Surface(modifier, shape = LargePanelShape, color = board, shadowElevation = 1.dp) {
        Canvas(Modifier.fillMaxSize().clipToBounds().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if(!enabledState.value) return@awaitEachGesture
                down.consume()
                downState.value()
                live.clear(); live.add(down.position)
                while(true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if(!change.pressed) { change.consume(); break }
                    live.add(change.position)
                    change.consume()
                }
                strokes.add(live.toList()); live.clear()
                upState.value()
            }
        }) {
            val top = size.height * .2f
            val middle = size.height * .46f
            val bottom = size.height * .74f
            val dash = PathEffect.dashPathEffect(floatArrayOf(14.dp.toPx(), 10.dp.toPx()))
            val inset = 18.dp.toPx()
            drawLine(guide, Offset(inset, top), Offset(size.width - inset, top), 1.dp.toPx())
            drawLine(guide, Offset(inset, middle), Offset(size.width - inset, middle), 1.dp.toPx(), pathEffect = dash)
            drawLine(baseline, Offset(inset, bottom), Offset(size.width - inset, bottom), 2.dp.toPx())
            if(ghost != null) {
                val layout = measurer.measure(ghost.toString(), TextStyle(fontSize = ((bottom - top) / .74f).toSp(), fontWeight = FontWeight.Normal))
                drawText(layout, ghostColor, Offset((size.width - layout.size.width) / 2f, bottom - layout.firstBaseline))
            }
            val width = 7.dp.toPx()
            fun drawInk(points: List<Offset>) {
                if(points.size == 1) { drawCircle(ink, width / 2f, points[0]); return }
                val path = Path().apply {
                    moveTo(points[0].x, points[0].y)
                    for(i in 1 until points.size) lineTo(points[i].x, points[i].y)
                }
                drawPath(path, ink, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            strokes.forEach { drawInk(it) }
            if(live.isNotEmpty()) drawInk(live.toList())
        }
    }
}

@Composable private fun BoardTool(icon: Int, label: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, modifier = modifier.heightIn(min = 48.dp), enabled = enabled, shape = CircleShape,
        color = colors.surfaceContainerHigh, contentColor = colors.onSurface.copy(alpha = if(enabled) 1f else .38f)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            AppIcon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable private fun SpellingSummary(total: Int, clean: Int, missed: List<SpellingWord>, nextRound: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 24.dp + LocalOverlayBottomInset.current),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Heading(tr("دور تمام شد", "Round complete"), tr("$clean از $total واژه را درست نوشتی.", "You spelled $clean of $total words correctly."))
        if(missed.isNotEmpty()) Panel {
            Text(tr("برای تمرین دوباره", "To practise again"), style = MaterialTheme.typography.titleSmall)
            missed.forEach { word ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(word.word, style = MaterialTheme.typography.titleMedium.target(), fontWeight = FontWeight.Bold)
                    PersianText(word.translationFa.ifBlank { word.translationEn }, Modifier.padding(start = 12.dp),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, fillWidth = false)
                }
            }
        }
        Action(tr("دور بعد", "Next round"), onClick = nextRound)
    }
}
