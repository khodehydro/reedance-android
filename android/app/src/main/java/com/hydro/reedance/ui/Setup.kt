package com.hydro.reedance.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import com.hydro.reedance.R
import com.hydro.reedance.data.AppModel
import kotlinx.coroutines.delay

@Composable internal fun Setup(model: AppModel) {
    OnboardingScreen(model::completeOnboarding)
}

@Composable internal fun OnboardingScreen(onComplete: () -> Unit) {
    val reduced = LocalReducedMotion.current
    var stage by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(reduced) {
        if(reduced) stage = 3
        else {
            if(stage < 1) { delay(1_000); stage = 1 }
            if(stage < 2) { delay(650); stage = 2 }
            if(stage < 3) { delay(250); stage = 3 }
        }
    }
    val logoProgress by animateFloatAsState(if(stage >= 1 || reduced) 1f else 0f,
        tween(if(reduced) 0 else 750), label = "Welcome logo")
    val titleAlpha by animateFloatAsState(if(stage >= 2 || reduced) 1f else 0f,
        tween(if(reduced) 0 else 320), label = "Welcome title")
    val detailsAlpha by animateFloatAsState(if(stage >= 3 || reduced) 1f else 0f,
        tween(if(reduced) 0 else 360), label = "Welcome details")
    var detailsHeight by remember { mutableIntStateOf(0) }
    var footerHeight by remember { mutableIntStateOf(0) }
    val blue = colorResource(R.color.reedance_splash_background)
    Column(Modifier.fillMaxSize().background(blue).safeDrawingPadding().padding(horizontal = 24.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val logoSize = minOf(248.dp, maxWidth, (maxHeight * .68f).coerceAtLeast(96.dp))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Image(painterResource(R.drawable.reedance_splash_icon), null,
                    Modifier.size(logoSize).graphicsLayer {
                        translationY = (detailsHeight + footerHeight) * .5f * (1f - logoProgress)
                    })
                Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().onSizeChanged { detailsHeight = it.height },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("به ری‌دنس خوش آمدید", "Welcome to Reedance"), Modifier.revealWelcome(titleAlpha),
                        color = Color.White, style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    Text(tr("با آهنگ‌های معروف زبان یاد بگیر. متن و معنی ترانه‌ها را دنبال کن و واژه‌های تازه را تمرین کن.",
                        "Learn a language with songs you love. Follow the lyrics and practice new words as you listen."),
                        Modifier.revealWelcome(detailsAlpha), color = Color.White.copy(alpha = .92f),
                        style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                }
            }
        }
        Box(Modifier.fillMaxWidth().onSizeChanged { footerHeight = it.height }.padding(top = 12.dp, bottom = 20.dp),
            contentAlignment = Alignment.Center) {
            PressButton(onComplete, Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(min = 52.dp)
                .revealWelcome(detailsAlpha), enabled = detailsAlpha > 0f, shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = blue)) {
                Text(tr("شروع", "Start"))
            }
        }
    }
}

private fun Modifier.revealWelcome(opacity: Float): Modifier = graphicsLayer { alpha = opacity }
    .then(if(opacity == 0f) Modifier.clearAndSetSemantics { } else Modifier)
