package com.hydro.reedance.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hydro.reedance.R
import com.hydro.reedance.domain.BidiText
import com.hydro.reedance.domain.BoardElement
import com.hydro.reedance.domain.BoardItem
import com.hydro.reedance.domain.BoardState
import com.hydro.reedance.domain.ClassMotion
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/*
 * The song class whiteboard (SONG_CLASS_FA.md §6.2–§6.4): native Compose, laid out top to bottom in `show` order
 * (the data has no coordinates or colours), flat — off-white in the light theme, graphite in the dark one, no
 * gradients, no heavy shadows — with a marker-yellow highlight. Song-language text is drawn in a slightly
 * handwritten but legible face (Patrick Hand; Russian keeps Manrope, Korean the system font) and runs left to
 * right; Persian text uses the app font and runs right to left.
 */

internal val ClassHandFamily = FontFamily(Font(R.font.patrick_hand, FontWeight.Normal))

@Immutable internal data class BoardColors(val surface: Color, val card: Color, val ink: Color, val muted: Color, val marker: Color,
    val accent: Color, val line: Color, val good: Color, val bad: Color, val eraser: Color)

@Composable internal fun boardColors(): BoardColors =
    if(MaterialTheme.colorScheme.background.luminance() < .5f) BoardColors(
        surface = Color(0xFF2A2E2D), card = Color(0xFF343938), ink = Color(0xFFEDEEE8), muted = Color(0xFFB4B9B4),
        marker = Color(0xFFFFF09A).copy(alpha = .34f), accent = Color(0xFF9BC4FF), line = Color(0x33FFFFFF),
        good = Color(0xFF7BD88F), bad = Color(0xFFFF8A80), eraser = Color(0xFF8D9390))
    else BoardColors(
        surface = Color(0xFFFAF8F2), card = Color(0xFFF1EEE5), ink = Color(0xFF22252A), muted = Color(0xFF5F6368),
        marker = Color(0xFFFFD84D).copy(alpha = .55f), accent = Blue, line = Color(0x1F000000),
        good = Color(0xFF1E8E3E), bad = Color(0xFFD93025), eraser = Color(0xFFD9D4C7))

/** Song-language face on the board: the script's own font where Patrick Hand cannot draw it. */
internal fun boardTargetFamily(targetLanguage: String): FontFamily = targetFontFor(targetLanguage) ?: ClassHandFamily

private val BoardCardShape = RoundedCornerShape(16.dp)

/** What the board needs from the screen around it. */
@Immutable internal data class BoardEnv(val colors: BoardColors, val targetFamily: FontFamily, val reduced: Boolean,
    val playingLine: String?, val tapEnabled: Boolean, val onTap: (BoardElement) -> Unit)

@Composable internal fun ClassBoard(board: BoardState, env: BoardEnv, modifier: Modifier = Modifier, overlay: @Composable BoxScope.() -> Unit = {}) {
    val colors = env.colors
    val shape = RoundedCornerShape(20.dp)
    // Snapshot of what an erasure wiped, for the eraser sweep (BoardState.erasures counts clears and step starts).
    val erased = remember { ErasedBoard(board) }
    erased.observe(board)
    Box(modifier.clip(shape).background(colors.surface).border(1.dp, colors.line, shape)) {
        val scroll = rememberScrollState()
        val visible = board.items.count { it.visible }
        LaunchedEffect(visible, board.generation) {
            delay(32) // let the new element measure first
            scroll.animateScrollTo(scroll.maxValue)
        }
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            board.items.forEach { item ->
                key(item.key) { BoardItemView(item, board.focus, env) }
            }
            Spacer(Modifier.height(24.dp))
        }
        key(erased.wipes) {
            if(erased.ghost.isNotEmpty()) EraserSweep(erased.ghost, env)
        }
        overlay()
    }
}

/** Remembers the visible items an erasure removed (plain holder: written only when the erasure counter moves). */
private class ErasedBoard(initial: BoardState) {
    private var last = initial
    var ghost: List<BoardItem> = emptyList(); private set
    var wipes = initial.erasures; private set
    fun observe(board: BoardState) {
        if(board.erasures != wipes) {
            ghost = last.items.filter { it.visible }.map { it.copy(animate = false) }
            wipes = board.erasures
        }
        last = board
    }
}

/** `clear` and step start: an eraser dragged from right to left over what was there (350 ms; reduced: 150 ms fade). */
@Composable private fun EraserSweep(ghost: List<BoardItem>, env: BoardEnv) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(ClassMotion.duration(ClassMotion.ERASE_MS, env.reduced), easing = LinearEasing))
    }
    if(progress.value >= 1f) return
    val colors = env.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp)
        .clearAndSetSemantics { }
        .graphicsLayer { if(env.reduced) alpha = 1f - progress.value }
        .drawWithContent {
            if(env.reduced) { drawContent(); return@drawWithContent }
            val edge = size.width * (1f - progress.value)
            drawRect(colors.surface, size = Size(edge, size.height))
            clipRect(right = edge) { this@drawWithContent.drawContent() }
            drawRect(colors.eraser, topLeft = Offset((edge - 10.dp.toPx()).coerceAtLeast(0f), 0f), size = Size(20.dp.toPx(), size.height))
        }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ghost.forEach { item -> ElementContent(item, env.copy(tapEnabled = false), writeProgress = 1f) }
    }
}

@Composable private fun BoardItemView(item: BoardItem, focus: String?, env: BoardEnv) {
    val element = item.element
    val card = element !is BoardElement.Lyric && element !is BoardElement.Text && element !is BoardElement.Example
    val visibility = remember { MutableTransitionState(item.visible && !item.animate) }
    visibility.targetState = item.visible
    val dim = when {
        focus != null && (item.stale || item.elementId != focus) -> ClassMotion.FOCUS_DIM_ALPHA
        item.stale -> .55f // kept from the previous step (keepBoard): visible but faded, not addressable
        else -> 1f
    }
    val alpha by animateFloatAsState(dim, tween(ClassMotion.duration(ClassMotion.FOCUS_MS, env.reduced)), label = "focus")
    val enter = when {
        !item.animate -> EnterTransition.None
        env.reduced -> fadeIn(tween(ClassMotion.REDUCED_FADE_MS))
        card -> fadeIn(tween(ClassMotion.SHOW_CARD_MS)) + scaleIn(tween(ClassMotion.SHOW_CARD_MS), initialScale = ClassMotion.CARD_START_SCALE)
        else -> EnterTransition.None // text, lyric and example are written in by [writeProgress]
    }
    AnimatedVisibility(visibility, Modifier.graphicsLayer { this.alpha = alpha }, enter = enter,
        exit = fadeOut(tween(ClassMotion.duration(ClassMotion.HIDE_MS, env.reduced)))) {
        val chars = when(element) {
            is BoardElement.Lyric -> element.text.length
            is BoardElement.Text -> element.text.length
            is BoardElement.Example -> element.text.length + element.meaningFa.length
            else -> 0
        }
        val write = remember(item.key) { Animatable(if(!item.animate || card || env.reduced) 1f else 0f) }
        LaunchedEffect(item.key) {
            if(write.value < 1f) write.animateTo(1f, tween(ClassMotion.writeMs(chars), easing = LinearEasing))
        }
        ElementContent(item, env, write.value)
    }
}

/** Accessibility label: type, text and meaning (§6.4). */
private fun describe(element: BoardElement): String = when(element) {
    is BoardElement.Lyric -> "خط آهنگ: ${element.text}"
    is BoardElement.Text -> element.text
    is BoardElement.Word -> listOfNotNull("لغت: ${element.text}", element.ipa, element.partFa, "معنی: ${element.meaningFa}", element.noteFa).joinToString("، ")
    is BoardElement.Example -> "مثال: ${element.text}، معنی: ${element.meaningFa}"
    is BoardElement.Rewrite -> "شکل شعر: ${element.from.joinToString(" ") { it.text }}، شکل عادی: ${element.to.joinToString(" ") { it.text }}" +
        (element.noteFa?.let { "، $it" } ?: "")
    is BoardElement.Table -> listOfNotNull(element.titleFa?.let { "جدول: $it" } ?: "جدول", element.columns.joinToString("، "),
        element.rows.joinToString("؛ ") { it.joinToString("، ") }).joinToString("؛ ")
    is BoardElement.Compare -> "مقایسه: " + element.items.joinToString("؛ ") { (if(it.correct) "درست: " else "غلط: ") + it.text + (it.noteFa?.let { n -> "، $n" } ?: "") }
    is BoardElement.Dialogue -> "گفت‌وگو: " + element.lines.joinToString("؛ ") { "${it.speaker.uppercase()}: ${it.text}، ${it.meaningFa}" }
    is BoardElement.Sound -> listOfNotNull("تلفظ: نوشتار ${element.written}، گفتار ${element.spoken}", element.ipa, element.noteFa).joinToString("، ")
}

/** Reveals content in its reading direction («written with a marker»). */
private fun Modifier.writeOn(progress: Float, rtl: Boolean): Modifier = if(progress >= 1f) this else drawWithContent {
    val width = size.width * progress
    clipRect(left = if(rtl) size.width - width else 0f, right = if(rtl) size.width else width) { this@drawWithContent.drawContent() }
}

@Composable private fun ElementContent(item: BoardItem, env: BoardEnv, writeProgress: Float) {
    val element = item.element
    val colors = env.colors
    val description = describe(element)
    val tap = when(element) {
        is BoardElement.Lyric -> element.tapSong
        is BoardElement.Word -> element.segment != null
        is BoardElement.Example -> element.segment != null
        else -> false
    } && env.tapEnabled && !item.stale
    val base = Modifier.fillMaxWidth()
        .then(if(tap) Modifier.clip(BoardCardShape).clickable(role = Role.Button) { env.onTap(element) } else Modifier)
        .semantics(mergeDescendants = true) { contentDescription = description }
    val target = TextStyle(fontFamily = env.targetFamily, color = colors.ink, textDirection = TextDirection.Ltr, textAlign = TextAlign.Left)
    val persian = MaterialTheme.typography.bodyLarge.copy(color = colors.ink)
    when(element) {
        is BoardElement.Lyric -> {
            val playing = env.playingLine == item.elementId && !item.stale
            Row(base.heightIn(min = 48.dp).clip(BoardCardShape)
                .background(if(playing) colors.accent.copy(alpha = .14f) else Color.Transparent)
                .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                LtrBox(Modifier.weight(1f).writeOn(writeProgress, rtl = false)) {
                    MarkedText(element.text, item.highlights, target.copy(fontSize = 26.sp, lineHeight = 32.sp), colors, false, item, env)
                }
                if(playing || element.tapSong) AppIcon(UiIcons.Volume, null, Modifier.padding(start = 8.dp).size(20.dp),
                    tint = if(playing) colors.accent else colors.muted)
            }
        }
        is BoardElement.Text -> {
            val fa = element.lang == "fa"
            val style = when(element.style) {
                "title" -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                "note" -> MaterialTheme.typography.bodyMedium
                else -> MaterialTheme.typography.bodyLarge
            }.let { if(fa) it.copy(color = if(element.style == "note") colors.muted else colors.ink)
                else it.merge(target).copy(fontSize = it.fontSize * 1.15f, color = if(element.style == "note") colors.muted else colors.ink) }
            val frame = when(element.style) {
                "rule" -> Modifier.border(1.5.dp, colors.ink.copy(alpha = .7f), BoardCardShape).padding(12.dp)
                "tip" -> Modifier.clip(BoardCardShape).background(colors.accent.copy(alpha = .10f)).padding(12.dp)
                "warning" -> Modifier.clip(BoardCardShape).background(colors.bad.copy(alpha = .10f)).padding(12.dp)
                else -> Modifier
            }
            Column(base.then(frame).writeOn(writeProgress, rtl = fa)) {
                when(element.style) {
                    "tip" -> Text("نکته", style = MaterialTheme.typography.labelLarge, color = colors.accent)
                    "warning" -> Text("اشتباه رایج", style = MaterialTheme.typography.labelLarge, color = colors.bad)
                }
                if(fa) MarkedText(element.text, item.highlights, style.copy(textDirection = TextDirection.Rtl, textAlign = TextAlign.Right), colors, true, item, env)
                else LtrBox { MarkedText(element.text, item.highlights, style, colors, false, item, env) }
            }
        }
        is BoardElement.Word -> Column(base.clip(BoardCardShape).background(colors.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LtrBox {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MarkedText(element.text, item.highlights, target.copy(fontSize = 30.sp), colors, false, item, env, Modifier.weight(1f, fill = false))
                    if(element.segment != null) AppIcon(UiIcons.Volume, null, Modifier.padding(start = 10.dp).size(20.dp), tint = colors.muted)
                }
            }
            element.ipa?.let { LtrBox { Text(it, style = MaterialTheme.typography.bodyMedium.copy(color = colors.muted).forIpa(it)) } }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                element.partFa?.let {
                    Text(it, Modifier.clip(CircleShape).background(colors.accent.copy(alpha = .14f)).padding(horizontal = 10.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelMedium, color = colors.accent)
                }
                PersianText(element.meaningFa, Modifier.weight(1f), persian.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp))
            }
            element.noteFa?.let { PersianText(it, style = MaterialTheme.typography.bodyMedium.copy(color = colors.muted)) }
        }
        is BoardElement.Example -> Column(base.padding(horizontal = 4.dp).writeOn(writeProgress, rtl = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            LtrBox {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MarkedText(element.text, item.highlights, target.copy(fontSize = 22.sp, lineHeight = 28.sp), colors, false, item, env, Modifier.weight(1f, fill = false))
                    if(element.segment != null) AppIcon(UiIcons.Volume, null, Modifier.padding(start = 8.dp).size(18.dp), tint = colors.muted)
                }
            }
            PersianText(element.meaningFa, style = MaterialTheme.typography.bodyMedium.copy(color = colors.muted))
        }
        is BoardElement.Rewrite -> Column(base.clip(BoardCardShape).background(colors.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LtrBox { RewriteView(element, item.morphed, item.animate, env, target.copy(fontSize = 24.sp)) }
            element.noteFa?.let { PersianText(it, style = MaterialTheme.typography.bodyMedium.copy(color = colors.muted)) }
        }
        is BoardElement.Table -> Column(base.clip(BoardCardShape).background(colors.card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            element.titleFa?.let { PersianText(it, style = MaterialTheme.typography.titleSmall.copy(color = colors.ink, fontWeight = FontWeight.Bold)) }
            val rows = listOf(element.columns) + element.rows
            rows.forEachIndexed { index, row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    row.forEach { cell ->
                        val rtl = BidiText.hasRtl(cell)
                        val cellStyle = (if(rtl) MaterialTheme.typography.bodyMedium else target.copy(fontSize = 18.sp)).copy(
                            color = colors.ink, fontWeight = if(index == 0) FontWeight.Bold else null,
                            textDirection = if(rtl) TextDirection.Rtl else TextDirection.Ltr, textAlign = TextAlign.Center)
                        Box(Modifier.weight(1f).fillMaxHeight().border(.5.dp, colors.line).padding(8.dp), contentAlignment = Alignment.Center) {
                            MarkedText(if(rtl) BidiText.anchorLatin(cell) else cell, item.highlights, cellStyle, colors, rtl, item, env)
                        }
                    }
                }
            }
        }
        is BoardElement.Compare -> Column(base.clip(BoardCardShape).background(colors.card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            element.items.forEach { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    LtrBox {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if(entry.correct) "✓" else "✗", style = MaterialTheme.typography.titleLarge,
                                color = if(entry.correct) colors.good else colors.bad, modifier = Modifier.width(28.dp))
                            Text(entry.text, style = target.copy(fontSize = 22.sp, color = if(entry.correct) colors.ink else colors.ink.copy(alpha = .8f)))
                        }
                    }
                    entry.noteFa?.let { PersianText(it, style = MaterialTheme.typography.bodyMedium.copy(color = colors.muted)) }
                }
            }
        }
        is BoardElement.Dialogue -> Column(base.clip(BoardCardShape).background(colors.card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            element.lines.forEach { line ->
                val lineTap = env.tapEnabled && line.segment != null && !item.stale
                Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(BoardCardShape)
                    .then(if(lineTap) Modifier.clickable(role = Role.Button) { env.onTap(element.copy(lines = listOf(line))) } else Modifier)
                    .padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    LtrBox {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(line.speaker.uppercase(), Modifier.size(28.dp).clip(CircleShape)
                                .background((if(line.speaker == "a") colors.accent else colors.good).copy(alpha = .18f)).padding(top = 3.dp),
                                style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                                color = if(line.speaker == "a") colors.accent else colors.good)
                            Spacer(Modifier.width(8.dp))
                            MarkedText(line.text, item.highlights, target.copy(fontSize = 21.sp), colors, false, item, env, Modifier.weight(1f, fill = false))
                        }
                    }
                    PersianText(line.meaningFa, style = MaterialTheme.typography.bodyMedium.copy(color = colors.muted))
                }
            }
        }
        is BoardElement.Sound -> Column(base.clip(BoardCardShape).background(colors.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LtrBox {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MarkedText(element.written, item.highlights, target.copy(fontSize = 24.sp), colors, false, item, env)
                    Text("→", style = MaterialTheme.typography.titleLarge, color = colors.muted)
                    MarkedText(element.spoken, item.highlights, target.copy(fontSize = 24.sp, color = colors.accent), colors, false, item, env)
                }
            }
            element.ipa?.let { LtrBox { Text(it, style = MaterialTheme.typography.bodyMedium.copy(color = colors.muted).forIpa(it)) } }
            element.noteFa?.let { PersianText(it, style = MaterialTheme.typography.bodyMedium.copy(color = colors.muted)) }
        }
    }
}

@Composable private fun LtrBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Box(modifier) { content() } }
}

/**
 * Text with the marker highlight behind the **first** occurrence of each highlighted string (§4.10). An element
 * with several texts (sound, dialogue, table) marks only its first text that contains it. New marks are drawn in
 * reading direction (300 ms; reduced: a 150 ms fade); marks from a silent rebuild appear at once.
 */
@Composable private fun MarkedText(text: String, highlights: List<String>, style: TextStyle, colors: BoardColors, rtl: Boolean,
    item: BoardItem, env: BoardEnv, modifier: Modifier = Modifier) {
    val owned = remember(text, highlights, item.element) {
        val texts = item.element.displayTexts
        highlights.filter { h -> texts.firstOrNull { it.contains(h) }?.let { it == text || BidiText.anchorLatin(it) == text } == true }
    }
    val ranges = remember(text, owned) { owned.mapNotNull { h -> text.indexOf(h).takeIf { it >= 0 }?.let { it until it + h.length } } }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val marks = remember(text) { mutableStateListOf<Animatable<Float, androidx.compose.animation.core.AnimationVector1D>>() }
    LaunchedEffect(ranges.size) {
        while(marks.size > ranges.size) marks.removeAt(marks.lastIndex)
        while(marks.size < ranges.size) {
            val mark = Animatable(if(item.animate) 0f else 1f)
            marks.add(mark)
            if(mark.value < 1f) mark.animateTo(1f, tween(ClassMotion.duration(ClassMotion.HIGHLIGHT_MS, env.reduced), easing = LinearEasing))
        }
    }
    Text(text, modifier.drawBehind {
        val result = layout ?: return@drawBehind
        ranges.forEachIndexed { index, range ->
            val progress = marks.getOrNull(index)?.value ?: 0f
            if(progress <= 0f || range.last >= text.length) return@forEachIndexed
            val path = result.getPathForRange(range.first, range.last + 1)
            if(env.reduced) { drawPath(path, colors.marker.copy(alpha = colors.marker.alpha * progress)); return@forEachIndexed }
            val bounds = path.getBounds()
            val width = bounds.width * progress
            clipRect(left = if(rtl) bounds.right - width else bounds.left, top = bounds.top,
                right = if(rtl) bounds.right else bounds.left + width, bottom = bounds.bottom) { drawPath(path, colors.marker) }
        }
    }, style = style, onTextLayout = { layout = it })
}

private fun lerpInt(a: Int, b: Int, t: Float): Int = (a + (b - a) * t).roundToInt()
private fun lerpOffset(a: IntOffset, b: IntOffset, t: Float) = IntOffset(lerpInt(a.x, b.x, t), lerpInt(a.y, b.y, t))

/**
 * `morph` (§6.3, 750 ms): shared chunks slide to their new places, `removed` ones are struck through and fade,
 * `added` ones are written in the accent colour, `changed` ones fade out and are written again. Reduced motion:
 * a 150 ms cross-fade.
 */
@Composable private fun RewriteView(element: BoardElement.Rewrite, morphed: Boolean, animate: Boolean, env: BoardEnv, style: TextStyle) {
    val colors = env.colors
    if(env.reduced) {
        Crossfade(morphed, animationSpec = tween(ClassMotion.REDUCED_FADE_MS), label = "morph") { shown ->
            ChunkRow(if(shown) element.to.map { it.text to (it.mark == "added" || it.mark == "changed") } else element.from.map { it.text to false }, style, colors)
        }
        return
    }
    val progress = remember { Animatable(if(morphed) 1f else 0f) }
    LaunchedEffect(morphed) {
        if(!morphed) progress.snapTo(0f)
        else if(animate) progress.animateTo(1f, tween(ClassMotion.MORPH_MS)) else progress.snapTo(1f)
    }
    val fromIds = element.from.associateBy { it.id }
    val toIds = element.to.associateBy { it.id }
    val started = progress.value > 0f
    Layout(content = {
        element.from.forEach { chunk ->
            val removed = chunk.id !in toIds
            Text(chunk.text, style = style.copy(textDecoration = if(removed && started) TextDecoration.LineThrough else TextDecoration.None,
                color = if(removed && started) colors.bad else colors.ink))
        }
        element.to.forEach { chunk ->
            val fresh = chunk.id !in fromIds || fromIds.getValue(chunk.id).text != chunk.text
            Text(chunk.text, style = style.copy(color = if(fresh) colors.accent else colors.ink))
        }
    }) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val fromPlaced = measurables.take(element.from.size).map { it.measure(loose) }
        val toPlaced = measurables.drop(element.from.size).map { it.measure(loose) }
        val gap = 8.dp.roundToPx()
        val lineGap = 4.dp.roundToPx()
        fun flow(widths: List<Pair<Int, Int>>): Pair<List<IntOffset>, Int> {
            var x = 0; var y = 0; var lineHeight = 0
            val offsets = widths.map { (w, h) ->
                if(x > 0 && x + w > constraints.maxWidth) { x = 0; y += lineHeight + lineGap; lineHeight = 0 }
                val at = IntOffset(x, y)
                x += w + gap
                lineHeight = maxOf(lineHeight, h)
                at
            }
            return offsets to (y + lineHeight)
        }
        val (fromAt, fromHeight) = flow(fromPlaced.map { it.width to it.height })
        val (toAt, toHeight) = flow(toPlaced.map { it.width to it.height })
        val t = progress.value
        val width = if(constraints.hasBoundedWidth) constraints.maxWidth else maxOf(fromPlaced.sumOf { it.width + gap }, toPlaced.sumOf { it.width + gap })
        layout(width, lerpInt(fromHeight, toHeight, t)) {
            element.from.forEachIndexed { i, chunk ->
                val j = element.to.indexOfFirst { it.id == chunk.id }
                when {
                    j < 0 -> fromPlaced[i].placeWithLayer(fromAt[i]) { alpha = 1f - t }
                    element.to[j].text == chunk.text -> fromPlaced[i].place(lerpOffset(fromAt[i], toAt[j], t))
                    else -> fromPlaced[i].placeWithLayer(lerpOffset(fromAt[i], toAt[j], t)) { alpha = (1f - 2f * t).coerceAtLeast(0f) }
                }
            }
            element.to.forEachIndexed { j, chunk ->
                val i = element.from.indexOfFirst { it.id == chunk.id }
                when {
                    i < 0 -> toPlaced[j].placeWithLayer(toAt[j]) { alpha = t }
                    element.from[i].text == chunk.text -> Unit // the `from` chunk itself slides here
                    else -> toPlaced[j].placeWithLayer(lerpOffset(fromAt[i], toAt[j], t)) { alpha = (2f * t - 1f).coerceAtLeast(0f) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun ChunkRow(chunks: List<Pair<String, Boolean>>, style: TextStyle, colors: BoardColors) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        chunks.forEach { (text, fresh) -> Text(text, style = style.copy(color = if(fresh) colors.accent else colors.ink)) }
    }
}
