package com.hydro.reedance.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.hydro.reedance.comments.JalaliText
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.*
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.*

/** Question wording in the requested language, falling back to the other one when a lesson lacks it. */
private fun JsonObject.questionText(key: String, persian: Boolean): String = tr(key, persian).ifBlank { tr(key, !persian) }
/** Questions follow the app language (no per-card switch); meanings in match/order stay Persian. */
private fun questionPersian(q: JsonObject, appPersian: Boolean): Boolean = when {
    q.s("promptFa").isNotBlank() && q.s("promptEn").isNotBlank() -> appPersian
    q.s("promptEn").isNotBlank() -> false
    else -> true
}
/**
 * Whether the shown wording of [key] (questionText) is Persian: false only when it's the English wording, so an
 * English question that quotes a Persian word keeps reading left to right. Unlabelled text keeps the Persian rule.
 */
private fun JsonObject.wordingPersian(key: String, persian: Boolean): Boolean {
    val english = s("${key}En")
    return (persian && s("${key}Fa").isNotEmpty()) || english.isEmpty() || questionText(key, persian) != english
}
/** Whether a chosen option is shown in its Persian wording (choiceOptionText). */
private fun choiceAnswerPersian(q: JsonObject, answer: List<String>, persian: Boolean): Boolean =
    q.a("options").find { it.s("id") == answer.firstOrNull() }?.let { choiceOptionText(it, persian).second } ?: persian
/** A word–meaning match isn't about one sung line: it gets no play button (its line would be an unrelated clip). */
private fun JsonObject.hasNoQuestionAudio(): Boolean = s("type") == "match"

private fun formattedAnswer(q: JsonObject, answer: List<String>, fa: Boolean, extras: Map<String, String> = emptyMap()): String = when(q.s("type")) {
    "choice" -> q.a("options").find { it.s("id") == answer.firstOrNull() }?.let { choiceOptionText(it, fa).first }?.ifBlank { null } ?: "—"
    "order" -> answer.joinToString(" ") { id -> q.a("chunks").find { it.s("id") == id }?.s("text") ?: extras[id] ?: "—" }
    // In a Persian (RTL) line the arrow must point from the English word to its meaning: use ←.
    "match" -> q.a("pairs").mapIndexed { i, pair ->
        val meaning = q.a("pairs").find { it.s("id") == answer.getOrNull(i) }?.s(if(fa) "fa" else "en") ?: "—"
        pair.s("text") + (if(BidiText.hasRtl(meaning)) " ← " else " → ") + meaning
    }.joinToString("\n")
    "speak" -> answer.firstOrNull().orEmpty().ifBlank { "—" }
    else -> answer.joinToString(" ")
}
private fun correctAnswer(q: JsonObject): List<String> = when(q.s("type")) {
    "choice" -> listOf(q.s("correctId"))
    "order" -> q.a("chunks").map { it.s("id") }
    "match" -> q.a("pairs").map { it.s("id") }
    "speak" -> listOf(q.s("text"))
    else -> listOf(q.strings("accepted").firstOrNull() ?: "")
}
/** [listeningWithoutAudio]: the pack's listening questions left out because the song's audio was removed (not "invalid"). */
private data class QuizSessionData(val questions: List<GymQuestion>, val skipped: Int, val source: JsonObject,
    val progress: PracticeProgress?, val progressKey: String, val listeningWithoutAudio: Int = 0)

/**
 * A song's quiz (ANDROID_PACKS_HANDOFF_FA.md §B7.3): the pack's questions only, its listening questions dealt evenly
 * between the others. Without the song's audio (removed to free space) the listening ones are left out of the round.
 */
private fun songQuizSession(model: AppModel, data: JsonObject, store: PracticeProgressStore): QuizSessionData {
    val source = data.a("questions")
    val all = preparePracticeQuestions(data)
    val playable = if(model.hasSongAudio(data)) all else all.filter { it.listening == null }
    val (listening, others) = playable.partition { it.listening != null }
    // Resume where the learner left this song's practice, in the same question order.
    val key = PracticeProgressStore.songKey(data.s("songId"), data.s("targetLanguage"))
    val (ordered, progress) = restorePracticeOrder(mixPracticeQuestions(others, listening), store.load(key))
    return QuizSessionData(ordered, source.size - all.size, data, progress, key, listeningWithoutAudio = all.size - playable.size)
}

@Composable fun QuizScreen(model: AppModel, done: () -> Unit, openReview: () -> Unit) {
    val lesson by model.lesson.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val data = lesson?.takeIf { it.s("targetLanguage") == settings.targetLanguage }
    // The song quiz wears the Gym's study look (header, Leitner-style question card, counter strip, score ring).
    val look = songQuizLook(data?.s("title").orEmpty())
    val palette = studyPalette(look.tile)
    if(data == null) {
        StudyPage(palette) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PracticeHeading(palette, look, 0f, done)
                StudyMessageCard(palette, "🎵", tr("اول بستهٔ آهنگ رو نصب کن.", "Install a song lesson first.")) {
                    Action(tr("بازگشت", "Back"), onClick = done)
                }
            }
        }
        return
    }
    val context = LocalContext.current
    val store = remember(context) { PracticeProgressStore(context) }
    val session by produceState<QuizSessionData?>(null, data) {
        value = withContext(Dispatchers.IO) { songQuizSession(model, data, store) }
    }
    val prepared = session?.takeIf { it.source === data }
    if(prepared == null) {
        StudyPage(palette) {
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 4.dp)) {
                PracticeHeading(palette, look, 0f, done)
                QuizLoading()
            }
        }
        return
    }
    key(prepared) {
        PracticeSession(model, prepared.questions, prepared.skipped, look = look, onBack = done, listeningWithoutAudio = prepared.listeningWithoutAudio,
            restoreAudio = { model.restoreSongMedia(prepared.source.s("songId")) },
            onGrade = { entry, answer, result -> model.record(entry.question, answer, result) },
            initial = prepared.progress, onProgress = { store.save(prepared.progressKey, it) }) {
            Action(tr("بازگشت", "Back"), Modifier.fillMaxWidth(), onClick = done)
            PressOutlinedButton(openReview, Modifier.fillMaxWidth()) { Text(tr("مرور واژه‌ها در لایتنر", "Review words in Leitner")) }
        }
    }
}

/**
 * The song quiz as a tab of the song page (like lyrics, notes, words…), not a page of its own: the same questions,
 * order, grading and resume as [QuizScreen], in the plain card look of the other tabs (and the page's tint). At the
 * end: practise again, or the words in Leitner.
 */
@Composable internal fun SongQuizTab(model: AppModel, data: JsonObject, modifier: Modifier, openReview: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { PracticeProgressStore(context) }
    var round by remember(data) { mutableIntStateOf(0) }
    val session by produceState<QuizSessionData?>(null, data, round) {
        value = withContext(Dispatchers.IO) { songQuizSession(model, data, store) }
    }
    val prepared = session?.takeIf { it.source === data }
    Box(modifier) {
        if(prepared == null) QuizLoading()
        else key(prepared, round) {
            PracticeSession(model, prepared.questions, prepared.skipped, listeningWithoutAudio = prepared.listeningWithoutAudio,
            restoreAudio = { model.restoreSongMedia(prepared.source.s("songId")) },
                onGrade = { entry, answer, result -> model.record(entry.question, answer, result) },
                initial = prepared.progress, onProgress = { store.save(prepared.progressKey, it) }) {
                Action(tr("آزمون دوباره", "Quiz again"), Modifier.fillMaxWidth()) { round++ }
                PressOutlinedButton(openReview, Modifier.fillMaxWidth()) { Text(tr("مرور واژه‌ها در لایتنر", "Review words in Leitner")) }
            }
        }
    }
}

/**
 * A practice in the study-section look (StudySectionStyle.kt): the wash colour, and the header's title, subtitle,
 * icon and progress wording. Gym and the song quiz use it; word-book practice keeps its own cards.
 */
/** [appHeader]: the page sits under the app header (back + title), as Gym does; the song quiz draws its own back row. */
internal class PracticeLook(val tile: Color, val title: String, val subtitle: String, val icon: Int, val appHeader: Boolean = false,
    val progressText: (Int) -> String)

@Composable private fun gymLook(): PracticeLook {
    val fa = LocalFa.current
    return PracticeLook(GymGreen, tr("باشگاه", "Gym"), tr("سؤال‌هایی از آهنگ‌های نصب‌شده", "Mixed questions from your installed songs"),
        UiIcons.DumbbellFilled, appHeader = true) { percent -> if(fa) "${JalaliText.digits(percent, true)}٪ از این دور" else "$percent% of this round" }
}

/** The song quiz: the Gym's look and green, titled «آزمون» with the song's name under it. */
@Composable private fun songQuizLook(songTitle: String): PracticeLook {
    val fa = LocalFa.current
    return PracticeLook(GymGreen, tr("آزمون", "Quiz"), songTitle.ifBlank { tr("سؤال‌های این آهنگ", "Questions from this song") },
        UiIcons.QuizFilled) { percent -> if(fa) "${JalaliText.digits(percent, true)}٪ از این آزمون" else "$percent% of this quiz" }
}

/** Practice for content outside installed songs (504 Essential Words): same cards, grading and resume. */
@Composable internal fun LessonPracticeSession(model: AppModel, entries: List<GymQuestion>, progressKey: String,
    onFinished: (correct: Int, total: Int) -> Unit,
    /** Where answers are recorded: the gym by default; ReeView passes `model::recordReeView` (REEVIEW_ANDROID_FA.md §9.3). */
    onGrade: suspend (GymQuestion, List<String>, Grade) -> Unit = model::recordGym,
    /**
     * The question's «شنیدن» button when its sound is not a song's (ReeView: the sentence from the scene's clip,
     * REEVIEW_ANDROID_FA.md §10.6). Null: the song clip of the question's line, as before.
     */
    questionAudio: (@Composable (GymQuestion) -> Unit)? = null,
    finish: @Composable () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { PracticeProgressStore(context) }
    val prepared by produceState<Pair<List<GymQuestion>, PracticeProgress?>?>(null, entries, progressKey) {
        value = withContext(Dispatchers.IO) { restorePracticeOrder(entries, store.load(progressKey)) }
    }
    val session = prepared
    if(session == null) { QuizLoading(); return }
    key(session) {
        PracticeSession(model, session.first, 0, onGrade = onGrade, initial = session.second,
            onProgress = { store.save(progressKey, it) }, onFinished = onFinished, questionAudio = questionAudio, finish = finish)
    }
}

@Composable private fun QuizLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) { CircularProgressIndicator() }
}

@Composable fun GymScreen(model: AppModel, onBack: () -> Unit = {}, explore: () -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val installed by model.installedIds.collectAsStateWithLifecycle()
    val active = LocalPageActive.current
    var round by remember(settings.targetLanguage) { mutableIntStateOf(0) }
    var entries by remember(settings.targetLanguage, installed, round) { mutableStateOf<List<GymQuestion>?>(null) }
    var failed by remember(settings.targetLanguage, installed, round) { mutableStateOf(false) }
    LaunchedEffect(active, settings.targetLanguage, installed, round) {
        if(active && entries == null && !failed) {
            try { entries = model.gymRound(settings.targetLanguage) }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(_: Exception) { failed = true }
        }
    }
    val current = entries
    val look = gymLook()
    val palette = studyPalette(look.tile)
    when {
        failed || current?.isEmpty() == true -> StudyPage(palette) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp + LocalOverlayBottomInset.current), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PracticeHeading(palette, look, 0f, onBack)
                StudyMessageCard(palette, if(failed) "⚠️" else "🏋️", if(failed) tr("بارگیری سؤال‌ها ممکن نبود.", "Could not load questions.") else
                    tr("برای تمرین، یه بستهٔ آهنگِ دارای سؤال برای زبان فعلی نصب کن.", "Install a song lesson with questions for your current language to get started.")) {
                    if(failed) Action(tr("تلاش دوباره", "Try again")) { round++ }
                    else Action(tr("کشف آهنگ‌ها", "Explore songs"), onClick = explore)
                }
            }
        }
        current == null -> StudyPage(palette) {
            Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 8.dp)) {
                PracticeHeading(palette, look, 0f, onBack)
                if(active) QuizLoading()
            }
        }
        else -> key(current) {
            PracticeSession(model, current, 0, look = look, onBack = onBack, onGrade = model::recordGym) {
                Action(tr("دور بعد", "Next round"), Modifier.fillMaxWidth()) { round++ }
            }
        }
    }
}

@Composable private fun PracticeSession(
    model: AppModel, entries: List<GymQuestion>, skipped: Int, look: PracticeLook? = null, onBack: () -> Unit = {},
    listeningWithoutAudio: Int = 0,
    restoreAudio: (() -> Unit)? = null,
    onGrade: suspend (GymQuestion, List<String>, Grade) -> Unit,
    initial: PracticeProgress? = null,
    onProgress: ((PracticeProgress?) -> Unit)? = null,
    onFinished: ((correct: Int, total: Int) -> Unit)? = null,
    questionAudio: (@Composable (GymQuestion) -> Unit)? = null,
    finish: @Composable () -> Unit
) {
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    var subscriptionInfo by remember { mutableStateOf(false) }
    if(subscriptionInfo) ClipSubscriptionInfo(model) { subscriptionInfo = false }
    fun audioAccess(entry: GymQuestion): LessonAccess {
        // The tier recorded from the pack (PREMIUM_ACCESS_ANDROID_FA.md §4.3); a pack's own access is an object.
        return LessonAccess(model.contentPremium(entry.key.songId, entry.source), subscribed)
    }
    val questionCount = entries.size
    var index by remember { mutableIntStateOf(initial?.index ?: 0) }
    // A restored answer that was already graded (but not yet continued) is shown as graded, not re-recorded.
    val restored = initial?.pending
    var answer by remember(index) { mutableStateOf(if(restored != null && index == initial?.index) restored.answer else emptyList()) }
    var checked by remember(index) { mutableStateOf(if(restored != null && index == initial?.index) Grade(restored.correct, restored.missed) else null) }
    val grades = remember {
        mutableStateListOf<Pair<List<String>, Grade>>().apply {
            initial?.grades?.forEach { add(it.answer to Grade(it.correct, it.missed)) }
        }
    }
    var busy by remember { mutableStateOf(false) }
    var saveFailed by remember(index) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fa = LearningLanguage.persian
    // Wording follows the app language (Persian or English when a lesson has only one of them).
    val appPersian = LocalFa.current
    val order = remember(entries) { entries.map { it.question.s("id") } }
    val saveProgress by rememberUpdatedState(onProgress)
    // Save after every graded answer and every step; a finished session is cleared so the next visit starts anew.
    LaunchedEffect(index, checked) {
        val save = saveProgress ?: return@LaunchedEffect
        save(if(index >= questionCount) null else PracticeProgress(order, index,
            grades.map { (given, grade) -> SavedGrade(given, grade.correct, grade.missed) },
            checked?.let { SavedGrade(answer, it.correct, it.missed) }))
    }
    // This effect is cancelled when leaving the screen or changing the question/session.
    LaunchedEffect(index, checked) {
        val result = checked ?: return@LaunchedEffect
        if(result.correct && index < questionCount) {
            delay(850) // Keep success visible, including when decorative motion is disabled.
            grades.add(answer.toList() to result)
            index++
        }
    }
    val finished by rememberUpdatedState(onFinished)
    LaunchedEffect(index >= questionCount) {
        if(index >= questionCount && questionCount > 0) finished?.invoke(grades.count { it.second.correct }, questionCount)
    }
    val inset = LocalOverlayBottomInset.current
    // Gym and the song quiz wear the shared study look (StudySectionStyle.kt); word-book practice keeps its own.
    val gym = look != null
    val palette = look?.let { studyPalette(it.tile) }
    val cardTone = palette?.card ?: MaterialTheme.colorScheme.surface
    val cardModifier: Modifier = Modifier // flat cards, like the rest of the app
    val correctCount = grades.count { it.second.correct }
    if(palette != null) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
    // Gym sits under the app header; only the song quiz (its own back row) runs edge to edge.
    val edges = if(look != null && !look.appHeader) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier
    val side = 20.dp // the same margins as the song page's other tabs
    val top = if(look?.appHeader == true) 8.dp else if(gym) 4.dp else 16.dp
    if(index >= questionCount) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().then(edges),
            contentPadding = PaddingValues(start = side, end = side, top = top, bottom = 24.dp + inset),
            verticalArrangement = Arrangement.spacedBy(if(gym) 16.dp else 20.dp)
        ) {
            if(palette != null && look != null) item(key = "gym-heading") { PracticeHeading(palette, look, 1f, onBack) }
            if(skipped > 0) item(key = "skipped") { SkippedPracticeQuestions(skipped) }
            item(key = "summary") {
                val title = if(questionCount == 0 && skipped > 0) tr("سؤال معتبری در دسترس نیست", "No valid questions available") else if(questionCount == 0) tr("فعلاً مروری نداری", "All caught up") else tr("یه قدم جلوتر!", "One step further!")
                if(palette != null) GymRoundSummary(palette, title, correctCount, questionCount)
                else PlainRoundSummary(title, correctCount, questionCount)
            }
            items(grades.size, key = { "answer:$it" }, contentType = { "answer" }) { gradeIndex ->
                val entry = entries[gradeIndex]
                val q = entry.question
                val clip = entry.listening
                val persianPieces = q.s("chunksLanguage") == "fa"
                val (userAnswer, g) = grades[gradeIndex]
                val wording = questionPersian(q, appPersian)
                val choiceLanguage = if(q.s("type") == "choice") wording else fa
                Panel(cardModifier, tone = cardTone) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PersianText(q.questionText("prompt", wording), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, persian = q.wordingPersian("prompt", wording))
                        AnswerStatePill(g.correct)
                    }
                    Text(tr("پاسخ تو", "Your answer"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val renderedAnswer = formattedAnswer(q, userAnswer, choiceLanguage, q.extraChunks())
                    if(q.s("type") == "choice") PersianText(renderedAnswer, persian = choiceAnswerPersian(q, userAnswer, choiceLanguage))
                    else if(persianPieces || q.s("type") == "match") PersianText(renderedAnswer)
                    else Foreign(renderedAnswer)
                    // A listening question: first what was heard, then the right answer, its meaning and the explanation.
                    if(clip != null) {
                        Text(tr("آنچه شنیدی", "What you heard"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Foreign(clip.heardText)
                    }
                    Text(tr("پاسخ درست", "Correct answer"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if(q.s("type") == "match") MatchBoard(q, correctAnswer(q), true, false, onAnswer = {}, solution = true)
                    else if(persianPieces) PersianText(formattedAnswer(q, correctAnswer(q), fa))
                    else if(q.s("type") == "choice") PersianText(formattedAnswer(q, correctAnswer(q), choiceLanguage),
                        persian = choiceAnswerPersian(q, correctAnswer(q), choiceLanguage))
                    else Foreign(formattedAnswer(q, correctAnswer(q), fa))
                    if(clip != null) listeningMeaning(entry)?.let { meaning ->
                        Text(tr("معنی", "Meaning"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        PersianText(meaning)
                    }
                    val explanationPersian = if(q.s("type") == "match") fa else wording
                    q.questionText("explanation", explanationPersian).takeIf { it.isNotBlank() }?.let { PersianText(it, persian = q.wordingPersian("explanation", explanationPersian)) }
                    // «پخش دوباره»: a listening question replays its own clip.
                    if(clip != null) key(entry.key) { ListeningAudio(model, entry, audioAccess(entry), replay = true) { subscriptionInfo = true } }
                    else if(!q.hasNoQuestionAudio()) {
                        if(questionAudio != null) questionAudio(entry)
                        else SongCardAudio(model, entry.source, q, "questions", audioAccess(entry), { subscriptionInfo = true })
                    }
                }
            }
            item(key = "finish") { Column(verticalArrangement = Arrangement.spacedBy(20.dp)) { finish() } }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).then(edges).padding(start = side, end = side, top = top, bottom = 24.dp + inset), verticalArrangement = Arrangement.spacedBy(if(gym) 16.dp else 20.dp)) {
            if(palette != null && look != null) PracticeHeading(palette, look, index.toFloat() / questionCount.coerceAtLeast(1), onBack)
            if(skipped > 0) SkippedPracticeQuestions(skipped)
            if(listeningWithoutAudio > 0) ListeningNeedsAudio(listeningWithoutAudio, restoreAudio)
            val questionIndex = index
            val entry = entries[questionIndex]
            val q = entry.question
            val data = entry.source
            val clip = entry.listening
            val persianPieces = q.s("chunksLanguage") == "fa"
            val wording = questionPersian(q, appPersian)
            // Order pieces: with wrong pieces, shuffled with the question id as the seed (the same after a restart).
            val optionOrder = remember(index, entry) { if(q.s("type") == "order") orderPieces(q) else practiceOptionOrder(q) }
            val submit: (List<String>) -> Unit = { submitted ->
                if(index == questionIndex && !busy && checked == null && complete(q, submitted)) {
                    busy = true
                    saveFailed = false
                    answer = submitted
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.Default) {
                                if(q.s("type") == "order" && q.has("extraChunks")) gradeOrderWithExtras(q, submitted)
                                else grade(q, submitted, data.s("locale"), if(fa) "fa" else "en")
                            }
                            onGrade(entry, submitted, result)
                            checked = result
                        } catch(cancelled: CancellationException) { throw cancelled }
                        catch(_: Exception) { saveFailed = true }
                        finally { busy = false }
                    }
                }
            }
            // Saved song practice resumes automatically; the round can be started over (the plain look: a small
            // round button beside the progress bar).
            val restart: (() -> Unit)? = if(onProgress != null && (questionIndex > 0 || checked != null)) ({
                if(!busy) { grades.clear(); answer = emptyList(); checked = null; index = 0 }
            }) else null
            if(palette != null && onProgress != null && (questionIndex > 0 || checked != null)) {
                PressTextButton({
                    if(!busy) { grades.clear(); answer = emptyList(); checked = null; index = 0 }
                }, enabled = !busy) {
                    AppIcon(UiIcons.Repeat, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("شروع دوباره از سؤال اول", "Start over from the first question"))
                }
            }
            if(saveFailed) Text(tr("پاسخ ذخیره نشد؛ دوباره امتحان کن.", "Could not save your answer. Try again."), color = MaterialTheme.colorScheme.error)
            val access = audioAccess(entry)
            val skill = q.questionText("skill", wording)
            // The reading direction of each piece follows the language it's actually shown in.
            val skillPersian = q.wordingPersian("skill", wording)
            val promptPersian = q.wordingPersian("prompt", wording)
            // A listening question shows neither the lines nor their meaning before the answer (§B7.4).
            val sentenceMeaning = if(q.s("type") == "typing" && clip == null) typingSentenceMeaning(q, data, fa) else ""
            // The answer controls, the check and the feedback: the same for every look.
            val answerArea: @Composable () -> Unit = {
                    when(q.s("type")) {
                        "choice" -> PracticeChoices(q, optionOrder, answer.singleOrNull(), checked, busy, persian = wording) { submit(listOf(it)) }
                        "typing" -> PracticeTypingField(answer.firstOrNull().orEmpty(), checked == null && !busy) { answer = listOf(it) }
                        "order" -> SentenceOrder(q, optionOrder, answer, checked, busy,
                            distractors = q.extraChunks(), persianAnswer = persianPieces) { answer = it }
                        "match" -> MatchBoard(q, answer, checked != null, !busy, onAnswer = { answer = it }, meaningIds = optionOrder)
                        // Offline speaking (SpeakPractice.kt): graded as soon as the recogniser answers (or the typed fallback).
                        "speak" -> if(checked == null) PracticeSpeakField(q, data.s("locale"), !busy, onListen = model::pause) { submit(it) }

                    }
                    if(checked == null) {
                        if(q.s("type") != "choice" && q.s("type") != "speak") Action(tr("بررسی پاسخ", "Check answer"), Modifier.fillMaxWidth(), enabled = complete(q, answer) && !busy) {
                            submit(answer.toList())
                        }
                    } else {
                        QuestionFeedback(checked!!.correct)
                        if(q.s("type") == "speak") SpeakResult(q, answer, data.s("locale"))
                        val explanationPersian = if(q.s("type") == "match") fa else wording
                        q.questionText("explanation", explanationPersian).takeIf { it.isNotBlank() }?.let {
                            PersianText(it, color = MaterialTheme.colorScheme.onSurfaceVariant, persian = q.wordingPersian("explanation", explanationPersian))
                        }
                        if(q.s("type") == "match" && !checked!!.correct) {
                            Text(tr("پاسخ صحیح", "Correct matches"), style = MaterialTheme.typography.titleMedium)
                            MatchBoard(q, correctAnswer(q), true, false, onAnswer = {}, solution = true, meaningIds = optionOrder)
                        }
                        // A listening question: what was heard, the right answer and its meaning (the clip replays).
                        if(clip != null) {
                            Text(tr("آنچه شنیدی", "What you heard"), style = MaterialTheme.typography.labelLarge)
                            Foreign(clip.heardText, large = true)
                            key(entry.key) { ListeningAudio(model, entry, access, replay = true) { subscriptionInfo = true } }
                        }
                        if(clip != null && q.s("type") != "choice" || (!checked!!.correct && q.s("type") in listOf("order", "typing"))) {
                            Text(tr("پاسخ صحیح", "Correct answer"), style = MaterialTheme.typography.labelLarge)
                            if(persianPieces) PersianText(formattedAnswer(q, correctAnswer(q), fa), style = MaterialTheme.typography.bodyLarge)
                            else Foreign(formattedAnswer(q, correctAnswer(q), fa), large = true)
                        }
                        if(clip != null) listeningMeaning(entry)?.let { meaning ->
                            Text(tr("معنی", "Meaning"), style = MaterialTheme.typography.labelLarge)
                            PersianText(meaning, style = MaterialTheme.typography.bodyLarge)
                        }
                        if(!checked!!.correct) Action(tr("ادامه", "Continue"), Modifier.fillMaxWidth(), enabled = !busy) {
                            val result = checked
                            if(!busy && index == questionIndex && result != null) {
                                grades.add(answer.toList() to result)
                                index++
                            }
                        }
                    }
            }
            // The question itself (it slides in for each new question). Gym: its own stacked cards. Plain look: one card
            // whose top is the road-line progress (QuestionSegments) and stays put while only the question changes.
            val questionCard: @Composable () -> Unit = {
                // English and Persian wording each align by their own direction; no Persian/English switch on any card —
                // the wording follows the app language.
                CompositionLocalProvider(LocalOwnTextAlignment provides true) {
                if(palette != null) {
                    // Gym: laid out like the Leitner word card — label and speaker on top, the prompt large, the
                    // context on a sheet tucked beneath, then the answers on their own card.
                    GymQuestionStack(palette, skill, q.questionText("prompt", wording), skillPersian = skillPersian, promptPersian = promptPersian,
                        speaker = {
                            // Matching words to meanings spans several lines: no song clip to play for it.
                            if(clip == null && index == questionIndex && !q.hasNoQuestionAudio()) {
                                if(questionAudio != null) questionAudio(entry)
                                else SongCardAudio(model, entry.source, q, "questions", access, { subscriptionInfo = true }, tonal = true)
                            }
                        },
                        listening = {
                            if (clip != null && index == questionIndex && checked == null && !busy) {
                                key(entry.key) { ListeningAudio(model, entry, access) { subscriptionInfo = true } }
                            }
                        },
                        hasContext = q.s("context").isNotEmpty() || entry.orderMeaningFa != null || sentenceMeaning.isNotBlank(),
                        context = {
                            if(q.s("context").isNotEmpty()) Foreign(q.s("context"))
                            entry.orderMeaningFa?.let { meaning -> PersianText(meaning, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            if(sentenceMeaning.isNotBlank()) PersianText(sentenceMeaning, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        },
                        contextLabel = if(entry.orderMeaningFa != null || sentenceMeaning.isNotBlank()) tr("معنی جمله", "Sentence meaning") else tr("در جمله", "In context"),
                        answers = answerArea)
                } else PlainQuestionCard(
                    skill = skill, prompt = q.questionText("prompt", wording), skillPersian = skillPersian, promptPersian = promptPersian,
                    audio = {
                        if (clip != null && index == questionIndex && checked == null && !busy) {
                            key(entry.key) { ListeningAudio(model, entry, access) { subscriptionInfo = true } }
                        }
                        if(clip == null && index == questionIndex && !q.hasNoQuestionAudio()) {
                            if(questionAudio != null) questionAudio(entry)
                            else SongCardAudio(model, entry.source, q, "questions", access, { subscriptionInfo = true }, tonal = true)
                        }
                    },
                    hasContext = q.s("context").isNotEmpty() || entry.orderMeaningFa != null || sentenceMeaning.isNotBlank(),
                    contextLabel = if(entry.orderMeaningFa != null || sentenceMeaning.isNotBlank()) tr("معنی جمله", "Sentence meaning") else tr("در جمله", "In context"),
                    context = {
                        if(q.s("context").isNotEmpty()) Foreign(q.s("context"))
                        entry.orderMeaningFa?.let { meaning -> PersianText(meaning, style = MaterialTheme.typography.bodyLarge) }
                        if(sentenceMeaning.isNotBlank()) PersianText(sentenceMeaning, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    answers = answerArea)
                }
            }
            if(palette != null) Deck(questionIndex, sheetColor = Color.Transparent) { questionCard() }
            else GroupedCard {
                Column(Modifier.fillMaxWidth().padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuestionSegments(grades.map { it.second.correct }, questionIndex, questionCount, restart?.takeIf { !busy },
                        Modifier.padding(horizontal = 20.dp))
                    // No sheets behind the card: the deck only slides the question in place.
                    Deck(questionIndex, sheetColor = Color.Transparent) { questionCard() }
                }
            }
            // As under the Leitner card: the song, "3/10", answers right so far.
            if(palette != null) {
                val persianDigits = LocalFa.current
                StudyCounterBar(palette, JalaliText.digits("${questionIndex + 1}/$questionCount", persianDigits),
                    tr("${JalaliText.digits(correctCount, true)} درست", "$correctCount right")) {
                    Text(data.s("title"), style = MaterialTheme.typography.labelMedium, color = palette.barInk.copy(alpha = .85f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * The plain look's progress, at the top of the question card: one short dash per question side by side, like the
 * lines on a road. Answered dashes fill in the page colour (a missed one in soft red), the current one is half-filled
 * and the rest wait in grey; "3/10" and, once started, a small round restart sit at the end.
 */
@Composable private fun QuestionSegments(answers: List<Boolean>, index: Int, count: Int, onRestart: (() -> Unit)?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val fa = LocalFa.current
    val reduced = LocalReducedMotion.current
    val shown = (index + 1).coerceAtMost(count)
    Row(modifier.fillMaxWidth().heightIn(min = 32.dp).semantics(mergeDescendants = true) {
        contentDescription = if(fa) "سؤال ${JalaliText.digits(shown, true)} از ${JalaliText.digits(count, true)}" else "Question $shown of $count"
    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(if(count > 24) 2.dp else 4.dp)) {
            repeat(count) { i ->
                val target = when {
                    i < answers.size -> if(answers[i]) colors.primary else UiTint.Red.copy(alpha = .7f)
                    i == index -> colors.primary.copy(alpha = .32f)
                    else -> colors.surfaceContainerHighest
                }
                val fill by animateColorAsState(target, if(reduced) snap() else tween(280), label = "quiz-segment")
                Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(fill))
            }
        }
        Text(JalaliText.digits("$shown/$count", fa), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
            color = colors.onSurfaceVariant, maxLines = 1)
        if(onRestart != null) PressIconButton(onRestart, Modifier.size(32.dp).clip(CircleShape).background(colors.surfaceContainerHigh)) {
            AppIcon(UiIcons.Repeat, tr("شروع دوباره از سؤال اول", "Start over from the first question"), Modifier.size(16.dp), tint = colors.primary)
        }
    }
}

/**
 * The question inside the plain card (below its road-line progress): the skill in the page colour, the prompt large and bold, the sound, the context on a soft inset of the page colour, then the answers —
 * no extra chips, labels or dividers.
 */
@Composable private fun PlainQuestionCard(skill: String, prompt: String, skillPersian: Boolean, promptPersian: Boolean,
    audio: @Composable () -> Unit, hasContext: Boolean, contextLabel: String, context: @Composable ColumnScope.() -> Unit,
    answers: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // The skill and the prompt each align by their own reading direction (Persian right, English left).
        if(skill.isNotBlank()) PersianText(skill, style = MaterialTheme.typography.labelLarge, color = colors.primary, persian = skillPersian)
        PersianText(prompt, style = (if(prompt.length <= 60) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge)
            .copy(fontWeight = FontWeight.Bold), persian = promptPersian)
        audio()
        if(hasContext) Column(Modifier.fillMaxWidth().clip(InsetControlShape).background(colors.surfaceContainer).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(contextLabel, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            context()
        }
        answers()
    }
}

/** The end of a round in the plain look: a ring of right answers in the page colour, the title and a quiet line. */
@Composable private fun PlainRoundSummary(title: String, correct: Int, total: Int) {
    val colors = MaterialTheme.colorScheme
    val fa = LocalFa.current
    GroupedCard {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { if(total == 0) 0f else correct.toFloat() / total }, modifier = Modifier.fillMaxSize(),
                    color = colors.primary, trackColor = colors.surfaceContainerHighest, strokeWidth = 7.dp, strokeCap = StrokeCap.Round, gapSize = 0.dp)
                Text(JalaliText.digits("$correct/$total", fa), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(tr("پیشرفتت روی همین دستگاه ذخیره شد.", "Your progress is saved on this device."),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** «درست» / «مرور» on a reviewed answer: a small soft pill of green or orange. */
@Composable private fun AnswerStatePill(correct: Boolean) {
    val tint = if(correct) UiTint.Green else UiTint.Orange
    Text(if(correct) tr("درست", "Correct") else tr("مرور", "Review"), Modifier.clip(CircleShape).background(tint.copy(alpha = .14f))
        .padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = tint, maxLines = 1)
}

/** Right or not, as a soft tile of green or red (like the account tab's tinted tiles). */
@Composable private fun QuestionFeedback(correct: Boolean) {
    val tint = if(correct) UiTint.Green else UiTint.Red
    Row(Modifier.fillMaxWidth().clip(InsetControlShape).background(tint.copy(alpha = .12f)).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
            if(correct) AppIcon(UiIcons.Check, null, Modifier.size(15.dp), tint = Color.White)
            else Text("!", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Black)
        }
        Text(if(correct) tr("آفرین، درست بود", "You got it") else tr("نیاز به مرور؛ اشکالی نداره", "Needs review — keep going"),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * A Gym question in the Leitner word-card layout: the skill (where the card has the part of speech) and the speaker on
 * top, the prompt large and heavy, any listening player under it; the context or sentence meaning on the translucent
 * sheet tucked beneath (as "Word in use"); the answers on a card of their own.
 */
@Composable private fun GymQuestionStack(palette: StudyPalette, skill: String, prompt: String, skillPersian: Boolean, promptPersian: Boolean,
    speaker: @Composable () -> Unit, listening: @Composable () -> Unit, hasContext: Boolean,
    context: @Composable ColumnScope.() -> Unit, contextLabel: String, answers: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val promptStyle = when {
        prompt.length <= 45 -> MaterialTheme.typography.headlineMedium
        prompt.length <= 100 -> MaterialTheme.typography.headlineSmall
        else -> MaterialTheme.typography.titleLarge
    }.copy(fontWeight = FontWeight.Black)
    val tuck = 26.dp
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.fillMaxWidth()) {
            Surface(Modifier.fillMaxWidth(), shape = LargePanelShape, color = palette.card, contentColor = palette.word,
                shadowElevation = 0.dp) {
                Column(Modifier.fillMaxWidth().heightIn(min = 168.dp).padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            if(skill.isNotBlank()) PersianText(skill, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, persian = skillPersian)
                        }
                        speaker()
                    }
                    PersianText(prompt, style = promptStyle, color = palette.word, persian = promptPersian)
                    listening()
                }
            }
            if(hasContext) StudyTuckedSheet(palette, contextLabel, tuck, content = context)
        }
        Surface(Modifier.fillMaxWidth(), shape = LargePanelShape, color = palette.card, contentColor = colors.onSurface,
            shadowElevation = 0.dp) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { answers() }
        }
    }
}

/** The practice status card (badge, line, progress ring); the song quiz adds its back and title row (Gym has the app header). */
@Composable private fun PracticeHeading(palette: StudyPalette, look: PracticeLook, progress: Float, onBack: () -> Unit) {
    val percent = (progress.coerceIn(0f, 1f) * 100).toInt()
    StudySectionHeader(palette, look.title, look.subtitle, progress, look.progressText(percent), look.icon, onBack.takeUnless { look.appHeader })
}

/** End of a Gym round or a song quiz: the score in a white card with a ring in the section colour. */
@Composable private fun GymRoundSummary(palette: StudyPalette, title: String, correct: Int, total: Int) {
    val fa = LocalFa.current
    StudyCard(palette) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { if(total == 0) 0f else correct.toFloat() / total }, modifier = Modifier.fillMaxSize(),
                    color = palette.accent, trackColor = palette.chip, strokeWidth = 7.dp, strokeCap = StrokeCap.Round, gapSize = 0.dp)
                Text(JalaliText.digits("$correct/$total", fa), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                Text(tr("پیشرفتت روی همین دستگاه ذخیره شد.", "Your progress is saved on this device."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The Persian meaning on a listening question's answer card (none for Persian pieces: they are the meaning). */
private fun listeningMeaning(entry: GymQuestion): String? =
    (entry.meaningAfter ?: entry.question.s("translationFa")).trim().takeIf { it.isNotEmpty() && entry.question.s("chunksLanguage") != "fa" }

/** «n سؤال شنیداری صوت آهنگ رو لازم داره» (ANDROID_PACKS_HANDOFF_FA.md §B7.3); the audio's download comes with part C. */
/** §B7.3: the listening questions left out of this round, with the same «دانلود صوت» as the song page (part C). */
@Composable private fun ListeningNeedsAudio(count: Int, restoreAudio: (() -> Unit)?) {
    val fa = LocalFa.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PersianText(if(fa) "${JalaliText.digits(count, true)} سؤال شنیداری صوت آهنگ رو لازم داره." else
            "$count listening ${if(count == 1) "question needs" else "questions need"} the song's audio.",
            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, persian = fa)
        if(restoreAudio != null) PressTextButton(restoreAudio, Modifier.heightIn(min = 48.dp)) { Text(tr("دانلود صوت", "Download audio")) }
    }
}

@Composable private fun SkippedPracticeQuestions(skipped: Int) {
    PersianText("$skipped سؤال ناقص، ناسازگار یا بدون ترجمهٔ لازم از این تمرین کنار گذاشته شد؛ پیشرفت اون‌ها تغییر نکرد.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
