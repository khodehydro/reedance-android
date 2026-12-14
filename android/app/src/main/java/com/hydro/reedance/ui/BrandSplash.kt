package com.hydro.reedance.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hydro.reedance.R
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The second splash layer, on launches of the main screen after signing in. The system splash is plain blue (no
 * logo) and leaves with the first frame; this same blue is already under it, full screen behind the system bars.
 *
 * Smoothness comes first: the app's first frames are heavy (start-up, JIT), so the entrance waits until frames come
 * evenly, and only this cheap layer is drawn while the mascot (logo3_splash, khodehydro/Drop) eases in and the name
 * rises at the bottom. Then [onEntered] lets the app compose underneath, while the layer holds still (a dropped frame
 * is invisible there). When the app is [ready] and drawing smoothly again, the layer fades away and [onFinished]
 * removes it. It swallows touches while it is up.
 */
@Composable internal fun BrandSplash(ready: Boolean, onEntered: () -> Unit, onFinished: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val entered by rememberUpdatedState(onEntered)
    val finished by rememberUpdatedState(onFinished)
    val isReady by rememberUpdatedState(ready)
    val mascot = remember { Animatable(0f) }
    val name = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if(reduced) {
            mascot.snapTo(1f); name.snapTo(1f)
            entered()
        } else {
            awaitEvenFrames(1, BrandSplashStartWaitMs)
            coroutineScope {
                launch { mascot.animateTo(1f, tween(BrandSplashInMs, easing = BrandSplashEase)) }
                launch { delay(BrandSplashNameDelayMs); name.animateTo(1f, tween(BrandSplashInMs - BrandSplashNameDelayMs.toInt(), easing = BrandSplashEase)) }
            }
            entered()
            delay(BrandSplashHoldMs)
        }
        // The app underneath has its data and has composed and drawn (frames are even again) before the layer leaves.
        snapshotFlow { isReady }.first { it }
        awaitEvenFrames(3, BrandSplashSettleWaitMs)
        if(!reduced) exit.animateTo(1f, tween(BrandSplashOutMs, easing = BrandSplashEase))
        finished()
    }
    val brand = colorResource(R.color.reedance_splash_background)
    Box(Modifier.fillMaxSize()
        .graphicsLayer { alpha = 1f - exit.value }
        .background(brand)
        // Nothing underneath reacts to taps while the splash is up.
        .clickable(remember { MutableInteractionSource() }, indication = null, onClick = {})
        .clearAndSetSemantics { contentDescription = "Reedance" }) {
        // Every animated value is read in the draw layer only: the motion never recomposes.
        Image(painterResource(R.drawable.reedance_splash_mascot), null,
            Modifier.align(Alignment.Center).fillMaxWidth(BrandSplashMascotWidthFraction).aspectRatio(BrandSplashMascotAspect)
                .graphicsLayer {
                    val shown = mascot.value
                    alpha = (shown * 2.2f).coerceIn(0f, 1f)
                    val scale = (.9f + .1f * shown) * (1f + .05f * exit.value)
                    scaleX = scale; scaleY = scale
                    translationY = (1f - shown) * 16.dp.toPx() - 24.dp.toPx()
                })
        Text("Reedance", Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 48.dp).graphicsLayer {
                alpha = name.value
                translationY = (1f - name.value) * 10.dp.toPx()
            }, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = BrandFont, fontWeight = FontWeight.Black),
            color = Color.White)
    }
}

/** Waits until [count] frames in a row arrive on time (the main thread is free), or at most [maxMs]. */
private suspend fun awaitEvenFrames(count: Int, maxMs: Long) {
    withTimeoutOrNull(maxMs) {
        var last = withFrameNanos { it }
        var even = 0
        while(even < count) {
            val now = withFrameNanos { it }
            even = if(now - last <= EvenFrameNanos) even + 1 else 0
            last = now
        }
    }
}

private const val EvenFrameNanos = 24_000_000L
private const val BrandSplashMascotWidthFraction = .304f
private const val BrandSplashMascotAspect = 512f / 669f
private const val BrandSplashStartWaitMs = 100L
private const val BrandSplashInMs = 560
private const val BrandSplashNameDelayMs = 120L
private const val BrandSplashHoldMs = 180L
private const val BrandSplashSettleWaitMs = 900L
private const val BrandSplashOutMs = 300
/** Ease-out (quint-like): quick start, very soft landing, no bounce. */
private val BrandSplashEase = CubicBezierEasing(.22f, 1f, .36f, 1f)
