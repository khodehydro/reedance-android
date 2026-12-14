package com.hydro.reedance.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.hydro.reedance.R
import kotlinx.coroutines.delay

/**
 * Setup before the app: the animated welcome (with what Reedance offers), then the account, which is required: the
 * mobile number, an optional invite code and the SMS code ([AccountSignIn]). [showWelcome] is false when the welcome was
 * already seen (signed out, or an install from before accounts were required): straight to the number. [onFinished]
 * runs after the account's short welcome; the app opens then.
 */
@Composable internal fun Setup(showWelcome: Boolean, onFinished: () -> Unit) {
    var stage by rememberSaveable { mutableIntStateOf(if(showWelcome) 0 else 1) }
    val reduced = LocalReducedMotion.current
    AnimatedContent(stage, Modifier.fillMaxSize(), label = "setup-stage", transitionSpec = {
        if(reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
        else if(targetState > initialState) (slideInVertically(tween(420)) { it / 4 } + fadeIn(tween(320))) togetherWith fadeOut(tween(220))
        else fadeIn(tween(260)) togetherWith (slideOutVertically(tween(320)) { it / 4 } + fadeOut(tween(220)))
    }) { current ->
        if(current == 0) OnboardingScreen { stage = 1 }
        else AccountSignIn(onSignedIn = onFinished, onExit = if(showWelcome) ({ stage = 0 }) else null)
    }
}

/** What the welcome page lists under its text (white glyph tiles on the brand blue). */
private data class WelcomeFeature(val icon: Int, val fa: String, val en: String)

private val welcomeFeatures = listOf(
    WelcomeFeature(UiIcons.HeadphonesFilled, "آهنگ‌های محبوب با متن و معنی خط‌به‌خط", "Hit songs with line-by-line lyrics and meanings"),
    WelcomeFeature(UiIcons.FilmFilled, "فیلم و انیمیشن با تمرین صحنه‌به‌صحنه", "Films and animations, practiced scene by scene"),
    WelcomeFeature(UiIcons.BookOpenFilled, "کتاب‌های واژه، لایتنر و بازی", "Word books, Leitner review and games"),
)

// The splash artwork is a 512px canvas whose visible tile covers only 224px in the middle.
private const val SplashTileFraction = 224f / 512f

@Composable internal fun OnboardingScreen(onComplete: () -> Unit) {
    val reduced = LocalReducedMotion.current
    // 0 hidden, 1 logo appears, 2 logo rises, 3 welcome title, 4 description + Start.
    var stage by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(reduced) {
        if(reduced) stage = 4
        else {
            if(stage < 1) { stage = 1; delay(600) }
            if(stage < 2) { delay(1_000); stage = 2 }
            if(stage < 3) { delay(1_000); stage = 3 }
            if(stage < 4) { delay(700); stage = 4 }
        }
    }
    val logoAlpha by animateFloatAsState(if(stage >= 1) 1f else 0f,
        tween(if(reduced) 0 else 600, easing = LinearOutSlowInEasing), label = "Welcome logo alpha")
    val logoProgress by animateFloatAsState(if(stage >= 2) 1f else 0f,
        tween(if(reduced) 0 else 1_600, easing = FastOutSlowInEasing), label = "Welcome logo rise")
    val titleAlpha by animateFloatAsState(if(stage >= 3) 1f else 0f,
        tween(if(reduced) 0 else 600, easing = LinearOutSlowInEasing), label = "Welcome title")
    val detailsAlpha by animateFloatAsState(if(stage >= 4) 1f else 0f,
        tween(if(reduced) 0 else 600, easing = LinearOutSlowInEasing), label = "Welcome details")
    var detailsHeight by remember { mutableIntStateOf(0) }
    var footerHeight by remember { mutableIntStateOf(0) }
    val blue = colorResource(R.color.reedance_splash_background)
    Column(Modifier.fillMaxSize().background(blue).safeDrawingPadding().padding(horizontal = 24.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val tileSize = minOf(208.dp, maxWidth * .62f, (maxHeight * .38f).coerceAtLeast(72.dp))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                // Lay out by the visible tile so the transparent canvas padding does not push the text away.
                Box(Modifier.size(tileSize).graphicsLayer {
                    alpha = logoAlpha
                    val scale = .88f + .12f * logoAlpha
                    scaleX = scale; scaleY = scale
                    translationY = (detailsHeight + footerHeight) * .5f * (1f - logoProgress)
                }, contentAlignment = Alignment.Center) {
                    Image(painterResource(R.drawable.reedance_splash_icon), null,
                        Modifier.requiredSize(tileSize / SplashTileFraction))
                }
                Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().onSizeChanged { detailsHeight = it.height },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(32.dp))
                    Text(tr("به ری‌دنس خوش آمدید", "Welcome to Reedance"), Modifier.revealWelcome(titleAlpha),
                        color = Color.White, style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Text(tr("با آهنگ‌های معروف زبان یاد بگیر. متن و معنی ترانه‌ها را دنبال کن و واژه‌های تازه را تمرین کن.",
                        "Learn a language with songs you love. Follow the lyrics and practice new words as you listen."),
                        Modifier.revealWelcome(detailsAlpha), color = Color.White.copy(alpha = .92f),
                        style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    Column(Modifier.fillMaxWidth().revealWelcome(detailsAlpha).clip(RoundedCornerShape(22.dp))
                        .background(Color.White.copy(alpha = .12f)).padding(vertical = 6.dp)) {
                        welcomeFeatures.forEachIndexed { index, feature ->
                            if(index > 0) Box(Modifier.padding(start = 62.dp, end = 16.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .14f)))
                            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                                    AppIcon(feature.icon, null, Modifier.size(18.dp), tint = blue)
                                }
                                Text(tr(feature.fa, feature.en), Modifier.weight(1f), color = Color.White,
                                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(tr("در قدم بعد با شمارهٔ موبایل وارد می‌شوی.", "Next, you'll sign in with your mobile number."),
                        Modifier.revealWelcome(detailsAlpha), color = Color.White.copy(alpha = .75f),
                        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                }
            }
        }
        // The start capsule stays pinned to the bottom edge, above the navigation bar.
        Box(Modifier.fillMaxWidth().onSizeChanged { footerHeight = it.height }.padding(top = 12.dp, bottom = 16.dp),
            contentAlignment = Alignment.Center) {
            // Drag the handle to the right to begin (chevrons in the capsule show the direction).
            SwipeToStart(tr("برای شروع بکشید", "Slide to start"), onComplete,
                Modifier.widthIn(max = 420.dp).fillMaxWidth().revealWelcome(detailsAlpha), enabled = detailsAlpha > 0f,
                trackColor = Color.White.copy(alpha = .16f), fillColor = Color.White.copy(alpha = .24f),
                thumbColor = Color.White, iconColor = blue, contentColor = Color.White)
        }
    }
}

private fun Modifier.revealWelcome(opacity: Float): Modifier = graphicsLayer {
    alpha = opacity
    translationY = (1f - opacity) * 14.dp.toPx()
}
    .then(if(opacity == 0f) Modifier.clearAndSetSemantics { } else Modifier)
