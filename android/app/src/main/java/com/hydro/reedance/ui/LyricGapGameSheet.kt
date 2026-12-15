package com.hydro.reedance.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.s
import com.hydro.reedance.domain.*
import kotlinx.coroutines.delay

private val GapTint = UiTint.Purple

/** Song tab entry for "Complete while playing" (below the essentials entry). */
@Composable internal fun GapGameEntry(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val title = tr("کامل کن و گوش بده", "Fill in while it plays")
    val note = tr("آهنگ پخش می‌شه و سر جاهای خالی صبر می‌کنه", "The song plays and waits at each gap")
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$title، $note" },
        shape = InsetControlShape, color = GapTint.copy(alpha = .12f), contentColor = colors.onSurface) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(GapTint), contentAlignment = Alignment.Center) {
                AppIcon(UiIcons.PencilFilled, null, Modifier.size(18.dp), tint = Color.White)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(note, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

/**
 * The game (LyricGapGame.kt): choose a level, then the song plays and stops at the end of each line that still has a
 * gap; fill it (choices or typing) and the song goes on. [lineLimit] keeps a preview to its free lines.
 */
@Composable internal fun LyricGapGameSheet(model: AppModel, lesson: JsonObject, lineLimit: Int, onDismiss: () -> Unit) {
    val songId = lesson.s("songId")
    val locale = lesson.s("locale")
    var level by remember(songId) { mutableStateOf<GapLevel?>(null) }
    DisposableEffect(songId) { onDispose { model.gapStop.value = null; model.pause() } }
    ReedanceBottomSheet(onDismiss, fullScreen = true) {
        val chosen = level
        if(chosen == null) GapLevelPicker { level = it }
        else key(chosen) { GapGamePlay(model, lesson, songId, locale, chosen, lineLimit, onLevels = { model.pause(); model.gapStop.value = null; level = null }) }
    }
}

@Composable private fun GapLevelPicker(onPick: (GapLevel) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("کامل کن و گوش بده", "Fill in while it plays"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(tr("آهنگ پخش می‌شه و آخر هر خطی که جای خالی داره صبر می‌کنه تا کاملش کنی. سطح رو انتخاب کن:",
            "The song plays and waits at the end of each line with a gap until you fill it. Pick a level:"),
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        GapLevel.entries.forEach { level ->
            val tint = when(level) { GapLevel.Easy -> UiTint.Green; GapLevel.Medium -> UiTint.Amber; GapLevel.Hard -> UiTint.Red }
            Surface(onClick = { onPick(level) }, modifier = Modifier.fillMaxWidth(), shape = InsetControlShape, color = tint.copy(alpha = .12f)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(tint))
                    Column(Modifier.weight(1f)) {
                        Text(tr(level.labelFa, level.labelEn), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(tr(level.noteFa, level.noteEn), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable private fun GapGamePlay(model: AppModel, lesson: JsonObject, songId: String, locale: String, level: GapLevel, lineLimit: Int, onLevels: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val lines = remember(lesson, level, lineLimit) { gapLines(lesson, level, lineLimit) }
    var game by remember(lines) { mutableStateOf(GapGame.start(lines)) }
    var typed by remember(game.lineIndex, game.currentGap) { mutableStateOf("") }
    var wrong by remember(game.lineIndex, game.currentGap) { mutableStateOf<String?>(null) }
    val playing by model.playing.collectAsStateWithLifecycle()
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
            model.playGapGame(songId, null)
        }
    }
    LaunchedEffect(game.lineIndex) { if(game.lineIndex < lines.size) listState.animateScrollToItem(game.lineIndex.coerceAtLeast(0)) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("سطح ${level.labelFa}", "${level.labelEn} level"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(tr("${appNumber(game.filled.size)} از ${appNumber(game.totalGaps)}", "${game.filled.size}/${game.totalGaps}"),
                style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            PressTextButton(onLevels) { Text(tr("تغییر سطح", "Change level")) }
        }
        LinearProgressIndicator({ if(game.totalGaps == 0) 1f else game.filled.size / game.totalGaps.toFloat() },
            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)), color = GapTint, trackColor = GapTint.copy(alpha = .15f))
        if(game.finished) {
            GapGameFinished(game, onAgain = { game = GapGame.start(lines); model.playGapGame(songId, 0L) }, onLevels = onLevels)
            return@Column
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(lines, key = { _, line -> line.lineId }) { index, line ->
                GapLineRow(line, index, game, current = index == game.lineIndex)
            }
        }
        val gap = game.currentGap
        val line = lines.getOrNull(game.lineIndex)
        if(gap != null && line != null) Surface(Modifier.fillMaxWidth(), shape = InsetControlShape, color = colors.surfaceVariant.copy(alpha = .6f)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if(playing) tr("گوش بده… آخر خط صبر می‌کنم.", "Listen… I'll wait at the end of the line.")
                    else tr("جای خالی رو پر کن", "Fill in the gap"), style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                wrong?.let { Text(tr("«$it» نبود؛ دوباره گوش بده.", "Not “$it”. Listen again."), style = MaterialTheme.typography.bodySmall, color = colors.error) }
                val submit: (String) -> Unit = { given ->
                    val (next, right) = game.answer(given, locale)
                    game = next
                    if(!right) wrong = given
                }
                if(level.typing) {
                    PracticeTypingField(typed, true) { typed = it }
                    Action(tr("بررسی", "Check"), Modifier.fillMaxWidth(), enabled = typed.isNotBlank()) { submit(typed) }
                } else {
                    val choices = remember(line, gap) { gapChoices(lines, line, gap, locale) }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        choices.chunked(2).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { choice ->
                                    Surface(onClick = { submit(choice) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        shape = InsetControlShape, color = colors.surface, border = BorderStroke(1.dp, GapTint.copy(alpha = .35f))) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(choice, Modifier.padding(8.dp), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                                        }
                                    }
                                }
                                if(row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PressTextButton({
                        val start = line.startMs
                        model.playGapGame(songId, start)
                    }) { Text(tr("دوباره بشنوم", "Replay line")) }
                    PressTextButton({ game = game.reveal() }) { Text(tr("نشونم بده", "Show me")) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun GapLineRow(line: GapLine, index: Int, game: GapGame, current: Boolean) {
    val colors = MaterialTheme.colorScheme
    val done = index < game.lineIndex || line.gaps.isEmpty()
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth().clip(InsetControlShape)
            .background(if(current) GapTint.copy(alpha = .10f) else Color.Transparent).padding(horizontal = 10.dp, vertical = 8.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                line.tokens.forEach { token ->
                    val key = index to token.index
                    if(!token.gap || key in game.filled) {
                        val missed = token.gap && key in game.missed
                        Text(token.surface, style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if(token.gap) FontWeight.Bold else FontWeight.Normal,
                            color = when { !token.gap -> if(done || current) colors.onSurface else colors.onSurfaceVariant
                                missed -> UiTint.Orange; else -> ReviewGreen })
                    } else {
                        val next = current && game.currentGap?.index == token.index
                        Box(Modifier.widthIn(min = 44.dp).height(26.dp).clip(RoundedCornerShape(6.dp))
                            .background(if(next) GapTint.copy(alpha = .22f) else colors.surfaceVariant)
                            .then(if(next) Modifier.border(1.5.dp, GapTint, RoundedCornerShape(6.dp)) else Modifier)) {
                            Text("·".repeat(token.surface.count(Char::isLetterOrDigit).coerceIn(2, 10)), Modifier.align(Alignment.Center).padding(horizontal = 6.dp),
                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun GapGameFinished(game: GapGame, onAgain: () -> Unit, onLevels: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("آفرین! تموم شد", "Well done!"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(tr("امتیاز: ${appNumber(game.score)} از ۱۰۰", "Score: ${game.score}/100"), style = MaterialTheme.typography.titleLarge, color = GapTint)
        Action(tr("دوباره", "Play again"), Modifier.fillMaxWidth(), onClick = onAgain)
        PressTextButton(onLevels) { Text(tr("یه سطح دیگه", "Another level")) }
    }
}
