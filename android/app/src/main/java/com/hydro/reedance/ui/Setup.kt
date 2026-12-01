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
    var revealed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(reduced) {
        if(!revealed && !reduced) delay(350)
        revealed = true
    }
    val progress by animateFloatAsState(if(revealed || reduced) 1f else 0f,
        tween(if(reduced) 0 else 460), label = "Welcome entrance")
    var detailsHeight by remember { mutableIntStateOf(0) }
    val blue = colorResource(R.color.reedance_splash_background)
    BoxWithConstraints(Modifier.fillMaxSize().background(blue).safeDrawingPadding()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
            .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Image(painterResource(R.drawable.reedance_splash_icon), null,
                Modifier.size(180.dp).graphicsLayer { translationY = detailsHeight * .5f * (1f - progress) })
            Box(Modifier.onSizeChanged { detailsHeight = it.height }) {
                if(progress == 0f) {
                    // Measure the final group without exposing invisible controls to accessibility.
                    WelcomeDetails(Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics { }, blue, false, onComplete)
                } else {
                    WelcomeDetails(Modifier.graphicsLayer { alpha = progress }, blue, true, onComplete)
                }
            }
        }
    }
}

@Composable private fun WelcomeDetails(modifier: Modifier, blue: Color, visible: Boolean, onComplete: () -> Unit) {
    Column(modifier.widthIn(max = 420.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(tr("به ری‌دنس خوش آمدید", "Welcome to Reedance"), color = Color.White,
            style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(tr("با آهنگ‌های معروف زبان یاد بگیر. متن و معنی ترانه‌ها را دنبال کن و واژه‌های تازه را تمرین کن.",
            "Learn a language with songs you love. Follow the lyrics and practice new words as you listen."),
            color = Color.White.copy(alpha = .92f), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(26.dp))
        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp), contentAlignment = Alignment.Center) {
            if(visible) PressButton(onComplete, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = blue)) {
                Text(tr("شروع", "Start"))
            }
        }
    }
}
