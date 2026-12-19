package com.hydro.reedance.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * The app's tabs, all in the look of My learning's chips (the account area): every tab has its own colour; the open
 * one is filled with it in white, the others are a neutral chip whose icon keeps the colour. A tab's colour is its
 * [PillOption.color], or the next colour of [TabPalette] by position, so a row is never all one colour.
 */

/** The account area's colours, in the order tabs without a colour of their own take them. */
internal val TabPalette = listOf(UiTint.Blue, UiTint.Orange, UiTint.Purple, UiTint.Pink, UiTint.Green, UiTint.Teal, UiTint.Amber, UiTint.Indigo)

/** Fixed colours for the same content everywhere (the account chart's: lyrics blue, words purple, notes teal, voices orange…). */
internal object TabTint {
    val Songs = UiTint.Blue
    val Words = UiTint.Purple
    val Grammar = UiTint.Teal
    /** Notes (Studio 1.0.74 `notes`: culture, colloquial, pronunciation…; not grammar). */
    val Notes = UiTint.Sky
    /** «جمله‌ها و اصطلاحات» (Studio 1.0.74 `sentences`: useful sentences, idioms, expressions, phrasal verbs, slang). */
    val Expressions = UiTint.Amber
    /** A film scene's own lines (ReeView «جمله‌ها»). */
    val Sentences = UiTint.Green
    val Voices = UiTint.Orange
    val Questions = UiTint.Pink
    /** The word books' story part (their own asset JSON; the songs have no story since Studio 1.0.76). */
    val Stories = UiTint.Indigo
    val Artists = UiTint.Pink
    val Free = UiTint.Green
    val Premium = UiTint.Amber
    val Downloaded = UiTint.Teal
    val Comments = UiTint.Orange
}

internal fun tabColor(option: PillOption, index: Int): Color = option.color ?: TabPalette[Math.floorMod(index, TabPalette.size)]

/** A tab's fill: its colour when open, the neutral chip otherwise. */
@Composable internal fun animatedTabFill(active: Boolean, tint: Color, idle: Color = MaterialTheme.colorScheme.surfaceContainerHigh): State<Color> =
    animateColorAsState(if(active) tint else idle, if(LocalReducedMotion.current) snap() else tween(220), label = "tab-fill")

/** A tab's text: white on its colour when open. */
@Composable internal fun animatedTabInk(active: Boolean, idle: Color = MaterialTheme.colorScheme.onSurface): State<Color> =
    animateColorAsState(if(active) Color.White else idle, if(LocalReducedMotion.current) snap() else tween(220), label = "tab-ink")

/**
 * One chip: a rounded pill, the icon (filled when open) in the tab's colour or white, the label and an optional
 * [count]. [iconsOnly] makes a round 48dp chip. [action] chips run [onClick] instead of being a selectable tab.
 */
@Composable internal fun ColorChip(option: PillOption, tint: Color, active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    iconsOnly: Boolean = false, count: String? = null, enabled: Boolean = true, action: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val fill by animatedTabFill(active, tint)
    val ink by animatedTabInk(active)
    val interaction = if(action) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        else Modifier.selectable(active, enabled = enabled, role = Role.Tab, onClick = onClick)
    Row(modifier.heightIn(min = 40.dp).clip(CircleShape).background(fill).then(interaction)
        // The label already reads itself; only icon-only chips and longer descriptions need one.
        .then(if(iconsOnly || option.description != option.label) Modifier.semantics { contentDescription = option.description } else Modifier)
        .then(if(iconsOnly) Modifier.size(48.dp) else Modifier.padding(horizontal = 14.dp, vertical = 9.dp)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        (if(active) option.filledIcon ?: option.icon else option.icon)?.let {
            AppIcon(it, null, Modifier.size(if(iconsOnly) 20.dp else 17.dp), tint = if(active) Color.White else tint)
        }
        if(!iconsOnly) Text(option.label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1,
            fontWeight = if(active) FontWeight.Bold else FontWeight.Normal)
        if(!iconsOnly && count != null) Text(count, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = if(active) Color.White.copy(alpha = .85f) else colors.onSurfaceVariant, maxLines = 1)
    }
}

/**
 * A tab's page in its chip's colour: buttons, seek bars, progress and the selected states take [tint] (primary), and
 * the soft highlighted backgrounds that were light grey (surfaceContainer*, primary/secondaryContainer) become a light,
 * see-through wash of it over the card. Text and the white cards stay as they are, so a voices page is orange, a
 * words page purple, and so on.
 */
@Composable internal fun TabTinted(tint: Color?, content: @Composable () -> Unit) {
    if(tint == null) { content(); return } // a page that keeps the app colours
    val base = MaterialTheme.colorScheme
    val dark = base.background.luminance() < .5f
    val scheme = remember(base, tint, dark) { tintedScheme(base, tint, dark) }
    MaterialTheme(colorScheme = scheme, content = content)
}

internal fun tintedScheme(base: ColorScheme, tint: Color, dark: Boolean): ColorScheme {
    fun wash(light: Float, night: Float) = tint.copy(alpha = if(dark) night else light).compositeOver(base.surface)
    val ink = if(dark) lerp(tint, Color.White, .55f) else lerp(tint, Color.Black, .42f)
    return base.copy(
        primary = tint, onPrimary = Color.White, inversePrimary = tint, surfaceTint = tint,
        primaryContainer = wash(.16f, .26f), onPrimaryContainer = ink,
        secondary = tint, onSecondary = Color.White,
        secondaryContainer = wash(.12f, .22f), onSecondaryContainer = ink,
        surfaceVariant = wash(.10f, .18f),
        surfaceContainerLow = wash(.05f, .09f), surfaceContainer = wash(.08f, .14f),
        surfaceContainerHigh = wash(.11f, .18f), surfaceContainerHighest = wash(.15f, .24f),
        outlineVariant = tint.copy(alpha = if(dark) .38f else .28f).compositeOver(base.surface)
    )
}

/**
 * The items of one tab inside a shared LazyColumn (the song page), each drawn in [tint] (see [TabTinted]); the other
 * items of the list (player, tabs) keep the app colours.
 */
internal class TintedLazyListScope(private val scope: LazyListScope, private val tint: Color) : LazyListScope by scope {
    // The colour is copied to a local first: inside an item's lambda (a LazyItemScope, @LazyScopeMarker) this scope's
    // own members can't be reached implicitly.
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val color = tint
        scope.item(key, contentType) { val itemScope = this; TabTinted(color) { itemScope.content() } }
    }

    override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit) {
        val color = tint
        scope.items(count, key, contentType) { index -> val itemScope = this; TabTinted(color) { itemScope.itemContent(index) } }
    }
}
