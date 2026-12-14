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
import androidx.compose.material3.MaterialTheme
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

/** Fixed colours for the same content everywhere (the account chart's: words blue, notes purple, voices orange…). */
internal object TabTint {
    val Songs = UiTint.Indigo
    val Words = UiTint.Blue
    val Notes = UiTint.Purple
    val Phrases = UiTint.Amber
    val Sentences = UiTint.Green
    val Voices = UiTint.Orange
    val Questions = UiTint.Pink
    val Stories = UiTint.Teal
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
