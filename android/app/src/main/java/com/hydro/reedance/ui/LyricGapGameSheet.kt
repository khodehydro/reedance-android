package com.hydro.reedance.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.s
import com.hydro.reedance.domain.*
import kotlinx.coroutines.delay

private val GapTint = UiTint.Purple
private val GapDeep = Color(0xFF4B2FC0)
private val GapShape = RoundedCornerShape(20.dp)

private fun GapLevel.tint(): Color = when(this) { GapLevel.Easy -> UiTint.Green; GapLevel.Medium -> UiTint.Amber; GapLevel.Hard -> UiTint.Red }

/** Song tab entry for "Listen and fill in" (below the essentials entry). */
/** [needsAudio]: the song's audio was removed (part C) — the entry stays, and a tap downloads the audio. */
@Composable internal fun GapGameEntry(needsAudio: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val title = tr("گوش بده و کامل کن", "Listen and fill in")
    val note = tr("آهنگ پخش می‌شه و آخر هر خطی که جای خالی داره صبر می‌کنه تا کاملش کنی",
        "The song plays and pauses at the end of each line with a gap until you complete it")
    val shown = if(needsAudio) tr("این بازی صوت آهنگ رو لازم داره · دانلود صوت", "This game needs the song's audio · Download audio") else note
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$title، $shown" },
        shape = InsetControlShape, color = GapTint.copy(alpha = .12f), contentColor = colors.onSurface) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(GapTint), contentAlignment = Alignment.Center) {
                AppIcon(UiIcons.PencilFilled, null, Modifier.size(18.dp), tint = Color.White)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(shown, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

/**
 * The game (LyricGapGame.kt): choose a level, then the song plays and stops at the end of each line that still has a
 * gap; fill it (choices or typing) and the song goes on. [lineLimit] keeps a preview to its free lines.
 * A full-screen sheet: its wash runs behind the status bar while everything else keeps clear of the system bars
 * (and of the keyboard when typing on the hard level). Inside a level, «بازگشت» (the top button or the system back)
 * goes one step back to the levels; only on the levels does it close the sheet.
 */
@Composable internal fun LyricGapGameSheet(model: AppModel, lesson: JsonObject, lineLimit: Int, onDismiss: () -> Unit) {
    val songId = lesson.s("songId")
    val locale = lesson.s("locale")
    var level by remember(songId) { mutableStateOf<GapLevel?>(null) }
    DisposableEffect(songId) { onDispose { model.gapStop.value = null; model.pause() } }
    val toLevels: () -> Unit = { model.pause(); model.gapStop.value = null; level = null }
    ReedanceBottomSheet(onDismiss, fullScreen = true) {
        // Registered after the sheet's own back callback, so it comes first while a level is open.
        BackHandler(enabled = level != null, onBack = toLevels)
        val dismissSheet = LocalSheetDismiss.current
        val colors = MaterialTheme.colorScheme
        val dark = colors.background.luminance() < .5f
        val reduced = LocalReducedMotion.current
        val playing by model.playing.collectAsStateWithLifecycle()
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(320.dp).background(Brush.verticalGradient(
                listOf(GapTint.copy(alpha = if(dark) .30f else .16f), GapTint.copy(alpha = 0f)))))
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                val chosen = level
                GapTopBar(lesson, playing = playing, inLevel = chosen != null,
                    onClose = { dismissSheet {} }, onBack = toLevels,
                    onPlay = { if(playing) model.pause() else model.playGapGame(songId, null) })
                Crossfade(chosen, Modifier.weight(1f).fillMaxWidth(), animationSpec = if(reduced) snap() else tween(220), label = "gap-level") { shown ->
                    if(shown == null) GapLevelPicker(lesson, lineLimit) { level = it }
                    // While it fades out after «بازگشت», the old level must not start the song again.
                    else GapGamePlay(model, lesson, songId, locale, shown, lineLimit, playing, active = level == shown, onLevels = toLevels)
                }
            }
        }
    }
}

/**
 * The sheet's top: a drag handle, the game and the song's name. On the levels: «بستن». Inside a level: «بازگشت» to
 * the levels (one step back, the sheet stays open) and a play/pause button.
 */
@Composable private fun GapTopBar(lesson: JsonObject, playing: Boolean, inLevel: Boolean, onClose: () -> Unit, onBack: () -> Unit, onPlay: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(colors.onSurface.copy(alpha = .25f)))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if(inLevel) PressIconButton(onBack, Modifier.size(48.dp)) {
                AppIcon(UiIcons.Back, tr("بازگشت به انتخاب سطح", "Back to levels"), Modifier.size(22.dp), tint = colors.onSurface)
            } else PressIconButton(onClose, Modifier.size(48.dp)) {
                AppIcon(UiIcons.ChevronDown, tr("بستن", "Close"), Modifier.size(22.dp), tint = colors.onSurface)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("گوش بده و کامل کن", "Listen and fill in"), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val song = lesson.s("title")
                if(song.isNotBlank()) MarqueeText(song, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            if(inLevel) PressIconButton(onPlay, Modifier.size(48.dp)) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(GapTint), contentAlignment = Alignment.Center) {
                    AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, if(playing) tr("توقف", "Pause") else tr("پخش", "Play"),
                        Modifier.size(16.dp), tint = Color.White)
                }
            } else Spacer(Modifier.size(48.dp))
        }
    }
}

@Composable private fun GapLevelPicker(lesson: JsonObject, lineLimit: Int, onPick: (GapLevel) -> Unit) {
    val colors = MaterialTheme.colorScheme
    // How many gaps each level has in this song (a preview counts only its free lines).
    val counts = remember(lesson, lineLimit) { GapLevel.entries.associateWith { level -> gapLines(lesson, level, lineLimit).sumOf { it.gaps.size } } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // The banner: what the game is about.
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(GapTint, GapDeep)))) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
                    AppIcon(UiIcons.PencilFilled, null, Modifier.size(22.dp), tint = Color.White)
                }
                Text(tr("کلمه‌های جاافتاده رو پیدا کن", "Find the missing words"), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black, color = Color.White)
                Text(tr("آهنگ پخش می‌شه و آخر هر خطی که جای خالی داره صبر می‌کنه تا کاملش کنی. وقتی همهٔ جاهای خالی اون خط پر شد، آهنگ ادامه پیدا می‌کنه.",
                    "The song plays and pauses at the end of each line with a gap until you complete it. Once every gap in that line is filled, the song goes on."),
                    style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .88f))
            }
        }
        // How it goes, in three steps.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GapStep(UiIcons.HeadphonesFilled, tr("گوش بده", "Listen"), Modifier.weight(1f))
            GapStep(UiIcons.PauseFilled, tr("آخر خط صبر می‌کنه", "Pauses at the line's end"), Modifier.weight(1f))
            GapStep(UiIcons.PencilFilled, tr("جای خالی رو پر کن", "Fill the gap"), Modifier.weight(1f))
        }
        Text(tr("سطح رو انتخاب کن", "Pick a level"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        // Only the levels the pack has (ANDROID_PACKS_HANDOFF_FA.md §B8): the app hides no word of its own.
        GapLevel.entries.filter { (counts[it] ?: 0) > 0 }.forEach { level ->
            val tint = level.tint()
            val count = counts[level] ?: 0
            val label = tr(level.labelFa, level.labelEn)
            val note = tr(level.noteFa, level.noteEn)
            Surface(onClick = { onPick(level) }, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label، $note" },
                shape = GapShape, color = colors.surfaceContainerHigh, contentColor = colors.onSurface, enabled = count > 0) {
                Row(Modifier.fillMaxWidth().padding(14.dp).alpha(if(count > 0) 1f else .45f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    // Difficulty as one, two or three filled bars.
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(tint.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                                repeat(3) { bar ->
                                    Box(Modifier.size(6.dp, (10 + bar * 6).dp).clip(CircleShape)
                                        .background(if(bar <= level.ordinal) tint else tint.copy(alpha = .25f)))
                                }
                            }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            if(level.typing) GapPill(tr("تایپی", "Typing"), tint)
                        }
                        Text(note, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Text(if(count > 0) tr("${appNumber(count)} جای خالی", if(count == 1) "1 gap" else "$count gaps")
                            else tr("این آهنگ هنوز جای خالی نداره", "No gaps in this song yet"),
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = tint)
                    }
                    AppIcon(UiIcons.ChevronForward, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable private fun GapStep(icon: Int, label: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.clip(GapShape).background(colors.surfaceContainerHigh).padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(GapTint.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
            AppIcon(icon, null, Modifier.size(17.dp), tint = GapTint)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            maxLines = 2, minLines = 2)
    }
}

@Composable private fun GapPill(label: String, tint: Color) {
    Text(label, Modifier.clip(CircleShape).background(tint.copy(alpha = .14f)).padding(horizontal = 8.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = tint, maxLines = 1)
}

@Composable private fun GapGamePlay(model: AppModel, lesson: JsonObject, songId: String, locale: String, level: GapLevel, lineLimit: Int,
    playing: Boolean, active: Boolean, onLevels: () -> Unit) {
    val stillActive by rememberUpdatedState(active)
    val colors = MaterialTheme.colorScheme
    val lines = remember(lesson, level, lineLimit) { gapLines(lesson, level, lineLimit) }
    var game by remember(lines) { mutableStateOf(GapGame.start(lines)) }
    var typed by remember(game.lineIndex, game.currentGap) { mutableStateOf("") }
    var wrong by remember(game.lineIndex, game.currentGap) { mutableStateOf<String?>(null) }
    // Choices already tried for this gap: they turn red and can't be picked again.
    var tried by remember(game.lineIndex, game.currentGap) { mutableStateOf(emptySet<String>()) }
    val listState = rememberLazyListState()
    // Where the song stops: the end of the current line while it has a gap.
    LaunchedEffect(game.lineIndex, game.currentGap) {
        model.gapStop.value = lines.getOrNull(game.lineIndex)?.takeIf { game.currentGap != null }?.endMs
    }
    // Start: from the beginning of the song.
    LaunchedEffect(lines) { model.playGapGame(songId, 0L) }
    // A line completed: on to the next, and the song goes on from where it stopped.
    LaunchedEffect(game.lineIndex, game.currentGap == null) {
        if(game.currentGap == null && game.lineIndex < lines.size) {
            delay(250)
            game = game.advance()
            if(stillActive) model.playGapGame(songId, null)
        }
    }
    LaunchedEffect(game.lineIndex) { if(game.lineIndex < lines.size) listState.animateScrollToItem(game.lineIndex.coerceAtLeast(0)) }

    val tint = level.tint()
    val right = game.filled.count { it !in game.missed }
    Column(Modifier.fillMaxSize()) {
        // The level, the score so far and the progress.
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.clip(CircleShape).background(tint.copy(alpha = .14f)).padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(tint))
                    Text(tr("سطح ${level.labelFa}", "${level.labelEn} level"), style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold, color = tint, maxLines = 1)
                }
                GapCount(UiIcons.CheckFilled, right, ReviewGreen, tr("درست از بار اول", "Right first time"))
                GapCount(UiIcons.Bulb, game.missed.size, UiTint.Orange, tr("با کمک یا اشتباه", "Missed or helped"))
                Spacer(Modifier.weight(1f))
                PressTextButton(onLevels) { Text(tr("تغییر سطح", "Change level"), fontWeight = FontWeight.Bold, color = GapTint) }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator({ if(game.totalGaps == 0) 1f else game.filled.size / game.totalGaps.toFloat() },
                    Modifier.weight(1f).height(8.dp).clip(CircleShape), color = GapTint, trackColor = GapTint.copy(alpha = .15f),
                    strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
                Text(tr("${appNumber(game.filled.size)} از ${appNumber(game.totalGaps)}", "${game.filled.size}/${game.totalGaps}"),
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = colors.onSurfaceVariant, maxLines = 1)
            }
        }
        if(game.finished) {
            GapGameFinished(game, right, onAgain = { game = GapGame.start(lines); model.playGapGame(songId, 0L) }, onLevels = onLevels)
            return@Column
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(lines, key = { _, line -> line.lineId }) { index, line ->
                GapLineRow(line, index, game, current = index == game.lineIndex)
            }
        }
        val gap = game.currentGap
        val line = lines.getOrNull(game.lineIndex)
        if(gap != null && line != null) {
            val submit: (String) -> Unit = { given ->
                val (next, correct) = game.answer(given, locale)
                game = next
                if(!correct) { wrong = given; tried = tried + given }
            }
            // The answer panel: rounded on top, above the navigation bar (or the keyboard).
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = colors.surfaceContainerHigh, contentColor = colors.onSurface) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GapStatus(playing, wrong)
                    if(level.typing) {
                        PracticeTypingField(typed, true) { typed = it }
                        PressButton({ submit(typed) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = typed.isNotBlank(),
                            shape = InsetControlShape, colors = ButtonDefaults.buttonColors(containerColor = GapTint, contentColor = Color.White)) {
                            Text(tr("بررسی", "Check"), fontWeight = FontWeight.Bold)
                        }
                    } else {
                        val choices = remember(line, gap) { gapChoices(line, gap, locale) }
                        // Song-language words: always left to right, the same places in either interface language.
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                choices.chunked(2).forEach { row ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        row.forEach { choice -> GapChoice(choice, choice in tried, Modifier.weight(1f)) { submit(choice) } }
                                        if(row.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GapTool(UiIcons.Replay5, tr("دوباره بشنوم", "Replay line"), Modifier.weight(1f)) { model.playGapGame(songId, line.startMs) }
                        GapTool(UiIcons.Bulb, tr("نشونم بده", "Show me"), Modifier.weight(1f)) { game = game.reveal() }
                    }
                }
            }
        }
    }
}

/** A small count beside the level: an icon in its colour and the number. */
@Composable private fun GapCount(icon: Int, value: Int, tint: Color, label: String) {
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "$label: $value" }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        AppIcon(icon, null, Modifier.size(14.dp), tint = tint)
        Text(appNumber(value), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = tint, maxLines = 1)
    }
}

/** What's happening now: the song is playing (a pulsing wave), it's your turn, or the last answer wasn't it. */
@Composable private fun GapStatus(playing: Boolean, wrong: String?) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val pulse = if(playing && !reduced) {
        val transition = rememberInfiniteTransition(label = "gap-status")
        transition.animateFloat(.45f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "gap-pulse").value
    } else 1f
    val tint = when { wrong != null -> UiTint.Red; playing -> GapTint; else -> ReviewGreen }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(tint.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
            AppIcon(when { wrong != null -> UiIcons.Replay5; playing -> UiIcons.WaveformFilled; else -> UiIcons.PencilFilled }, null,
                Modifier.size(15.dp).alpha(pulse), tint = tint)
        }
        Text(when {
            wrong != null -> tr("«${BidiText.isolate(wrong)}» نبود؛ یه بار دیگه گوش بده.", "Not “$wrong”. Listen once more.")
            playing -> tr("گوش بده… آهنگ آخر خطِ مشخص‌شده صبر می‌کنه.", "Listen… the song pauses at the end of the highlighted line.")
            else -> tr("جای خالیِ مشخص‌شده رو پر کن.", "Fill in the highlighted gap.")
        }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
            color = if(wrong != null) UiTint.Red else colors.onSurface)
    }
}

/** One of the four choices: a white tile with a purple edge; a tried wrong one turns soft red and stays put. */
@Composable private fun GapChoice(choice: String, tried: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val fill by animateColorAsState(if(tried) UiTint.Red.copy(alpha = .12f).compositeOver(colors.surface) else colors.surface,
        if(reduced) snap() else tween(200), label = "gap-choice")
    Surface(onClick = onClick, modifier = modifier.heightIn(min = 52.dp), enabled = !tried, shape = InsetControlShape, color = fill,
        contentColor = if(tried) UiTint.Red else colors.onSurface,
        border = BorderStroke(1.5.dp, if(tried) UiTint.Red.copy(alpha = .45f) else GapTint.copy(alpha = .35f))) {
        Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(choice, style = MaterialTheme.typography.titleMedium.target(), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** «دوباره بشنوم» / «نشونم بده»: quiet tinted buttons under the answers. */
@Composable private fun GapTool(icon: Int, label: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier.heightIn(min = 44.dp), shape = CircleShape, color = GapTint.copy(alpha = .10f), contentColor = GapTint) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            AppIcon(icon, null, Modifier.size(16.dp), tint = GapTint)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/**
 * One lyric line: the current one on a card with a purple edge (its next gap outlined), finished lines with the words
 * found in green (shown ones in orange) and their meaning under them, lines still to come faded.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun GapLineRow(line: GapLine, index: Int, game: GapGame, current: Boolean) {
    val colors = MaterialTheme.colorScheme
    val fa = LocalFa.current
    val done = index < game.lineIndex || line.gaps.isEmpty()
    val upcoming = !done && !current
    val background = when {
        current -> colors.surface
        done && line.gaps.isNotEmpty() -> colors.surfaceContainer.copy(alpha = .7f)
        else -> Color.Transparent
    }
    Column(Modifier.fillMaxWidth().clip(GapShape).background(background)
        .then(if(current) Modifier.border(1.5.dp, GapTint.copy(alpha = .55f), GapShape) else Modifier)
        .padding(horizontal = 14.dp, vertical = if(current) 14.dp else 10.dp).alpha(if(upcoming) .55f else 1f),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val style = (if(current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge).target()
                line.tokens.forEach { token ->
                    val key = index to token.index
                    if(!token.gap || key in game.filled) {
                        val missed = token.gap && key in game.missed
                        val found = if(token.gap) Modifier.clip(RoundedCornerShape(6.dp))
                            .background((if(missed) UiTint.Orange else ReviewGreen).copy(alpha = .14f)).padding(horizontal = 5.dp) else Modifier
                        Text(token.surface, found, style = style,
                            fontWeight = if(token.gap || current) FontWeight.Bold else FontWeight.Normal,
                            color = when { !token.gap -> colors.onSurface; missed -> UiTint.Orange; else -> ReviewGreen })
                    } else {
                        val next = current && game.currentGap?.index == token.index
                        Box(Modifier.widthIn(min = 48.dp).height(if(current) 30.dp else 26.dp).clip(RoundedCornerShape(8.dp))
                            .background(if(next) GapTint.copy(alpha = .16f) else colors.surfaceContainerHighest)
                            .then(if(next) Modifier.border(2.dp, GapTint, RoundedCornerShape(8.dp)) else Modifier),
                            contentAlignment = Alignment.Center) {
                            Text("·".repeat(token.surface.count(Char::isLetterOrDigit).coerceIn(2, 10)), Modifier.padding(horizontal = 8.dp),
                                color = if(next) GapTint else colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        // A finished line shows its meaning, in its own reading direction.
        if(done && line.gaps.isNotEmpty()) {
            val persian = if(fa) line.translationFa.isNotBlank() else line.translationEn.isBlank()
            val meaning = if(persian) line.translationFa else line.translationEn
            if(meaning.isNotBlank()) PersianText(meaning, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, persian = persian)
        }
    }
}

/** The end: the score on a ring, one to three stars, what went right and what needed help, and the next steps. */
@Composable private fun GapGameFinished(game: GapGame, right: Int, onAgain: () -> Unit, onLevels: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val score = game.score
    val stars = when { score >= 90 -> 3; score >= 60 -> 2; else -> 1 }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = { score / 100f }, modifier = Modifier.fillMaxSize(), color = GapTint,
                trackColor = GapTint.copy(alpha = .15f), strokeWidth = 12.dp, strokeCap = StrokeCap.Round, gapSize = 0.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(appNumber(score), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = GapTint)
                Text(tr("از ۱۰۰", "of 100"), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
        }
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "$stars/3" }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { star -> AppIcon(UiIcons.StarFilled, null, Modifier.size(30.dp), tint = if(star < stars) UiTint.Amber else colors.surfaceContainerHighest) }
        }
        Text(when(stars) { 3 -> tr("عالی بود!", "Excellent!"); 2 -> tr("آفرین، خوب بود!", "Nicely done!")
            else -> tr("تموم شد! یه بار دیگه امتحانش کن", "Done! Give it another go") },
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GapStat(appNumber(right), tr("درست از بار اول", "Right first time"), ReviewGreen, Modifier.weight(1f))
            GapStat(appNumber(game.missed.size), tr("با کمک یا اشتباه", "Missed or helped"), UiTint.Orange, Modifier.weight(1f))
            GapStat(appNumber(game.totalGaps), tr("جای خالی", "Gaps"), GapTint, Modifier.weight(1f))
        }
        PressButton(onAgain, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = InsetControlShape,
            colors = ButtonDefaults.buttonColors(containerColor = GapTint, contentColor = Color.White)) {
            AppIcon(UiIcons.Repeat, null, Modifier.size(18.dp), tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(tr("دوباره", "Play again"), fontWeight = FontWeight.Bold)
        }
        PressTextButton(onLevels, Modifier.fillMaxWidth()) { Text(tr("یه سطح دیگه", "Another level"), fontWeight = FontWeight.Bold, color = GapTint) }
    }
}

@Composable private fun GapStat(value: String, label: String, tint: Color, modifier: Modifier) {
    Column(modifier.clip(GapShape).background(tint.copy(alpha = .10f)).padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = tint)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            maxLines = 2, minLines = 2)
    }
}
