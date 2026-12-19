package com.hydro.reedance.ui

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/**
 * One row of an [IosMenu]: the label (and an optional [detail] line under it, e.g. a size), the icon at the far end,
 * red for a [destructive] action, and a leading check when [checked] is true (a picker such as a sort order).
 */
internal class IosMenuItem(
    val label: String,
    val icon: Int? = null,
    val detail: String? = null,
    val destructive: Boolean = false,
    val checked: Boolean? = null,
    val onClick: () -> Unit,
)

/** iOS system red, light and dark. */
internal val IosRed = Color(0xFFFF3B30)
internal val IosRedDark = Color(0xFFFF453A)
@Composable internal fun iosRed(): Color = if(MaterialTheme.colorScheme.background.luminance() < .5f) IosRedDark else IosRed

private val MenuShape = RoundedCornerShape(14.dp)
private val MenuWidth = 250.dp
/** Room around the card inside the popup window, so its soft shadow is not cut off. */
private val ShadowRoom = 14.dp

/**
 * The app's pull-down menu in the iOS look (UIMenu), in place of Material's dropdown: a rounded, softly shadowed card
 * that grows out of the button that opened it (spring) and fades away, rows with the icon at the far end and hairlines
 * between them, a light tap on opening. It opens under the button, lined up with its far edge, or above it when there
 * is no room below. A tap on a row closes the menu and runs it; a tap outside or back closes it.
 * Place it in the same Box as its button: the Box is what it lines up with.
 */
@Composable internal fun IosMenu(expanded: Boolean, onDismiss: () -> Unit, items: List<IosMenuItem>, maxHeight: Dp = 420.dp) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = expanded
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(expanded) { if(expanded) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    if(!state.currentState && !state.targetState) return
    val density = LocalDensity.current
    var origin by remember { mutableStateOf(TransformOrigin(1f, 0f)) }
    val provider = remember(density) {
        with(density) { IosMenuPosition(ShadowRoom.roundToPx(), 8.dp.roundToPx(), 6.dp.roundToPx()) { origin = it } }
    }
    val reduced = LocalReducedMotion.current
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        val transition = rememberTransition(state, label = "ios-menu")
        val scale by transition.animateFloat({
            when { reduced -> snap(); targetState -> spring(dampingRatio = .74f, stiffness = 520f); else -> tween(150) }
        }, label = "scale") { open -> if(open) 1f else .3f }
        val alpha by transition.animateFloat({ if(reduced) tween(120) else tween(if(targetState) 110 else 150) }, label = "alpha") { open -> if(open) 1f else 0f }
        val colors = MaterialTheme.colorScheme
        val dark = colors.background.luminance() < .5f
        Box(Modifier.padding(ShadowRoom).graphicsLayer {
            scaleX = scale; scaleY = scale; this.alpha = alpha; transformOrigin = origin
        }) {
            Column(Modifier.width(MenuWidth)
                .shadow(22.dp, MenuShape, ambientColor = Color.Black.copy(alpha = .16f), spotColor = Color.Black.copy(alpha = .26f))
                .clip(MenuShape)
                .background(if(dark) Color(0xFF2C2C2E) else Color(0xFFF9F9F9))
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())) {
                val picker = items.any { it.checked != null }
                items.forEachIndexed { index, item ->
                    if(index > 0) Box(Modifier.fillMaxWidth().height(.5.dp).background(colors.onSurface.copy(alpha = if(dark) .16f else .12f)))
                    IosMenuRow(item, picker, dark) { onDismiss(); item.onClick() }
                }
            }
        }
    }
}

@Composable private fun IosMenuRow(item: IosMenuItem, picker: Boolean, dark: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val tint = if(item.destructive) iosRed() else colors.onSurface
    Row(Modifier.fillMaxWidth()
        .semantics { if(item.checked != null) selected = item.checked }
        .background(if(pressed) colors.onSurface.copy(alpha = if(dark) .14f else .08f) else Color.Transparent)
        .clickable(source, indication = null, role = Role.Button, onClick = onClick)
        .heightIn(min = 46.dp)
        .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if(picker) Box(Modifier.width(16.dp), contentAlignment = Alignment.Center) {
            if(item.checked == true) AppIcon(UiIcons.Check, null, Modifier.size(16.dp), tint = tint)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(item.label, color = tint, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            item.detail?.let {
                Text(it, color = colors.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        item.icon?.let { AppIcon(it, null, Modifier.size(20.dp), tint = tint) }
    }
}

/**
 * Under the anchor and lined up with its far edge (the end side in the reading direction), kept [margin] inside the
 * window; above the anchor when it does not fit below. [room] is the shadow padding around the card. Reports where the
 * anchor is relative to the menu, so the menu grows out of its button.
 */
private class IosMenuPosition(private val room: Int, private val margin: Int, private val gap: Int,
    private val onOrigin: (TransformOrigin) -> Unit) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val width = popupContentSize.width - 2 * room
        val height = popupContentSize.height - 2 * room
        val wanted = if(layoutDirection == LayoutDirection.Rtl) anchorBounds.left else anchorBounds.right - width
        val x = wanted.coerceIn(margin, (windowSize.width - width - margin).coerceAtLeast(margin))
        val below = anchorBounds.bottom + gap
        val fitsBelow = below + height <= windowSize.height - margin || anchorBounds.top - gap - height < margin
        val y = if(fitsBelow) below else anchorBounds.top - gap - height
        val originX = ((anchorBounds.center.x - x).toFloat() / width.coerceAtLeast(1)).coerceIn(0f, 1f)
        onOrigin(TransformOrigin(originX, if(fitsBelow) 0f else 1f))
        return IntOffset(x - room, y - room)
    }
}
