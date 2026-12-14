package com.hydro.reedance.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private data class Destination(val id: String, val label: String, val outline: Int, val filled: Int)

internal val navigationMenuHorizontalInset = 12.dp
// Five equal slots (Home, Explore, ReeView, Learn, Account), each with its icon and name; the mini player matches it.
internal fun navigationMenuWidth(compact: Boolean) = if(compact) 228.dp else 372.dp

// Clamp the requested floating bar width to the available space.
internal fun Modifier.navigationBarWidth(width: () -> Dp): Modifier = layout { measurable, constraints ->
    val px = width().roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
    val child = measurable.measure(constraints.copy(minWidth = px, maxWidth = px))
    layout(child.width, child.height) { child.placeRelative(0, 0) }
}

/** Each main tab's own colour (the colour-chip look, ColorTabs.kt): its filled icon, its name and its soft capsule. */
internal fun navigationTint(id: String): Color = when(id) {
    "home" -> UiTint.Blue
    "explore" -> UiTint.Orange
    ReeViewRoute -> UiTint.Indigo
    StudyHubRoute -> UiTint.Green
    AccountRoute -> UiTint.Purple
    else -> UiTint.Blue
}

/**
 * The main bar: a white floating capsule without a border, on a soft shadow, with five equal slots — the icon and a
 * small name under it. The open tab's icon is filled and, with its name, in the tab's own colour, on a light capsule
 * of that colour that slides to the next tab and changes colour on the way (it follows the pager while swiping).
 * Slots never change width, so nothing jumps when the tab changes. [compact]: round icon-only slots.
 */
@Composable fun FloatingNavigation(
    page: String,
    compact: Boolean,
    onNavigate: (String) -> Unit,
    menuWidth: () -> Dp = { navigationMenuWidth(compact) }
) {
    val reduced = LocalReducedMotion.current
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val destinations = listOf(
        Destination("home", tr("خانه", "Home"), UiIcons.Home, UiIcons.HomeFilled),
        Destination("explore", tr("کشف", "Explore"), UiIcons.Explore, UiIcons.ExploreFilled),
        Destination(ReeViewRoute, tr("ری‌ویو", "ReeView"), UiIcons.Film, UiIcons.FilmFilled),
        Destination(StudyHubRoute, studySectionTitle(StudyHubRoute), UiIcons.Library, UiIcons.LibraryFilled),
        Destination(AccountRoute, tr("حساب", "Account"), UiIcons.User, UiIcons.UserFilled)
    )

    // Geometry is reset (not animated) when changing between compact and expanded tabs.
    val bounds = remember(compact) { mutableStateMapOf<String, Rect>() }
    val leading = remember(compact) { Animatable(0f) }
    val trailing = remember(compact) { Animatable(0f) }
    var initialized by remember(compact) { mutableStateOf(false) }
    val target = bounds[page]
    LaunchedEffect(leading, trailing, target, reduced) {
        if(target == null) return@LaunchedEffect
        if(!initialized || reduced) {
            leading.snapTo(target.left)
            trailing.snapTo(target.right)
            initialized = true
        } else {
            val movingRight = target.center.x >= (leading.value + trailing.value) / 2f
            coroutineScope {
                launch { leading.animateTo(target.left, spring(dampingRatio = .90f, stiffness = if(movingRight) 290f else 620f)) }
                launch { trailing.animateTo(target.right, spring(dampingRatio = .90f, stiffness = if(movingRight) 620f else 290f)) }
            }
        }
    }
    // The capsule's colour travels with it: a light wash of the open tab's colour.
    val capsule by animateColorAsState(navigationTint(page).copy(alpha = if(dark) .24f else .13f),
        if(reduced) snap() else tween(260), label = "nav-capsule")

    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = navigationMenuHorizontalInset), contentAlignment = Alignment.BottomCenter) {
        val compactSize = minOf(44.dp, ((minOf(maxWidth, navigationMenuWidth(true)) - 10.dp) / destinations.size).coerceAtLeast(0.dp))
        Surface(
            modifier = Modifier.navigationBarWidth(menuWidth),
            shape = CircleShape,
            color = colors.surface,
            // No border on white; in dark mode a faint edge keeps the bar apart from the page.
            border = if(dark) BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .35f)) else null,
            contentColor = colors.onSurface,
            shadowElevation = 8.dp,
            tonalElevation = 0.dp
        ) {
            // The capsule and the tab bounds share the unpadded row's coordinates.
            Box(Modifier.padding(5.dp)) {
                Row(
                    Modifier.fillMaxWidth().drawBehind {
                        val tab = bounds[page] ?: return@drawBehind
                        val left = (if(initialized) leading.value else tab.left).coerceIn(0f, size.width)
                        val right = (if(initialized) trailing.value else tab.right).coerceIn(left, size.width)
                        drawRoundRect(color = capsule, topLeft = Offset(left, (size.height - tab.height) / 2f), size = Size(right - left, tab.height), cornerRadius = CornerRadius(tab.height / 2f))
                    }.selectableGroup(),
                    horizontalArrangement = if(compact) Arrangement.SpaceBetween else Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    destinations.forEach { destination ->
                        val active = page == destination.id
                        // In dark mode the colour is lifted toward white so the indigo and purple stay readable.
                        val tint = navigationTint(destination.id).let { if(dark) lerp(it, Color.White, .3f) else it }
                        val ink by animateColorAsState(if(active) tint else colors.onSurfaceVariant,
                            if(reduced) snap() else tween(220), label = "nav-ink")
                        val tabShape = if(compact) CircleShape else RoundedCornerShape(26.dp)
                        Column(
                            Modifier.then(if(compact) Modifier.size(compactSize) else Modifier.weight(1f).height(54.dp))
                                .onGloballyPositioned { coordinates ->
                                    val point = coordinates.positionInParent()
                                    val rect = Rect(point, Size(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
                                    // Write only real changes: each write recomposes the bar, which lays out and calls this again.
                                    if(bounds[destination.id] != rect) bounds[destination.id] = rect
                                }.clip(tabShape)
                                .selectable(active, role = Role.Tab, onClick = { onNavigate(destination.id) })
                                .semantics { contentDescription = destination.label },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
                        ) {
                            AppIcon(
                                if(active) destination.filled else destination.outline,
                                null,
                                Modifier.size(22.dp),
                                ink
                            )
                            if(!compact) Text(
                                destination.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = ink,
                                fontWeight = if(active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
