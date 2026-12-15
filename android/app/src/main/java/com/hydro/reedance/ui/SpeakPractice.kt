package com.hydro.reedance.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.hydro.reedance.data.s
import com.hydro.reedance.domain.SpeechScore
import com.hydro.reedance.domain.speakScore
import com.hydro.reedance.speech.OfflineSpeech
import com.hydro.reedance.speech.SpeechEvent
import com.hydro.reedance.speech.SpeechFailure
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The answer of a `speak` question (docs/interop/PRACTICE_GAMES_FA.md §2): the sentence to say, a big microphone
 * (the permission is asked on the first tap), what the offline recogniser hears as it listens, and the hypotheses sent
 * to [onSpoken] for grading ([onListen] first pauses the song). A phone with no recogniser, or a learner who can't speak now, types the sentence instead —
 * scored the same way.
 */
@Composable internal fun PracticeSpeakField(q: JsonObject, locale: String, enabled: Boolean, onListen: () -> Unit = {}, onSpoken: (List<String>) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var listening by remember(q) { mutableStateOf<Job?>(null) }
    var level by remember(q) { mutableFloatStateOf(0f) }
    var partial by remember(q) { mutableStateOf("") }
    var failure by remember(q) { mutableStateOf<SpeechFailure?>(null) }
    var typing by remember(q) { mutableStateOf(!OfflineSpeech.available(context)) }
    var typed by remember(q) { mutableStateOf("") }
    val active = enabled && LocalDeckInteractive.current
    val language = locale.ifBlank { "en-US" }

    fun start() {
        if(listening != null) { listening?.cancel(); listening = null; return }
        failure = null; partial = ""
        // The song or the model line would be heard by the microphone too.
        onListen()
        listening = scope.launch {
            try {
                OfflineSpeech.listen(context, language).collect { event ->
                    when(event) {
                        is SpeechEvent.Level -> level = event.value
                        is SpeechEvent.Partial -> partial = event.text
                        is SpeechEvent.Result -> { partial = event.texts.first(); onSpoken(event.texts) }
                        is SpeechEvent.Failed -> failure = event.reason
                        else -> Unit
                    }
                }
            } finally { listening = null; level = 0f }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if(granted) start() else failure = SpeechFailure.Permission
    }
    DisposableEffect(q) { onDispose { listening?.cancel() } }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(q.s("text"), Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, color = colors.onSurface)
        }
        if(!typing) {
            val on = listening != null
            val pulse by animateFloatAsState(if(on) 1f + level * .22f else 1f, tween(120), label = "Mic level")
            val label = if(on) tr("توقف گوش دادن", "Stop listening") else tr("بزن و جمله رو بلند بگو", "Tap and say the sentence")
            Box(Modifier.size(84.dp).scale(pulse).clip(CircleShape).background(if(on) UiTint.Red else UiTint.Blue)
                .clickable(enabled = active, role = Role.Button, onClickLabel = label) {
                    if(OfflineSpeech.hasPermission(context)) start() else permission.launch(Manifest.permission.RECORD_AUDIO)
                }.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                AppIcon(UiIcons.MicrophoneFilled, null, Modifier.size(34.dp), tint = Color.White)
            }
            Text(when {
                on && partial.isNotBlank() -> partial
                on -> tr("دارم گوش می‌دم…", "Listening…")
                else -> tr("بزن و جمله رو بلند بگو", "Tap and say the sentence")
            }, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            failure?.let { reason ->
                Text(when(reason) {
                    SpeechFailure.NothingHeard -> tr("چیزی نشنیدم؛ دوباره بزن و واضح‌تر بگو.", "I didn't hear anything. Tap again and speak clearly.")
                    SpeechFailure.Permission -> tr("برای تمرین گفتاری اجازهٔ میکروفون لازمه؛ می‌تونی جمله رو تایپ هم بکنی.", "Speaking practice needs the microphone. You can type the sentence instead.")
                    SpeechFailure.Busy -> tr("میکروفون دست یه برنامهٔ دیگه‌ست؛ چند لحظه بعد دوباره بزن.", "Another app is using the microphone. Try again in a moment.")
                    SpeechFailure.NoOfflineLanguage -> tr("بستهٔ آفلاین تشخیص گفتار این زبان روی گوشیت نیست؛ از تنظیمات گوشی (گفتار ← تشخیص گفتار آفلاین) نصبش کن یا جمله رو تایپ کن.",
                        "This language's offline speech pack isn't on your phone. Install it in the phone's speech settings, or type the sentence.")
                    SpeechFailure.Other -> tr("تشخیص گفتار کار نکرد؛ دوباره بزن یا جمله رو تایپ کن.", "Speech recognition didn't work. Try again or type the sentence.")
                }, style = MaterialTheme.typography.bodySmall, color = colors.error, textAlign = TextAlign.Center)
            }
            PressTextButton({ listening?.cancel(); typing = true }, enabled = active) {
                Text(tr("الان نمی‌تونم حرف بزنم؛ تایپ می‌کنم", "Can't speak now? Type it"))
            }
        } else {
            PracticeTypingField(typed, active) { typed = it }
            Action(tr("بررسی پاسخ", "Check answer"), Modifier.fillMaxWidth(), enabled = active && typed.isNotBlank()) { onSpoken(listOf(typed)) }
            if(OfflineSpeech.available(context)) PressTextButton({ typing = false }, enabled = active) {
                Text(tr("با میکروفون بگو", "Say it with the microphone"))
            }
        }
    }
}

/** After grading: the score, the sentence with its heard words in green and the missed ones in red, and what was heard. */
@Composable internal fun SpeakResult(q: JsonObject, hypotheses: List<String>, locale: String) {
    val score: SpeechScore = remember(q, hypotheses) { speakScore(q, hypotheses, locale) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(tr("امتیاز تلفظ: ${appNumber(score.score)} از ۱۰۰", "Pronunciation: ${score.score}/100"), style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = if(score.passed) ReviewGreen else colors.error)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(buildAnnotatedString {
                score.words.forEachIndexed { index, word ->
                    if(index > 0) append(' ')
                    withStyle(SpanStyle(color = when { word.heard -> ReviewGreen; word.partial -> UiTint.Orange; else -> colors.error },
                        fontWeight = if(word.heard) FontWeight.Bold else FontWeight.Normal)) { append(word.text) }
                }
            }, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            if(score.heard.isNotBlank()) Text(tr("شنیدم: «${score.heard}»", "Heard: “${score.heard}”"), Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}
