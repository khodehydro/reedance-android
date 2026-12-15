package com.hydro.reedance.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private data class Destination(val id: String, val label: String, val outline: Int, val filled: Int)

internal val navigationMenuHorizontalInset = 12.dp
// Five equal slots (Player, ReeView, Home in the middle, Learn, Account), each with its icon and name; the mini player matches it.
internal fun navigationMenuWidth(compact: Boolean) = if(compact) 228.dp else 372.dp

// Clamp the requested floating bar width to the available space.
internal fun Modifier.navigationBarWidth(width: () -> Dp): Modifier = layout { measurable, constraints ->
    val px = width().roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
    val child = measurable.measure(constraints.copy(minWidth = px, maxWidth = px))
    layout(child.width, child.height) { child.placeRelative(0, 0) }
}

/** Each main tab's own colour (the colour-chip look, ColorTabs.kt): its filled icon and its name. */
internal fun navigationTint(id: String): Color = when(id) {
    "home" -> UiTint.Blue
    PlayerRoute, "explore" -> UiTint.Orange
    ReeViewRoute -> UiTint.Red
    StudyHubRoute -> UiTint.Green
    AccountRoute -> UiTint.Purple
    else -> UiTint.Blue
}

/**
 * The floating bar's outline: a rounded card whose top edge rises in a soft bump in the middle, where Home's raised
 * circle sits. [rise] is the bump's height above the flat top (the shape's bounds include it), [bumpHalfWidth] half its
 * width at the base; both ends of the bump and its peak are flat, so the edge has no corner.
 */
internal class NavigationBarShape(private val rise: Dp, private val corner: Dp, private val bumpHalfWidth: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val top = rise.toPx()
        val w = size.width
        val h = size.height
        val r = minOf(corner.toPx(), (h - top) / 2f, w / 2f)
        val cx = w / 2f
        val half = minOf(bumpHalfWidth.toPx(), cx - r)
        val path = Path().apply {
            moveTo(0f, top + r)
            arcTo(Rect(0f, top, 2 * r, top + 2 * r), 180f, 90f, false)
            lineTo(cx - half, top)
            cubicTo(cx - half * .55f, top, cx - half * .5f, 0f, cx, 0f)
            cubicTo(cx + half * .5f, 0f, cx + half * .55f, top, cx + half, top)
            lineTo(w - r, top)
            arcTo(Rect(w - 2 * r, top, w, top + 2 * r), 270f, 90f, false)
            lineTo(w, h - r)
            arcTo(Rect(w - 2 * r, h - 2 * r, w, h), 0f, 90f, false)
            lineTo(r, h)
            arcTo(Rect(0f, h - 2 * r, 2 * r, h), 90f, 90f, false)
            close()
        }
        Outline.Generic(path)
    }
}

/**
 * The main bar, floating and detached: a white card with large rounded corners on a soft shadow (no border on white),
 * five equal slots with an icon and a small name. Home is in the middle as a raised round button in its blue, sitting
 * in a soft bump of the bar's top edge; Player and ReeView are together on one side, Learn and Account on the other
 * (the pager follows the same order, MainTabSwipe.kt). The open tab's icon is filled and, with its name, in the tab's
 * own colour. Slots never change width, so nothing jumps when the tab changes. [compact]: icons only.
 */
@Composable fun FloatingNavigation(
    page: String,
    compact: Boolean,
    onNavigate: (String) -> Unit,
    menuWidth: () -> Dp = { navigationMenuWidth(compact) },
    overReeView: Boolean = false
) {
    val reduced = LocalReducedMotion.current
    val theme = MaterialTheme.colorScheme
    // On ReeView (always dark) the bar turns dark too, in a soft cross-fade; in the dark theme nothing changes.
    val night by animateFloatAsState(if(overReeView) 1f else 0f, if(reduced) snap() else tween(420, easing = FastOutSlowInEasing),
        label = "nav-night")
    val surface = lerp(theme.surface, CharcoalDarkColors.surface, night)
    val onSurfaceVariant = lerp(theme.onSurfaceVariant, CharcoalDarkColors.onSurfaceVariant, night)
    val outlineVariant = lerp(theme.outlineVariant, CharcoalDarkColors.outlineVariant, night)
    val dark = surface.luminance() < .5f
    val home = Destination("home", tr("خانه", "Home"), UiIcons.Home, UiIcons.HomeFilled)
    val start = listOf(
        Destination(PlayerRoute, tr("پلیر", "Player"), UiIcons.MusicNote, UiIcons.MusicNoteFilled),
        Destination(ReeViewRoute, tr("ری‌ویو", "ReeView"), UiIcons.Film, UiIcons.FilmFilled)
    )
    val end = listOf(
        Destination(StudyHubRoute, studySectionTitle(StudyHubRoute), UiIcons.Library, UiIcons.LibraryFilled),
        Destination(AccountRoute, tr("حساب", "Account"), UiIcons.User, UiIcons.UserFilled)
    )
    val rise = if(compact) 12.dp else 16.dp
    val barHeight = if(compact) 52.dp else 64.dp
    val circle = if(compact) 40.dp else 48.dp
    val shape = remember(rise) { NavigationBarShape(rise, corner = 28.dp, bumpHalfWidth = 54.dp) }

    @Composable fun inkOf(destination: Destination, active: Boolean): Color {
        // In dark mode the colour is lifted toward white so the red and purple stay readable.
        val base = navigationTint(destination.id)
        val lift = if(theme.surface.luminance() < .5f) .3f else .3f * night
        val tint = lerp(base, Color.White, lift)
        val ink by animateColorAsState(if(active) tint else theme.onSurfaceVariant, if(reduced) snap() else tween(220), label = "nav-ink")
        // The inactive grey follows the bar's own fade (ink only animates the active switch).
        return if(active) ink else lerp(ink, onSurfaceVariant, night)
    }

    @Composable fun Label(destination: Destination, active: Boolean, ink: Color) {
        if(!compact) Text(
            destination.label,
            style = MaterialTheme.typography.labelSmall,
            color = ink,
            fontWeight = if(active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }

    @Composable fun RowScope.Slot(destination: Destination) {
        val active = page == destination.id
        val ink = inkOf(destination, active)
        Column(
            Modifier.weight(1f).fillMaxHeight().padding(top = rise + 4.dp, bottom = if(compact) 4.dp else 10.dp)
                .clip(RoundedCornerShape(20.dp))
                .selectable(active, role = Role.Tab, onClick = { onNavigate(destination.id) })
                .semantics { contentDescription = destination.label },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if(compact) Arrangement.Center else Arrangement.spacedBy(3.dp, Alignment.Bottom)
        ) {
            AppIcon(if(active) destination.filled else destination.outline, null, Modifier.size(22.dp), ink)
            Label(destination, active, ink)
        }
    }

    Box(Modifier.fillMaxWidth().padding(horizontal = navigationMenuHorizontalInset), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.navigationBarWidth(menuWidth).height(rise + barHeight)) {
            // The card: white, the bump in the middle of its top edge, on a soft shadow; a faint edge in dark mode only.
            Box(Modifier.matchParentSize().shadow(8.dp, shape, clip = false).background(surface, shape)
                .then(if(dark) Modifier.border(1.dp, outlineVariant.copy(alpha = .35f), shape) else Modifier))
            Row(Modifier.fillMaxSize().padding(horizontal = 6.dp).selectableGroup(), verticalAlignment = Alignment.Bottom) {
                start.forEach { Slot(it) }
                // Home: the raised round button in the bump, its name under it like the other slots.
                val active = page == home.id
                val ink = inkOf(home, active)
                val homeBlue = navigationTint(home.id)
                Column(
                    Modifier.weight(1f).fillMaxHeight().padding(top = 3.dp, bottom = if(compact) 3.dp else 10.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .selectable(active, role = Role.Tab, onClick = { onNavigate(home.id) })
                        .semantics { contentDescription = home.label },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = if(compact) Arrangement.Center else Arrangement.spacedBy(3.dp, Alignment.Bottom)
                ) {
                    Box(Modifier.size(circle).shadow(6.dp, CircleShape, ambientColor = homeBlue, spotColor = homeBlue)
                        .background(homeBlue, CircleShape), contentAlignment = Alignment.Center) {
                        AppIcon(UiIcons.HomeFilled, null, Modifier.size(if(compact) 20.dp else 22.dp), Color.White)
                    }
                    Label(home, active, ink)
                }
                end.forEach { Slot(it) }
            }
        }
    }
}
