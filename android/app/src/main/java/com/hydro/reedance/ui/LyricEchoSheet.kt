package com.hydro.reedance.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.s
import com.hydro.reedance.domain.*
import com.hydro.reedance.speech.OfflineSpeech
import com.hydro.reedance.speech.SpeechEvent
import com.hydro.reedance.speech.SpeechFailure
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private val EchoTint = UiTint.Teal
private val EchoDeep = Color(0xFF0B6E8A)
private val EchoShape = RoundedCornerShape(20.dp)
/** A press shorter than this is a tap, not a hold: the learner is shown how to hold instead. */
private const val EchoMinHoldMs = 350L

/** Where one line of the game is: the song plays it, the learner's turn, holding the microphone, being scored, scored. */
private enum class EchoPhase { Listening, Ready, Recording, Thinking, Scored }

/** Song tab entry for "Listen and say" (under "Listen and fill in"). */
/** [needsAudio]: the song's audio was removed (part C) — the entry stays, and a tap downloads the audio. */
@Composable internal fun EchoGameEntry(needsAudio: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val title = tr("گوش بده و بخون", "Listen and say")
    val note = tr("هر خط پخش می‌شه؛ میکروفون رو نگه دار و همون خط رو بگو تا گوشی تشخیصش بده",
        "Each line plays; hold the microphone and say it back for your phone to check")
    val shown = if(needsAudio) tr("این بازی صوت آهنگ رو لازم داره · دانلود صوت", "This game needs the song's audio · Download audio") else note
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$title، $shown" },
        shape = InsetControlShape, color = EchoTint.copy(alpha = .12f), contentColor = colors.onSurface) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(EchoTint), contentAlignment = Alignment.Center) {
                AppIcon(UiIcons.MicrophoneFilled, null, Modifier.size(18.dp), tint = Color.White)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(shown, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

/**
 * "Listen and say" (LyricEcho.kt), a full-screen sheet like "Listen and fill in": first what the game is and how many
 * lines it has, then line by line — the song plays the line and stops exactly at its end, the learner holds the
 * microphone and says it, the phone's offline recogniser scores each word — and at the end the score. Only the lines
 * the pack names in `echo.lineIds` come up (ANDROID_PACKS_HANDOFF_FA.md §B9). [lineLimit] keeps a preview to its free
 * lines. Inside the game «بازگشت» (the top button or the system back) goes one step back to the start page.
 */
@Composable internal fun LyricEchoSheet(model: AppModel, lesson: JsonObject, lineLimit: Int, onDismiss: () -> Unit) {
    val songId = lesson.s("songId")
    val lines = remember(lesson, lineLimit) { echoLines(lesson, lineLimit) }
    var playingGame by remember(songId) { mutableStateOf(false) }
    // A new round each time the game starts, so «دوباره» begins at the first line with no scores.
    var round by remember(songId) { mutableIntStateOf(0) }
    DisposableEffect(songId) { onDispose { model.pause() } }
    val toStart: () -> Unit = { model.pause(); playingGame = false }
    ReedanceBottomSheet(onDismiss, fullScreen = true) {
        BackHandler(enabled = playingGame, onBack = toStart)
        val dismissSheet = LocalSheetDismiss.current
        val colors = MaterialTheme.colorScheme
        val dark = colors.background.luminance() < .5f
        val reduced = LocalReducedMotion.current
        var showText by rememberSaveable(songId) { mutableStateOf(true) }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(320.dp).background(Brush.verticalGradient(
                listOf(EchoTint.copy(alpha = if(dark) .30f else .16f), EchoTint.copy(alpha = 0f)))))
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                EchoTopBar(lesson, inGame = playingGame, showText = showText, onClose = { dismissSheet {} }, onBack = toStart,
                    onShowText = { showText = !showText })
                AnimatedContent(playingGame to round, Modifier.weight(1f).fillMaxWidth(), label = "echo-page",
                    transitionSpec = { if(reduced) fadeIn(snap()) togetherWith fadeOut(snap()) else fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }
                ) { (inGame, shownRound) ->
                    if(!inGame) EchoIntro(lines) { round++; playingGame = true }
                    else key(shownRound) {
                        EchoPlay(model, lesson, songId, lines, showText, active = playingGame && round == shownRound,
                            onAgain = { model.pause(); round++ }, onClose = { dismissSheet {} })
                    }
                }
            }
        }
    }
}

/** The sheet's top: a drag handle, the game and the song's name; «بستن» on the start page, «بازگشت» and the text switch in the game. */
@Composable private fun EchoTopBar(lesson: JsonObject, inGame: Boolean, showText: Boolean, onClose: () -> Unit, onBack: () -> Unit, onShowText: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(colors.onSurface.copy(alpha = .25f)))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if(inGame) PressIconButton(onBack, Modifier.size(48.dp)) {
                AppIcon(UiIcons.Back, tr("بازگشت", "Back"), Modifier.size(22.dp), tint = colors.onSurface)
            } else PressIconButton(onClose, Modifier.size(48.dp)) {
                AppIcon(UiIcons.ChevronDown, tr("بستن", "Close"), Modifier.size(22.dp), tint = colors.onSurface)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("گوش بده و بخون", "Listen and say"), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val song = lesson.s("title")
                if(song.isNotBlank()) MarqueeText(song, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            // Hiding the words makes it a pure listening game: they show again once the line is scored.
            if(inGame) PressIconButton(onShowText, Modifier.size(48.dp)) {
                AppIcon(if(showText) UiIcons.Eye else UiIcons.EyeClosed,
                    if(showText) tr("پنهان کردن متن خط", "Hide the line's words") else tr("نشون دادن متن خط", "Show the line's words"),
                    Modifier.size(22.dp), tint = if(showText) colors.onSurface else EchoTint)
            } else Spacer(Modifier.size(48.dp))
        }
    }
}

@Composable private fun EchoIntro(lines: List<EchoLine>, onStart: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val recogniser = remember { OfflineSpeech.available(context) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(EchoTint, EchoDeep)))) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
                    AppIcon(UiIcons.MicrophoneFilled, null, Modifier.size(22.dp), tint = Color.White)
                }
                Text(tr("بشنو، بعد خودت بگو", "Hear it, then say it"), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black, color = Color.White)
                Text(tr("هر خط آهنگ یه بار پخش می‌شه و دقیقاً آخر همون خط می‌ایسته. بعد دکمهٔ میکروفون رو نگه دار، خط رو بلند بگو و ولش کن؛ گوشی بدون اینترنت تشخیص می‌ده کدوم کلمه‌ها رو درست گفتی.",
                    "Each line of the song plays once and stops exactly at its end. Then hold the microphone, say the line out loud and let go: your phone checks, offline, which words you said right."),
                    style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .88f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EchoStep(UiIcons.HeadphonesFilled, tr("گوش بده", "Listen"), Modifier.weight(1f))
            EchoStep(UiIcons.MicrophoneFilled, tr("نگه دار و بگو", "Hold and say it"), Modifier.weight(1f))
            EchoStep(UiIcons.StarFilled, tr("امتیاز هر کلمه", "Every word scored"), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().clip(EchoShape).background(colors.surfaceContainerHigh).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(EchoTint.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
                Text(appNumber(lines.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = EchoTint)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if(lines.isEmpty()) tr("این آهنگ خطی برای گفتن نداره", "No lines to say in this song")
                    else tr("${appNumber(lines.size)} خط برای گفتن", if(lines.size == 1) "1 line to say" else "${lines.size} lines to say"),
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(tr("خط‌ها رو برای همین آهنگ انتخاب کردیم؛ آواهایی مثل ooh، oh یا na na na نمره نمی‌گیرن.",
                    "The lines were picked for this song; sounds like ooh, oh or na na na aren't scored."),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        if(!recogniser) EchoNotice(tr("این گوشی تشخیص گفتار نداره؛ برای این بازی باید سرویس گفتار گوگل (Speech Services) نصب باشه.",
            "This phone has no speech recognition. The game needs Google's Speech Services installed."))
        PressButton(onStart, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = lines.isNotEmpty() && recogniser, shape = InsetControlShape,
            colors = ButtonDefaults.buttonColors(containerColor = EchoTint, contentColor = Color.White)) {
            AppIcon(UiIcons.PlayFilled, null, Modifier.size(16.dp), tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(tr("شروع", "Start"), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable private fun EchoStep(icon: Int, label: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.clip(EchoShape).background(colors.surfaceContainerHigh).padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(EchoTint.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
            AppIcon(icon, null, Modifier.size(17.dp), tint = EchoTint)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            maxLines = 2, minLines = 2)
    }
}

@Composable private fun EchoNotice(text: String) {
    Text(text, Modifier.fillMaxWidth().clip(EchoShape).background(UiTint.Orange.copy(alpha = .12f)).padding(14.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
}

@Composable private fun EchoPlay(model: AppModel, lesson: JsonObject, songId: String, lines: List<EchoLine>, showText: Boolean, active: Boolean,
    onAgain: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val locale = lesson.s("locale")
    val language = locale.ifBlank { "en-US" }
    val stillActive by rememberUpdatedState(active)
    var game by remember(lines) { mutableStateOf(EchoGame(lines)) }
    val line = game.current
    var phase by remember(game.index) { mutableStateOf(EchoPhase.Listening) }
    var result by remember(game.index) { mutableStateOf<SpeechScore?>(null) }
    var failure by remember(game.index) { mutableStateOf<SpeechFailure?>(null) }
    var holdHint by remember(game.index) { mutableStateOf(false) }
    var partial by remember(game.index) { mutableStateOf("") }
    var level by remember { mutableFloatStateOf(0f) }
    var listening by remember { mutableStateOf<Job?>(null) }
    var release by remember { mutableStateOf<MutableStateFlow<Boolean>?>(null) }
    val playing by model.playing.collectAsStateWithLifecycle()

    fun listen(slow: Boolean = false) {
        val current = line ?: return
        listening?.cancel()
        failure = null; holdHint = false
        phase = EchoPhase.Listening
        val index = game.index
        model.playEchoLine(songId, current.startMs, current.endMs, slow) {
            if(game.index == index && phase == EchoPhase.Listening) phase = if(result != null) EchoPhase.Scored else EchoPhase.Ready
        }
    }
    // Each line plays once by itself as it comes up.
    LaunchedEffect(game.index) { if(stillActive && line != null) listen() }
    DisposableEffect(Unit) { onDispose { listening?.cancel() } }

    fun beginTalking() {
        val current = line ?: return
        listening?.cancel()
        // The song would be heard by the microphone too.
        model.pause()
        failure = null; holdHint = false; partial = ""
        val released = MutableStateFlow(false)
        release = released
        phase = EchoPhase.Recording
        listening = scope.launch {
            var scored = false
            try {
                OfflineSpeech.listen(context, language, released).collect { event ->
                    when(event) {
                        is SpeechEvent.Level -> level = event.value
                        is SpeechEvent.Partial -> partial = event.text
                        is SpeechEvent.Thinking -> if(phase == EchoPhase.Recording) phase = EchoPhase.Thinking
                        is SpeechEvent.Result -> {
                            val score = echoScore(current, event.texts, locale)
                            result = score; scored = true
                            game = game.record(score.score)
                            phase = EchoPhase.Scored
                        }
                        is SpeechEvent.Failed -> failure = event.reason
                        else -> Unit
                    }
                }
            } finally {
                listening = null; level = 0f
                if(!scored && (phase == EchoPhase.Recording || phase == EchoPhase.Thinking)) phase = if(result != null) EchoPhase.Scored else EchoPhase.Ready
            }
        }
    }
    fun stopTalking(heldMs: Long) {
        if(heldMs < EchoMinHoldMs) {
            // A tap: nothing worth hearing yet. Show how the microphone works.
            listening?.cancel(); holdHint = true
        } else release?.value = true
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Granted: the next hold starts listening (this press is over already).
        if(granted) { failure = null; holdHint = true } else failure = SpeechFailure.Permission
    }

    if(game.finished || line == null) {
        EchoFinished(game, onAgain, onClose)
        return
    }
    Column(Modifier.fillMaxSize()) {
        // Progress: which line, and how many have passed so far.
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("خط ${appNumber(game.index + 1)} از ${appNumber(lines.size)}", "Line ${game.index + 1} of ${lines.size}"),
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = EchoTint, maxLines = 1)
                Spacer(Modifier.weight(1f))
                val passedLabel = tr("خط‌های قبول‌شده: ${appNumber(game.passed)}", "Lines passed: ${game.passed}")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = passedLabel }) {
                    AppIcon(UiIcons.CheckFilled, null, Modifier.size(14.dp), tint = ReviewGreen)
                    Text(appNumber(game.passed), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = ReviewGreen)
                }
            }
            LinearProgressIndicator({ game.index / lines.size.toFloat() }, Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                color = EchoTint, trackColor = EchoTint.copy(alpha = .15f), strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EchoLineCard(line, phase, showText || result != null, playing && phase == EchoPhase.Listening, result)
            failure?.let { reason -> EchoNotice(echoFailureText(reason)) }
            if(holdHint) EchoNotice(tr("دکمه رو نگه دار، خط رو بگو، بعد ولش کن.", "Hold the button, say the line, then let go."))
        }
        // The controls: listen again (normal or slow), the microphone, and the next line.
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = colors.surfaceContainerHigh, contentColor = colors.onSurface) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(when(phase) {
                    EchoPhase.Listening -> tr("گوش بده…", "Listen…")
                    EchoPhase.Ready -> tr("حالا نوبت توئه: میکروفون رو نگه دار و خط رو بگو", "Your turn: hold the microphone and say the line")
                    EchoPhase.Recording -> partial.ifBlank { tr("دارم گوش می‌دم… بگو و بعد ولش کن", "Listening… say it, then let go") }
                    EchoPhase.Thinking -> tr("دارم بررسی می‌کنم…", "Checking…")
                    EchoPhase.Scored -> tr("برای امتیاز بهتر دوباره نگه دار و بگو", "Hold again to try for a better score")
                }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    color = if(phase == EchoPhase.Recording) EchoTint else colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        EchoRoundTool(UiIcons.Replay5, tr("دوباره بشنوم", "Hear again"), enabled = phase != EchoPhase.Recording && phase != EchoPhase.Thinking) { listen() }
                    }
                    EchoMic(phase, level, onDenied = { permission.launch(Manifest.permission.RECORD_AUDIO) },
                        hasPermission = { OfflineSpeech.hasPermission(context) },
                        onDown = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); beginTalking() },
                        onUp = { held -> stopTalking(held) })
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        EchoRoundTool(UiIcons.Turtle, tr("آهسته بشنوم", "Hear it slowly"), enabled = phase != EchoPhase.Recording && phase != EchoPhase.Thinking) { listen(slow = true) }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val passed = (result?.score ?: 0) >= EchoPassScore
                    PressTextButton({ model.pause(); game = game.skip() }, Modifier.weight(1f),
                        enabled = phase != EchoPhase.Recording && phase != EchoPhase.Thinking) {
                        Text(tr("رد شو", "Skip"), fontWeight = FontWeight.Bold, color = colors.onSurfaceVariant)
                    }
                    PressButton({ model.pause(); game = game.next() }, Modifier.weight(2f).heightIn(min = 48.dp), enabled = result != null &&
                        phase == EchoPhase.Scored, shape = InsetControlShape,
                        colors = ButtonDefaults.buttonColors(containerColor = if(passed) ReviewGreen else EchoTint, contentColor = Color.White)) {
                        Text(if(game.index + 1 >= lines.size) tr("پایان", "Finish") else tr("خط بعدی", "Next line"), fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(6.dp))
                        AppIcon(UiIcons.ChevronForward, null, Modifier.size(16.dp), tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable private fun echoFailureText(reason: SpeechFailure): String = when(reason) {
    SpeechFailure.NothingHeard -> tr("چیزی نشنیدم؛ دوباره نگه دار و بلندتر بگو.", "I didn't hear anything. Hold again and speak up.")
    SpeechFailure.Permission -> tr("برای این بازی اجازهٔ میکروفون لازمه؛ دوباره دکمه رو نگه دار تا اجازه بخوام.",
        "This game needs the microphone. Hold the button again to allow it.")
    SpeechFailure.Busy -> tr("میکروفون دست یه برنامهٔ دیگه‌ست؛ چند لحظه بعد دوباره امتحان کن.", "Another app is using the microphone. Try again in a moment.")
    SpeechFailure.NoOfflineLanguage -> tr("بستهٔ آفلاین تشخیص گفتار این زبان روی گوشیت نیست؛ از تنظیمات گوشی (گفتار ← تشخیص گفتار آفلاین) نصبش کن.",
        "This language's offline speech pack isn't on your phone. Install it in the phone's speech settings.")
    SpeechFailure.Other -> tr("تشخیص گفتار کار نکرد؛ دوباره امتحان کن.", "Speech recognition didn't work. Try again.")
}

/**
 * The line: its words (dotted out while hidden), a little wave while it plays, and once scored the score, each word
 * in green (said), orange (almost) or red (missed), what was heard and the line's meaning.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun EchoLineCard(line: EchoLine, phase: EchoPhase, showText: Boolean, playing: Boolean, result: SpeechScore?) {
    val colors = MaterialTheme.colorScheme
    val fa = LocalFa.current
    val reduced = LocalReducedMotion.current
    val pulse by rememberInfiniteTransition(label = "echo-wave").animateFloat(.45f, 1f,
        infiniteRepeatable(tween(if(reduced) 1 else 700), RepeatMode.Reverse), label = "echo-wave-alpha")
    val edge = when { result == null -> EchoTint; result.passed -> ReviewGreen; else -> UiTint.Orange }
    Column(Modifier.fillMaxWidth().clip(EchoShape).background(colors.surface).border(1.5.dp, edge.copy(alpha = .55f), EchoShape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(edge.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
                AppIcon(if(playing) UiIcons.WaveformFilled else if(result != null) UiIcons.StarFilled else UiIcons.HeadphonesFilled, null,
                    Modifier.size(15.dp).alpha(if(playing && !reduced) pulse else 1f), tint = edge)
            }
            Text(when {
                playing -> tr("داره پخش می‌شه", "Playing")
                result != null -> tr("امتیاز: ${appNumber(result.score)} از ۱۰۰", "Score: ${result.score}/100")
                phase == EchoPhase.Recording || phase == EchoPhase.Thinking -> tr("نوبت توئه", "Your turn")
                else -> tr("این خط رو بگو", "Say this line")
            }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = if(result != null) edge else colors.onSurface)
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            val shown = if(showText) line.text else line.text.map { if(it.isLetterOrDigit()) '•' else it }.joinToString("")
            Text(shown, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge.target(), fontWeight = FontWeight.Bold,
                color = if(showText) colors.onSurface else colors.onSurfaceVariant)
        }
        if(result != null) {
            Text(when {
                result.score >= 90 -> tr("عالی گفتی!", "Spot on!")
                result.passed -> tr("آفرین، قبول شد!", "Well done, you passed!")
                else -> tr("نزدیک بودی؛ یه بار دیگه گوش بده و بگو", "Close! Listen once more and say it again")
            }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = edge)
            // Each word of the line (singing sounds aside) as heard.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    result.words.forEach { word ->
                        val tint = when { word.heard -> ReviewGreen; word.partial -> UiTint.Orange; else -> UiTint.Red }
                        Text(word.text, Modifier.clip(RoundedCornerShape(8.dp)).background(tint.copy(alpha = .14f)).padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.bodyMedium.target(), fontWeight = FontWeight.Bold, color = tint)
                    }
                }
                if(result.heard.isNotBlank()) Text(tr("شنیدم: «${BidiText.isolate(result.heard)}»", "Heard: “${result.heard}”"), Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    textAlign = if(fa) TextAlign.Right else TextAlign.Left)
            }
            val persian = if(fa) line.translationFa.isNotBlank() else line.translationEn.isBlank()
            val meaning = if(persian) line.translationFa else line.translationEn
            if(meaning.isNotBlank()) PersianText(meaning, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, persian = persian)
        }
    }
}

/** «دوباره بشنوم» / «آهسته بشنوم»: a round tinted button with its label under it. */
@Composable private fun EchoRoundTool(icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.alpha(if(enabled) 1f else .4f)) {
        PressIconButton(onClick, Modifier.size(52.dp), enabled = enabled) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(EchoTint.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
                AppIcon(icon, label, Modifier.size(20.dp), tint = EchoTint)
            }
        }
        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = EchoTint, maxLines = 1)
    }
}

/**
 * The microphone, held to talk: pressed, it starts listening (the song pauses); let go, the recogniser finishes and
 * scores. The first hold asks for the microphone permission. While held it grows with the voice's loudness.
 */
@Composable private fun EchoMic(phase: EchoPhase, level: Float, hasPermission: () -> Boolean, onDenied: () -> Unit, onDown: () -> Unit, onUp: (Long) -> Unit) {
    val holding = phase == EchoPhase.Recording
    val busy = phase == EchoPhase.Thinking
    val reduced = LocalReducedMotion.current
    val grow by animateFloatAsState(if(holding) 1.08f + level * .22f else 1f, if(reduced) snap() else tween(120), label = "echo-mic")
    val latestDown by rememberUpdatedState(onDown)
    val latestUp by rememberUpdatedState(onUp)
    val latestDenied by rememberUpdatedState(onDenied)
    val latestPermission by rememberUpdatedState(hasPermission)
    val latestBusy by rememberUpdatedState(busy)
    val label = tr("برای گفتن خط، نگه دار", "Hold to say the line")
    Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
        if(holding) Box(Modifier.size(112.dp).scale(grow).clip(CircleShape).background(EchoTint.copy(alpha = .18f)))
        Box(Modifier.size(84.dp).scale(if(holding) 1.04f else 1f).clip(CircleShape)
            .background(if(holding) UiTint.Red else if(busy) EchoTint.copy(alpha = .5f) else EchoTint)
            .semantics { contentDescription = label; role = Role.Button }
            // Keyed on nothing: a hold in progress must outlive the phase changing under the finger.
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    if(latestBusy) return@detectTapGestures
                    if(!latestPermission()) { latestDenied(); return@detectTapGestures }
                    val downAt = System.currentTimeMillis()
                    latestDown()
                    // Let go, or the press taken over (e.g. the sheet dragged): either way the turn ends here.
                    tryAwaitRelease()
                    latestUp(System.currentTimeMillis() - downAt)
                })
            }, contentAlignment = Alignment.Center) {
            if(busy) CircularProgressIndicator(Modifier.size(34.dp), color = Color.White, strokeWidth = 3.dp)
            else AppIcon(UiIcons.MicrophoneFilled, null, Modifier.size(36.dp), tint = Color.White)
        }
    }
}

/** The end: the average score on a ring, one to three stars, lines passed and skipped, and play again / close. */
@Composable private fun EchoFinished(game: EchoGame, onAgain: () -> Unit, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val score = game.score
    val stars = when { score >= 85 -> 3; score >= EchoPassScore -> 2; else -> 1 }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = { score / 100f }, modifier = Modifier.fillMaxSize(), color = EchoTint,
                trackColor = EchoTint.copy(alpha = .15f), strokeWidth = 12.dp, strokeCap = StrokeCap.Round, gapSize = 0.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(appNumber(score), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = EchoTint)
                Text(tr("از ۱۰۰", "of 100"), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
        }
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "$stars/3" }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { star -> AppIcon(UiIcons.StarFilled, null, Modifier.size(30.dp), tint = if(star < stars) UiTint.Amber else colors.surfaceContainerHighest) }
        }
        Text(when(stars) { 3 -> tr("تلفظت عالیه!", "Your pronunciation is great!"); 2 -> tr("آفرین، خوب بود!", "Nicely done!")
            else -> tr("تموم شد! یه بار دیگه امتحانش کن", "Done! Give it another go") },
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EchoStat(appNumber(game.passed), tr("خط قبول‌شده", "Lines passed"), ReviewGreen, Modifier.weight(1f))
            EchoStat(appNumber(game.skipped.size), tr("رد شده", "Skipped"), UiTint.Orange, Modifier.weight(1f))
            EchoStat(appNumber(game.lines.size), tr("کل خط‌ها", "All lines"), EchoTint, Modifier.weight(1f))
        }
        PressButton(onAgain, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = InsetControlShape,
            colors = ButtonDefaults.buttonColors(containerColor = EchoTint, contentColor = Color.White)) {
            AppIcon(UiIcons.Repeat, null, Modifier.size(18.dp), tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(tr("دوباره", "Play again"), fontWeight = FontWeight.Bold)
        }
        PressTextButton(onClose, Modifier.fillMaxWidth()) { Text(tr("بستن", "Close"), fontWeight = FontWeight.Bold, color = EchoTint) }
    }
}

@Composable private fun EchoStat(value: String, label: String, tint: Color, modifier: Modifier) {
    Column(modifier.clip(EchoShape).background(tint.copy(alpha = .10f)).padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = tint)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            maxLines = 2, minLines = 2)
    }
}
