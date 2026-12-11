package com.hydro.reedance.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.hydro.reedance.R
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.domain.BladePoint
import com.hydro.reedance.domain.BoatWord
import com.hydro.reedance.domain.FloatKind
import com.hydro.reedance.domain.FruitKind
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.SliceBomb
import com.hydro.reedance.domain.SliceEnd
import com.hydro.reedance.domain.SliceFruit
import com.hydro.reedance.domain.SliceGame
import com.hydro.reedance.domain.SliceHalf
import com.hydro.reedance.domain.SlicePhase
import com.hydro.reedance.domain.SliceWorldWidth
import com.hydro.reedance.domain.boatWordsFrom
import com.hydro.reedance.domain.targetLanguageOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * «شکار حروف»: the fruit-slicing game from khodehydro/Drop (fruit-sword-game-development, "Slice Club"), on its dark
 * wooden board. Swipe to cut the fruits; with words from the downloaded songs, cut the letters of the word whose
 * Persian meaning is on top, in order. Physics are in [SliceGame]; the best score is kept on the device.
 */
private class SliceRecords(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("slice_game", Context.MODE_PRIVATE)
    var best: Int = prefs.getInt("best", 0)
        private set

    /** Merges a finished run; returns true for a new record. */
    fun finish(score: Int): Boolean {
        val record = score > best && score > 0
        best = max(best, score)
        prefs.edit().putInt("best", best).apply()
        return record
    }
}

// The original's palette: cream text, gold accents on dark wood.
private val SliceCream = Color(0xFFF2EAD8)
private val SliceGold = Color(0xFFEDA847)
private val SliceGoldSoft = Color(0xFFF4C36D)
private val SliceInk = Color(0xFF2B1809)
private val SliceGlass = Color(0xC7180F08)
private val SliceGoldBrush = Brush.linearGradient(listOf(Color(0xFFF5C56E), Color(0xFFE99B39)))

/**
 * The letters on the fruit (and in the word card's boxes, and the numbers that pop up): Rubik Black, a solid, round
 * Latin face (Black instance of the variable Google Font, Latin subset, with all Turkish letters) — Estedad's Latin is
 * too thin on a moving fruit. Persian text stays in Estedad.
 */
private val FruitLetterFamily = FontFamily(Font(R.font.rubik_black, FontWeight.Black))
/** Cap height of Rubik as a share of the font size (700 / 1000 units): letters are centred on their capitals. */
private const val FruitLetterCap = .7f

/** The game's own text: Estedad (the app font, also on the board), heavy, with a warm shadow. */
private val SliceHud = TextStyle(fontFamily = EstedadFamily, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
    shadow = Shadow(Color(0x99000000), Offset(0f, 2f), 8f))

@Composable internal fun SliceGameScreen(model: AppModel, modifier: Modifier = Modifier, exit: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val records = remember(context) { SliceRecords(context) }
    val game = remember { SliceGame() }
    val pageActive = LocalPageActive.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val running = pageActive && lifecycle.isAtLeast(Lifecycle.State.RESUMED)

    var tick by remember { mutableIntStateOf(0) }
    var phase by remember { mutableStateOf(game.phase) }
    var score by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(SliceGame.MaxLives) }
    var showOver by remember { mutableStateOf(false) }
    var newRecord by remember { mutableStateOf(false) }
    var best by remember { mutableIntStateOf(records.best) }
    var hudWord by remember { mutableStateOf<BoatWord?>(null) }
    var filled by remember { mutableIntStateOf(0) }
    var wordComplete by remember { mutableStateOf(false) }
    var wrongCount by remember { mutableIntStateOf(0) }
    var hurtCount by remember { mutableIntStateOf(0) }
    val learned = remember { mutableStateListOf<BoatWord>() }
    /** Words of the downloaded songs: -1 while they are being gathered. */
    var wordCount by remember { mutableIntStateOf(-1) }
    /** Bottom of the score and word card, in pixels: throws peak below it. */
    var hudBottom by remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableFloatStateOf(1f) }

    val settings by model.settings.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val language = settings.targetLanguage
    val locale = targetLanguageOf(language)?.defaultLocale ?: "en-GB"
    val javaLocale = remember(locale) { java.util.Locale.forLanguageTag(locale) }
    LaunchedEffect(language, subscribed) {
        wordCount = -1
        val definitions = try { withContext(Dispatchers.IO) { model.syncGameWords(language, subscribed) } }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(ignored: Exception) { emptyList() }
        val words = withContext(Dispatchers.Default) { boatWordsFrom(definitions) }
        game.setWords(words, targetLanguageOf(language)?.alphabet.orEmpty())
        hudWord = game.word; filled = 0; lives = game.lives
        wordCount = words.size
    }

    LaunchedEffect(game, running) {
        if(!running) { game.pause(); phase = game.phase; return@LaunchedEffect }
        var last = 0L
        while(true) {
            withFrameNanos { now ->
                val dt = if(last == 0L) 0f else (now - last) / 1_000_000_000f
                last = now
                game.topReserve = hudBottom * SliceWorldWidth / widthPx
                game.step(dt)
                val events = game.drainEvents()
                if(events and SliceGame.EV_CUT != 0) {
                    GameSounds.connect()
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                if(events and (SliceGame.EV_WRONG or SliceGame.EV_BOMB) != 0) {
                    if(events and SliceGame.EV_BOMB != 0) GameSounds.incorrect() else GameSounds.release()
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    hurtCount++
                    if(events and SliceGame.EV_WRONG != 0) wrongCount++
                }
                if(events and SliceGame.EV_WORD != 0) game.word?.let { done ->
                    GameSounds.win()
                    learned += done
                    model.speak(done.display, locale, "slice:" + done.key)
                }
                if(events and SliceGame.EV_OVER != 0) {
                    newRecord = records.finish(game.score)
                    best = records.best
                }
                if(game.phase == SlicePhase.OVER && !showOver && game.clock - game.overAt > .8f) showOver = true
                if(phase != game.phase) phase = game.phase
                if(score != game.score) score = game.score
                if(lives != game.lives) lives = game.lives
                if(hudWord !== game.word) hudWord = game.word
                if(filled != game.filled) filled = game.filled
                val complete = game.wordDoneAt >= 0f
                if(wordComplete != complete) wordComplete = complete
                tick++
            }
        }
    }

    // Back pauses a run first; from the pause, start or end screen it leaves the game.
    BackHandler { if(game.phase == SlicePhase.PLAYING) { game.pause(); phase = game.phase } else exit() }

    fun restart() {
        showOver = false; newRecord = false
        game.restart(); phase = game.phase; score = 0; lives = game.lives
        learned.clear(); hudWord = game.word; filled = 0; wordComplete = false
    }

    val description = tr("بازی شکار حروف: انگشتت را روی صفحه بکش تا میوه‌ها را ببری.", "Letter Slice: swipe across the screen to cut the fruits.")
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(modifier
            .background(Color(0xFF110B07))
            .onSizeChanged { if(it.width > 0) { widthPx = it.width.toFloat(); game.resize(it.height * SliceWorldWidth / it.width) } }
            .pointerInput(game) {
                // One blade: the first finger down cuts; the tap that starts or resumes does not.
                awaitPointerEventScope {
                    var blade: PointerId? = null
                    var last = Offset.Zero
                    while(true) {
                        val event = awaitPointerEvent()
                        val k = size.width / SliceWorldWidth
                        for(change in event.changes) {
                            if(change.pressed && !change.previousPressed) {
                                if(change.isConsumed) continue // a button took it
                                when(game.phase) {
                                    SlicePhase.READY -> if(wordCount >= 0) game.start()
                                    SlicePhase.PAUSED -> game.resume()
                                    SlicePhase.PLAYING -> if(blade == null) {
                                        blade = change.id; last = change.position
                                        game.touch(last.x / k, last.y / k)
                                    }
                                    else -> Unit
                                }
                                change.consume()
                            } else if(change.pressed && change.id == blade) {
                                val p = change.position
                                if(p != last) {
                                    game.swipe(last.x / k, last.y / k, p.x / k, p.y / k)
                                    last = p
                                }
                                change.consume()
                            } else if(!change.pressed && change.id == blade) blade = null
                        }
                        if(game.phase != SlicePhase.PLAYING) blade = null
                    }
                }
            }
            .semantics { contentDescription = description }
        ) {
            val measurer = rememberTextMeasurer(cacheSize = 96)
            Spacer(Modifier.fillMaxSize().drawWithCache {
                val wood = paintWoodBoard(this, size)
                onDrawBehind {
                    tick // redraw every frame
                    drawImage(wood)
                    drawSliceWorld(game, measurer, javaLocale)
                }
            })
            // Top bar: the way back (or pause) at the start, the score in the middle, the lives at the end; the word under it.
            Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout).padding(top = 14.dp)
                .onGloballyPositioned { hudBottom = it.positionInRoot().y + it.size.height },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp)) {
                    Spacer(Modifier.size(44.dp).align(Alignment.CenterStart)) // the back button sits above everything
                    ScorePill(score, Modifier.align(Alignment.Center))
                    LivesPill(lives, hurtCount, Modifier.align(Alignment.CenterEnd))
                }
                val word = hudWord
                if(word != null && phase != SlicePhase.READY) {
                    SliceWordCard(word, filled, wordComplete, wrongCount, javaLocale, Modifier.padding(horizontal = 14.dp))
                }
            }
            AnimatedVisibility(phase == SlicePhase.READY, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
                SliceStartCard(best, wordCount)
            }
            AnimatedVisibility(phase == SlicePhase.PAUSED, Modifier.fillMaxSize(), enter = fadeIn(), exit = sheetExit) {
                GameSheet {
                    SliceBadge { PauseGlyph() }
                    SheetTitle(tr("مکث کوتاه", "Paused"), tr("میوه‌ها منتظر حرکت بعدی تو هستند.", "The fruit is waiting for your next move."))
                    StatGroup(listOf(tr("امتیاز", "Score") to digitsFor("$score"), tr("جان", "Lives") to digitsFor("$lives")))
                    SheetButtons(tr("ادامه بازی", "Continue"), UiIcons.PlayFilled, { game.resume(); phase = game.phase },
                        tr("خروج از بازی", "Leave game"), exit, sliceButtonColors())
                }
            }
            AnimatedVisibility(showOver, Modifier.fillMaxSize(), enter = sheetEnter, exit = sheetExit) {
                GameSheet {
                    if(newRecord) SheetBadge(SheetOrange) { AppIcon(UiIcons.CrownFilled, null, Modifier.size(30.dp), tint = Color.White) }
                    else SliceBadge { FruitMark(Modifier.size(38.dp)) }
                    SheetTitle(if(newRecord) tr("رکورد تازه!", "New best!") else tr("تمام شد.", "Run complete"),
                        if(game.end == SliceEnd.LETTERS) tr("آخرین جانت را یک حرف اشتباه گرفت.", "A wrong letter took your last life.")
                        else tr("آخرین جانت را بمب گرفت.", "A bomb took your last life."))
                    BigScore(score)
                    val rows = buildList {
                        add(tr("رکورد شخصی", "Personal best") to digitsFor("$best"))
                        add(tr("میوه‌های بریده", "Fruit cut") to digitsFor("${game.cutCount}"))
                        if(game.bestCombo > 1) add(tr("بیشترین ترکیب", "Best combo") to digitsFor("×${game.bestCombo}"))
                        if(game.wordMode) add(tr("واژه‌های کامل‌شده", "Words spelled") to digitsFor("${learned.size}"))
                    }
                    StatGroup(rows)
                    RunWords(learned, hudWord.takeIf { !wordComplete && game.wordMode })
                    SheetButtons(tr("دوباره بازی کن", "Play again"), UiIcons.Repeat, { restart() }, tr("خروج از بازی", "Leave game"), exit,
                        sliceButtonColors())
                }
            }
            // The way back, above every overlay (pause while a run is on).
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
                Surface(onClick = { if(game.phase == SlicePhase.PLAYING) { game.pause(); phase = game.phase } else exit() },
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 18.dp).size(44.dp),
                    shape = CircleShape, color = SliceGlass, contentColor = SliceCream,
                    border = androidx.compose.foundation.BorderStroke(1.dp, SliceGoldSoft.copy(alpha = .35f))) {
                    Box(contentAlignment = Alignment.Center) {
                        if(phase == SlicePhase.PLAYING) PauseGlyph()
                        else AppIcon(UiIcons.Back, tr("خروج از بازی", "Leave game"), Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}

@Composable private fun sliceButtonColors() = ButtonDefaults.buttonColors(containerColor = SliceGold, contentColor = SliceInk)

/** The sheet badge in the game's colours: dark wood with a gold rim. */
@Composable private fun SliceBadge(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.size(64.dp).clip(RoundedCornerShape(18.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF5A3415), Color(0xFF241409))))
        .border(1.5.dp, SliceGoldSoft.copy(alpha = .6f), RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center, content = content)
}

/** The original's mark: an orange with a slash through it. */
@Composable private fun FruitMark(modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension / 40f
        scale(s, s, pivot = Offset.Zero) {
            drawPath(SliceArt.markStem, Color(0xFF9DBD55), style = Stroke(2f, cap = StrokeCap.Round))
            drawPath(SliceArt.markBody, Color(0xFFF39A31))
            drawPath(SliceArt.markLight, Color(0xFFFFD97D), style = Stroke(2.4f, cap = StrokeCap.Round))
            drawPath(SliceArt.markShade, Color(0xFFCC5D22), style = Stroke(1.6f, cap = StrokeCap.Round))
            drawLine(Color(0xFFFFF0CA), Offset(7f, 21f), Offset(31f, 13f), 2.6f, StrokeCap.Round)
            drawLine(Color(0xFFA83429), Offset(6.1f, 22.4f), Offset(30f, 14.5f), 1.25f, StrokeCap.Round)
        }
    }
}

/** The score in the middle of the top bar, as in the original: a small label over gold digits. */
@Composable private fun ScorePill(score: Int, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(SliceGlass).border(1.dp, SliceGoldSoft.copy(alpha = .28f), RoundedCornerShape(16.dp))
        .padding(horizontal = 18.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(tr("امتیاز", "SCORE"), color = Color(0xD1FAE7C2), style = SliceHud.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, shadow = null))
        Text(digitsFor("$score".padStart(4, '0')), color = Color(0xFFF8D277), style = SliceHud.copy(fontSize = 22.sp, letterSpacing = 1.sp))
    }
}

/** Three hearts; losing one shakes the pill. */
@Composable private fun LivesPill(lives: Int, hurtCount: Int, modifier: Modifier) {
    val shake = remember { Animatable(0f) }
    LaunchedEffect(hurtCount) {
        if(hurtCount == 0) return@LaunchedEffect
        shake.snapTo(0f)
        shake.animateTo(0f, keyframes { durationMillis = 360; 9f at 60; -8f at 130; 5f at 200; -3f at 270 })
    }
    val label = tr("$lives جان از ${SliceGame.MaxLives}", "$lives of ${SliceGame.MaxLives} lives")
    Row(modifier.offset { IntOffset(shake.value.dp.roundToPx(), 0) }.clip(RoundedCornerShape(16.dp)).background(SliceGlass)
        .border(1.dp, SliceGoldSoft.copy(alpha = .28f), RoundedCornerShape(16.dp)).padding(horizontal = 10.dp, vertical = 9.dp)
        .semantics { contentDescription = label }, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(SliceGame.MaxLives) { i ->
            AppIcon(if(i < lives) UiIcons.HeartFilled else UiIcons.Heart, null, Modifier.size(18.dp),
                tint = if(i < lives) Color(0xFFFF6B5E) else SliceCream.copy(alpha = .3f))
        }
    }
}

/**
 * The word to cut: its meaning, one box per letter (cut ones in gold, the next one outlined) — the boat game's card in
 * the board's colours. A wrong letter shakes it red; a finished word turns it green and shows the word.
 */
@Composable private fun SliceWordCard(word: BoatWord, filled: Int, complete: Boolean, wrongCount: Int, locale: java.util.Locale, modifier: Modifier) {
    val shake = remember { Animatable(0f) }
    val flash = remember { Animatable(0f) }
    LaunchedEffect(wrongCount) {
        if(wrongCount == 0) return@LaunchedEffect
        launch { flash.snapTo(1f); flash.animateTo(0f, tween(550)) }
        shake.snapTo(0f)
        shake.animateTo(0f, keyframes { durationMillis = 380; 12f at 60; -10f at 130; 7f at 200; -4f at 270 })
    }
    val pulse by rememberInfiniteTransition(label = "slice-next").animateFloat(.35f, 1f,
        infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "slice-next-alpha")
    val base = if(complete) Color(0xE6187451) else Color(0xD91A110A)
    val tone = androidx.compose.ui.graphics.lerp(base, Color(0xE6B3261E), flash.value)
    Surface(modifier.offset { IntOffset(shake.value.dp.roundToPx(), 0) }.widthIn(max = 420.dp), shape = RoundedCornerShape(18.dp),
        color = tone, contentColor = SliceCream, border = androidx.compose.foundation.BorderStroke(1.dp, SliceGoldSoft.copy(alpha = .3f))) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Text(word.meaning, style = TextStyle(fontFamily = EstedadFamily, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val n = word.letters.length
                val gap = 5.dp
                val box = minOf(32.dp, (maxWidth - gap * (n - 1)) / n)
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    word.letters.forEachIndexed { index, c ->
                        val done = complete || index < filled
                        val next = !complete && index == filled
                        Box(Modifier.size(box, box * 1.2f).clip(RoundedCornerShape(8.dp))
                            .then(if(done) Modifier.background(SliceGoldBrush) else Modifier.background(Color(0x1FFFF0D4)))
                            .then(if(next) Modifier.border(2.dp, SliceGoldSoft.copy(alpha = pulse), RoundedCornerShape(8.dp)) else Modifier),
                            contentAlignment = Alignment.Center) {
                            if(done) Text(c.toString().uppercase(locale), color = SliceInk,
                                style = TextStyle(fontFamily = FruitLetterFamily, fontSize = (box.value * .6f).sp, fontWeight = FontWeight.Black))
                        }
                    }
                }
            }
            if(complete) Text(word.display, style = TextStyle(fontFamily = EstedadFamily, fontSize = 15.sp, fontWeight = FontWeight.Black))
        }
    }
}

/** Start: the board stays visible behind a light dim with fruit bobbing on it; a tap anywhere starts the run. */
@Composable private fun SliceStartCard(best: Int, wordCount: Int) {
    GameSheet(dim = .3f, swallowTaps = false) {
        SliceBadge { FruitMark(Modifier.size(40.dp)) }
        SheetTitle(tr("شکار حروف", "Letter Slice"), tr("انگشتت را روی صفحه بکش و میوه‌ها را ببُر؛ بمب‌ها را لمس نکن.",
            "Swipe across the screen to cut the fruit. Don't touch the bombs."))
        InsetGroup {
            RuleRow(UiIcons.WordsFilled, Color(0xFF8B3DF5), when {
                wordCount > 0 -> tr("معنی یک واژه از آهنگ‌هایت بالا می‌آید؛ میوه‌هایی را که حرف‌هایش رویشان است به ترتیب ببُر. حرف اشتباه یک جان کم می‌کند.",
                    "A word's meaning from your songs shows at the top; cut the fruit with its letters, in order. A wrong letter costs a life.")
                wordCount == 0 -> tr("هنوز واژه‌ای نداری: یک آهنگ دانلود کن تا حرف‌های واژه‌هایش روی میوه‌ها بیایند. فعلاً هر میوه امتیاز دارد.",
                    "No words yet: download a song and its words' letters will ride the fruit. For now, every fruit scores.")
                else -> tr("در حال آماده کردن واژه‌ها…", "Getting your words ready…")
            })
            GroupDivider()
            RuleRow(UiIcons.HeartFilled, SheetRed, tr("بمب‌ها را نبُر: هر بمب یک جان می‌گیرد. سه جان داری و هر واژهٔ کامل یکی برمی‌گرداند.",
                "Leave the bombs: each one costs a life. You have three, and every finished word gives one back."))
            GroupDivider()
            RuleRow(UiIcons.Star, SheetOrange, tr("چند میوه با یک حرکت تمیز: امتیاز ترکیبی", "Several fruit in one clean swipe: combo points"))
        }
        if(best > 0) StatGroup(listOf(tr("رکورد", "Best") to digitsFor("$best")))
        // Looks like the primary button; the tap itself is handled by the board under it.
        Box(Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp))
            .background(if(wordCount >= 0) SliceGoldBrush else Brush.linearGradient(listOf(Color(0x33888888), Color(0x33888888)))),
            contentAlignment = Alignment.Center) {
            Text(if(wordCount >= 0) tr("برای شروع لمس کن", "Tap to start") else tr("کمی صبر کن…", "One moment…"),
                color = if(wordCount >= 0) SliceInk else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(4.dp))
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Drawing. The world is SliceWorldWidth (397) wide, scaled to the canvas width; fruit shapes are drawn at radius 1.

private class FruitColors(val light: Color, val mid: Color, val dark: Color)

private val fruitColors = mapOf(
    FruitKind.WATERMELON to FruitColors(Color(0xFFB8E16A), Color(0xFF62A83A), Color(0xFF28602C)),
    FruitKind.ORANGE to FruitColors(Color(0xFFFFD06A), Color(0xFFFF941E), Color(0xFFC84913)),
    FruitKind.APPLE to FruitColors(Color(0xFFFF8A64), Color(0xFFE83D35), Color(0xFF932528)),
    FruitKind.LEMON to FruitColors(Color(0xFFFFF09B), Color(0xFFF8C944), Color(0xFFC18A1C)),
    FruitKind.PEAR to FruitColors(Color(0xFFEFF082), Color(0xFFB4C747), Color(0xFF657B2C)),
    FruitKind.STRAWBERRY to FruitColors(Color(0xFFFF806B), Color(0xFFE9413E), Color(0xFF9C2032)),
    FruitKind.PLUM to FruitColors(Color(0xFFC495D4), Color(0xFF795290), Color(0xFF3F315E)),
    FruitKind.KIWI to FruitColors(Color(0xFFC4D66B), Color(0xFF83A438), Color(0xFF526D2B))
)

private object SliceArt {
    private fun p(d: String): Path = PathParser().parsePathString(d).toPath()

    val apple = Path().apply {
        moveTo(0f, -.64f)
        cubicTo(-.24f, -.94f, -.78f, -.73f, -.88f, -.22f)
        cubicTo(-1.02f, .34f, -.56f, .88f, -.07f, .94f)
        quadraticTo(0f, .9f, .08f, .94f)
        cubicTo(.59f, .87f, 1.02f, .35f, .88f, -.22f)
        cubicTo(.76f, -.75f, .26f, -.94f, 0f, -.64f)
        close()
    }
    val pear = Path().apply {
        moveTo(0f, -.86f)
        cubicTo(-.04f, -.48f, -.25f, -.28f, -.48f, -.04f)
        cubicTo(-1.04f, .55f, -.67f, .97f, 0f, .96f)
        cubicTo(.66f, .96f, 1.03f, .53f, .48f, -.04f)
        cubicTo(.25f, -.29f, .04f, -.49f, 0f, -.86f)
        close()
    }
    val lemon = Path().apply {
        moveTo(-1f, 0f)
        quadraticTo(-.7f, -.78f, 0f, -.7f)
        quadraticTo(.73f, -.63f, 1f, 0f)
        quadraticTo(.68f, .72f, 0f, .69f)
        quadraticTo(-.72f, .62f, -1f, 0f)
        close()
    }
    val strawberry = Path().apply {
        moveTo(-.66f, -.42f)
        cubicTo(-.92f, -.94f, -.18f, -.85f, 0f, -.58f)
        cubicTo(.24f, -.91f, .91f, -.82f, .68f, -.34f)
        cubicTo(.55f, .21f, .18f, .77f, 0f, .98f)
        cubicTo(-.2f, .75f, -.55f, .2f, -.66f, -.42f)
        close()
    }
    val plum = Path().apply { addOval(Rect(-.82f, -1f, .82f, 1f)) }
    val round = Path().apply { addOval(Rect(-.9f, -.9f, .9f, .9f)) }

    fun shape(kind: FruitKind): Path = when(kind) {
        FruitKind.APPLE -> apple
        FruitKind.PEAR -> pear
        FruitKind.LEMON -> lemon
        FruitKind.STRAWBERRY -> strawberry
        FruitKind.PLUM -> plum
        else -> round
    }

    val stem = Path().apply { moveTo(0f, -.68f); quadraticTo(.02f, -.95f, .16f, -.99f) }
    val leaf = Path().apply { moveTo(.08f, -.88f); quadraticTo(.36f, -1.08f, .48f, -.88f); quadraticTo(.25f, -.75f, .08f, -.88f); close() }
    val stripes = (-2..2).map { stripe ->
        val x = stripe * .39f
        Path().apply { moveTo(x - .1f, -1.12f); cubicTo(x - .28f, -.47f, x + .27f, .34f, x + .08f, 1.12f) }
    }
    val bombFuse = Path().apply { moveTo(.26f, -.68f); quadraticTo(.48f, -.98f, .72f, -1.04f) }

    val markStem = p("M20 5c-1-2-1.2-3.4-.5-4.5 2.4 1.2 3.4 2.7 3.3 4.9")
    val markBody = p("M19.8 7C11.5 4.7 5 10.3 5 19.7c0 8.4 5.9 14.5 14.8 14.5s15.2-6.1 15.2-14.5C35 10.7 28.3 4.8 19.8 7Z")
    val markLight = p("M20 8.2C13.3 7.4 8.2 12.4 8.2 19.9c0 7 4.5 11.7 11.8 12.1")
    val markShade = p("M20.8 8.4c6.6-.5 11 4.2 11 11.3 0 6.2-3.6 10.5-9.4 11.8")
}

private const val Deg = 57.29578f

/**
 * The dark wooden board of the original (vertical planks with grain, seams and knots under a warm centre light),
 * painted once per size into a bitmap.
 */
private fun paintWoodBoard(density: androidx.compose.ui.unit.Density, size: Size): ImageBitmap {
    val w = max(1, size.width.toInt())
    val h = max(1, size.height.toInt())
    val bitmap = ImageBitmap(w, h)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(bitmap), Size(w.toFloat(), h.toFloat())) {
        val k = w / SliceWorldWidth
        scale(k, k, pivot = Offset.Zero) { paintWood(SliceWorldWidth, h / k) }
    }
    return bitmap
}

private fun DrawScope.paintWood(width: Float, height: Float) {
    var seed = 82731L
    fun rand(): Float { seed = (seed * 16807L) % 2147483647L; return (seed - 1) / 2147483646f }
    drawRect(Color(0xFF110B07), size = Size(width, height))
    var x = -16f
    var plank = 0
    val line = Path()
    while(x < width + 16f) {
        val plankWidth = 72f + rand() * 31f
        val left = x
        val right = x + plankWidth
        val even = plank % 2 == 0
        drawRect(Brush.horizontalGradient(0f to Color(0xFF100906), .07f to Color(0xFF251408),
            .2f to (if(even) Color(0xFF4B290F) else Color(0xFF3D220D)), .43f to (if(even) Color(0xFF38200D) else Color(0xFF512E12)),
            .69f to (if(even) Color(0xFF523012) else Color(0xFF3D220D)), .92f to Color(0xFF251408), 1f to Color(0xFF0D0806),
            startX = left, endX = right), Offset(left, 0f), Size(plankWidth + 1f, height))
        drawRect(Color(0x75080503), Offset(left, 0f), Size(3f, height))
        drawRect(Color(0x1CAF6930), Offset(left + 4f, 0f), Size(1.5f, height))
        repeat(5) { n ->
            val gx = left + rand() * plankWidth
            val drift = (rand() - .5f) * 19f
            line.reset()
            line.moveTo(gx, -12f)
            line.cubicTo(gx + drift, height * .29f, gx - drift * .7f, height * .64f, gx + (rand() - .5f) * 13f, height + 12f)
            val dark = n % 2 == 0
            drawPath(line, if(dark) Color(0x38070402) else Color(0x0EE09243), style = Stroke(if(dark) 1f + rand() * 1.6f else .7f))
        }
        val seamY = height * (.14f + rand() * .72f)
        line.reset()
        line.moveTo(left + 2f, seamY)
        line.cubicTo(left + plankWidth * .28f, seamY + 4f, left + plankWidth * .72f, seamY - 3f, right - 1f, seamY + 1f)
        drawPath(line, Color(0xC2080503), style = Stroke(3f))
        line.reset()
        line.moveTo(left + 4f, seamY + 3f)
        line.cubicTo(left + plankWidth * .3f, seamY + 6f, left + plankWidth * .75f, seamY, right - 2f, seamY + 3f)
        drawPath(line, Color(0x2BC07734), style = Stroke(1f))
        if(rand() > .24f) {
            val kx = left + plankWidth * (.25f + rand() * .5f)
            val ky = height * (.18f + rand() * .65f)
            val rx = 3f + rand() * 2.5f
            val ry = 9f + rand() * 7f
            rand()
            drawOval(Color(0x57090503), Offset(kx - rx, ky - ry), Size(rx * 2, ry * 2), style = Stroke(1.3f))
            drawOval(Color(0x17D28B46), Offset(kx + 1f - 1.2f, ky - 4f), Size(2.4f, 8f), style = Stroke(1.3f))
        }
        x += plankWidth
        plank++
    }
    drawRect(Brush.radialGradient(0f to Color(0x18FFAE4C), .48f to Color(0x06753F14), 1f to Color(0xB3000000),
        center = Offset(width * .52f, height * .44f), radius = max(width, height) * .73f), size = Size(width, height))
    drawRect(Brush.verticalGradient(0f to Color(0x52000000), .2f to Color(0x05000000), .78f to Color(0x05000000), 1f to Color(0x61000000),
        startY = 0f, endY = height), size = Size(width, height))
    repeat(130) {
        val alpha = rand() * .075f
        drawRect(Color(0xFFFFC47A).copy(alpha = alpha), Offset(rand() * width, rand() * height), Size(.7f + rand() * 1.2f, .7f + rand() * 1.2f))
    }
}

private fun DrawScope.drawSliceWorld(game: SliceGame, measurer: TextMeasurer, locale: java.util.Locale) {
    val k = size.width / SliceWorldWidth
    val h = size.height / k
    val clock = game.clock
    val shake = game.shakeUntil - clock
    val dx = if(shake > 0f) sin(clock * 80f) * (shake / .27f) * 5.5f * k else 0f
    val dy = if(shake > 0f) kotlin.math.cos(clock * 100f) * (shake / .27f) * 3f * k else 0f
    translate(dx, dy) {
        if(game.phase == SlicePhase.READY) drawAmbientFruit(game, k, h, measurer)
        val letterStyle = TextStyle(fontFamily = FruitLetterFamily, fontWeight = FontWeight.Black,
            fontSize = (min(SliceWorldWidth * .103f, 44f) * .74f * k).toSp())
        for(f in game.fruits) drawFruit(f, k, measurer, letterStyle, locale)
        for(b in game.bombs) drawBomb(b, k, clock, measurer)
        for(half in game.halves) drawHalf(half, k)
        scale(k, k, pivot = Offset.Zero) {
            for(j in game.juice) {
                val alpha = (1f - j.age / j.life).coerceIn(0f, 1f)
                val color = Color(j.color.toInt())
                drawCircle(color, j.r * 2.4f, Offset(j.x, j.y), alpha = alpha * .16f)
                withTransform({ translate(j.x, j.y); rotate(j.rotation * Deg, pivot = Offset.Zero) }) {
                    drawOval(color, Offset(-j.r * .76f, -j.r * 1.2f), Size(j.r * 1.52f, j.r * 2.4f), alpha = alpha)
                }
            }
        }
        drawFloatingTexts(game, k, measurer)
        if(game.damageUntil > clock) {
            drawRect(Color(0xFFCE2620), alpha = ((game.damageUntil - clock) / .22f * .18f).coerceIn(0f, .18f))
        } else if(game.hitUntil > clock) {
            drawRect(Color(0xFFFFF6DB), alpha = ((game.hitUntil - clock) / .09f * .1f).coerceIn(0f, .1f))
        }
    }
    drawBlade(game.blade, clock, k)
}

/** The start screen's fruit, bobbing at the bottom of the board (the original's ready scene). */
private fun DrawScope.drawAmbientFruit(game: SliceGame, k: Float, h: Float, measurer: TextMeasurer) {
    val t = game.clock
    val w = SliceWorldWidth
    val items = listOf(
        Triple(Offset(w * .2f, h * .8f), w * .08f, FruitKind.ORANGE),
        Triple(Offset(w * .49f, h * .79f), w * .119f, FruitKind.WATERMELON),
        Triple(Offset(w * .79f, h * .81f), w * .082f, FruitKind.PEAR),
        Triple(Offset(w * .75f, h * .66f), w * .057f, FruitKind.LEMON)
    )
    val letters = "AMER"
    items.forEachIndexed { i, (c, r, kind) ->
        val phase = listOf(.3f, 1.4f, 2.1f, 2.8f)[i]
        val rot = listOf(-.12f, .08f, .18f, -.3f)[i] + sin(t * .65f + phase) * .07f
        val y = c.y + sin(t * 1.2f + phase) * 5f
        withTransform({ scale(k, k, pivot = Offset.Zero); translate(c.x, y); rotate(rot * Deg, pivot = Offset.Zero); scale(r, r, pivot = Offset.Zero) }) {
            fruitBody(kind, r, .89f)
        }
        val style = TextStyle(fontFamily = FruitLetterFamily, fontWeight = FontWeight.Black, fontSize = (r * .74f * k).toSp())
        drawLetter(measurer.measure(letters[i].toString(), style), Offset(c.x * k, y * k), rot, r * k, .89f)
    }
}

private fun DrawScope.drawFruit(f: SliceFruit, k: Float, measurer: TextMeasurer, style: TextStyle, locale: java.util.Locale) {
    withTransform({ scale(k, k, pivot = Offset.Zero); translate(f.x, f.y); rotate(f.rot * Deg, pivot = Offset.Zero); scale(f.r, f.r, pivot = Offset.Zero) }) {
        fruitBody(f.kind, f.r, 1f)
    }
    // Letters are drawn in screen pixels so the glyphs stay crisp; they turn with the fruit.
    drawLetter(measurer.measure(f.letter.toString().uppercase(locale), style), Offset(f.x * k, f.y * k), f.rot, f.r * k, 1f)
}

/**
 * A solid cream capital with a thick dark outline and a drop shadow, centred on the fruit's middle by its cap height.
 * It leans only a little with the spinning fruit (a quarter of its turn, at most 20°) so it can be read in flight.
 */
private fun DrawScope.drawLetter(layout: TextLayoutResult, center: Offset, rot: Float, radiusPx: Float, alpha: Float) {
    val fontPx = layout.layoutInput.style.fontSize.toPx()
    val topLeft = Offset(center.x - layout.size.width / 2f, center.y + fontPx * FruitLetterCap / 2f - layout.firstBaseline)
    val lean = (rot * .25f).coerceIn(-.35f, .35f)
    val outline = max(2f, radiusPx * .15f)
    withTransform({ rotate(lean * Deg, pivot = center) }) {
        drawText(layout, Color(0x66000000), topLeft + Offset(0f, radiusPx * .07f), alpha = alpha,
            drawStyle = Stroke(outline, join = StrokeJoin.Round))
        drawText(layout, Color(0xF0241407), topLeft, alpha = alpha, drawStyle = Stroke(outline, join = StrokeJoin.Round))
        drawText(layout, Color(0xFFFFFAEE), topLeft, alpha = alpha)
    }
}

/** A fruit at radius 1 around the origin: shaded body, its skin pattern, gloss, rim, and a stem for some. */
private fun DrawScope.fruitBody(kind: FruitKind, radius: Float, alpha: Float) {
    val colors = fruitColors.getValue(kind)
    val shape = SliceArt.shape(kind)
    val px = 1f / radius // one world unit at this scale
    translate(0f, .12f) { drawPath(shape, Color.Black, alpha = .3f * alpha) }
    drawPath(shape, Brush.radialGradient(0f to colors.light, .47f to colors.mid, 1f to colors.dark, center = Offset(-.3f, -.38f), radius = 1.32f),
        alpha = alpha)
    clipPath(shape) {
        when(kind) {
            FruitKind.WATERMELON -> SliceArt.stripes.forEachIndexed { i, stripe ->
                // Stripes -2, 0, 2 are the darker ones, as in the original.
                drawPath(stripe, if(i % 2 == 0) Color(0xBD1C5624) else Color(0x8F23672B), alpha = alpha, style = Stroke(.13f, cap = StrokeCap.Round))
            }
            FruitKind.ORANGE, FruitKind.LEMON -> {
                for(dot in 0 until 23) {
                    val angle = (dot * 2.4f) % 6.2832f
                    val distance = .2f + ((dot * 7) % 10) / 18f
                    drawCircle(Color(0x47FFF4BE), max(.018f, .7f * px), Offset(kotlin.math.cos(angle) * distance, sin(angle) * distance), alpha = alpha)
                }
            }
            FruitKind.STRAWBERRY -> {
                for(row in 0 until 4) for(column in -1..1) {
                    val sx = column * .35f + (row % 2) * .12f
                    val sy = -.28f + row * .33f
                    drawOval(Color(0xBFFFE49A), Offset(sx - .035f, sy - .075f), Size(.07f, .15f), alpha = alpha)
                }
            }
            FruitKind.KIWI -> {
                drawCircle(Color(0x80E1EF9B), .46f, Offset.Zero, alpha = alpha, style = Stroke(.08f))
                for(seed in 0 until 9) {
                    val angle = seed / 9f * 6.2832f
                    withTransform({ translate(kotlin.math.cos(angle) * .34f, sin(angle) * .34f); rotate(angle * Deg, pivot = Offset.Zero) }) {
                        drawOval(Color(0xB3282E16), Offset(-.026f, -.065f), Size(.052f, .13f), alpha = alpha)
                    }
                }
            }
            else -> drawRect(Brush.radialGradient(listOf(Color(0x3DFFF8DE), Color(0x00FFF8DE)), center = Offset(-.25f, -.25f), radius = .9f),
                Offset(-1f, -1f), Size(2f, 2f), alpha = alpha)
        }
        drawRect(Brush.linearGradient(0f to Color(0x42FFFAE1), .34f to Color(0x0EFFFAE1), 1f to Color(0x00FFFAE1),
            start = Offset(-.7f, -.8f), end = Offset(.2f, .55f)), Offset(-1f, -1f), Size(2f, 2f), alpha = alpha)
    }
    drawPath(shape, Color(0x45FFE2A6), alpha = alpha, style = Stroke(max(.026f, .8f * px)))
    if(kind == FruitKind.APPLE || kind == FruitKind.PEAR || kind == FruitKind.WATERMELON) {
        drawPath(SliceArt.stem, Color(0xFF4F3519), alpha = alpha, style = Stroke(max(.07f, 2f * px), cap = StrokeCap.Round))
        drawPath(SliceArt.leaf, Color(0xFF98BD46), alpha = alpha)
        drawPath(SliceArt.leaf, Color(0x9E245521), alpha = alpha, style = Stroke(max(.025f, .8f * px)))
    }
}

/** A half flies off, turning and fading; its cut face shows the flesh. */
private fun DrawScope.drawHalf(half: SliceHalf, k: Float) {
    val fade = (1f - half.age / 1.35f).coerceIn(0f, 1f)
    if(fade <= 0f) return
    withTransform({ scale(k, k, pivot = Offset.Zero); translate(half.x, half.y); rotate(half.rot * Deg, pivot = Offset.Zero); scale(half.r, half.r, pivot = Offset.Zero) }) {
        val left = if(half.side < 0) -1.4f else 0f
        clipRect(left, -1.5f, left + 1.4f, 1.5f) {
            fruitBody(half.kind, half.r, fade)
            val s = half.side.toFloat()
            val face = Path().apply {
                moveTo(0f, -.66f)
                quadraticTo(s * .34f, 0f, 0f, .66f)
                close()
            }
            drawPath(face, Color(half.kind.inside.toInt()), alpha = fade)
            drawPath(face, Color(half.kind.juice.toInt()), alpha = fade * .8f, style = Stroke(.04f))
            drawLine(Color(0xB3FFEFC1), Offset(0f, -.62f), Offset(0f, .62f), .035f, alpha = fade)
        }
    }
}

private fun DrawScope.drawBomb(b: SliceBomb, k: Float, clock: Float, measurer: TextMeasurer) {
    withTransform({ scale(k, k, pivot = Offset.Zero); translate(b.x, b.y); rotate(b.rot * Deg, pivot = Offset.Zero); scale(b.r, b.r, pivot = Offset.Zero) }) {
        drawPath(SliceArt.bombFuse, Color(0xFF5D3620), style = Stroke(.11f, cap = StrokeCap.Round))
        drawCircle(Color.Black, .86f, Offset(0f, .14f), alpha = .4f)
        drawCircle(Brush.radialGradient(0f to Color(0xFF55534B), .35f to Color(0xFF282724), .76f to Color(0xFF111210), 1f to Color(0xFF050605),
            center = Offset(-.35f, -.48f), radius = 1.12f), .82f, Offset.Zero)
        drawArc(Color(0xB8DF6534), -.18f * Deg, (1.73f + .18f) * Deg, false, Offset(-.63f, -.63f), Size(1.26f, 1.26f), style = Stroke(.07f))
        withTransform({ rotate(-.56f * Deg, pivot = Offset(-.27f, -.36f)) }) {
            drawOval(Color(0x4AFFFFE7), Offset(-.27f - .13f, -.36f - .25f), Size(.26f, .5f))
        }
        val pulse = .65f + sin(clock * 25f) * .35f
        drawCircle(Color(0xFFFF8A39), .3f, Offset(.74f, -1.06f), alpha = .35f * pulse)
        drawCircle(Color(0xFFFFDE7A), .09f, Offset(.74f, -1.06f), alpha = pulse)
    }
    val style = TextStyle(fontFamily = FruitLetterFamily, fontWeight = FontWeight.Black, fontSize = (b.r * .9f * k).toSp())
    val layout = measurer.measure("!", style)
    val c = Offset(b.x * k, b.y * k)
    withTransform({ rotate(b.rot * Deg, pivot = c) }) {
        drawText(layout, Color(0xFFFFAD45), Offset(c.x - layout.size.width / 2f, c.y - layout.size.height / 2f + b.r * .08f * k),
            shadow = Shadow(Color(0x8CFF5A28), Offset.Zero, b.r * .18f * k))
    }
}

private fun DrawScope.drawFloatingTexts(game: SliceGame, k: Float, measurer: TextMeasurer) {
    for(t in game.texts) {
        val progress = t.age / t.life
        val alpha = ((1f - progress) * 1.65f).coerceIn(0f, 1f)
        val (text, color) = when(t.kind) {
            FloatKind.POINTS -> "+${t.value}" to Color(0xFFFFE2A4)
            FloatKind.COMBO -> "COMBO ×${t.value}" to Color(0xFFFFAD53)
            FloatKind.LIFE -> "−1 ♥" to Color(0xFFFF7664)
            FloatKind.WRONG -> "✕" to Color(0xFFFF7664)
            FloatKind.WORD -> "+${t.value}" to Color(0xFF8BE39B)
        }
        val layout = measurer.measure(text, TextStyle(fontFamily = FruitLetterFamily, fontWeight = FontWeight.Black, fontSize = (t.size * k).toSp()))
        val topLeft = Offset(t.x * k - layout.size.width / 2f, t.y * k - layout.size.height / 2f)
        drawText(layout, Color(0xB3231109), topLeft, alpha = alpha, drawStyle = Stroke(3f * k, join = StrokeJoin.Round))
        drawText(layout, color, topLeft, alpha = alpha, shadow = Shadow(Color(0x80000000), Offset.Zero, 10f))
    }
}

/** The blade: a bright streak that thickens towards the finger and fades in a quarter of a second. */
private fun DrawScope.drawBlade(points: List<BladePoint>, clock: Float, k: Float) {
    val visible = points.filter { clock - it.t < .245f }
    if(visible.size < 2) return
    for(i in 1 until visible.size) {
        val a = visible[i - 1]
        val b = visible[i]
        val progress = i / (visible.size - 1f)
        val age = (clock - b.t) / .245f
        val alpha = (1f - age).coerceIn(0f, 1f) * (.36f + progress * .64f)
        val width = (.55f + progress * 6.3f) * k
        val from = Offset(a.x * k, a.y * k)
        val to = Offset(b.x * k, b.y * k)
        drawLine(Color(0xFFFFF7E1), from, to, width * 2.5f, StrokeCap.Round, alpha = alpha * .3f)
        drawLine(Color(0xFFFFFFF7), from, to, width, StrokeCap.Round, alpha = alpha)
    }
}
