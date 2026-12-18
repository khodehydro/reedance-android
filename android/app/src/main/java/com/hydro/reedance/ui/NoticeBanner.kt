package com.hydro.reedance.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import com.hydro.reedance.data.Notice
import com.hydro.reedance.data.NoticeKind
import com.hydro.reedance.data.Notices
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/*
 * The app's notices as iOS-style banners (replacing Material snackbars and system toasts): a floating capsule under the
 * status bar with a coloured glyph, sliding down with a spring and leaving upwards. Swipe it up or tap it to dismiss;
 * holding it keeps it on screen. One at a time, in order (data/Notices.kt).
 *
 * Every window that can cover the app hosts the banner: the app itself ([AppNoticeHost]) and each bottom sheet
 * ([SheetNoticeHost], a popup of the sheet's own window). Only the newest host shows it, so a banner is never hidden
 * behind an open sheet.
 */

/** Hosts on screen, oldest first; the last one shows the notices. */
private val noticeHosts = mutableStateListOf<Int>()
private var nextNoticeHost = 0

@Composable private fun rememberNoticeHostActive(): Boolean {
    val id = remember { ++nextNoticeHost }
    DisposableEffect(id) {
        noticeHosts.add(id)
        onDispose { noticeHosts.remove(id) }
    }
    return noticeHosts.lastOrNull() == id
}

/** The app's banner, drawn over everything in the app's window (ReedanceApp). */
@Composable internal fun AppNoticeHost() {
    val active = rememberNoticeHostActive()
    val top = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
    NoticeStage(active, top, popup = false)
}

/** The banner of a bottom sheet: a popup of the sheet's window, so it stays above the sheet (ReedanceBottomSheet). */
@Composable internal fun SheetNoticeHost() {
    val active = rememberNoticeHostActive()
    val top = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
    NoticeStage(active, top, popup = true)
}

/** Centred at the top of the host's window (the content keeps clear of the status bar itself). */
private object TopOfWindow : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        IntOffset(((windowSize.width - popupContentSize.width) / 2).coerceAtLeast(0), 0)
}

/** One notice at a time: the head of the queue comes in once the previous banner has fully gone out. */
@Composable private fun NoticeStage(active: Boolean, topInset: Dp, popup: Boolean) {
    val queue by Notices.queue.collectAsState()
    val head = if(active) queue.firstOrNull() else null
    var current by remember { mutableStateOf<Notice?>(null) }
    val visibility = remember { MutableTransitionState(false) }
    LaunchedEffect(head?.id) {
        if(current?.id == head?.id) return@LaunchedEffect
        if(current != null) {
            visibility.targetState = false
            snapshotFlow { visibility.isIdle && !visibility.currentState }.first { it }
        }
        current = head
        if(head != null) visibility.targetState = true
    }
    val shown = current ?: return
    // The same notice posted again (its repeat count, a new kind) updates the banner in place.
    val notice = queue.firstOrNull { it.id == shown.id } ?: shown
    val reduced = LocalReducedMotion.current
    val lift = with(LocalDensity.current) { (topInset + 96.dp).roundToPx() }
    val body: @Composable () -> Unit = {
        Box(Modifier.then(if(popup) Modifier else Modifier.fillMaxWidth()).padding(top = topInset + 6.dp), contentAlignment = Alignment.TopCenter) {
            AnimatedVisibility(
                visibleState = visibility,
                enter = if(reduced) fadeIn(tween(160)) else
                    slideInVertically(spring<IntOffset>(dampingRatio = .74f, stiffness = 420f)) { -(it + lift) } +
                        fadeIn(tween(180)) +
                        scaleIn(spring<Float>(dampingRatio = .74f, stiffness = 420f), initialScale = .88f, transformOrigin = TransformOrigin(.5f, 0f)),
                exit = if(reduced) fadeOut(tween(160)) else
                    slideOutVertically(tween<IntOffset>(280, easing = FastOutLinearInEasing)) { -(it + lift) } +
                        fadeOut(tween(220, delayMillis = 60)) +
                        scaleOut(tween<Float>(280), targetScale = .92f, transformOrigin = TransformOrigin(.5f, 0f)),
            ) {
                NoticeCard(notice) { Notices.done(notice.id) }
            }
        }
    }
    if(popup) Popup(popupPositionProvider = TopOfWindow,
        properties = PopupProperties(focusable = false, dismissOnBackPress = false, dismissOnClickOutside = false)) { body() }
    else body()
}

/** The capsule: glyph and text on the system-like material, a soft shadow and a hairline edge. */
@Composable private fun NoticeCard(notice: Notice, dismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val text = noticeText(notice.text)
    val accent = noticeAccent(notice.kind, dark, colors.primary)
    val container = if(dark) Color(0xFF2C2C2E) else Color.White
    val onContainer = if(dark) Color.White else Color(0xFF1C1C1E)
    val hairline = if(dark) Color.White.copy(alpha = .09f) else Color.Black.copy(alpha = .05f)
    val shadow = Color.Black.copy(alpha = if(dark) .55f else .2f)
    val shape = RoundedCornerShape(28.dp)
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var pressed by remember(notice.id) { mutableStateOf(false) }
    var dragging by remember(notice.id) { mutableStateOf(false) }
    var raw by remember(notice.id) { mutableFloatStateOf(0f) }
    val drag = remember(notice.id) { Animatable(0f) }
    val scale by animateFloatAsState(if(pressed) .965f else 1f, spring(dampingRatio = .6f, stiffness = 600f), label = "noticePress")
    val dismissDistance = with(LocalDensity.current) { 28.dp.toPx() }
    LaunchedEffect(notice.id) { noticeHaptic(view, notice.kind) }
    // Held (pressed or dragged): stays; let go: its time starts again. Posted again: its time restarts.
    LaunchedEffect(notice.id, notice.repeat, pressed || dragging) {
        if(!pressed && !dragging) { delay(noticeDuration(notice.kind, text)); dismiss() }
    }
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .widthIn(max = 440.dp)
            .graphicsLayer { translationY = drag.value; scaleX = scale; scaleY = scale }
            .shadow(18.dp, shape, ambientColor = shadow, spotColor = shadow)
            .clip(shape)
            .background(container)
            .border(.5.dp, hairline, shape)
            .pointerInput(notice.id) {
                detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = { dismiss() })
            }
            .pointerInput(notice.id) {
                detectVerticalDragGestures(
                    onDragStart = { dragging = true; raw = drag.value },
                    onDragEnd = {
                        dragging = false
                        if(drag.value < -dismissDistance) dismiss()
                        else scope.launch { drag.animateTo(0f, spring(dampingRatio = .7f, stiffness = 500f)) }
                    },
                    onDragCancel = {
                        dragging = false
                        scope.launch { drag.animateTo(0f, spring(dampingRatio = .7f, stiffness = 500f)) }
                    },
                    onVerticalDrag = { change, amount ->
                        change.consume()
                        raw += amount
                        // Up follows the finger; down resists like a rubber band.
                        val offset = if(raw <= 0f) raw else raw * .22f
                        scope.launch { drag.snapTo(offset) }
                    })
            }
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .heightIn(min = 56.dp)
            .padding(start = 11.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        NoticeGlyph(notice, accent)
        Text(text, Modifier.weight(1f, fill = false), color = onContainer, fontSize = 15.sp, lineHeight = 20.sp,
            fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** The kind's mark: a white glyph on a filled circle of the kind's colour (a given icon replaces the glyph). */
@Composable private fun NoticeGlyph(notice: Notice, accent: Color) {
    Box(Modifier.size(34.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
        val icon = notice.icon ?: when(notice.kind) {
            NoticeKind.SUCCESS -> UiIcons.Check
            NoticeKind.PREMIUM -> UiIcons.CrownFilled
            else -> null
        }
        if(icon != null) AppIcon(icon, null, Modifier.size(18.dp), tint = Color.White)
        else Canvas(Modifier.size(18.dp)) {
            val stroke = 2.4.dp.toPx()
            when(notice.kind) {
                NoticeKind.OFFLINE -> wifiOff(stroke, accent)
                NoticeKind.INFO -> {
                    drawCircle(Color.White, stroke * .75f, Offset(size.width / 2, size.height * .16f))
                    drawLine(Color.White, Offset(size.width / 2, size.height * .42f), Offset(size.width / 2, size.height * .88f), stroke, StrokeCap.Round)
                }
                else -> {
                    drawLine(Color.White, Offset(size.width / 2, size.height * .12f), Offset(size.width / 2, size.height * .58f), stroke, StrokeCap.Round)
                    drawCircle(Color.White, stroke * .75f, Offset(size.width / 2, size.height * .86f))
                }
            }
        }
    }
}

/** No connection: three Wi-Fi arcs and a dot, crossed out (the cut keeps the circle's colour around the slash). */
private fun DrawScope.wifiOff(stroke: Float, background: Color) {
    val center = Offset(size.width / 2, size.height * .86f)
    for(radius in listOf(size.height * .26f, size.height * .48f, size.height * .70f)) {
        drawArc(Color.White, -135f, 90f, false, Offset(center.x - radius, center.y - radius), Size(radius * 2, radius * 2),
            style = Stroke(stroke, cap = StrokeCap.Round))
    }
    drawCircle(Color.White, stroke * .7f, center)
    val from = Offset(size.width * .1f, size.height * .06f)
    val to = Offset(size.width * .9f, size.height * .94f)
    drawLine(background, from, to, stroke * 2.4f, StrokeCap.Round)
    drawLine(Color.White, from, to, stroke, StrokeCap.Round)
}

/** iOS system colours for the kinds; plain information takes the app's own colour. */
private fun noticeAccent(kind: NoticeKind, dark: Boolean, primary: Color): Color = when(kind) {
    NoticeKind.SUCCESS -> if(dark) Color(0xFF30D158) else Color(0xFF34C759)
    NoticeKind.ERROR -> if(dark) Color(0xFFFF453A) else Color(0xFFFF3B30)
    NoticeKind.OFFLINE -> if(dark) Color(0xFFFF9F0A) else Color(0xFFFF9500)
    NoticeKind.PREMIUM -> Color(0xFFF2B01E)
    NoticeKind.INFO -> primary
}

/** Long enough to read: about 55 ms a character, 2.6–6 s; problems stay a little longer. */
private fun noticeDuration(kind: NoticeKind, text: String): Long =
    (1800L + text.length * 55L).coerceIn(2600L, 6000L) + if(kind == NoticeKind.ERROR) 900L else 0L

/** A bilingual «فارسی / English» message shows the side of the app language; any other text is shown as it is. */
@Composable private fun noticeText(text: String): String {
    val split = text.indexOf(" / ")
    if(split < 0) return text
    return if(LocalFa.current) text.substring(0, split).trim() else text.substring(split + 3).trim()
}

/** A light tap with the banner: confirm for success, reject for a problem, a tick otherwise. */
private fun noticeHaptic(view: View, kind: NoticeKind) {
    val feedback = when(kind) {
        NoticeKind.SUCCESS -> if(Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK
        NoticeKind.ERROR -> if(Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
        else -> HapticFeedbackConstants.CLOCK_TICK
    }
    view.performHapticFeedback(feedback)
}
