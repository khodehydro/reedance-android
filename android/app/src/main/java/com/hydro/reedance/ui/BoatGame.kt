package com.hydro.reedance.ui

import androidx.compose.ui.graphics.luminance
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.domain.BoatEnd
import com.hydro.reedance.domain.BoatWord
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.boatWordsFrom
import com.hydro.reedance.domain.targetLanguageOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.hydro.reedance.domain.BoatGame
import com.hydro.reedance.domain.BoatGate
import com.hydro.reedance.domain.BoatPhase
import com.hydro.reedance.domain.BoatWorldWidth
import kotlin.math.abs
import kotlin.math.sin

/**
 * «قایق‌ران»: steer the yellow boat between the dark boats and buoys and pick up gems. Hold the left or right half of
 * the screen to steer that way. The art follows khodehydro/Drop (convert-image-to-game); the physics are in
 * [BoatGame]. Best score and collected gems are kept on the device.
 */
private class BoatRecords(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("boat_game", Context.MODE_PRIVATE)
    var best: Int = prefs.getInt("best", 0)
        private set
    var coins: Int = prefs.getInt("coins", 0)
        private set

    /** Merges a finished run; returns true for a new record. */
    fun finish(score: Int, earned: Int): Boolean {
        val record = score > best && score > 0
        best = BoatGame.best(best, score)
        coins = BoatGame.totalCoins(coins, earned)
        prefs.edit().putInt("best", best).putInt("coins", coins).apply()
        return record
    }
}

/**
 * The boat game spells words: the Persian meaning of a word from the downloaded songs is shown at the top and its
 * letters float on the river one group at a time among other letters; sailing into the right next letter fills it
 * in, a wrong letter costs one of three lives (a finished word gives one back), and a finished word is spoken.
 */
@Composable internal fun BoatGameScreen(model: AppModel, modifier: Modifier = Modifier, exit: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val records = remember(context) { BoatRecords(context) }
    val game = remember { BoatGame() }
    val pageActive = LocalPageActive.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val running = pageActive && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val focus = remember { FocusRequester() }

    var tick by remember { mutableIntStateOf(0) }
    var phase by remember { mutableStateOf(game.phase) }
    var score by remember { mutableIntStateOf(0) }
    var runCoins by remember { mutableIntStateOf(0) }
    var showOver by remember { mutableStateOf(false) }
    var newRecord by remember { mutableStateOf(false) }
    var best by remember { mutableIntStateOf(records.best) }
    var bank by remember { mutableIntStateOf(records.coins) }
    var keySteer by remember { mutableIntStateOf(0) }
    var touchSteer by remember { mutableIntStateOf(0) }
    // The word on the water, mirrored for the top card.
    var hudWord by remember { mutableStateOf<BoatWord?>(null) }
    var filled by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(BoatGame.MaxLives) }
    var wordComplete by remember { mutableStateOf(false) }
    var wrongCount by remember { mutableIntStateOf(0) }
    val learned = remember { mutableStateListOf<BoatWord>() }
    /** Words of the downloaded songs: -1 while they are being gathered. */
    var wordCount by remember { mutableIntStateOf(-1) }

    val settings by model.settings.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val language = settings.targetLanguage
    val locale = targetLanguageOf(language)?.defaultLocale ?: "en-GB"
    LaunchedEffect(language, subscribed) {
        wordCount = -1
        val definitions = try { withContext(Dispatchers.IO) { model.syncGameWords(language, subscribed) } }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(_: Exception) { emptyList() }
        val words = withContext(Dispatchers.Default) { boatWordsFrom(definitions) }
        game.setWords(words, targetLanguageOf(language)?.alphabet.orEmpty())
        hudWord = game.word; filled = 0; lives = game.lives
        wordCount = words.size
    }

    LaunchedEffect(game, running) {
        if(!running) { game.pause(); touchSteer = 0; keySteer = 0; phase = game.phase; return@LaunchedEffect }
        var last = 0L
        while(true) {
            withFrameNanos { now ->
                val dt = if(last == 0L) 0f else (now - last) / 1_000_000_000f
                last = now
                game.steer = if(touchSteer != 0) touchSteer else keySteer
                game.step(dt)
                if(game.gemTaken || game.gateThreaded || game.letterRight) {
                    GameSounds.connect()
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                if(game.letterWrong && !game.crashed) {
                    GameSounds.release()
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    wrongCount++
                }
                if(game.wordDone) game.word?.let { done ->
                    GameSounds.win()
                    learned += done
                    model.speak(done.display, locale, "boat:" + done.key)
                }
                if(game.crashed) {
                    GameSounds.incorrect()
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    newRecord = records.finish(game.score, game.coins)
                    best = records.best; bank = records.coins
                }
                if(game.phase == BoatPhase.OVER && !showOver && game.clock - game.crashAt > .7f) showOver = true
                if(phase != game.phase) phase = game.phase
                if(score != game.score) score = game.score
                if(runCoins != game.coins) runCoins = game.coins
                if(hudWord !== game.word) hudWord = game.word
                if(filled != game.filled) filled = game.filled
                if(lives != game.lives) lives = game.lives
                val complete = game.wordDoneAt >= 0f
                if(wordComplete != complete) wordComplete = complete
                tick++
            }
        }
    }

    // Back pauses a run first; from the pause, start or end screen it leaves the game.
    BackHandler {
        if(game.phase == BoatPhase.PLAYING) { game.pause(); touchSteer = 0; phase = game.phase } else exit()
    }

    fun restart() {
        showOver = false; newRecord = false; touchSteer = 0
        game.restart(); phase = game.phase; score = 0; runCoins = 0
        learned.clear(); hudWord = game.word; filled = 0; lives = game.lives; wordComplete = false
        runCatching { focus.requestFocus() }
    }

    val description = tr("بازی قایق‌ران: سمت چپ یا راست صفحه را لمس کن تا قایق به آن سمت برود.",
        "Boat game: touch the left or right side of the screen to steer the boat that way.")
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(modifier
            .background(Color(0xFF079FD9))
            .onSizeChanged { if(it.width > 0) game.resize(it.height * BoatWorldWidth / it.width) }
            .onKeyEvent { event ->
                val dir = when(event.key) {
                    Key.DirectionLeft, Key.A -> -1
                    Key.DirectionRight, Key.D -> 1
                    else -> return@onKeyEvent false
                }
                if(event.type == KeyEventType.KeyDown) {
                    keySteer = dir
                    if(game.phase == BoatPhase.READY) { if(wordCount >= 0) game.start() } else if(game.phase == BoatPhase.PAUSED) game.resume()
                } else if(event.type == KeyEventType.KeyUp && keySteer == dir) keySteer = 0
                true
            }
            .focusRequester(focus)
            .focusable()
            .pointerInput(game) {
                // Every finger is tracked; the newest one decides the side, so rolling from one thumb to the other
                // turns at once and lifting it hands control back to the finger still down.
                awaitPointerEventScope {
                    val fingers = LinkedHashMap<PointerId, Float>()
                    val waking = mutableSetOf<PointerId>() // the tap that starts or resumes does not steer
                    while(true) {
                        val event = awaitPointerEvent()
                        for(change in event.changes) {
                            if(change.pressed) {
                                if(!change.previousPressed && change.isConsumed) waking += change.id // a button took it
                                else if(!change.previousPressed) {
                                    fingers.remove(change.id)
                                    when(game.phase) {
                                        BoatPhase.READY -> {
                                            if(wordCount >= 0) { game.start(); runCatching { focus.requestFocus() } }
                                            waking += change.id
                                        }
                                        BoatPhase.PAUSED -> { game.resume(); waking += change.id }
                                        else -> Unit
                                    }
                                }
                                if(change.id !in waking) fingers[change.id] = change.position.x
                                change.consume()
                            } else { fingers.remove(change.id); waking.remove(change.id) }
                        }
                        val x = fingers.values.lastOrNull()
                        touchSteer = if(x == null || game.phase != BoatPhase.PLAYING) 0 else if(x < size.width / 2f) -1 else 1
                    }
                }
            }
            .semantics { contentDescription = description }
        ) {
            val measurer = rememberTextMeasurer(cacheSize = 64)
            Canvas(Modifier.fillMaxSize()) {
                tick // redraw every frame
                drawBoatWorld(game, measurer)
            }
            // The score, big and top-left (beside the way back), the gems top-right, as in the original.
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
                Text("$score", Modifier.align(Alignment.TopStart).padding(start = 66.dp, top = 12.dp), color = Color.White,
                    style = HudStyle.copy(fontSize = 44.sp, letterSpacing = (-1.5).sp))
                Row(Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 22.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${bank + if(phase == BoatPhase.OVER) 0 else runCoins}", color = Color.White, style = HudStyle.copy(fontSize = 30.sp))
                    Canvas(Modifier.size(28.dp)) { drawDiamond(Offset(size.width / 2, size.height / 2), size.minDimension, 1f) }
                }
                val word = hudWord
                if(word != null && phase != BoatPhase.READY) WordCard(word, filled, wordComplete, lives, wrongCount,
                    Modifier.align(Alignment.TopCenter).padding(start = 14.dp, end = 14.dp, top = 76.dp))
            }
            AnimatedVisibility(phase == BoatPhase.READY, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
                StartCard(best, wordCount)
            }
            AnimatedVisibility(phase == BoatPhase.PAUSED, Modifier.fillMaxSize(), enter = fadeIn(), exit = sheetExit) {
                GameSheet {
                    SheetBadge(SheetBlue) { PauseGlyph() }
                    SheetTitle(tr("مکث", "Paused"), tr("بازی متوقف شد؛ هر وقت آماده بودی ادامه بده.", "The run is on hold. Carry on when you’re ready."))
                    StatGroup(listOf(tr("امتیاز", "Score") to digitsFor("$score"), tr("الماس این دور", "Gems this run") to digitsFor("$runCoins")))
                    SheetButtons(tr("ادامه", "Continue"), UiIcons.PlayFilled, { game.resume(); phase = game.phase },
                        tr("خروج از بازی", "Leave game"), exit)
                }
            }
            AnimatedVisibility(showOver, Modifier.fillMaxSize(), enter = sheetEnter, exit = sheetExit) {
                GameSheet {
                    if(newRecord) SheetBadge(SheetOrange) { AppIcon(UiIcons.CrownFilled, null, Modifier.size(30.dp), tint = Color.White) }
                    else SheetBadge(SheetRed) { AppIcon(UiIcons.GameFilled, null, Modifier.size(30.dp), tint = Color.White) }
                    SheetTitle(if(newRecord) tr("رکورد تازه!", "New best!") else tr("پایان بازی", "Game over"),
                        if(game.end == BoatEnd.LETTERS) tr("سه حرف اشتباه گرفتی.", "You picked up three wrong letters.")
                        else tr("قایقت به مانع برخورد کرد.", "Your boat hit an obstacle."))
                    BigScore(score)
                    val rows = buildList {
                        add(tr("بهترین امتیاز", "Best score") to digitsFor("$best"))
                        add(tr("الماس این دور", "Gems this run") to digitsFor("+$runCoins"))
                        if(game.wordMode) add(tr("واژه‌های کامل‌شده", "Words spelled") to digitsFor("${learned.size}"))
                    }
                    StatGroup(rows)
                    RunWords(learned, hudWord.takeIf { !wordComplete && game.wordMode })
                    SheetButtons(tr("دوباره بازی کن", "Play again"), UiIcons.Repeat, { restart() }, tr("خروج از بازی", "Leave game"), exit)
                }
            }
            // The way back, above every overlay.
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
                Surface(onClick = { if(game.phase == BoatPhase.PLAYING) { game.pause(); touchSteer = 0; phase = game.phase } else exit() },
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 16.dp).size(44.dp),
                    shape = CircleShape, color = Color(0x40032A4A), contentColor = Color.White) {
                    Box(contentAlignment = Alignment.Center) {
                        if(phase == BoatPhase.PLAYING) PauseGlyph()
                        else AppIcon(UiIcons.Back, tr("خروج از بازی", "Leave game"), Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}

/** The HUD on the water: white Estedad (the app font, not the phone's) with a soft shadow. */
private val HudStyle = TextStyle(fontFamily = EstedadFamily, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
    shadow = Shadow(Color(0x55003A66), Offset(0f, 3f), 8f))

// iOS system tints for the sheet badges and the destructive action.
internal val SheetBlue = Color(0xFF0A84FF)
internal val SheetRed = Color(0xFFFF3B30)
internal val SheetOrange = Color(0xFFFF9F0A)
internal val sheetEnter = fadeIn(tween(220)) + scaleIn(tween(260), initialScale = .92f)
internal val sheetExit = fadeOut(tween(160))

/** Western or Persian digits, following the app language. Shared by the games' cards (this file and SliceGame.kt). */
@Composable internal fun digitsFor(text: String): String =
    if(LocalFa.current) text.map { if(it in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[it - '0'] else it }.joinToString("") else text

/**
 * An iOS-style card over the dimmed river for the start, pause and end screens: the app's surface colour (light or
 * dark, like the rest of the app), 28 dp corners, grouped rows and full-width buttons. [swallowTaps]: taps on the
 * card do not reach the river (the start card lets them through: a tap anywhere starts).
 */
@Composable internal fun GameSheet(dim: Float = .42f, swallowTaps: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val fa = LocalFa.current
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalLayoutDirection provides if(fa) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)).windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 16.dp), contentAlignment = Alignment.Center) {
            Surface(Modifier.widthIn(max = 380.dp).fillMaxWidth()
                .then(if(swallowTaps) Modifier.clickable(remember { MutableInteractionSource() }, null) {} else Modifier),
                shape = RoundedCornerShape(28.dp), color = colors.surface, contentColor = colors.onSurface, shadowElevation = 20.dp) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
            }
        }
    }
}

@Composable internal fun SheetBadge(color: Color, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(color), contentAlignment = Alignment.Center, content = content)
}

@Composable internal fun SheetTitle(title: String, message: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable internal fun BigScore(score: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(digitsFor("$score"), style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Black, letterSpacing = (-1).sp))
        Text(tr("امتیاز", "Score"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The inset grouped box of iOS lists (one card colour darker than the sheet), hairlines between rows. */
@Composable internal fun InsetGroup(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val light = colors.surface.luminance() > .5f
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = if(light) colors.background else colors.surfaceContainerHigh) {
        Column(content = content)
    }
}

@Composable internal fun GroupDivider() =
    HorizontalDivider(Modifier.padding(start = 16.dp), thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant)

@Composable internal fun StatGroup(rows: List<Pair<String, String>>) {
    InsetGroup {
        rows.forEachIndexed { i, (label, value) ->
            if(i > 0) GroupDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The filled primary action, and the leave action in red under it (as iOS draws a destructive choice). */
@Composable internal fun SheetButtons(primary: String, icon: Int, onPrimary: () -> Unit, leave: String, onLeave: () -> Unit,
    colors: ButtonColors = ButtonDefaults.buttonColors()) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PressButton(onPrimary, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp), colors = colors) {
            AppIcon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(primary, style = MaterialTheme.typography.titleMedium)
        }
        Surface(onClick = onLeave, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp),
            color = Color.Transparent, contentColor = if(MaterialTheme.colorScheme.surface.luminance() > .5f) SheetRed else Color(0xFFFF453A)) {
            Box(contentAlignment = Alignment.Center) { Text(leave, style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/** Start: the river stays visible behind a lighter dim; a tap anywhere (the card too) starts the run. */
@Composable private fun StartCard(best: Int, wordCount: Int) {
    Box(Modifier.fillMaxSize()) {
        // Quiet hints on both halves: this is the whole control scheme.
        Row(Modifier.fillMaxSize()) {
            SideHint("‹", Modifier.weight(1f))
            Box(Modifier.fillMaxHeight().width(1.dp).background(Color.White.copy(alpha = .25f)))
            SideHint("›", Modifier.weight(1f))
        }
        GameSheet(dim = .26f, swallowTaps = false) {
            SheetBadge(Color(0xFF0284C7)) { AppIcon(UiIcons.GameFilled, null, Modifier.size(30.dp), tint = Color.White) }
            SheetTitle(tr("قایق‌ران", "Boat run"), tr("سمت چپ یا راست صفحه را لمس کن و نگه دار تا قایق به همان سمت برود.",
                "Touch and hold the left or right side to steer that way."))
            InsetGroup {
                RuleRow(UiIcons.WordsFilled, Color(0xFF8B3DF5), when {
                    wordCount > 0 -> tr("معنی یک واژه از آهنگ‌هایت بالا می‌آید؛ حرف‌هایش را به ترتیب از روی آب بگیر. حرف اشتباه یک جان کم می‌کند.",
                        "A word's meaning from your songs shows at the top; pick up its letters in order. A wrong letter costs a life.")
                    wordCount == 0 -> tr("هنوز واژه‌ای نداری: یک آهنگ دانلود کن تا حرف‌های واژه‌هایش روی آب بیایند. فعلاً بدون واژه بازی کن.",
                        "No words yet: download a song and its words' letters will float in. For now, play without words.")
                    else -> tr("در حال آماده کردن واژه‌ها…", "Getting your words ready…")
                })
                GroupDivider()
                RuleRow(UiIcons.Game, SheetRed, tr("از قایق‌های تیره و بویه‌ها دوری کن و الماس جمع کن.", "Avoid the dark boats and the buoys, collect gems."))
                GroupDivider()
                RuleRow(UiIcons.Star, SheetOrange, tr("از زیر پل بین دو بویه رد شو: ۲ امتیاز اضافه", "Pass under the bridge between the buoys: +2"))
            }
            if(best > 0) StatGroup(listOf(tr("بهترین امتیاز", "Best score") to digitsFor("$best")))
            // Looks like the primary button; the tap itself is handled by the river under it.
            Surface(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(top = 4.dp), shape = RoundedCornerShape(14.dp),
                color = if(wordCount >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if(wordCount >= 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant) {
                Box(Modifier.heightIn(min = 52.dp), contentAlignment = Alignment.Center) {
                    Text(if(wordCount >= 0) tr("برای شروع لمس کن", "Tap to start") else tr("کمی صبر کن…", "One moment…"),
                        style = MaterialTheme.typography.titleMedium)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** A rule with a small tinted icon square in front, like an iOS settings row. */
@Composable internal fun RuleRow(icon: Int, tint: Color, text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(tint), contentAlignment = Alignment.Center) {
            AppIcon(icon, null, Modifier.size(17.dp), tint = Color.White)
        }
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * The top card: the meaning, one box per letter (filled ones in yellow, the next one outlined), and the lives.
 * A wrong letter shakes it red; a finished word turns it green for a moment.
 */
@Composable private fun WordCard(word: BoatWord, filled: Int, complete: Boolean, lives: Int, wrongCount: Int, modifier: Modifier) {
    val shake = remember { Animatable(0f) }
    val flash = remember { Animatable(0f) }
    LaunchedEffect(wrongCount) {
        if(wrongCount == 0) return@LaunchedEffect
        launch { flash.snapTo(1f); flash.animateTo(0f, tween(550)) }
        shake.snapTo(0f)
        shake.animateTo(0f, keyframes { durationMillis = 380; 12f at 60; -10f at 130; 7f at 200; -4f at 270 })
    }
    val pulse by rememberInfiniteTransition(label = "next-letter").animateFloat(.35f, 1f,
        infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "next-letter-alpha")
    val base = if(complete) Color(0xE012A150) else Color(0xB3032A4A)
    val tone = androidx.compose.ui.graphics.lerp(base, Color(0xE0D93A4A), flash.value)
    Surface(modifier.offset { IntOffset(shake.value.dp.roundToPx(), 0) }.widthIn(max = 420.dp), shape = RoundedCornerShape(18.dp),
        color = tone, contentColor = Color.White) {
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
                            .background(if(done) Color(0xFFFFDF35) else Color.White.copy(alpha = .14f))
                            .then(if(next) Modifier.border(2.dp, Color.White.copy(alpha = pulse), RoundedCornerShape(8.dp)) else Modifier),
                            contentAlignment = Alignment.Center) {
                            if(done) Text(c.toString(), color = Color(0xFF302308),
                                style = TextStyle(fontFamily = EstedadFamily, fontSize = (box.value * .6f).sp, fontWeight = FontWeight.Black))
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(BoatGame.MaxLives) { i ->
                    Text("♥", color = if(i < lives) Color(0xFFFF5A6E) else Color.White.copy(alpha = .28f),
                        style = TextStyle(fontFamily = EstedadFamily, fontSize = 16.sp, fontWeight = FontWeight.Black))
                }
                if(complete) Text("  " + word.display, style = TextStyle(fontFamily = EstedadFamily, fontSize = 15.sp, fontWeight = FontWeight.Black))
            }
        }
    }
}

/** On the end screen: the words finished in this run (and the answer of the one left open), as a grouped list. */
@Composable internal fun RunWords(learned: List<BoatWord>, open: BoatWord?) {
    if(learned.isEmpty() && open == null) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("واژه‌های این دور", "Words this run"), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        InsetGroup {
            learned.takeLast(5).forEachIndexed { i, w ->
                if(i > 0) GroupDivider()
                WordLine(w, null)
            }
            if(open != null) {
                if(learned.isNotEmpty()) GroupDivider()
                WordLine(open, tr("نیمه‌کاره", "Unfinished"))
            }
        }
    }
}

@Composable internal fun WordLine(word: BoatWord, tag: String?) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AppIcon(if(tag == null) UiIcons.CheckFilled else UiIcons.Words, null, Modifier.size(18.dp),
            tint = if(tag == null) Color(0xFF34C759) else SheetOrange)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(word.display, style = MaterialTheme.typography.titleMedium.target())
        }
        Text(word.meaning, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if(tag != null) Text(tag, style = MaterialTheme.typography.labelMedium, color = SheetOrange)
    }
}

@Composable private fun SideHint(arrow: String, modifier: Modifier) {
    Box(modifier.fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
        Text(arrow, Modifier.padding(bottom = 36.dp), color = Color.White.copy(alpha = .55f), style = HudStyle.copy(fontSize = 54.sp))
    }
}

/** Two bars: pausing is what the corner button does while a run is on. */
@Composable internal fun PauseGlyph() {
    val label = tr("مکث", "Pause")
    Canvas(Modifier.size(18.dp).semantics { contentDescription = label }) {
        val w = size.width * .28f
        drawRoundRect(Color.White, Offset(size.width * .14f, 0f), Size(w, size.height), CornerRadius(w / 3))
        drawRoundRect(Color.White, Offset(size.width * .86f - w, 0f), Size(w, size.height), CornerRadius(w / 3))
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Drawing. Everything is in world units: 397 wide, scaled to the canvas width.

private object BoatArt {
    private fun p(d: String): Path = PathParser().parsePathString(d).toPath()

    val playerHull = p("M0 -17 Q8 -14 10 -5 L11 7 Q10 14 4 16 H-4 Q-10 14 -11 7 L-10 -5 Q-8 -14 0 -17Z")
    val playerDeck = p("M0 -13 Q5 -12 7 -7 L6 -2 H-6 L-7 -7Q-5 -12 0 -13Z")
    val playerCabin = p("M-6 -8 Q0 -11 6 -8 L5 -2 H-5Z")
    val playerGlass = p("M-4 -7 H2")
    val playerSeat = p("M-8 1 H8 L7 9 Q0 12 -7 9Z")
    val playerSides = p("M-11 4 H-8 V11 H-11Z M8 4 H11 V11 H8Z")
    val playerStern = p("M-5 13 H5")

    val enemyHull = p("M6 25 L15 21 L24 20 L30 15 L45 17 L51 23 L56 27 L55 40 Q51 46 40 48 L16 46 L7 43 L4 37 L4 29Z")
    val enemySail = p("M23 21 L26 8 L32 3 L35 21Z")
    val enemyCabin = p("M34 18 L44 17 L49 23 L49 31 L34 30Z")
    val enemyHold = p("M13 29 L30 29 L30 40 L12 39Z")
    val enemyWindow = p("M36 23 H44 V28 H36Z")
    val enemyGlint = p("M38 24 H42")
    val enemyStripe = p("M11 40 H26")
    val enemyStripe2 = p("M11 43 H19")
    val enemyMast = p("M31 18 L33 7")

    val buoyBody = Path().apply { addRoundRect(RoundRect(0f, 0f, 25f, 41f, CornerRadius(12.5f))) }
    val buoyStripes = p("M0 12 Q12.5 18 25 12 V19 Q12.5 25 0 19Z M0 26 Q12.5 32 25 26 V33 Q12.5 39 0 33Z")
    val buoyShine = p("M6 5 Q11 1 16 5")
}

private val Ink = Color(0xFF14212B)
private val WaterTop = Color(0xFF079FDA)
private val WaterMid = Color(0xFF0AAFE4)
private val WaterBottom = Color(0xFF079FD8)
private val RippleLight = Color(0xFF92E8FA)
private val RippleDark = Color(0xFF067FBE)
private val Foam = Color(0xFFEFFFFF)
private val FoamBlue = Color(0xFFD8FBFF)

private fun DrawScope.fillStroke(path: Path, fill: Color?, stroke: Color?, width: Float, alpha: Float = 1f) {
    if(fill != null) drawPath(path, fill, alpha = alpha)
    if(stroke != null) drawPath(path, stroke, alpha = alpha, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private val scratch = Path()

private fun DrawScope.drawBoatWorld(game: BoatGame, measurer: TextMeasurer) {
    val k = size.width / BoatWorldWidth
    val h = size.height / k
    scale(k, k, pivot = Offset.Zero) {
        drawWater(game, h)
        game.gates.forEach { drawGateShadow(game, it) }
        drawFoam(game)
        game.enemies.forEach { e ->
            withTransform({ translate(e.x, e.y) }) {
                drawOval(Color(0xFF056B9D), Offset(-23f * e.size / 58f, e.size * .25f), Size(46f * e.size / 58f, 9f * e.size / 58f), alpha = .28f)
            }
        }
        game.gates.forEach { drawGate(game, it) }
        game.enemies.forEach { e ->
            val s = e.size / 58f
            withTransform({
                translate(e.x - e.size / 2f, e.y - e.size / 2f + game.bob(e.phase, 1.3f))
                scale(s, s, pivot = Offset.Zero)
                if(e.facing < 0) scale(-1f, 1f, pivot = Offset(30f, 29f))
                rotate(game.roll(e.phase) * .8f, pivot = Offset(30f, 32f))
            }) { drawEnemyBoat() }
        }
        game.gems.forEach { g ->
            val t = if(g.taken) ((game.clock - g.takenAt) / .45f).coerceIn(0f, 1f) else 0f
            val hover = sin(game.clock * 3.5f + g.x) * 2f
            withTransform({
                translate(g.x, g.y + hover - t * 26f)
                rotate(sin(game.clock * 3.5f + g.x) * 3f, pivot = Offset.Zero)
            }) {
                if(!g.taken) drawCircle(Color.White, 24f, Offset.Zero, alpha = .10f + .06f * sin(game.clock * 5f))
                drawDiamond(Offset.Zero, 37f * (1f + t * .5f), 1f - t)
            }
        }
    }
    // Letters are drawn in screen pixels so the glyphs stay crisp; the boat sails over them.
    drawLetters(game, k, measurer)
    scale(k, k, pivot = Offset.Zero) { drawPlayer(game) }
}

/** A letter rides a small lifebuoy: cream disc, orange ring, dark outline — all alike, whichever comes next. */
private fun DrawScope.drawLetters(game: BoatGame, k: Float, measurer: TextMeasurer) {
    if(game.letters.isEmpty()) return
    val style = TextStyle(fontFamily = EstedadFamily, fontSize = (19f * k).toSp(), fontWeight = FontWeight.Black)
    for(l in game.letters) {
        val t = if(l.taken) ((game.clock - l.takenAt) / .5f).coerceIn(0f, 1f) else 0f
        val alpha = 1f - t
        if(alpha <= 0f) continue
        val bob = sin(game.clock * 2.4f + l.phase) * 1.8f
        val rise = if(l.right) t * 26f else 0f
        val center = Offset(l.x * k, (l.y + bob - rise) * k)
        val grow = when { l.right -> 1f + t * .45f; l.taken -> 1f - t * .45f; else -> 1f }
        val r = 17f * k * grow
        val pulse = .5f + .5f * sin(game.clock * 2.2f + l.phase)
        if(!l.taken) {
            drawOval(Color(0xFF087BB5), Offset(center.x - r * 1.1f, center.y + r * .45f), Size(r * 2.2f, r * .9f), alpha = .26f)
            drawCircle(Color(0xFFA0EAFF), r * (1.18f + .14f * pulse), center, alpha = .32f * (1f - pulse * .6f), style = Stroke(1.3f * k))
        }
        val fill = when {
            l.right -> Color(0xFF34D399)
            l.taken && !l.dissolved -> Color(0xFFFF6B6B)
            else -> Color(0xFFFFFBF0)
        }
        drawCircle(fill, r, center, alpha = alpha)
        drawCircle(Color(0xFFF47A39), r * .8f, center, alpha = .9f * alpha, style = Stroke(2.6f * k * grow))
        drawCircle(Color(0xFF18223D), r, center, alpha = alpha, style = Stroke(2.2f * k))
        val layout = measurer.measure(l.char.toString(), style)
        withTransform({ scale(grow, grow, pivot = center) }) {
            drawText(layout, Color(0xFF18223D), Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f), alpha = alpha)
        }
    }
}

private fun DrawScope.drawWater(game: BoatGame, h: Float) {
    drawRect(Brush.linearGradient(listOf(WaterTop, WaterMid, WaterBottom), Offset(0f, 0f), Offset(BoatWorldWidth * .18f, h)),
        size = Size(BoatWorldWidth, h))
    drawRect(Brush.radialGradient(listOf(Color(0x1F65DCF2), Color(0x091BC3E8), Color(0x14006FBA)), Offset(BoatWorldWidth / 2, h * .46f), h * .72f),
        size = Size(BoatWorldWidth, h))
    // Long swells: broad soft bands that roll down a little slower than the surface, so the water has depth.
    val gap = 150f
    val drift = game.travelled * .55f
    var i = -1
    while(i * gap < h + gap) {
        val base = i * gap + (drift % gap)
        scratch.reset()
        scratch.moveTo(-10f, base)
        var x = -10f
        while(x <= BoatWorldWidth + 10f) {
            scratch.lineTo(x, base + sin(x / 62f + game.clock * .9f + i * 1.7f) * 7f + sin(x / 23f - game.clock * 1.3f) * 2f)
            x += 12f
        }
        scratch.lineTo(BoatWorldWidth + 10f, base + 46f)
        x = BoatWorldWidth + 10f
        while(x >= -10f) {
            scratch.lineTo(x, base + 46f + sin(x / 70f + game.clock * .8f + i) * 6f)
            x -= 14f
        }
        scratch.close()
        drawPath(scratch, if(i % 2 == 0) Color.White else Color(0xFF0679B8), alpha = if(i % 2 == 0) .045f else .05f)
        i++
    }
    // Ripples: short wave strokes riding the surface; each breathes in height and brightness on its own beat.
    for(r in game.ripples) {
        val beat = sin(game.clock * 1.6f + r.phase)
        val amp = 1.6f + 1.4f * (.5f + .5f * beat)
        val len = r.length * (1f + .08f * beat)
        val x0 = r.x - len / 2
        scratch.reset()
        scratch.moveTo(x0, r.y)
        scratch.quadraticTo(x0 + len * .25f, r.y - amp, x0 + len * .5f, r.y)
        scratch.quadraticTo(x0 + len * .75f, r.y + amp, x0 + len, r.y)
        val alpha = if(r.light) .20f + .16f * (.5f + .5f * beat) else .14f + .08f * (.5f - .5f * beat)
        drawPath(scratch, if(r.light) RippleLight else RippleDark, alpha = alpha,
            style = Stroke(if(r.light) .9f else .8f, cap = StrokeCap.Round))
    }
}

private fun DrawScope.drawFoam(game: BoatGame) {
    for(p in game.foam) {
        val life = 1f - p.age / p.life
        drawCircle(if(p.bright) Foam else FoamBlue, p.radius * (1f + p.age * .9f), Offset(p.x, p.y), alpha = (life * .85f).coerceIn(0f, 1f))
    }
}

private fun DrawScope.drawGateShadow(game: BoatGame, gate: BoatGate) {
    val y = gate.y
    for((bx, n) in listOf(BoatGate.LEFT_BUOY to 0f, BoatGate.RIGHT_BUOY to 1.3f)) {
        val pulse = .5f + .5f * sin(game.clock * 2.2f + n)
        drawOval(Color(0xFF087BB5), Offset(bx - 14f, y + 40f), Size(28f, 14f), alpha = .28f)
        drawOval(Color(0xFFA0EAFF), Offset(bx - 17f - pulse * 4f, y + 39f - pulse * 1.5f), Size(34f + pulse * 8f, 16f + pulse * 3f),
            alpha = .34f * (1f - pulse * .6f), style = Stroke(1.3f))
    }
}

private fun DrawScope.drawGate(game: BoatGame, gate: BoatGate) {
    val y = gate.y
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF669D8B), Color(0xFF2D666B)), y + 16f, y + 31f), Offset(154f, y + 16f), Size(89f, 15f), CornerRadius(4f))
    drawRoundRect(Color(0xFF18243A), Offset(154f, y + 16f), Size(89f, 15f), CornerRadius(4f), style = Stroke(2.4f))
    drawRoundRect(Color(0xFF7BC7A9), Offset(160f, y + 19f), Size(77f, 5f), CornerRadius(2f), alpha = .86f)
    drawLine(Color(0xFF17394B), Offset(159f, y + 27f), Offset(239f, y + 27f), 2f, alpha = .72f)
    for(px in listOf(155f, 237f)) {
        drawRoundRect(Color(0xFF20334A), Offset(px, y + 15f), Size(7f, 18f), CornerRadius(2f))
        drawRoundRect(Color(0xFF111D32), Offset(px, y + 15f), Size(7f, 18f), CornerRadius(2f), style = Stroke(1.5f))
    }
    if(gate.threaded) {
        val t = ((y - game.playerY) / 60f).coerceIn(0f, 1f)
        drawRoundRect(Color(0xFFFFDF35), Offset(152f, y + 14f), Size(93f, 19f), CornerRadius(5f), alpha = .8f * (1f - t), style = Stroke(3f))
    }
    for((bx, n) in listOf(135f to 0f, 239f to 1.3f)) {
        withTransform({ translate(bx, y + game.bob(n, 1.6f)); rotate(game.roll(n) * 1.5f, pivot = Offset(12.5f, 36f)) }) {
            drawPath(BoatArt.buoyBody, Color(0xFFF8FBFF))
            clipPath(BoatArt.buoyBody) { drawPath(BoatArt.buoyStripes, Color(0xFFF47A39)) }
            drawRoundRect(Color(0xFF18223D), Offset(.8f, .8f), Size(23.4f, 39.4f), CornerRadius(11.7f), style = Stroke(2.1f))
            drawPath(BoatArt.buoyShine, Color.White, alpha = .85f, style = Stroke(2f, cap = StrokeCap.Round))
        }
    }
}

private fun DrawScope.drawEnemyBoat() {
    fillStroke(BoatArt.enemyHull, Color(0xFF293A42), Ink, 2.5f)
    fillStroke(BoatArt.enemySail, Color(0xFF40545D), Ink, 2.2f)
    fillStroke(BoatArt.enemyCabin, Color(0xFF33464E), Ink, 1.7f)
    fillStroke(BoatArt.enemyHold, Color(0xFF202F37), null, 0f)
    fillStroke(BoatArt.enemyWindow, Color(0xFFB28834), Color(0xFF18232B), 1f)
    fillStroke(BoatArt.enemyGlint, null, Color(0xFFF4CF58), 1f)
    fillStroke(BoatArt.enemyStripe, null, Color(0xFFE68B38), 2f)
    fillStroke(BoatArt.enemyStripe2, null, Color(0xFFE5DDD0), 1.3f, .85f)
    fillStroke(BoatArt.enemyMast, null, Color(0xFF71858A), 1.3f, .7f)
}

private fun DrawScope.drawPlayer(game: BoatGame) {
    val px = game.playerX
    val py = game.playerY
    val v = game.speed()
    val crashed = game.phase == BoatPhase.OVER
    // The V of the wake: two arms from the stern that open wider and longer with speed and trail the turn.
    if(!crashed) {
        val len = 34f + v * .2f
        val lag = -game.playerVx * .09f
        for(side in listOf(-1f, 1f)) {
            scratch.reset()
            scratch.moveTo(px + side * 6f, py + 12f)
            scratch.quadraticTo(px + side * 10f + lag * .5f, py + 12f + len * .5f, px + side * (12f + len * .32f) + lag, py + 12f + len)
            drawPath(scratch, Foam, alpha = .5f, style = Stroke(2.3f, cap = StrokeCap.Round))
        }
        // Churned water right behind the stern.
        drawOval(Foam, Offset(px - 7f + lag * .2f, py + 12f), Size(14f, 10f + v * .03f), alpha = .55f)
        // Bow spray, flickering a little.
        val flick = .5f + .5f * sin(game.clock * 13f)
        scratch.reset()
        scratch.moveTo(px - 9f, py - 9f)
        scratch.quadraticTo(px, py - 24f - v * .015f - flick * 1.5f, px + 9f, py - 9f)
        drawPath(scratch, Foam, alpha = .45f + .25f * flick, style = Stroke(2.2f, cap = StrokeCap.Round))
    }
    drawOval(Color(0xFF0674AE), Offset(px - 14f, py), Size(28f, 18f), alpha = .29f)
    val sink = if(crashed) ((game.clock - game.crashAt) * 2.5f).coerceIn(0f, 1f) else 0f
    withTransform({
        translate(px, py + game.bob(0f, 1.6f))
        rotate(game.tilt + game.roll(.6f) * .6f + sink * 18f, pivot = Offset(0f, 2f))
        scale(1f - sink * .08f, 1f - sink * .08f, pivot = Offset.Zero)
    }) {
        val a = 1f - sink * .25f
        fillStroke(BoatArt.playerHull, Color(0xFFFFBD08), Color(0xFF182431), 2.5f, a)
        drawPath(BoatArt.playerDeck, Color(0xFFE99016), alpha = .78f * a)
        fillStroke(BoatArt.playerCabin, Color(0xFF354047), Color(0xFF17222B), 1.5f, a)
        drawPath(BoatArt.playerGlass, Color(0xFFB2E6D5), alpha = .85f * a, style = Stroke(1.2f, cap = StrokeCap.Round))
        fillStroke(BoatArt.playerSeat, Color(0xFFFFCF24), Color(0xFFE49000), 1f, a)
        fillStroke(BoatArt.playerSides, Color(0xFF28343C), Color(0xFF141D25), 1f, a)
        drawPath(BoatArt.playerStern, Color(0xFFD77B08), alpha = a, style = Stroke(1.4f, cap = StrokeCap.Round))
    }
}

private fun DrawScope.drawDiamond(center: Offset, size: Float, alpha: Float) {
    if(alpha <= 0f) return
    val half = size / 2
    val inner = half * .58f
    fun diamond(r: Float) = Path().apply {
        moveTo(center.x, center.y - r); lineTo(center.x + r, center.y); lineTo(center.x, center.y + r); lineTo(center.x - r, center.y); close()
    }
    fillStroke(diamond(half), Color(0xFFFFBD08), Color(0xFF60420A), maxOf(1.5f, size * .075f), alpha)
    fillStroke(diamond(inner), Color(0xFFFFDF26), Color(0xFFE38908), maxOf(1f, size * .045f), alpha)
    val glint = Path().apply {
        moveTo(center.x - inner * .45f, center.y); lineTo(center.x, center.y - inner * .45f); lineTo(center.x + inner * .45f, center.y)
    }
    drawPath(glint, Color(0xFFFFF39B), alpha = .9f * alpha, style = Stroke(maxOf(1f, size * .055f), cap = StrokeCap.Round))
}
