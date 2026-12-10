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

@Composable fun ReviewScreen(model: AppModel) {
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
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp + LocalOverlayBottomInset.current),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        ReviewProgressHeader(card?.stage, reviewedThisSession, due.size)
        if(card != null && word != null) {
            ReviewDeck("${card.songId}:${card.lexemeId}") {
                ReviewFlashcard(word, card.stage, reveal, { reveal = !reveal }) {
                    if(reviewLesson != null && isEssentialSongId(card.songId)) EssentialReviewAudio(model, reviewLesson, word)
                    else if(reviewLesson != null) {
                        SongCardAudio(model, reviewLesson, word, "vocabulary", access, { subscriptionInfo = true }, compact = true)
                    }
                }
            }
            WordInUsePanel(word, reveal) { content ->
                if(content) {
                    RelatedWordSections(word, reviewLesson?.let { source ->
                        { id -> openRelatedSongWord(source, id, access, unlockRelated) { relatedWord = it } }
                    })
                    if(!access.preview) word.a("tables").forEach { LearningTable(it) }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                if(!reveal) Text(tr("اول معنی را ببین، بعد بگو بلد بودی یا نه.", "Check the meaning first, then say whether you knew it."),
                    Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        } else if(candidates.isEmpty() || loadedFor == candidates) ReviewEmptyState(when {
            reviews.isEmpty() -> tr("در تب لغت‌های آهنگ یا در بخش «۵۰۴ واژه»، واژه‌ای را نشان کن تا به جعبه‌ات بیاید.", "Save a word in a song lesson or in 504 Words to start your collection.")
            due.any { it.songId !in installed && !isEssentialSongId(it.songId) } -> tr("برای نمایش کارت‌ها، بستهٔ آهنگ را دوباره نصب کن. پیشرفتت حفظ شده است.", "Reinstall the song to view these cards. Your progress is preserved.")
            else -> tr("عالی بود! واژه‌ها در موعد بعدی برمی‌گردند.", "All caught up! Your words will return when they are due.")
        }, celebrate = reviews.isNotEmpty() && due.isEmpty())
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                tr("😞 بلد نیستم: از هر خانه‌ای که باشد به خانهٔ اول برمی‌گردد و فردا دوباره می‌آید.", "😞 Don't know: back to stage one from any stage, due again tomorrow."),
                tr("😆 بلدم: خانهٔ بعد با فاصلهٔ ۲، ۴، ۸ و ۱۶ روز.", "😆 I know it: next stage in 2, 4, 8 or 16 days.")
            ).forEach { line ->
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Stage and a green bar for the cards answered in this visit. */
@Composable private fun ReviewProgressHeader(stage: Int?, reviewed: Int, remaining: Int) {
    val colors = MaterialTheme.colorScheme
    val total = reviewed + remaining
    val target = if(total == 0) 0f else reviewed.toFloat() / total
    val reduced = LocalReducedMotion.current
    val progress by animateFloatAsState(target, tween(if(reduced) 0 else 420), label = "Review progress")
    Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .4f))) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(UiIcons.Star, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(if(stage != null) tr("خانهٔ $stage از 5", "Stage $stage of 5") else tr("$remaining واژه آمادهٔ مرور", "$remaining words ready"),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                color = ReviewGreen, trackColor = colors.surfaceVariant, strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
                gapSize = 0.dp, drawStopIndicator = {})
            if(stage != null) Text(tr("$remaining واژه آمادهٔ مرور", "$remaining words ready to review"),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

/**
 * The answered card is tossed aside (sliding off and tilting) while the next card rises from the
 * back of the stack — from where the peeking sheets sit — and settles in front.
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
    // Bottom room keeps the tilted card's corner clear of the "Word in use" header below.
    Box(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 14.dp)) {
        Box(Modifier.matchParentSize().padding(horizontal = 18.dp).graphicsLayer {
            translationY = -22.dp.toPx(); rotationZ = 3.5f * sign; scaleX = .96f
        }.clip(LargePanelShape).background(ReviewBlue.copy(alpha = .28f)))
        Box(Modifier.matchParentSize().padding(horizontal = 10.dp).graphicsLayer {
            translationY = -12.dp.toPx(); rotationZ = 1f * sign; scaleX = .985f
        }.clip(LargePanelShape).background(ReviewBlue.copy(alpha = .5f)))
        AnimatedContent(cardKey, transitionSpec = {
            if(reduced) (EnterTransition.None togetherWith ExitTransition.None).using(SizeTransform(clip = false))
            else (fadeIn(tween(220, delayMillis = 60)) +
                scaleIn(tween(520, easing = settle), initialScale = .92f) +
                slideIn(tween(520, easing = settle)) { size -> IntOffset(0, -(size.height * .09f).toInt()) })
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

/** A tilted blue flashcard: tap anywhere to reveal or hide the meaning at its bottom edge. */
@Composable private fun ReviewFlashcard(word: JsonObject, stage: Int, revealed: Boolean, onToggle: () -> Unit,
    audio: @Composable () -> Unit) {
    val fa = LearningLanguage.persian
    val sign = if(LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val part = word.tr("part", fa)
    val meaning = word.tr("translation", fa)
    val state = if(revealed) tr("معنی نمایان است", "Meaning shown") else tr("معنی پنهان است", "Meaning hidden")
    Surface(Modifier.fillMaxWidth().padding(horizontal = 6.dp).graphicsLayer { rotationZ = -2.5f * sign },
        shape = LargePanelShape, color = ReviewBlue, contentColor = Color.White, shadowElevation = 6.dp) {
        Box(Modifier.fillMaxWidth().heightIn(min = 250.dp)
            .clickable(enabled = LocalDeckInteractive.current, role = Role.Button,
                onClickLabel = if(revealed) tr("پنهان کردن معنی", "Hide meaning") else tr("نمایش معنی", "Reveal meaning"),
                onClick = onToggle)
            .semantics { stateDescription = state }
            .padding(20.dp)) {
            Text(tr("خانهٔ $stage", "STAGE $stage"), Modifier.align(Alignment.TopStart),
                style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .75f))
            Box(Modifier.align(Alignment.TopEnd)) { audio() }
            Column(Modifier.fillMaxWidth().align(Alignment.Center).padding(top = 40.dp, bottom = 52.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(word.s("lemma"), style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.Bold, textDirection = TextDirection.Ltr), textAlign = TextAlign.Center)
                        if(part.isNotBlank()) Text(part, Modifier.padding(start = 4.dp, top = 2.dp),
                            style = MaterialTheme.typography.labelMedium, fontStyle = FontStyle.Italic,
                            color = Color.White.copy(alpha = .85f))
                    }
                }
                val readings = listOf(word.s("ipa"), word.s("reading"), if(fa) word.s("faReading") else "")
                    .filter { it.isNotBlank() }.distinct()
                readings.forEach { reading ->
                    Text(reading, style = MaterialTheme.typography.titleMedium.forIpa(reading).copy(textDirection = TextDirection.Content),
                        color = Color.White.copy(alpha = .88f), textAlign = TextAlign.Center)
                }
            }
            Crossfade(revealed, Modifier.fillMaxWidth().align(Alignment.BottomCenter), label = "Review meaning") { shown ->
                if(shown) Text(meaning, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold, textDirection = TextDirection.Content), textAlign = TextAlign.Center)
                else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(UiIcons.Eye, null, Modifier.size(18.dp), tint = Color.White.copy(alpha = .8f))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("برای دیدن معنی بزن", "Tap to see the meaning"), style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = .8f))
                }
            }
        }
    }
}

/** "Word in use": the example with the word highlighted; translation and extras only after reveal. */
@Composable private fun WordInUsePanel(word: JsonObject, revealed: Boolean, extras: @Composable ColumnScope.(Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val example = word.obj("example")
    val original = example.s("text")
    val translation = example.tr("translation", LearningLanguage.persian)
    if(original.isBlank() && !revealed) return
    var expanded by rememberSaveable(word.s("lexemeId")) { mutableStateOf(false) }
    val highlight = if(colors.surface.luminance() < .5f) Color(0xFF9DB0FF) else ReviewBlue
    Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .4f))) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().clip(InsetControlShape)
                .clickable(role = Role.Button, onClickLabel = if(expanded) tr("پنهان کردن مثال", "Hide example") else tr("نمایش مثال", "Show example")) { expanded = !expanded }
                .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("💡", fontSize = 18.sp)
                Spacer(Modifier.width(8.dp))
                Text(tr("کاربرد واژه", "Word in use"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold)
                AppIcon(if(expanded) UiIcons.EyeClosed else UiIcons.Eye, null, Modifier.size(20.dp),
                    tint = colors.onSurfaceVariant)
            }
            AnimatedVisibility(expanded, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if(original.isNotBlank()) CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(highlightedExample(original, word.s("lemma"), highlight), Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic,
                                textDirection = TextDirection.Ltr, textAlign = TextAlign.Left))
                    }
                    if(revealed && translation.isNotBlank()) PersianText(translation, style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant)
                    extras(revealed)
                }
            }
        }
    }
}

@Composable private fun ReviewEmptyState(message: String, celebrate: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = LargePanelShape, color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .4f))) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally,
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
