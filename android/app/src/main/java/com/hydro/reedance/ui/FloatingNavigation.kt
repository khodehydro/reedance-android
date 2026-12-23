package com.hydro.reedance.ui

import androidx.compose.animation.Crossfade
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
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

private data class Destination(val id: String, val label: String, val outline: Int, val filled: Int)

internal val navigationMenuHorizontalInset = 12.dp
// Five equal slots (Player, Explore, Home in the middle, Learn, Account), each with its icon and name; the mini player
// matches it.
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
    PlayerRoute -> UiTint.Orange
    // Explore, the tab beside Home (ReeView is hidden: ReeViewVisibility.kt): its own colour, not the Player's orange.
    "explore" -> UiTint.Pink
    ReeViewRoute -> UiTint.Red
    StudyHubRoute -> UiTint.Green
    AccountRoute -> UiTint.Purple
    else -> UiTint.Blue
}

/** Slots of the main bar and its side padding: the bump and the circle sit over slot [position] (0 = the first, at the start). */
internal const val NavigationSlotCount = 5
internal val NavigationSidePadding = 6.dp

/**
 * The floating bar's outline: a rounded card whose top edge rises in a soft bump over the open tab, where its raised
 * circle sits. [rise] is the bump's height above the flat top (the shape's bounds include it), [bumpHalfWidth] half its
 * width at the base; both ends of the bump and its peak are flat, so the edge has no corner. [position] is the slot under
 * the bump (fractional while it slides; in the reading direction, so the first slot is on the right in Persian). Near
 * an end the bump narrows a little and the top corner on that side tightens, so the bump never runs into the corner.
 */
internal class NavigationBarShape(private val rise: Dp, private val corner: Dp, private val bumpHalfWidth: Dp,
    private val position: Float = (NavigationSlotCount - 1) / 2f, private val minHalfWidth: Dp = 34.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val top = rise.toPx()
        val w = size.width
        val h = size.height
        val r = minOf(corner.toPx(), (h - top) / 2f, w / 2f)
        val pad = NavigationSidePadding.toPx()
        val slot = (w - 2 * pad) / NavigationSlotCount
        val fromStart = pad + slot * (position + .5f)
        val cx = if(layoutDirection == LayoutDirection.Rtl) w - fromStart else fromStart
        // As wide as asked, but not into a corner (down to minHalfWidth, then the corner itself gets smaller).
        val room = minOf(cx, w - cx)
        val half = minOf(bumpHalfWidth.toPx(), maxOf(minHalfWidth.toPx(), room - r), room - 1f).coerceAtLeast(1f)
        val leftR = (cx - half).coerceIn(0f, r)
        val rightR = (w - cx - half).coerceIn(0f, r)
        val path = Path().apply {
            moveTo(0f, top + leftR)
            if(leftR > .5f) arcTo(Rect(0f, top, 2 * leftR, top + 2 * leftR), 180f, 90f, false)
            lineTo(cx - half, top)
            cubicTo(cx - half * .55f, top, cx - half * .5f, 0f, cx, 0f)
            cubicTo(cx + half * .5f, 0f, cx + half * .55f, top, cx + half, top)
            lineTo(w - rightR, top)
            if(rightR > .5f) arcTo(Rect(w - 2 * rightR, top, w, top + 2 * rightR), 270f, 90f, false)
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
 * five equal slots with an icon and a small name: Player and Explore on one side, Home in the middle, Learn and Account
 * on the other (the pager follows the same order, MainTabSwipe.kt). The open tab is a raised round button in its own
 * colour, sitting in a soft bump of the bar's top edge; when another tab opens, the circle and the bump slide over to
 * it together (a soft spring; instant with reduced motion) and the circle's colour and icon change on the way. The open
 * tab's name is in its colour. Slots never change width, so nothing jumps. [compact]: icons only.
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
    // ReeView is hidden for now (ReeViewVisibility.kt): Explore — a page of its own until now — takes its slot beside
    // the Player and Home, in the same list order as mainTabRoutes (MainTabSwipe.kt).
    val start = listOf(
        Destination(PlayerRoute, tr("پلیر", "Player"), UiIcons.MusicNote, UiIcons.MusicNoteFilled),
        if(ReeViewVisible) Destination(ReeViewRoute, tr("ری‌ویو", "ReeView"), UiIcons.Film, UiIcons.FilmFilled)
        else Destination("explore", tr("کشف", "Explore"), UiIcons.Explore, UiIcons.ExploreFilled)
    )
    val end = listOf(
        Destination(StudyHubRoute, studySectionTitle(StudyHubRoute), UiIcons.Library, UiIcons.LibraryFilled),
        Destination(AccountRoute, tr("حساب", "Account"), UiIcons.User, UiIcons.UserFilled)
    )
    val destinations = start + home + end
    // The circle stays on the last open tab while a page outside the five is shown (a song, a study section…).
    val lastTab = remember { intArrayOf(destinations.indexOf(home)) }
    destinations.indexOfFirst { it.id == page }.takeIf { it >= 0 }?.let { lastTab[0] = it }
    val target = lastTab[0]
    val positionState = animateFloatAsState(target.toFloat(),
        if(reduced) snap() else spring(dampingRatio = .78f, stiffness = 380f), label = "nav-bump")
    val rise = if(compact) 12.dp else 16.dp
    val barHeight = if(compact) 52.dp else 64.dp
    val circle = if(compact) 40.dp else 48.dp

    // In dark mode (or over ReeView) a tab's name and icon are lifted a little toward white so the red and purple stay
    // readable on the dark bar; only a little (12%), so ReeView's red stays red, not pink. The circle is never lifted.
    fun lifted(color: Color): Color = lerp(color, Color.White, if(theme.surface.luminance() < .5f) .12f else .12f * night)

    @Composable fun inkOf(destination: Destination, active: Boolean): Color {
        val ink by animateColorAsState(if(active) lifted(navigationTint(destination.id)) else theme.onSurfaceVariant,
            if(reduced) snap() else tween(220), label = "nav-ink")
        // The inactive grey follows the bar's own fade (ink only animates the active switch).
        return if(active) ink else lerp(ink, onSurfaceVariant, night)
    }

    @Composable fun Label(destination: Destination, active: Boolean, ink: Color, modifier: Modifier = Modifier) {
        if(!compact) Text(
            destination.label,
            modifier,
            style = MaterialTheme.typography.labelSmall,
            color = ink,
            fontWeight = if(active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }

    @Composable fun RowScope.Slot(destination: Destination, index: Int) {
        val active = index == target
        val ink = inkOf(destination, active)
        Column(
            Modifier.weight(1f).fillMaxHeight().padding(top = rise + 4.dp, bottom = if(compact) 4.dp else 10.dp)
                .clip(RoundedCornerShape(20.dp))
                .selectable(page == destination.id, role = Role.Tab, onClick = { onNavigate(destination.id) })
                .semantics { contentDescription = destination.label },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if(compact) Arrangement.Center else Arrangement.spacedBy(3.dp, Alignment.Bottom)
        ) {
            // The slot's own icon gives way to the circle: it fades out as the circle arrives and back as it leaves.
            AppIcon(if(active) destination.filled else destination.outline, null,
                Modifier.size(22.dp).graphicsLayer { alpha = abs(positionState.value - index).coerceIn(0f, 1f) }, ink)
            Label(destination, active, ink)
        }
    }

    Box(Modifier.fillMaxWidth().padding(horizontal = navigationMenuHorizontalInset), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.navigationBarWidth(menuWidth).height(rise + barHeight)) {
            // The card: white, the bump over the open tab, on a soft shadow; a faint edge in dark mode only.
            NavigationCard(positionState, rise, surface, outlineVariant, dark)
            Row(Modifier.fillMaxSize().padding(horizontal = NavigationSidePadding).selectableGroup(), verticalAlignment = Alignment.Bottom) {
                start.forEachIndexed { i, destination -> Slot(destination, i) }
                Slot(home, start.size)
                end.forEachIndexed { i, destination -> Slot(destination, start.size + 1 + i) }
            }
            // The raised circle of the open tab, in its colour, laid out like a slot (circle, then room for the name)
            // and slid over the slots: only its placement follows the spring, nothing is recomposed for it.
            val open = destinations[target]
            // The tab's own full colour under its white icon, in both themes and over ReeView (no lift: that washed it out).
            val circleColor by animateColorAsState(navigationTint(open.id), if(reduced) snap() else tween(260), label = "nav-circle")
            Column(
                Modifier.fillMaxHeight().layout { measurable, constraints ->
                    val pad = NavigationSidePadding.roundToPx()
                    val slot = (constraints.maxWidth - 2 * pad) / NavigationSlotCount.toFloat()
                    val placeable = measurable.measure(Constraints.fixed(slot.roundToInt(), constraints.maxHeight))
                    // placeRelative mirrors it in Persian, the same way the Row mirrors the slots.
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.placeRelative((pad + slot * positionState.value).roundToInt(), 0) }
                }.padding(top = 3.dp, bottom = if(compact) 3.dp else 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = if(compact) Arrangement.Center else Arrangement.spacedBy(3.dp, Alignment.Bottom)
            ) {
                Box(Modifier.size(circle).shadow(6.dp, CircleShape, ambientColor = circleColor, spotColor = circleColor)
                    .background(circleColor, CircleShape), contentAlignment = Alignment.Center) {
                    Crossfade(open, animationSpec = if(reduced) snap() else tween(180), label = "nav-circle-icon") { shown ->
                        AppIcon(shown.filled, null, Modifier.size(if(compact) 20.dp else 22.dp), Color.White)
                    }
                }
                // Room for the slot's name under the circle (the name itself is drawn by the slot).
                Label(open, true, Color.Transparent, Modifier.clearAndSetSemantics { })
            }
        }
    }
}

/** The bar's card; only this part redraws its outline while the bump slides. */
@Composable private fun BoxScope.NavigationCard(positionState: State<Float>, rise: Dp, surface: Color, outlineVariant: Color, dark: Boolean) {
    val position = positionState.value
    val shape = remember(rise, position) { NavigationBarShape(rise, corner = 28.dp, bumpHalfWidth = 54.dp, position = position) }
    Box(Modifier.matchParentSize().shadow(8.dp, shape, clip = false).background(surface, shape)
        .then(if(dark) Modifier.border(1.dp, outlineVariant.copy(alpha = .35f), shape) else Modifier))
}
