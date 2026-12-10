package com.hydro.reedance.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import com.hydro.reedance.comments.JalaliText
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.LessonAccess
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.ReviewGrade
import com.hydro.reedance.domain.foreignOnlyLexemes
import com.hydro.reedance.domain.isEssentialSongId
import com.hydro.reedance.domain.teachingVocabulary
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val ReviewBlue = Color(0xFF3557F5)

@Composable fun ReviewScreen(model: AppModel, onBack: () -> Unit = {}) {
    val reviews by model.reviews.collectAsStateWithLifecycle()
    val pageActive = LocalPageActive.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var reviewedThisSession by rememberSaveable { mutableIntStateOf(0) }
    val installed by model.installedIds.collectAsStateWithLifecycle()
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val foreignWords by produceState<Map<String, Set<String>>>(emptyMap(), reviews.map { it.songId }.toSet(), installed) {
        value = buildMap {
            for(songId in reviews.map { it.songId }.distinct().filter { it in installed }) {
                val source = try { model.lessonForReview(songId) }
                catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch(_: Exception) { null }
                if(source != null) put(songId, source.foreignOnlyLexemes())
            }
        }
    }
    val teachableReviews = remember(reviews, foreignWords) {
        reviews.filterNot { it.lexemeId in foreignWords[it.songId].orEmpty() }
    }
    // Wake only when the next card actually falls due, instead of recomposing the whole
    // screen every second (that steady churn competes with taps and the deck animation).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pageActive, teachableReviews, lifecycle) {
        if(!pageActive) return@LaunchedEffect
        // Restarted on every resume, so time spent asleep or in the background is caught up at once.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            now = System.currentTimeMillis()
            while(true) {
                val next = teachableReviews.filter { it.dueAt > now }.minOfOrNull { it.dueAt } ?: break
                delay((next - System.currentTimeMillis()).coerceIn(250L, 60_000L))
                now = System.currentTimeMillis()
            }
        }
    }
    val due = remember(teachableReviews, now) { teachableReviews.filter { it.dueAt <= now } }
    // 504 Essential Words cards are bundled, so they never need an install.
    val candidates = remember(due, installed) { due.filter { it.songId in installed || isEssentialSongId(it.songId) } }
    // Keep the answered card on screen until the next one is loaded, so the deck animates
    // between them instead of collapsing to the empty state and rebuilding the page.
    var loadedFor by remember { mutableStateOf<List<ReviewCard>?>(null) }
    val ready by produceState<Triple<ReviewCard, JsonObject, JsonObject>?>(null, candidates) {
        var next: Triple<ReviewCard, JsonObject, JsonObject>? = null
        val lessons = mutableMapOf<String, JsonObject?>()
        for(candidate in candidates) {
            if(!lessons.containsKey(candidate.songId)) {
                lessons[candidate.songId] = try { model.lessonForReview(candidate.songId) }
                catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch(_: Exception) { null }
            }
            val source = lessons[candidate.songId] ?: continue
            val word = source.teachingVocabulary().find { it.s("lexemeId") == candidate.lexemeId } ?: continue
            next = Triple(candidate, source, word)
            break
        }
        value = next
        loadedFor = candidates
    }
    val selection = ready?.takeIf { candidates.isNotEmpty() }
    val card = selection?.first
    val reviewLesson = selection?.second
    val word = selection?.third
    var subscriptionInfo by remember { mutableStateOf(false) }
    if(subscriptionInfo) ClipSubscriptionInfo(model) { subscriptionInfo = false }
    val paid = catalog.any { it.s("id") == card?.songId && it.s("access") == "paid" } || reviewLesson?.s("access") == "paid"
    val access = LessonAccess(paid, subscribed)
    var relatedWord by remember(card) { mutableStateOf<JsonObject?>(null) }
    val unlockRelated = { relatedWord = null; subscriptionInfo = true }
    if(pageActive && reviewLesson != null) relatedWord?.let { target ->
        SongWordLearningSheet(model, reviewLesson, target, access, unlockRelated,
            onOpen = { relatedWord = it }, onDismiss = { relatedWord = null })
    }
    var reveal by remember(card?.songId, card?.lexemeId) { mutableStateOf(false) }
    var chosen by remember(card) { mutableStateOf<ReviewGrade?>(null) }
    var details by remember(card) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val palette = leitnerColors()
    if(pageActive && details && word != null) ReedanceBottomSheet({ details = false }) {
        LeitnerDetails(word, reviewLesson?.let { source ->
            { id: String -> details = false; openRelatedSongWord(source, id, access, unlockRelated) { relatedWord = it } }
        }, showTables = !access.preview)
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LeitnerBackdrop(palette)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp + LocalOverlayBottomInset.current),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            LeitnerHeader(palette, card?.stage, reviewedThisSession, due.size, onBack)
            if(card != null && word != null) {
                ReviewDeck("${card.songId}:${card.lexemeId}") {
                    LeitnerCardStack(palette, word, reveal, { reveal = !reveal }) {
                        if(reviewLesson != null && isEssentialSongId(card.songId)) EssentialReviewAudio(model, reviewLesson, word)
                        else if(reviewLesson != null) {
                            SongCardAudio(model, reviewLesson, word, "vocabulary", access, { subscriptionInfo = true }, tonal = true)
                        }
                    }
                }
                ReviewAnswerButtons(enabled = reveal && chosen == null, selected = chosen) { grade ->
                    if(chosen == null) {
                        chosen = grade
                        scope.launch {
                            try {
                                model.review(card, grade).join()
                                reviewedThisSession++
                                // The next card normally replaces this state first; re-enable only if it never arrives.
                                delay(1_500)
                            } finally { chosen = null }
                        }
                    }
                }
                LeitnerDeckBar(palette, card.stage, reviewedThisSession, due.size)
                LeitnerAskBar(palette) { reveal = true; details = true }
                if(!reveal) Text(tr("اول روی کارت بزن و معنی را ببین، بعد بگو بلد بودی یا نه.", "Tap the card to see the meaning, then say whether you knew it."),
                    Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            } else if(candidates.isEmpty() || loadedFor == candidates) ReviewEmptyState(palette, when {
                reviews.isEmpty() -> tr("در تب لغت‌های آهنگ یا در بخش «۵۰۴ واژه»، واژه‌ای را نشان کن تا به جعبه‌ات بیاید.", "Save a word in a song lesson or in 504 Words to start your collection.")
                due.any { it.songId !in installed && !isEssentialSongId(it.songId) } -> tr("برای نمایش کارت‌ها، بستهٔ آهنگ را دوباره نصب کن. پیشرفتت حفظ شده است.", "Reinstall the song to view these cards. Your progress is preserved.")
                else -> tr("عالی بود! واژه‌ها در موعد بعدی برمی‌گردند.", "All caught up! Your words will return when they are due.")
            }, celebrate = reviews.isNotEmpty() && due.isEmpty())
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    tr("بلد نیستم: از هر خانه‌ای که باشد به خانهٔ اول برمی‌گردد و فردا دوباره می‌آید.", "Don't know: back to stage one from any stage, due again tomorrow."),
                    tr("بلدم: خانهٔ بعد با فاصلهٔ ۲، ۴، ۸ و ۱۶ روز.", "I know it: next stage in 2, 4, 8 or 16 days.")
                ).forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * Leitner colours, light and dark: a pink → yellow wash behind the big title, white cards on light grey (deep grey on
 * near-black in dark mode), a white "Don't know" and a pink "I know it", a dark counter strip and a yellow Ask pill.
 */
internal class LeitnerColors(val dark: Boolean) {
    val glowStart = if(dark) Color(0xFF6E1F4A) else Color(0xFFFFB8D6)
    val glowEnd = if(dark) Color(0xFF5E5310) else Color(0xFFFFF27C)
    val card = if(dark) Color(0xFF1E1E21) else Color.White
    val sheet = if(dark) Color(0xFF2A2A2F).copy(alpha = .88f) else Color.White.copy(alpha = .66f)
    val chip = if(dark) Color(0xFF2E2E33) else Color(0xFFF0F0F4)
    val repeat = if(dark) Color(0xFF1E1E21) else Color.White
    val repeatInk = if(dark) Color(0xFFF2F2F2) else Color(0xFF17171A)
    val know = if(dark) Color(0xFF5B2742) else Color(0xFFF9C3DB)
    val knowInk = if(dark) Color(0xFFFFD3E6) else Color(0xFF2A0C1B)
    val bar = if(dark) Color(0xFF2A2A2F) else Color(0xFF1B1B1E)
    val barInk = if(dark) Color(0xFFF2F2F2) else Color.White
    val ask = if(dark) Color(0xFFE9DD52) else Color(0xFFF7EE6E)
    val askInk = Color(0xFF242200)
    val dot = if(dark) Color(0xFFFF8CBF) else Color(0xFFF9C3DB)
    val word = if(dark) Color(0xFFF7F7F7) else Color(0xFF111113)
    val title = if(dark) listOf(Color(0xFFF5F5F5), Color(0xFFB9B9C0)) else listOf(Color(0xFF1C1C1F), Color(0xFF5C5C66))
}

@Composable internal fun leitnerColors(): LeitnerColors {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    return remember(dark) { LeitnerColors(dark) }
}

/** The idle speaker circle on Leitner cards. */
@Composable internal fun leitnerChip(): Color = leitnerColors().chip

/** Pink → yellow wash at the top, melting into the page background. */
@Composable private fun LeitnerBackdrop(palette: LeitnerColors) {
    val background = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().height(440.dp)
        .background(Brush.linearGradient(listOf(palette.glowStart, palette.glowEnd), start = Offset.Zero, end = Offset(Float.POSITIVE_INFINITY, 0f)))
        .background(Brush.verticalGradient(0f to background.copy(alpha = 0f), .45f to background.copy(alpha = .25f), 1f to background)))
}

/** Back, the big two-tone title and a round progress badge (where the mockup has its avatar). */
@Composable private fun LeitnerHeader(palette: LeitnerColors, stage: Int?, reviewed: Int, remaining: Int, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fa = LocalFa.current
    val total = reviewed + remaining
    val reduced = LocalReducedMotion.current
    val progress by animateFloatAsState(if(total == 0) 0f else reviewed.toFloat() / total, tween(if(reduced) 0 else 420), label = "Review progress")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(shape = CircleShape, color = palette.card.copy(alpha = if(palette.dark) .55f else .7f), contentColor = colors.onSurface) {
            PressIconButton(onBack, Modifier.size(40.dp)) { AppIcon(UiIcons.Back, tr("بازگشت", "Back"), Modifier.size(20.dp)) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tr("لایتنر", "Leitner"), style = MaterialTheme.typography.displayMedium.copy(
                    brush = Brush.verticalGradient(palette.title), fontWeight = FontWeight.Black, letterSpacing = (-1).sp))
                Text(when {
                    stage != null -> tr("خانهٔ ${JalaliText.digits(stage, true)} از ۵ · ${JalaliText.digits(remaining, true)} واژه آمادهٔ مرور",
                        "Stage $stage of 5 · $remaining words ready")
                    remaining > 0 -> tr("${JalaliText.digits(remaining, true)} واژه آمادهٔ مرور", "$remaining words ready")
                    else -> tr("جعبه‌های مرور هوشمند", "Your spaced-repetition boxes")
                }, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            val description = if(fa) "${JalaliText.digits(reviewed, true)} از ${JalaliText.digits(total, true)} مرور شده" else "$reviewed of $total reviewed"
            Box(Modifier.padding(top = 6.dp).size(56.dp).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
                Surface(Modifier.matchParentSize(), shape = CircleShape, color = palette.card, shadowElevation = 3.dp) {}
                CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(48.dp), color = ReviewGreen,
                    trackColor = palette.chip, strokeWidth = 4.dp, strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
                    gapSize = 0.dp)
                AppIcon(UiIcons.ReviewFilled, null, Modifier.size(20.dp), tint = ReviewBlue)
            }
        }
    }
}

/**
 * The answered card is tossed aside (sliding off and tilting) while the next card rises into place.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable private fun ReviewDeck(cardKey: String, content: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    val sign = if(LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val sheets = remember { mutableMapOf<String, @Composable () -> Unit>() }
    sheets[cardKey] = content
    // Each newer card is drawn beneath the previous one, so it emerges from behind it.
    val zOrder = remember { mutableMapOf<String, Float>() }
    val counter = remember { intArrayOf(0) }
    if(cardKey !in zOrder) zOrder[cardKey] = -(++counter[0]).toFloat()
    val settle = CubicBezierEasing(.2f, .8f, .25f, 1f)
    Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        AnimatedContent(cardKey, transitionSpec = {
            if(reduced) (EnterTransition.None togetherWith ExitTransition.None).using(SizeTransform(clip = false))
            else (fadeIn(tween(220, delayMillis = 60)) +
                scaleIn(tween(520, easing = settle), initialScale = .92f) +
                slideIn(tween(520, easing = settle)) { size -> IntOffset(0, (size.height * .06f).toInt()) })
                .togetherWith(fadeOut(tween(260, delayMillis = 140)) +
                    slideOut(tween(420, easing = FastOutLinearInEasing)) { size -> IntOffset(sign * (size.width * 1.15f).toInt(), (size.height * .06f).toInt()) })
                .apply { targetContentZIndex = zOrder[targetState] ?: 0f } // the outgoing card stays on top while it leaves
                .using(SizeTransform(clip = false))
        }, label = "Review deck") { key ->
            DisposableEffect(key) { onDispose { sheets.remove(key); zOrder.remove(key) } }
            val tilt by transition.animateFloat({ tween(if(reduced) 0 else 420) }, label = "Review card tilt") { state ->
                if(state == EnterExitState.PostExit) 14f * sign else 0f
            }
            val active = key == cardKey
            CompositionLocalProvider(LocalDeckInteractive provides (active && LocalDeckInteractive.current)) {
                Box((if(active) Modifier else Modifier.clearAndSetSemantics {}).graphicsLayer { rotationZ = tilt }) {
                    sheets[key]?.invoke()
                }
            }
        }
    }
}

/** The white word card over the translucent "Word in use" sheet tucked beneath it (as in the mockup). */
@Composable private fun LeitnerCardStack(palette: LeitnerColors, word: JsonObject, revealed: Boolean, onToggle: () -> Unit,
    audio: @Composable () -> Unit) {
    val tuck = 26.dp
    Column(Modifier.fillMaxWidth()) {
        ReviewFlashcard(palette, word, revealed, onToggle, audio)
        WordInUsePanel(palette, word, revealed, Modifier.padding(horizontal = 8.dp).layout { measurable, constraints ->
            // Pull the sheet up under the card; the parent only reserves the part that shows.
            val placeable = measurable.measure(constraints)
            val overlap = tuck.roundToPx().coerceAtMost(placeable.height)
            layout(placeable.width, placeable.height - overlap) { placeable.place(0, -overlap) }
        }.zIndex(-1f), topInset = tuck)
    }
}

/** Part of speech, speaker, the big word; tap anywhere to reveal or hide the meaning. */
@Composable private fun ReviewFlashcard(palette: LeitnerColors, word: JsonObject, revealed: Boolean, onToggle: () -> Unit,
    audio: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fa = LearningLanguage.persian
    val part = word.tr("part", fa)
    val meaning = word.tr("translation", fa)
    val lemma = word.s("lemma")
    val state = if(revealed) tr("معنی نمایان است", "Meaning shown") else tr("معنی پنهان است", "Meaning hidden")
    val size = when { lemma.length <= 8 -> 50.sp; lemma.length <= 12 -> 40.sp; lemma.length <= 18 -> 32.sp; else -> 26.sp }
    Surface(Modifier.fillMaxWidth(), shape = LargePanelShape, color = palette.card, contentColor = palette.word,
        shadowElevation = if(palette.dark) 0.dp else 8.dp) {
        Column(Modifier.fillMaxWidth().heightIn(min = 196.dp)
            .clickable(enabled = LocalDeckInteractive.current, role = Role.Button,
                onClickLabel = if(revealed) tr("پنهان کردن معنی", "Hide meaning") else tr("نمایش معنی", "Reveal meaning"),
                onClick = onToggle)
            .semantics { stateDescription = state }
            .padding(start = 22.dp, end = 16.dp, top = 16.dp, bottom = 20.dp)) {
            // An English card: part of speech and word read from the left, as in the mockup.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(part, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                            color = colors.onSurfaceVariant)
                        Box(Modifier.heightIn(min = 40.dp), contentAlignment = Alignment.Center) { audio() }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(lemma, Modifier.fillMaxWidth(), style = MaterialTheme.typography.displaySmall.copy(fontSize = size, lineHeight = size * 1.15f,
                        fontWeight = FontWeight.Black, letterSpacing = (-1).sp, textDirection = TextDirection.Ltr), textAlign = TextAlign.Left,
                        maxLines = 2)
                    val readings = listOf(word.s("ipa"), word.s("reading"), if(fa) word.s("faReading") else "")
                        .filter { it.isNotBlank() }.distinct()
                    readings.forEach { reading ->
                        Text(reading, style = MaterialTheme.typography.titleMedium.forIpa(reading).copy(textDirection = TextDirection.Content),
                            color = colors.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Crossfade(revealed, Modifier.fillMaxWidth(), label = "Review meaning") { shown ->
                if(shown) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = .5f))
                    Text(meaning, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold, textDirection = TextDirection.Content))
                }
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(UiIcons.Eye, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("برای دیدن معنی بزن", "Tap to see the meaning"), style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

/** "Word in use": the example with the word highlighted; its translation after the reveal. */
@Composable private fun WordInUsePanel(palette: LeitnerColors, word: JsonObject, revealed: Boolean, modifier: Modifier, topInset: Dp) {
    val colors = MaterialTheme.colorScheme
    val example = word.obj("example")
    val original = example.s("text")
    val translation = example.tr("translation", LearningLanguage.persian)
    if(original.isBlank()) return
    val highlight = if(palette.dark) Color(0xFF9DB0FF) else ReviewBlue
    Surface(modifier.fillMaxWidth(), shape = LargePanelShape, color = palette.sheet,
        border = BorderStroke(1.dp, if(palette.dark) Color.White.copy(alpha = .06f) else Color.White.copy(alpha = .9f)),
        shadowElevation = if(palette.dark) 0.dp else 3.dp) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = topInset + 14.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("کاربرد واژه", "Word in use"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                fontStyle = FontStyle.Italic, color = colors.onSurfaceVariant)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(highlightedExample(original, word.s("lemma"), highlight), Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
                    color = colors.onSurfaceVariant)
            }
            AnimatedVisibility(revealed && translation.isNotBlank(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                PersianText(translation, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant.copy(alpha = .85f))
            }
        }
    }
}

/** A dark strip: stage dots, the "12/30" counter, cards left. */
@Composable private fun LeitnerDeckBar(palette: LeitnerColors, stage: Int, reviewed: Int, remaining: Int) {
    val fa = LocalFa.current
    val total = reviewed + remaining
    val position = (reviewed + 1).coerceAtMost(total.coerceAtLeast(1))
    Surface(Modifier.fillMaxWidth(), shape = InsetControlShape, color = palette.bar, contentColor = palette.barInk) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            val stageLabel = tr("خانهٔ ${JalaliText.digits(stage, true)} از ۵", "Stage $stage of 5")
            Row(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = stageLabel },
                horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(5) { box ->
                    Box(Modifier.size(if(box + 1 == stage) 9.dp else 7.dp).clip(CircleShape)
                        .background(if(box < stage) palette.dot else palette.barInk.copy(alpha = .22f)))
                }
            }
            Text(JalaliText.digits("$position/$total", fa), style = MaterialTheme.typography.labelLarge,
                color = palette.barInk.copy(alpha = .7f), textAlign = TextAlign.Center)
            Text(tr("${JalaliText.digits(remaining, true)} مانده", "$remaining left"), Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, color = palette.barInk.copy(alpha = .7f), textAlign = TextAlign.End)
        }
    }
}

/** "Need to know more?" with the yellow Ask pill: the word's meaning, example, related words and tables. */
@Composable private fun LeitnerAskBar(palette: LeitnerColors, onAsk: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = LargePanelShape, color = palette.card, shadowElevation = if(palette.dark) 0.dp else 2.dp) {
        Row(Modifier.fillMaxWidth().clickable(enabled = LocalDeckInteractive.current, role = Role.Button, onClick = onAsk)
            .padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = palette.chip, contentColor = colors.onSurfaceVariant) {
                Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) { AppIcon(UiIcons.CommentFilled, null, Modifier.size(15.dp)) }
            }
            Spacer(Modifier.width(10.dp))
            Text(tr("بیشتر دربارهٔ این واژه؟", "Need to know more?"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant)
            Surface(shape = InsetControlShape, color = palette.ask, contentColor = palette.askInk) {
                Text(tr("ببین", "Ask"), Modifier.padding(horizontal = 18.dp, vertical = 9.dp), style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** The Ask sheet: meaning, example with its translation, synonyms/antonyms and the word's tables. */
@Composable private fun LeitnerDetails(word: JsonObject, openRelated: ((String) -> Unit)?, showTables: Boolean) {
    val colors = MaterialTheme.colorScheme
    val fa = LearningLanguage.persian
    val example = word.obj("example")
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(word.s("lemma"), Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.Black, textDirection = TextDirection.Ltr, textAlign = TextAlign.Left))
        }
        Text(word.tr("translation", fa), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold,
            textDirection = TextDirection.Content))
        if(example.s("text").isNotBlank()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("کاربرد واژه", "Word in use"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                fontStyle = FontStyle.Italic, color = colors.onSurfaceVariant)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(highlightedExample(example.s("text"), word.s("lemma"), if(colors.background.luminance() < .5f) Color(0xFF9DB0FF) else ReviewBlue),
                    Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left))
            }
            example.tr("translation", fa).takeIf { it.isNotBlank() }?.let {
                PersianText(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
        RelatedWordSections(word, openRelated)
        if(showTables) word.a("tables").forEach { LearningTable(it) }
    }
}

@Composable private fun ReviewEmptyState(palette: LeitnerColors, message: String, celebrate: Boolean) {
    Surface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = LargePanelShape, color = palette.card,
        shadowElevation = if(palette.dark) 0.dp else 8.dp) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if(celebrate) "🎉" else "📚", fontSize = 44.sp)
            Text(message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        }
    }
}

/** Range of the reviewed word inside its example (exact match first, then an inflected form sharing its stem). */
internal fun exampleHighlightRange(text: String, lemma: String): IntRange? {
    val word = lemma.trim()
    if(word.isEmpty()) return null
    fun extend(start: Int, length: Int): IntRange {
        var end = start + length
        while(end < text.length && text[end].isLetter()) end++
        return start until end
    }
    val exact = text.indexOf(word, ignoreCase = true)
    if(exact >= 0) return extend(exact, word.length)
    if(word.length < 4) return null
    val stem = word.take(word.length - 2)
    val start = text.indexOf(stem, ignoreCase = true)
    return if(start < 0) null else extend(start, stem.length)
}

private fun highlightedExample(text: String, lemma: String, color: Color): AnnotatedString = buildAnnotatedString {
    val range = exampleHighlightRange(text, lemma)
    if(range == null) { append(text); return@buildAnnotatedString }
    append(text.substring(0, range.first))
    withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)) { append(text.substring(range)) }
    append(text.substring(range.last + 1))
}
