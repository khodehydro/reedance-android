package com.hydro.reedance.ui

import android.graphics.Paint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Telegram-like spoiler: until tapped, the text is replaced by a cloud of tiny dots that drift and twinkle
 * in place, exactly over the text's lines. A tap reveals it in a circle that grows from the finger while the
 * dots at the edge are pushed away and fade; tapping again covers it back. Works on every Android version
 * (no blur needed). With reduced motion the dots stand still and the reveal is instant.
 */
@Composable internal fun SpoilerText(text: String, style: TextStyle, modifier: Modifier = Modifier,
    showLabel: String, hideLabel: String, hiddenState: String) {
    var shown by rememberSaveable(text) { mutableStateOf(false) }
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val padX = with(density) { 4.dp.toPx() }
    val padY = with(density) { 3.dp.toPx() }
    // Where the reveal starts (text coordinates); null = from the middle (TalkBack, restored state).
    var origin by remember { mutableStateOf<Offset?>(null) }
    val reveal = remember { Animatable(if(shown) 1f else 0f) }
    LaunchedEffect(shown, reduced) {
        val target = if(shown) 1f else 0f
        if(reduced) reveal.snapTo(target)
        else reveal.animateTo(target, if(shown) tween(560, easing = LinearOutSlowInEasing) else tween(340, easing = FastOutSlowInEasing))
    }
    // The dots' clock runs only while some of them are visible, so a revealed meaning costs nothing.
    val covered by remember { derivedStateOf { reveal.value < 1f } }
    val clock = remember { mutableFloatStateOf(0f) }
    if(covered && !reduced) LaunchedEffect(Unit) {
        val start = withFrameNanos { it } - (clock.floatValue * 1e9f).toLong()
        while(true) withFrameNanos { clock.floatValue = (it - start) / 1e9f }
    }
    val dots = remember(text, density) { SpoilerDots(text.hashCode(), density.density) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val ink = style.color.takeOrElse { LocalContentColor.current }

    Box(modifier.fillMaxWidth().clip(InsetControlShape)
        .semantics {
            role = Role.Button
            onClick(if(shown) hideLabel else showLabel) { origin = null; shown = !shown; true }
            if(!shown) stateDescription = hiddenState
        }
        .pointerInput(Unit) { detectTapGestures { tap -> origin = Offset(tap.x - padX, tap.y - padY); shown = !shown } }
        .padding(horizontal = 4.dp, vertical = 3.dp)) {
        Text(bidiParagraphs(text), Modifier.fillMaxWidth().drawWithContent {
            val progress = reveal.value
            val from = origin ?: Offset(size.width / 2f, size.height / 2f)
            val reach = maxOf(hypot(from.x, from.y), hypot(size.width - from.x, from.y),
                hypot(from.x, size.height - from.y), hypot(size.width - from.x, size.height - from.y)) + dots.band
            val radius = progress * reach
            when {
                progress >= 1f -> drawContent()
                progress > 0f -> clipPath(Path().apply { addOval(Rect(from, radius)) }) { this@drawWithContent.drawContent() }
            }
            if(progress < 1f) layout?.let { dots.draw(this, it, clock.floatValue, ink, from, radius) }
        }, onTextLayout = { layout = it }, style = style)
    }
}

/** The dot field of one spoiler. Every dot is a pure function of time, so nothing is stored per frame. */
private class SpoilerDots(private val seed: Int, private val density: Float) {
    val band = 22f * density // width of the reveal edge where dots are blown away
    private val push = 12f * density
    private val small = Paint().apply { isAntiAlias = true; strokeCap = Paint.Cap.ROUND; strokeWidth = 1.25f * density }
    private val large = Paint().apply { isAntiAlias = true; strokeCap = Paint.Cap.ROUND; strokeWidth = 1.9f * density }
    private var buffers = Array(Buckets * 2) { FloatArray(0) }
    private val filled = IntArray(Buckets * 2)
    private var rects = FloatArray(0)
    private var areas = FloatArray(0)
    private var lines = 0
    private var total = 0f
    private var count = 0
    private var measured: TextLayoutResult? = null

    /** Text lines as boxes (slightly trimmed to the letters' body), and a dot count from their area. */
    private fun measure(layout: TextLayoutResult) {
        if(measured === layout) return
        measured = layout
        lines = layout.lineCount
        rects = FloatArray(lines * 4)
        areas = FloatArray(lines)
        total = 0f
        for(line in 0 until lines) {
            val left = min(layout.getLineLeft(line), layout.getLineRight(line))
            val right = max(layout.getLineLeft(line), layout.getLineRight(line))
            val top = layout.getLineTop(line)
            val height = layout.getLineBottom(line) - top
            rects[line * 4] = left; rects[line * 4 + 1] = top + height * .2f
            rects[line * 4 + 2] = right; rects[line * 4 + 3] = top + height * .86f
            total += (right - left).coerceAtLeast(0f) * height * .66f
            areas[line] = total
        }
        val cell = 3.4f * density
        count = (total / (cell * cell)).toInt().coerceIn(if(total > 0f) 24 else 0, 1600)
        if(buffers[0].size < count * 2) buffers = Array(Buckets * 2) { FloatArray(count * 2) }
    }

    fun draw(scope: DrawScope, layout: TextLayoutResult, time: Float, ink: Color, from: Offset, radius: Float) {
        measure(layout)
        if(count == 0) return
        filled.fill(0)
        val speedUnit = density
        for(i in 0 until count) {
            val life = .8f + 1.6f * unit(i, 1)
            val local = time + unit(i, 2) * life
            val cycle = floor(local / life).toInt()
            val age = local / life - cycle // 0..1 within this dot's life
            val key = i * 92821 + cycle * 68903
            // Area-weighted line, then a random spot in it.
            val pick = unit(key, 3) * total
            var line = 0
            while(line < lines - 1 && areas[line] < pick) line++
            val l = rects[line * 4]; val t = rects[line * 4 + 1]; val r = rects[line * 4 + 2]; val b = rects[line * 4 + 3]
            val angle = unit(key, 4) * 2f * PI.toFloat()
            val travel = (3f + 9f * unit(key, 5)) * speedUnit * age * life
            var x = (l + unit(key, 6) * (r - l) + cos(angle) * travel).coerceIn(l, r)
            var y = (t + unit(key, 7) * (b - t) + sin(angle) * travel).coerceIn(t, b)
            var alpha = sin(PI.toFloat() * age)
            if(radius > 0f) {
                val dx = x - from.x; val dy = y - from.y
                val distance = hypot(dx, dy)
                if(distance <= radius) continue
                val edge = (distance - radius) / band
                if(edge < 1f) {
                    // Blown outwards and fading at the edge of the opening circle.
                    val shove = (1f - edge) * push / distance.coerceAtLeast(1f)
                    x += dx * shove; y += dy * shove
                    alpha *= edge
                }
            }
            if(alpha < .06f) continue
            val bucket = min(Buckets - 1, (alpha * Buckets).toInt()) + if(unit(key, 8) < .3f) Buckets else 0
            val n = filled[bucket]
            buffers[bucket][n] = x; buffers[bucket][n + 1] = y
            filled[bucket] = n + 2
        }
        scope.drawIntoCanvas { canvas ->
            for(bucket in 0 until Buckets * 2) {
                if(filled[bucket] == 0) continue
                val paint = if(bucket >= Buckets) large else small
                val level = (bucket % Buckets + .75f) / Buckets
                paint.color = ink.copy(alpha = ink.alpha * level.coerceAtMost(1f)).toArgb()
                canvas.nativeCanvas.drawPoints(buffers[bucket], 0, filled[bucket], paint)
            }
        }
    }

    /** Stable pseudo-random number in [0, 1) for a dot, a cycle and a channel. */
    private fun unit(key: Int, channel: Int): Float {
        var h = key * 0x27d4eb2d + channel * 0x165667b1 + seed
        h = h xor (h ushr 15); h *= 0x2c1b3c6d
        h = h xor (h ushr 12); h *= 0x297a2d39
        h = h xor (h ushr 15)
        return (h ushr 8) / 16777216f
    }

    private companion object { const val Buckets = 4 }
}
