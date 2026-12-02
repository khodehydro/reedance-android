package com.hydro.reedance.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

private val CapsuleHeight = 64.dp
private val ThumbSize = 54.dp
private val ThumbInset = 5.dp
private val ChevronsWidth = 46.dp
private val ChevronsEndPadding = 20.dp

/**
 * A capsule whose round handle must be dragged all the way to the right to continue. Chevrons
 * inside the track pulse left → right to show the direction. The direction is physical (right)
 * in both Persian and English. TalkBack users get a regular button action with the same label.
 */
@Composable internal fun SwipeToStart(label: String, onComplete: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, trackColor: Color, fillColor: Color, thumbColor: Color, iconColor: Color,
    contentColor: Color) {
    val density = LocalDensity.current
    val reduced = LocalReducedMotion.current
    val haptics = LocalHapticFeedback.current
    val complete by rememberUpdatedState(onComplete)
    var maxOffset by remember { mutableFloatStateOf(0f) }
    var drag by remember { mutableFloatStateOf(0f) }
    var completed by remember { mutableStateOf(false) }
    fun finish() {
        if(completed) return
        completed = true
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        complete()
    }
    val dragState = rememberDraggableState { delta -> drag = (drag + delta).coerceIn(0f, maxOffset) }
    val progress = { if(maxOffset > 0f) (drag / maxOffset).coerceIn(0f, 1f) else 0f }
    // Geometry is laid out left-to-right so "drag to the right" means the same thing in Persian.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(modifier.height(CapsuleHeight).clip(CircleShape).background(trackColor)
            .onSizeChanged { maxOffset = (it.width - with(density) { (ThumbSize + ThumbInset * 2).toPx() }).coerceAtLeast(0f) }
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                if(enabled) onClick(label) { finish(); true } else disabled()
            }
            .draggable(dragState, Orientation.Horizontal, enabled = enabled && !completed,
                onDragStopped = { velocity ->
                    val done = maxOffset > 0f && (drag >= maxOffset * .82f || (velocity > 1_800f && drag >= maxOffset * .4f))
                    val target = if(done) maxOffset else 0f
                    animate(drag, target, animationSpec = if(done) tween<Float>(if(reduced) 0 else 140)
                        else spring<Float>(dampingRatio = .72f, stiffness = 500f)) { value, _ -> drag = value }
                    if(done) finish()
                }),
            contentAlignment = Alignment.CenterStart) {
            // The track fills behind the handle as it travels.
            Box(Modifier.fillMaxHeight().width(with(density) { drag.toDp() } + ThumbSize + ThumbInset * 2)
                .background(fillColor, CircleShape))
            Text(label, Modifier.fillMaxWidth().padding(start = ThumbSize + ThumbInset * 2 + 8.dp,
                end = ChevronsWidth + ChevronsEndPadding + 8.dp).graphicsLayer { alpha = (1f - progress() * 1.6f).coerceIn(0f, 1f) },
                color = contentColor, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SwipeChevrons(contentColor, reduced, { 1f - progress() },
                Modifier.align(Alignment.CenterEnd).padding(end = ChevronsEndPadding).size(ChevronsWidth, 18.dp))
            Box(Modifier.offset { IntOffset(drag.roundToInt(), 0) }.padding(ThumbInset).size(ThumbSize)
                .background(thumbColor, CircleShape), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(24.dp)) {
                    val stroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val y = size.height / 2
                    drawLine(iconColor, Offset(size.width * .18f, y), Offset(size.width * .8f, y), stroke.width, StrokeCap.Round)
                    drawPath(Path().apply {
                        moveTo(size.width * .52f, size.height * .22f)
                        lineTo(size.width * .8f, y)
                        lineTo(size.width * .52f, size.height * .78f)
                    }, iconColor, style = stroke)
                }
            }
        }
    }
}

/** Three chevrons; a brightness wave runs through them toward the right, every 1.4s. */
@Composable private fun SwipeChevrons(color: Color, reduced: Boolean, visibility: () -> Float, modifier: Modifier) {
    val phase = if(reduced) null else rememberInfiniteTransition(label = "Swipe hint")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(1_400, easing = LinearEasing)), label = "Swipe hint phase")
    Canvas(modifier) {
        val count = 3
        val step = size.width / count
        val stroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val shown = visibility().coerceIn(0f, 1f)
        for(index in 0 until count) {
            val wave = phase?.value?.let { value ->
                val t = ((value - index * .2f) % 1f + 1f) % 1f
                if(t < .5f) sin(t / .5f * PI).toFloat() else 0f
            } ?: (.35f + .3f * index)
            val x = index * step + step * .3f
            drawPath(Path().apply {
                moveTo(x, size.height * .12f)
                lineTo(x + step * .42f, size.height / 2)
                lineTo(x, size.height * .88f)
            }, color.copy(alpha = (.25f + .75f * wave) * shown), style = stroke)
        }
    }
}
