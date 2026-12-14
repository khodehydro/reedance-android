package com.hydro.reedance.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.sin

/**
 * Native Slider retains touch, keyboard and accessibility seeking; only its track (and thumb) are custom.
 * [capsule]: the song player's look — a thick rounded track in a light wash of [ink] with the played part in [ink] and a
 * round thumb that grows while it is dragged — instead of the thumb-free wave (the story keeps the wave).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun WaveSeekBar(value: Float, duration: Float, playing: Boolean,
    onValueChange: (Float) -> Unit, onValueChangeFinished: () -> Unit, ink: Color = Color.White, enabled: Boolean = true,
    interpolate: Boolean = false, capsule: Boolean = false) {
    val reduced = LocalReducedMotion.current
    val paused = LocalBackgroundMotion.current.paused
    // A retained but hidden song page must not keep requesting frames while music plays.
    val pageActive = LocalPageActive.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var phase by remember { mutableFloatStateOf(0f) }
    // The player clock is sampled twice a second; between samples the drawn progress advances with
    // the frame clock so the bar glides with the music instead of stepping (draw-only, no recomposition).
    var frameNanos by remember { mutableLongStateOf(0L) }
    var sampleNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(value) { sampleNanos = System.nanoTime() }
    LaunchedEffect(playing, reduced, paused, pageActive, lifecycle) {
        if(playing && !reduced && !paused && pageActive) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var previous = 0L
            while(isActive) withFrameNanos { frame ->
                if(previous == 0L) previous = frame
                if(frame - previous >= 32_000_000L) {
                    phase = (phase + (frame - previous) / 1_000_000_000f * 3f) % (2f * PI.toFloat())
                    previous = frame
                    frameNanos = System.nanoTime()
                }
            }
        }
    }
    val description = tr("موقعیت پخش", "Playback position")
    val maximum = duration.coerceAtLeast(1f)
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val thumbSize by animateDpAsState(if(dragged || pressed) 20.dp else 14.dp, if(reduced) snap() else spring(dampingRatio = .7f, stiffness = 600f),
        label = "seek-thumb")
    Slider(value = value.coerceIn(0f, maximum), onValueChange = onValueChange,
        enabled = enabled, onValueChangeFinished = onValueChangeFinished, valueRange = 0f..maximum,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = description },
        colors = SliderDefaults.colors(thumbColor = ink, activeTrackColor = ink, inactiveTrackColor = ink.copy(alpha = .45f)),
        interactionSource = interaction,
        thumb = {
            // The player's round thumb: the played colour with a white ring, on a small shadow; the story's wave has none.
            if(capsule) Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(thumbSize).shadow(2.dp, CircleShape).clip(CircleShape).background(Color.White).padding(3.dp)
                    .clip(CircleShape).background(if(enabled) ink else ink.copy(alpha = .4f)))
            } else Spacer(Modifier.size(0.dp))
        },
        track = { state ->
            val path = remember { Path() }
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val glide = if(interpolate && playing && frameNanos > sampleNanos)
                    ((frameNanos - sampleNanos) / 1_000_000f).coerceAtMost(550f) else 0f
                val end = size.width * ((state.value + glide) / maximum).coerceIn(0f, 1f)
                val center = size.height / 2f
                if(capsule) {
                    // A 6dp rounded track: a light wash of the colour, then the played part in the colour itself.
                    val thick = 6.dp.toPx()
                    val radius = CornerRadius(thick / 2f)
                    drawRoundRect(ink.copy(alpha = if(enabled) .16f else .08f), Offset(0f, center - thick / 2f), Size(size.width, thick), radius)
                    if(end > 0f) drawRoundRect(if(enabled) ink else ink.copy(alpha = .4f), Offset(0f, center - thick / 2f),
                        Size(end.coerceAtLeast(thick), thick), radius)
                    return@Canvas
                }
                val stroke = 2.dp.toPx()
                drawLine(ink.copy(alpha = if(enabled) .45f else .22f), Offset(end, center), Offset(size.width, center), stroke, StrokeCap.Round)
                if(end > 0f) {
                    path.rewind()
                    val wavelength = 20.dp.toPx()
                    val amplitude = 3.dp.toPx()
                    val steps = (end / 2.dp.toPx()).toInt().coerceAtLeast(1)
                    for(step in 0..steps) {
                        val x = end * step / steps
                        // Taper both ends so the wave meets the straight track cleanly.
                        val taper = minOf(x / wavelength, (end - x) / wavelength, 1f).coerceAtLeast(0f)
                        val y = center + sin(x / wavelength * 2f * PI.toFloat() - phase) * amplitude * taper
                        if(step == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, ink, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
        })
}
