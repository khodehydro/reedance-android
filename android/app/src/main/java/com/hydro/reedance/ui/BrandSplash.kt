package com.hydro.reedance.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import kotlinx.coroutines.launch

/**
 * The second splash layer, on launches after signing in. The system splash is plain blue (no logo); once it has gone
 * ([start]: the app is ready) this same blue stays, the mascot (logo3_splash, khodehydro/Drop) springs in at the
 * centre and the app's name rises in at the bottom; after a short hold the layer fades away over the app, which is
 * already composed underneath. [onFinished] removes it. It swallows touches while it is up.
 */
@Composable internal fun BrandSplash(start: Boolean, onFinished: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val finished by rememberUpdatedState(onFinished)
    val mascot = remember { Animatable(0f) }
    val name = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    LaunchedEffect(start) {
        if(!start) return@LaunchedEffect
        if(reduced) {
            mascot.snapTo(1f); name.snapTo(1f)
            delay(BrandSplashReducedHoldMs)
        } else {
            // A few hundredths of a second of the plain blue first, so the two layers read as one motion.
            delay(BrandSplashLeadMs)
            coroutineScope {
                launch { mascot.animateTo(1f, spring(dampingRatio = .58f, stiffness = Spring.StiffnessLow)) }
                launch { delay(220); name.animateTo(1f, tween(460, easing = LinearOutSlowInEasing)) }
            }
            delay(BrandSplashHoldMs)
            exit.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
        }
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
                    alpha = shown.coerceIn(0f, 1f)
                    // Springs up from smaller and a little lower; grows slightly as the layer fades out.
                    val scale = (.55f + .45f * shown) * (1f + .08f * exit.value)
                    scaleX = scale; scaleY = scale
                    translationY = (1f - shown) * 40.dp.toPx()
                })
        Text("Reedance", Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 44.dp).graphicsLayer {
                alpha = name.value
                translationY = (1f - name.value) * 18.dp.toPx()
            }, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = BrandFont, fontWeight = FontWeight.Black),
            color = Color.White)
    }
}

private val BrandSplashMascotWidth = 168.dp
private const val BrandSplashMascotAspect = 512f / 669f
private const val BrandSplashLeadMs = 80L
private const val BrandSplashHoldMs = 650L
private const val BrandSplashReducedHoldMs = 450L
