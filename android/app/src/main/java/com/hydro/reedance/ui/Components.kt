package com.hydro.reedance.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.*
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import com.google.gson.*
import com.hydro.reedance.data.*

@Composable fun Panel(modifier: Modifier = Modifier, tone: Color = MaterialTheme.colorScheme.surface, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = GroupedCardShape, color = tone, tonalElevation = 0.dp) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
/** A page's title and its line, the same everywhere (GroupedUi.kt's [PageTitle]). */
@Composable fun Heading(title: String, subtitle: String = "") = PageTitle(title, subtitle)
@Composable fun Foreign(text: String, modifier: Modifier = Modifier, large: Boolean = false) {
    // Song-language text is LTR; a line that also carries Persian is laid out by its own text instead.
    if(LocalReeTalkTextAlignment.current || learningCellRtl(text)) {
        PersianText(text, modifier, style = if(large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge)
        return
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(text, modifier.fillMaxWidth(), style = (if(large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge).target().forIpa(text).copy(textDirection = TextDirection.Ltr, textAlign = androidx.compose.ui.text.style.TextAlign.Left))
    }
}
@Composable fun Action(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: Int? = null, onClick: () -> Unit) {
    PressButton(onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = InsetControlShape) {
        icon?.let { AppIcon(it, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text)
    }
}
/** A tab. [color]: its own colour (ColorTabs.kt's [TabTint]); without one it takes the next of [TabPalette] by position. */
data class PillOption(val label: String, val icon: Int? = null, val description: String = label, val flag: Int? = null, val filledIcon: Int? = null,
    val color: Color? = null)
@Composable fun ChoiceRow(items: List<String>, selected: Int, onSelect: (Int) -> Unit) =
    PillTabs(items.map { PillOption(it) }, selected, onSelect)

@Composable fun ChoiceRow(items: List<String>, selected: Int, icons: List<Pair<Int, Int>>, onSelect: (Int) -> Unit) {
    require(items.size == icons.size)
    PillTabs(items.mapIndexed { index, label -> PillOption(label, icons[index].first, filledIcon = icons[index].second) }, selected, onSelect)
}

@Composable fun PillTabs(items: List<PillOption>, selected: Int, onSelect: (Int) -> Unit) =
    PillTabRow(items, selected, false, onSelect)

@Composable fun ExpandedPillTabs(items: List<PillOption>, selected: Int, onSelect: (Int) -> Unit) =
    PillTabRow(items, selected, true, onSelect)

@Composable internal fun SlidingExpandedPillTabs(items: List<PillOption>, selected: Int, onSelect: (Int) -> Unit) =
    PillTabRow(items, selected, true, onSelect, sliding = true)

internal fun adjacentTabMove(from: Int, to: Int): Boolean = kotlin.math.abs(from - to) == 1

/**
 * The shared tab row, in the colour-chip look (ColorTabs.kt). Plain: a scrolling row of chips. [expanded]: equal cells
 * in one track, the open cell filled with its colour ([sliding]: one coloured pill glides between the cells).
 * Language flags stay round pictures, the open one ringed in its colour.
 */
@Composable private fun PillTabRow(items: List<PillOption>, selected: Int, expanded: Boolean, onSelect: (Int) -> Unit,
    sliding: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val duration = if(reduced) 0 else 150
    if(!expanded) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            items.forEachIndexed { index, option ->
                val active = selected == index
                val tint = tabColor(option, index)
                if(option.flag != null) {
                    val ring by animateColorAsState(if(active) tint else Color.Transparent, tween(duration), label = "flag-ring")
                    Image(painterResource(option.flag), null, Modifier.size(48.dp).clip(CircleShape).border(BorderStroke(2.5.dp, ring), CircleShape)
                        .padding(if(active) 4.dp else 1.dp).clip(CircleShape)
                        .selectable(active, role = Role.Tab, onClick = { if(!active) onSelect(index) })
                        .semantics { contentDescription = option.description }, contentScale = ContentScale.Crop)
                } else ColorChip(option, tint, active, { if(!active) onSelect(index) })
            }
        }
        return
    }
    val selectedTint = items.getOrNull(selected)?.let { tabColor(it, selected) } ?: colors.primary
    val indicator = if(sliding) Modifier.slidingTabIndicator(items.size, selected, reduced, selectedTint) else Modifier
    Row(Modifier.fillMaxWidth().clip(GroupedCardShape).background(colors.surfaceContainer).padding(4.dp).then(indicator).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEachIndexed { index, option ->
            val active = selected == index
            val tint = tabColor(option, index)
            val fill by animatedTabFill(active && !sliding, tint, Color.Transparent)
            val ink by animatedTabInk(active, colors.onSurfaceVariant)
            Surface(shape = InsetControlShape, color = fill, contentColor = ink,
                modifier = Modifier.weight(1f).selectable(active, role = Role.Tab, onClick = { if(!active) onSelect(index) })
                    .semantics { contentDescription = option.description }) {
                Column(Modifier.fillMaxWidth().heightIn(min = if(option.icon != null) 64.dp else 44.dp).padding(horizontal = 4.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
                    (if(active) option.filledIcon ?: option.icon else option.icon)?.let { AppIcon(it, null, Modifier.size(17.dp), if(active) Color.White else tint) }
                    Text(option.label, style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        color = ink, fontWeight = if(active) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}
/** Draw a single pill behind the labels; logical slots keep it mirrored in RTL. */
@Composable private fun Modifier.slidingTabIndicator(count: Int, selected: Int, reduced: Boolean, tint: Color): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The gliding pill takes the open tab's colour as it arrives.
    val ink by animateColorAsState(tint, if(reduced) snap() else tween(220), label = "sliding-tab-color")
    val leading = remember(count) { Animatable(selected.toFloat()) }
    val trailing = remember(count) { Animatable(selected + 1f) }
    var previous by remember(count) { mutableIntStateOf(selected) }
    LaunchedEffect(count, selected, reduced) {
        val move = adjacentTabMove(previous, selected)
        previous = selected
        if(reduced || !move) {
            leading.snapTo(selected.toFloat())
            trailing.snapTo(selected + 1f)
        } else {
            val forward = selected >= (leading.value + trailing.value - 1f) / 2f
            coroutineScope {
                launch { leading.animateTo(selected.toFloat(), spring(dampingRatio = .90f, stiffness = if(forward) 290f else 620f)) }
                launch { trailing.animateTo(selected + 1f, spring(dampingRatio = .90f, stiffness = if(forward) 620f else 290f)) }
            }
        }
    }
    return drawBehind {
        if(selected !in 0 until count) return@drawBehind
        val gap = 4.dp.toPx()
        val stride = (size.width + gap) / count
        val start = (leading.value * stride).coerceIn(0f, size.width)
        val end = (trailing.value * stride - gap).coerceIn(start, size.width)
        val width = end - start
        val radius = minOf(width, size.height) / 2f
        drawRoundRect(ink, Offset(if(rtl) size.width - end else start, 0f), Size(width, size.height), CornerRadius(radius))
    }
}

internal val LocalDeckInteractive = staticCompositionLocalOf { true }

/** Reference CSS: enter 390ms (-15,10), exit 220ms (30,0), mirrored in RTL. */
@Composable fun Deck(cardKey: Any, modifier: Modifier = Modifier, sheetColor: Color = MaterialTheme.colorScheme.primary,
    content: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val sign = if(rtl) -1 else 1
    val sheets = remember { mutableMapOf<Any, @Composable () -> Unit>() }
    sheets[cardKey] = content
    // A transparent [sheetColor]: no sheets fanned out behind (and no room kept for them), only the sliding card.
    val fanned = sheetColor.alpha > 0f
    Box(modifier.fillMaxWidth().padding(top = if(fanned) 21.dp else 0.dp)) {
        if(fanned) {
            Box(Modifier.matchParentSize().padding(horizontal = 15.dp).graphicsLayer { translationY = -21.dp.toPx(); rotationZ = 2.3f; scaleX = .973f }.clip(GroupedCardShape).background(sheetColor.copy(alpha = .22f)))
            Box(Modifier.matchParentSize().padding(horizontal = 8.dp).graphicsLayer { translationY = -13.dp.toPx(); rotationZ = -1.6f; scaleX = .99f }.clip(GroupedCardShape).background(sheetColor.copy(alpha = .12f)))
        }
        AnimatedContent(cardKey, transitionSpec = {
            if(reduced) EnterTransition.None togetherWith ExitTransition.None
            else ((fadeIn(tween(390)) + slideIn(tween(390, easing = CubicBezierEasing(.19f,.85f,.3f,1f))) { IntOffset(-15 * sign, 10) } + scaleIn(tween(390), initialScale = .975f)) togetherWith
                (fadeOut(tween(220)) + slideOut(tween(220, easing = FastOutLinearInEasing)) { IntOffset(30 * sign, 0) } + scaleOut(tween(220), targetScale = .96f)))
                .apply { targetContentZIndex = 1f }
        }, label = "card-deck") { key ->
            DisposableEffect(key) { onDispose { sheets.remove(key) } }
            // Disable outgoing actions at their controls; never consume pointer motion
            // in a deck, so its parent scrollable can continue a drag across either sheet.
            val active = key == cardKey
            CompositionLocalProvider(LocalDeckInteractive provides (active && LocalDeckInteractive.current)) {
                Box(if(active) Modifier else Modifier.clearAndSetSemantics {}) { sheets[key]?.invoke() }
            }
        }
    }
}
@Composable fun LearningTable(table: JsonObject, fitWhenPossible: Boolean = false) {
    val fa = LearningLanguage.persian
    val columns = remember(table) { table.getAsJsonArray("columns")?.toList().orEmpty() }
    val rows = remember(table) { table.getAsJsonArray("rows")?.map { it.asJsonArray.toList() }.orEmpty() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PersianText(table.tr("title", fa), style = MaterialTheme.typography.titleSmall)
        table.tr("intro", fa).takeIf { it.isNotEmpty() }?.let { PersianText(it) }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            if(fitWhenPossible) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Only overflow gets its own horizontal gesture; a fitting table leaves swipes to the pager.
                    val fits = maxWidth >= 104.dp * columns.size
                    LearningTableGrid(columns, rows, fa, fitToWidth = fits)
                }
            } else {
                LearningTableGrid(columns, rows, fa, fitToWidth = false)
            }
        }
        table.tr("footer", fa).takeIf { it.isNotEmpty() }?.let { PersianText(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable private fun LearningTableGrid(columns: List<JsonElement>, rows: List<List<JsonElement>>,
    fa: Boolean, fitToWidth: Boolean) {
    val shape = NestedTileShape
    val scroll = if(fitToWidth) Modifier else Modifier.horizontalScroll(rememberScrollState())
    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).then(scroll)) {
        Row(Modifier.background(MaterialTheme.colorScheme.secondaryContainer)) {
            columns.indices.forEach { index ->
                LearningCell(columns[index].cell(fa), "", MaterialTheme.typography.titleSmall,
                    if(fitToWidth) Modifier.weight(1f) else Modifier.width(152.dp))
            }
        }
        rows.forEach { row ->
            HorizontalDivider()
            Row {
                columns.indices.forEach { index ->
                    val cell = row.getOrNull(index)
                    LearningCell(cell?.cell(fa).orEmpty(), if(cell?.isJsonObject == true) cell.asJsonObject.s("dir") else "",
                        MaterialTheme.typography.bodyMedium, if(fitToWidth) Modifier.weight(1f) else Modifier.width(152.dp))
                }
            }
        }
    }
}

/**
 * Bottom row of a learning card: the round speaker sits at the start, facing the share/bookmark
 * actions at the end. Either side may be empty.
 */
@Composable internal fun CardFooter(audio: (@Composable () -> Unit)?, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        audio?.invoke()
        Box(Modifier.weight(1f)) { actions() }
    }
}

/** The round tonal button shared by a card's play, share and bookmark actions. */
@Composable internal fun RoundCardButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    failed: Boolean = false, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container = if(failed) colors.errorContainer else colors.secondaryContainer
    val foreground = if(failed) colors.onErrorContainer else colors.onSecondaryContainer
    PressFilledIconButton(onClick, modifier.size(44.dp), enabled = enabled,
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = foreground,
            disabledContainerColor = container.copy(alpha = .5f), disabledContentColor = foreground.copy(alpha = .5f)), content = content)
}

/** [audio] (the round speaker) and [save] share the bottom row via [CardFooter]. */
@Composable fun LearningNote(note: JsonObject, fitTablesWhenPossible: Boolean = false, audio: (@Composable () -> Unit)? = null,
    save: (@Composable () -> Unit)? = null) {
    val fa = LearningLanguage.persian
    var answer by remember(note) { mutableStateOf(false) }
    val tables = remember(note) { note.a("tables") }
    val color = when(note.s("tone")) {
        "mint" -> Color(0xFFDEEFE7); "amber" -> Color(0xFFFFEBCB); "coral" -> Color(0xFFFFE0D8); "rose" -> Color(0xFFF8DFE8); "apricot" -> Color(0xFFFFE6CF); else -> Color(0xFFE3EEFF)
    }
    Panel(tone = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surface, color, .18f)) {
        PersianText(note.tr("tag", fa), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
        PersianText(note.tr("title", fa), style = MaterialTheme.typography.titleLarge)
        note.tr("body", fa).ifEmpty { note.tr("tip", fa) }.takeIf { it.isNotBlank() }?.let { body ->
            LearningSection("توضیح") { PersianText(body) }
        }
        WrittenPronunciation(note)
        val ex = note.get("example")
        val text = if(ex?.isJsonObject == true) ex.asJsonObject.s("text") else if(ex?.isJsonPrimitive == true) ex.asString else ""
        if(text.isNotEmpty()) {
            LearningSection("مثال در جمله") {
                Foreign(text)
                val translation = if(ex?.isJsonObject == true) ex.asJsonObject.tr("translation", fa) else note.tr("translation", fa)
                if(translation.isNotBlank()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                    PersianText(translation)
                }
            }
        }
        tables.forEach { LearningTable(it, fitWhenPossible = fitTablesWhenPossible) }
        note.tr("takeaway", fa).takeIf { it.isNotEmpty() }?.let { PersianText(it, style = MaterialTheme.typography.titleSmall) }
        if(note.has("check")) {
            PersianText(note.obj("check").tr("prompt", fa))
            RevealButton(answer, { answer = !answer })
            AnimatedVisibility(answer, enter = if(LocalReducedMotion.current) EnterTransition.None else fadeIn(tween(260)) + expandVertically()) { PersianText(note.obj("check").tr("answer", fa)) }
        }
        if(audio != null || save != null) CardFooter(audio) { save?.invoke() }
    }

}

// Match the title font scale, keep the crown adjacent to short titles, and reserve
// room for it on long titles. Song names remain LTR in both interface languages.
@Composable fun SongTitle(title: String, premium: Boolean, style: TextStyle = MaterialTheme.typography.bodyLarge) {
    val crownSize = with(LocalDensity.current) { style.fontSize.toDp() * .9f }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if(premium) AppIcon(UiIcons.CrownFilled, tr("پریمیوم", "Premium"), Modifier.size(crownSize), tint = Color(0xFFE6A800))
            Text(title, Modifier.weight(1f, fill = false), style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
