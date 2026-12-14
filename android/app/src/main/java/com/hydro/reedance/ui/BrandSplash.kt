package com.hydro.reedance.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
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

/**
 * The second splash layer, on launches after signing in. The system splash is plain blue (no logo) and leaves with the
 * first frame; this same blue is already under it, so the mascot (logo3_splash, khodehydro/Drop) eases in at the
 * centre almost at once and the app's name rises in at the bottom. After a short hold, and once the app is [ready]
 * (already composed underneath), the layer fades away; [onFinished] removes it. It swallows touches while it is up.
 */
@Composable internal fun BrandSplash(ready: Boolean, onFinished: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val finished by rememberUpdatedState(onFinished)
    val isReady by rememberUpdatedState(ready)
    val mascot = remember { Animatable(0f) }
    val name = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if(reduced) {
            mascot.snapTo(1f); name.snapTo(1f)
            delay(BrandSplashReducedHoldMs)
        } else {
            // A few hundredths of a second of the plain blue first, so the two layers read as one motion.
            delay(BrandSplashLeadMs)
            coroutineScope {
                // A long, soft ease-out (no bounce): it settles instead of springing.
                launch { mascot.animateTo(1f, tween(BrandSplashInMs, easing = BrandSplashEase)) }
                launch { delay(BrandSplashNameDelayMs); name.animateTo(1f, tween(BrandSplashInMs, easing = BrandSplashEase)) }
            }
            delay(BrandSplashHoldMs)
        }
        // The app underneath must have its data before the splash leaves.
        snapshotFlow { isReady }.first { it }
        if(!reduced) exit.animateTo(1f, tween(BrandSplashOutMs, easing = FastOutSlowInEasing))
        finished()
    }
    val brand = colorResource(R.color.reedance_splash_background)
    Box(Modifier.fillMaxSize()
        .graphicsLayer { alpha = 1f - exit.value }
        .background(brand)
        // Nothing underneath reacts to taps while the splash is up.
        .clickable(remember { MutableInteractionSource() }, indication = null, onClick = {})
        .clearAndSetSemantics { contentDescription = "Reedance" }) {
        Image(painterResource(R.drawable.reedance_splash_mascot), null,
            Modifier.align(Alignment.Center).padding(bottom = 36.dp).width(BrandSplashMascotWidth).aspectRatio(BrandSplashMascotAspect)
                .graphicsLayer {
                    val shown = mascot.value
                    // Fades in over the first part of the motion, while it grows from a little smaller and lower;
                    // grows a touch more as the layer fades out.
                    alpha = (shown * 1.6f).coerceIn(0f, 1f)
                    val scale = (.86f + .14f * shown) * (1f + .04f * exit.value)
                    scaleX = scale; scaleY = scale
                    translationY = (1f - shown) * 22.dp.toPx()
                })
        Text("Reedance", Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 44.dp).graphicsLayer {
                alpha = name.value
                translationY = (1f - name.value) * 12.dp.toPx()
            }, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = BrandFont, fontWeight = FontWeight.Black),
            color = Color.White)
    }
}

private val BrandSplashMascotWidth = 168.dp
private const val BrandSplashMascotAspect = 512f / 669f
private const val BrandSplashLeadMs = 40L
private const val BrandSplashInMs = 640
private const val BrandSplashNameDelayMs = 160L
private const val BrandSplashHoldMs = 420L
private const val BrandSplashOutMs = 360
private const val BrandSplashReducedHoldMs = 450L
/** Ease-out quint-like: quick start, very soft landing. */
private val BrandSplashEase = CubicBezierEasing(.22f, 1f, .36f, 1f)
