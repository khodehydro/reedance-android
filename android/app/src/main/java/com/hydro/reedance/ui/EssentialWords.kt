package com.hydro.reedance.ui

import android.content.Context
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val EssentialWordsRoute = "words504"
internal val EssentialWordsColor = Color(0xFFB45309)
internal const val Words1100Route = "words1100"
internal val Words1100Color = Color(0xFF0F766E)
/** 4000 Essential English Words: the six-book shelf (Words4000.kt) and the unit lists of Books 1–6. */
internal const val Words4000Route = "words4000"
internal const val Words4000Book1Route = "words4000-book1"
internal const val Words4000Book2Route = "words4000-book2"
internal const val Words4000Book3Route = "words4000-book3"
internal const val Words4000Book4Route = "words4000-book4"
internal const val Words4000Book5Route = "words4000-book5"
internal const val Words4000Book6Route = "words4000-book6"
/** The red 4000 section (its Learn tile and Book 1); Book 2 is yellow. */
internal val Words4000Color = Color(0xFFDC2626)
internal val Words4000Book2Color = Color(0xFFCA8A04)
/** Book 3 of 4000 Words is turquoise: lighter and greener than the 1100 teal (0F766E) and the ReeTalk cyan (0891B2). */
internal val Words4000Book3Color = Color(0xFF11A7A0)
/** Book 4 is purple: redder than the games violet (8B3DF5) and the SpellPad indigo (4F46E5). */
internal val Words4000Book4Color = Color(0xFF9C27B0)
/** Book 5 is green: a darker leaf green, yellower than the Gym green (12A150) and far from the 1100 teal (0F766E). */
internal val Words4000Book5Color = Color(0xFF2E7D32)
/** Book 6: a medium dark blue («آبی تیره روشن»), white text 5.8:1; apart from review, Boat, ReeTalk and SpellPad. */
internal val Words4000Book6Color = Color(0xFF1565C0)
/** Completed lesson (practice passed) and a lesson finished below the bar. */
internal val LessonDoneColor = Color(0xFF12A150)
internal val LessonPartialColor = Color(0xFFE8890C)

private const val PersianNumerals = "۰۱۲۳۴۵۶۷۸۹"
private fun digits(value: String, fa: Boolean): String =
    if(!fa) value else value.map { if(it in '0'..'9') PersianNumerals[it - '0'] else it }.joinToString("")

/** Device-local best score of each lesson's practice. */
private class EssentialScores(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("essential_words", Context.MODE_PRIVATE)
    fun load(): Map<String, Pair<Int, Int>> = decodeEssentialScores(prefs.getString(SCORES, null))
    fun save(songId: String, correct: Int, total: Int): Map<String, Pair<Int, Int>> {
        val next = load().withEssentialScore(songId, correct, total)
        prefs.edit().putString(SCORES, encodeEssentialScores(next)).apply()
        return next
    }
    private companion object { const val SCORES = "scores" }
}

/** Lessons passed per book (504, 1100, all 4000 books together) from the device-local scores, for the Learn rows. */
internal fun completedLessonsByBook(context: Context): Map<String, Int> =
    EssentialScores(context).load().filterValues { essentialLessonStatus(it) == LessonStatus.DONE }.keys
        .mapNotNull { vocabBookOf(it)?.key?.substringBefore('-') }.groupingBy { it }.eachCount()

private enum class LessonPart { WORDS, SENTENCES, STORY, PRACTICE, SPELLING }

@Composable internal fun bookTitle(book: VocabBook): String = when(book) {
    VocabBook.E504 -> tr("۵۰۴ واژهٔ ضروری", "504 Essential Words")
    VocabBook.E1100 -> tr("۱۱۰۰ واژه که باید بدانید", "1100 Words You Need to Know")
    VocabBook.E4000B1 -> tr("۴۰۰۰ واژهٔ ضروری · کتاب اول", "4000 Essential Words · Book 1")
    VocabBook.E4000B2 -> tr("۴۰۰۰ واژهٔ ضروری · کتاب دوم", "4000 Essential Words · Book 2")
    VocabBook.E4000B3 -> tr("۴۰۰۰ واژهٔ ضروری · کتاب سوم", "4000 Essential Words · Book 3")
    VocabBook.E4000B4 -> tr("۴۰۰۰ واژهٔ ضروری · کتاب چهارم", "4000 Essential Words · Book 4")
    VocabBook.E4000B5 -> tr("۴۰۰۰ واژهٔ ضروری · کتاب پنجم", "4000 Essential Words · Book 5")
    VocabBook.E4000B6 -> tr("۴۰۰۰ واژهٔ ضروری · کتاب ششم", "4000 Essential Words · Book 6")
}

internal fun bookColor(book: VocabBook): Color = when(book) {
    VocabBook.E504 -> EssentialWordsColor
    VocabBook.E1100 -> Words1100Color
    VocabBook.E4000B1 -> Words4000Color
    VocabBook.E4000B2 -> Words4000Book2Color
    VocabBook.E4000B3 -> Words4000Book3Color
    VocabBook.E4000B4 -> Words4000Book4Color
    VocabBook.E4000B5 -> Words4000Book5Color
    VocabBook.E4000B6 -> Words4000Book6Color
}

/** "Lesson 7" (504), "Week 3 · Day 2" (1100) or "Unit 7" (4000). */
@Composable private fun lessonName(book: VocabBook, number: Int, week: Int, day: Int): String = when(book) {
    VocabBook.E504 -> tr("درس ${digits("$number", true)}", "Lesson $number")
    VocabBook.E1100 -> tr("هفتهٔ ${digits("$week", true)} · روز ${digits("$day", true)}", "Week $week · Day $day")
    VocabBook.E4000B1, VocabBook.E4000B2, VocabBook.E4000B3, VocabBook.E4000B4, VocabBook.E4000B5, VocabBook.E4000B6 -> tr("واحد ${digits("$number", true)}", "Unit $number")
}

/** A word book of Learn (504, 1100 or a 4000 book): its lesson list, and a lesson once one is opened. */
@Composable internal fun EssentialWordsScreen(model: AppModel, book: VocabBook = VocabBook.E504) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scoresStore = remember(context) { EssentialScores(context) }
    var scores by remember { mutableStateOf<Map<String, Pair<Int, Int>>>(emptyMap()) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val catalog by produceState<VocabCatalog?>(null, attempt, book) {
        failed = false
        value = try {
            scores = withContext(Dispatchers.IO) { scoresStore.load() }
            model.vocabCatalog(book)
        } catch(cancelled: CancellationException) { throw cancelled }
        catch(_: Exception) { failed = true; null }
    }
    var openId by rememberSaveable(book) { mutableStateOf<String?>(null) }
    var part by rememberSaveable(book) { mutableStateOf(LessonPart.WORDS) }
    val loaded = catalog
    // 1100 lessons are read from their own file when opened.
    var lessonFailed by remember { mutableStateOf(false) }
    val open by produceState<EssentialLesson?>(null, openId, attempt) {
        lessonFailed = false
        val id = openId
        value = if(id == null) null else try { model.vocabLesson(id).also { if(it == null) lessonFailed = true } }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(_: Exception) { lessonFailed = true; null }
    }
    BackHandler(openId != null) { openId = null }
    val shown = open?.takeIf { it.songId == openId }
    when {
        settings.targetLanguage != EssentialWordsLanguage -> Column(Modifier.fillMaxSize().padding(24.dp)) {
            Heading(bookTitle(book),
                tr("این بخش برای انگلیسی است. زبان آموزشی را از بالای صفحهٔ خانه روی انگلیسی بگذار.",
                    "This section is for English. Switch the learning language to English from the top of Home."))
        }
        failed || lessonFailed -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Heading(bookTitle(book), tr("بارگیری درس‌ها ممکن نبود.", "Could not load the lessons."))
            Action(tr("تلاش دوباره", "Try again")) { attempt++ }
            if(lessonFailed) PressOutlinedButton({ openId = null }) { Text(tr("همهٔ درس‌ها", "All lessons")) }
        }
        loaded == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        openId == null -> EssentialLessonList(loaded, scores) { lesson -> part = LessonPart.WORDS; openId = lesson.songId }
        shown == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = bookColor(book)) }
        else -> key(shown.songId) {
            val info = loaded.info(shown.songId)
            EssentialLessonScreen(model, book, shown, part, { part = it }, scores[shown.songId],
                next = info?.let { loaded.next(it) },
                onScore = { correct, total -> scores = scoresStore.save(shown.songId, correct, total) },
                openLesson = { lesson -> part = LessonPart.WORDS; openId = lesson.songId },
                close = { openId = null })
        }
    }
}

@Composable private fun EssentialLessonList(catalog: VocabCatalog, scores: Map<String, Pair<Int, Int>>, open: (VocabLessonInfo) -> Unit) {
    val fa = LocalFa.current
    val book = catalog.book
    val lessons = catalog.lessons
    val done = lessons.count { essentialLessonStatus(scores[it.songId]) == LessonStatus.DONE }
    val partial = lessons.count { essentialLessonStatus(scores[it.songId]) == LessonStatus.PARTIAL }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp,
        bottom = 24.dp + LocalOverlayBottomInset.current), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "heading") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                val perLesson = book.wordsPerLesson
                Heading(bookTitle(book), when(book) {
                    VocabBook.E504 -> tr("${digits("${lessons.size}", true)} درس، هر درس ${digits("$perLesson", true)} واژه با معنی، جمله، داستان، تمرین و املا.",
                        "${lessons.size} lessons of $perLesson words, each with meanings, sentences, a story, practice and spelling.")
                    VocabBook.E1100 -> tr("${digits("46", true)} هفته، هر هفته ${digits("4", true)} روز و هر روز ${digits("$perLesson", true)} واژه و یک اصطلاح، با معنی، جمله، داستان، تمرین و املا.",
                        "46 weeks of 4 days, each day $perLesson words and an idiom, with meanings, sentences, a story, practice and spelling.")
                    VocabBook.E4000B1, VocabBook.E4000B2, VocabBook.E4000B3, VocabBook.E4000B4, VocabBook.E4000B5, VocabBook.E4000B6 -> tr("${digits("${lessons.size}", true)} واحد، هر واحد ${digits("$perLesson", true)} واژه با معنی، جمله، داستان، تمرین و املا.",
                        "${lessons.size} units of $perLesson words, each with meanings, sentences, a story, practice and spelling.")
                })
                LinearProgressIndicator(progress = { if(lessons.isEmpty()) 0f else done / lessons.size.toFloat() },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(InsetControlShape), color = LessonDoneColor)
                Text(tr("${digits("$done", true)} از ${digits("${lessons.size}", true)} درس تکمیل شده", "$done of ${lessons.size} lessons completed") +
                    (if(partial > 0) tr(" · ${digits("$partial", true)} نیمه‌کاره", " · $partial in progress") else "") +
                    tr(" (تکمیل: دست‌کم ${digits("$LessonPassPercent", true)}٪ پاسخ درست در تمرین)", " (complete: at least $LessonPassPercent% right in practice)"),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        catalog.levels.forEach { (level, inLevel) ->
            item(key = "level:$level") {
                Text(levelTitle(level), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
            }
            // 1100 Words: each week is a small heading over its four days.
            if(book == VocabBook.E1100) inLevel.groupBy { it.week }.forEach { (week, days) ->
                item(key = "week:$week") {
                    Text(tr("هفتهٔ ${digits("$week", true)}", "Week $week"), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
                items(days, key = { it.songId }) { lesson -> EssentialLessonRow(book, lesson, scores[lesson.songId], fa) { open(lesson) } }
            } else items(inLevel, key = { it.songId }) { lesson -> EssentialLessonRow(book, lesson, scores[lesson.songId], fa) { open(lesson) } }
        }
        item(key = "notice") {
            val notice = if(fa) catalog.noticeFa else catalog.noticeEn
            if(notice.isNotBlank()) PersianText(notice, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun levelTitle(level: String): String = when(level) {
    "A1" -> tr("سطح A1 · مقدماتی", "Level A1 · Beginner")
    "A2" -> tr("سطح A2 · پایه", "Level A2 · Elementary")
    "B1" -> tr("سطح B1 · متوسط", "Level B1 · Intermediate")
    "B2" -> tr("سطح B2 · بالاتر از متوسط", "Level B2 · Upper intermediate")
    "C1" -> tr("سطح C1 · پیشرفته", "Level C1 · Advanced")
    "C2" -> tr("سطح C2 · تسلط", "Level C2 · Proficient")
    else -> level
}

@Composable private fun EssentialLessonRow(book: VocabBook, lesson: VocabLessonInfo, score: Pair<Int, Int>?, fa: Boolean, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val status = essentialLessonStatus(score)
    val accent = when(status) { LessonStatus.DONE -> LessonDoneColor; LessonStatus.PARTIAL -> LessonPartialColor; LessonStatus.NEW -> null }
    val stateText = when(status) {
        LessonStatus.DONE -> tr("تکمیل شده", "Completed")
        LessonStatus.PARTIAL -> tr("نیمه‌کاره", "In progress")
        LessonStatus.NEW -> ""
    }
    // Completed: green card; finished below the bar: orange — a tint of the card plus a coloured border.
    Surface(Modifier.fillMaxWidth().clip(GroupedCardShape).clickable(role = Role.Button, onClick = open)
        .semantics { if(stateText.isNotEmpty()) stateDescription = stateText },
        shape = GroupedCardShape, color = if(accent == null) colors.surfaceContainerLow else lerp(colors.surfaceContainerLow, accent, .13f),
        border = BorderStroke(if(accent == null) 1.dp else 1.5.dp, accent?.copy(alpha = .7f) ?: colors.outlineVariant.copy(alpha = .4f))) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = NestedTileShape, color = if(status == LessonStatus.DONE) LessonDoneColor else bookColor(book), contentColor = Color.White) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    if(book == VocabBook.E1100) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        // The week, and the day of that week under it.
                        Text(digits("%02d".format(lesson.week), fa), style = MaterialTheme.typography.titleSmall)
                        Text(tr("روز ${digits("${lesson.day}", true)}", "Day ${lesson.day}"), style = MaterialTheme.typography.labelSmall)
                    } else Text(digits("%02d".format(lesson.number), fa), style = MaterialTheme.typography.titleMedium)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(lessonName(book, lesson.number, lesson.week, lesson.day) + " · " + lesson.storyTitle,
                    style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(lesson.words.joinToString(" · ") { it.s("lemma") }, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 2)
            }
            if(score != null && accent != null) {
                Surface(shape = InsetControlShape, color = accent, contentColor = Color.White) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if(status == LessonStatus.DONE) AppIcon(UiIcons.CheckFilled, null, Modifier.size(14.dp), tint = Color.White)
                        Text(digits("${score.first}/${score.second}", fa), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable private fun EssentialLessonScreen(model: AppModel, book: VocabBook, lesson: EssentialLesson, part: LessonPart, setPart: (LessonPart) -> Unit,
    score: Pair<Int, Int>?, next: VocabLessonInfo?, onScore: (Int, Int) -> Unit, openLesson: (VocabLessonInfo) -> Unit, close: () -> Unit) {
    val parts = LessonPart.entries
    val reducedMotion = LocalReducedMotion.current
    // Like the song page: the segments and a horizontal swipe move the same pager (RTL-correct hand-off with
    // the lists inside, PagerHandoff.kt); a swipe that settles selects the part.
    val pager = rememberPagerState(initialPage = parts.indexOf(part)) { parts.size }
    LaunchedEffect(part) {
        val target = parts.indexOf(part)
        if(pager.currentPage != target || pager.currentPageOffsetFraction != 0f) {
            if(reducedMotion) pager.scrollToPage(target) else pager.animateScrollToPage(target)
        }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page -> setPart(parts[page]) }
    }
    // Neighbours only at first, then every part stays composed so a round in progress survives a swipe away.
    var beyond by remember { mutableIntStateOf(1) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(1_200); beyond = parts.size - 1 }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(lessonName(book, lesson.number, lesson.week, lesson.day) + " · " + lesson.level,
                        style = MaterialTheme.typography.titleLarge)
                    Text(lesson.topic.ifBlank { lesson.storyTitle }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                PressTextButton(close) { Text(tr("همهٔ درس‌ها", "All lessons")) }
            }
            SegmentedControl(parts.map { SegmentOption(partLabel(it)) }, pager.targetPage, { setPart(parts[it]) })
        }
        HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), beyondViewportPageCount = beyond,
            key = { it }, pageNestedScrollConnection = rememberPagerHandoff(pager)) { page ->
            Box(Modifier.fillMaxSize()) {
                when(parts[page]) {
                    LessonPart.WORDS -> EssentialWordList(model, lesson)
                    LessonPart.SENTENCES -> EssentialSentences(model, lesson)
                    LessonPart.STORY -> EssentialStory(model, lesson)
                    LessonPart.PRACTICE -> {
                        var round by remember { mutableIntStateOf(0) }
                        var lastScore by remember { mutableStateOf<Pair<Int, Int>?>(null) }
                        key(round) {
                            LessonPracticeSession(model, lesson.questions, PracticeProgressStore.songKey(lesson.songId, EssentialWordsLanguage),
                                onFinished = { correct, total -> lastScore = correct to total; onScore(correct, total) }) {
                                val best = score ?: lastScore
                                if(best != null) Text(tr("بهترین نتیجهٔ این درس: ${digits("${best.first}/${best.second}", true)}",
                                    "Best result for this lesson: ${best.first}/${best.second}"), style = MaterialTheme.typography.labelLarge)
                                if(best != null) LessonStatusNote(best)
                                Action(tr("املای واژه‌های این درس", "Spell this lesson’s words")) { setPart(LessonPart.SPELLING) }
                                PressOutlinedButton({ round++ }) { Text(tr("تمرین دوباره", "Practise again")) }
                                if(next != null) PressOutlinedButton({ openLesson(next) }) {
                                    Text(tr("درس بعد", "Next lesson") + " (" + lessonName(book, next.number, next.week, next.day) + ")")
                                }
                            }
                        }
                    }
                    // The whiteboard keeps its strokes (it consumes the drag); swiping works around it.
                    LessonPart.SPELLING -> {
                        val words = remember(lesson) { lesson.spellingWords() }
                        WordSetSpelling(words, EssentialWordsLanguage)
                    }
                }
            }
        }
    }
}

@Composable private fun partLabel(part: LessonPart): String = when(part) {
    LessonPart.WORDS -> tr("واژه‌ها", "Words")
    LessonPart.SENTENCES -> tr("جمله‌ها", "Lines")
    LessonPart.STORY -> tr("داستان", "Story")
    LessonPart.PRACTICE -> tr("تمرین", "Quiz")
    LessonPart.SPELLING -> tr("املا", "Spell")
}

@Composable private fun EssentialWordList(model: AppModel, lesson: EssentialLesson) {
    var opened by remember { mutableStateOf<JsonObject?>(null) }
    val speaking by model.speaking.collectAsStateWithLifecycle()
    val leitner by model.essentialLeitner.collectAsStateWithLifecycle()
    val fa = LearningLanguage.persian
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp,
        bottom = 24.dp + LocalOverlayBottomInset.current), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "hint") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MeaningHint()
                LessonLeitnerAction(model, lesson, leitner)
            }
        }
        items(lesson.words, key = { it.s("lexemeId").ifBlank { it.s("lemma") } }) { word ->
            val colors = MaterialTheme.colorScheme
            Surface(Modifier.fillMaxWidth().clip(GroupedCardShape).clickable(role = Role.Button) { opened = word },
                shape = GroupedCardShape, color = colors.surfaceContainerLow,
                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .4f))) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        // The English word and its pronunciation share the left edge; the part of speech sits at the end.
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f)) { Foreign(word.s("lemma"), large = true) }
                                word.tr("part", fa).takeIf { it.isNotBlank() }?.let { PartOfSpeechBadge(it) }
                                // Mark the word for the Leitner box (review with spaced repetition).
                                LeitnerMark(essentialWordKey(lesson.songId, word.s("lexemeId")) in leitner) {
                                    model.toggleEssentialLeitner(lesson.songId, word.s("lexemeId"))
                                }
                            }
                        }
                        // Pronunciation (audio + written) right under the word, then the meaning (blurred until tapped).
                        PronunciationUnderWord(word, speaking == speakKey(word)) { speakWord(model, lesson, word) }
                        BlurredMeaning(word.tr("translation", fa),
                            MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            }
        }
    }
    opened?.let { word -> EssentialWordSheet(model, lesson, word) { opened = null } }
}

/** Listen button, IPA and the Persian reading on one line under the word, aligned with it (left, like the word). */
@Composable private fun PronunciationUnderWord(word: JsonObject, playing: Boolean, speak: () -> Unit) {
    val ipa = word.s("ipa")
    val reading = word.s("faReading")
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Blue (filled icon) while the word is being pronounced, back to normal when it ends.
            val reduced = LocalReducedMotion.current
            val container by animateColorAsState(if(playing) colors.primary else colors.secondaryContainer,
                if(reduced) snap() else tween(180), label = "speak-container")
            val ink by animateColorAsState(if(playing) colors.onPrimary else colors.onSecondaryContainer,
                if(reduced) snap() else tween(180), label = "speak-ink")
            val state = if(playing) tr("در حال پخش", "Playing") else ""
            Surface(Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClick = speak)
                .semantics { if(state.isNotEmpty()) stateDescription = state }, shape = CircleShape,
                color = container, contentColor = ink) {
                Box(contentAlignment = Alignment.Center) {
                    AppIcon(if(playing) UiIcons.VolumeFilled else UiIcons.Volume, tr("تلفظ", "Pronounce"), Modifier.size(18.dp))
                }
            }
            if(ipa.isNotBlank()) Text(ipa, style = MaterialTheme.typography.bodyMedium.forIpa(ipa), color = colors.onSurfaceVariant)
            if(reading.isNotBlank()) Text(reading, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable private fun MeaningHint() {
    PersianText(tr("اول معنی را حدس بزن، بعد روی معنیِ تار بزن تا نمایان شود.", "Guess first, then tap a blurred meaning to reveal it."),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * A meaning hidden behind a blur until tapped (tap again to hide it). Blur needs Android 12+; older devices cover
 * the text with a tinted bar of the same size instead.
 */
@Composable private fun BlurredMeaning(text: String, style: TextStyle) {
    if(text.isBlank()) return
    var shown by rememberSaveable(text) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val label = if(shown) tr("پنهان کردن معنی", "Hide meaning") else tr("نمایش معنی", "Show meaning")
    val hiddenState = tr("معنی پنهان است", "Meaning hidden")
    Box(Modifier.fillMaxWidth().clip(InsetControlShape)
        .background(if(!shown && !canBlur) colors.surfaceContainerHighest else Color.Transparent)
        .clickable(onClickLabel = label) { shown = !shown }
        .semantics { if(!shown) stateDescription = hiddenState }
        .padding(horizontal = 4.dp, vertical = 3.dp)) {
        val hide = when {
            shown -> Modifier
            canBlur -> Modifier.blur(9.dp)
            else -> Modifier.alpha(0f)
        }
        PersianText(text, hide, style = style)
    }
}

/** Full card of a word (from the list, a sentence or the story) with its pronunciation audio. */
private fun speakKey(word: JsonObject) = "504|" + word.s("lemma")
private fun speakWord(model: AppModel, lesson: EssentialLesson, word: JsonObject) =
    model.speak(word.s("lemma"), lesson.source.s("locale", "en-US"), speakKey(word))

@Composable private fun EssentialWordSheet(model: AppModel, lesson: EssentialLesson, word: JsonObject, dismiss: () -> Unit) {
    val speaking by model.speaking.collectAsStateWithLifecycle()
    val leitner by model.essentialLeitner.collectAsStateWithLifecycle()
    val id = word.s("lexemeId")
    val core = id in lesson.coreIds
    val saved = essentialWordKey(lesson.songId, id) in leitner
    val playing = speaking == speakKey(word)
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val container by animateColorAsState(if(playing) colors.primary else Color.Transparent,
        if(reduced) snap() else tween(180), label = "sheet-speak-container")
    val ink by animateColorAsState(if(playing) colors.onPrimary else colors.primary,
        if(reduced) snap() else tween(180), label = "sheet-speak-ink")
    ReedanceBottomSheet(onDismissRequest = dismiss) {
        key(word) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                WordLearningContent(word)
                if(word.s("lemma").isNotBlank()) PressOutlinedButton({ speakWord(model, lesson, word) },
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = container, contentColor = ink),
                    border = BorderStroke(1.dp, if(playing) colors.primary else colors.outline)) {
                    AppIcon(if(playing) UiIcons.VolumeFilled else UiIcons.Volume, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("شنیدن تلفظ", "Hear it"))
                }
                // The lesson's 504 words can be marked for the Leitner box from their card too.
                if(core) PressOutlinedButton({ model.toggleEssentialLeitner(lesson.songId, id) },
                    Modifier.semantics { selected = saved }) {
                    AnimatedBookmarkIcon(saved, null, tint = colors.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if(saved) tr("در لایتنر است (برداشتن)", "In Leitner (remove)") else tr("افزودن به لایتنر", "Add to Leitner"))
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * A sentence as tappable words (tokens carry their Persian gloss): a tap opens the word's meaning. The lesson's
 * core words are bold and in the theme's blue, like song key words.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun TokenLine(line: JsonObject, lesson: EssentialLesson, style: TextStyle, onToken: (JsonObject) -> Unit) {
    val tokens = line.a("tokens")
    if(tokens.isEmpty()) { Foreign(line.s("text")); return }
    val base = style.target().copy(fontWeight = FontWeight.Normal)
    val key = base.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
    val label = tr("معنی واژه", "Word meaning")
    val keyLabel = tr("واژهٔ درس", "Lesson word")
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            tokens.forEach { token ->
                val core = lesson.isCore(token)
                val mark = if(core) Modifier.semantics { stateDescription = keyLabel } else Modifier
                Text(token.s("surface"), Modifier.clip(TokenShape).clickable(onClickLabel = label) { onToken(token) }.then(mark)
                    .padding(horizontal = 2.dp, vertical = 3.dp), style = if(core) key else base)
            }
        }
    }
}

private val TokenShape = RoundedCornerShape(6.dp)

@Composable private fun EssentialSentences(model: AppModel, lesson: EssentialLesson) {
    val fa = LearningLanguage.persian
    val extras = remember(lesson) { lesson.source.a("idioms") + lesson.source.a("sentences") }
    var opened by remember { mutableStateOf<JsonObject?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp,
        bottom = 24.dp + LocalOverlayBottomInset.current), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "hint") {
            PersianText(tr("روی هر واژه بزن تا معنی‌اش را ببینی؛ ترجمهٔ جمله با زدن روی بخش تار نمایان می‌شود.",
                "Tap a word to see its meaning; tap the blurred part to reveal the translation."),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(lesson.sentences, key = { "line:" + it.s("id") }) { line ->
            LearningSection(tr("جملهٔ ${digits(line.s("id").substringAfterLast('-'), true)}", "Sentence ${line.s("id").substringAfterLast('-')}")) {
                TokenLine(line, lesson, MaterialTheme.typography.titleMedium) { token -> opened = lesson.tokenCard(token, line) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                BlurredMeaning(line.tr("translation", fa), MaterialTheme.typography.bodyMedium)
            }
        }
        if(extras.isNotEmpty()) item(key = "extras") {
            Text(tr("اصطلاح‌ها و الگوهای کاربردی", "Idioms and useful patterns"), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 12.dp))
        }
        items(extras, key = { "extra:" + it.s("id") }) { phrase ->
            Panel { PhraseLearningContent(phrase) }
        }
    }
    opened?.let { word -> EssentialWordSheet(model, lesson, word) { opened = null } }
}

@Composable private fun EssentialStory(model: AppModel, lesson: EssentialLesson) {
    // Translations start hidden: read the story first, then check.
    var translations by rememberSaveable { mutableStateOf(false) }
    var opened by remember { mutableStateOf<JsonObject?>(null) }
    val colors = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp,
        bottom = 24.dp + LocalOverlayBottomInset.current), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "title") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Foreign(lesson.storyTitle, large = true)
                PersianText(tr("واژه‌های درس پررنگ و آبی‌اند؛ روی هر واژه بزن تا معنی‌اش را ببینی.",
                    "Lesson words are bold and blue; tap any word to see its meaning."),
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                PressTextButton({ translations = !translations }) {
                    AppIcon(if(translations) UiIcons.EyeClosed else UiIcons.Eye, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if(translations) tr("پنهان کردن ترجمه", "Hide translation") else tr("نمایش ترجمه", "Show translation"))
                }
            }
        }
        lesson.storyPages.forEachIndexed { index, lines ->
            item(key = "page:$index") {
                Panel {
                    Text(tr("بخش ${digits("${index + 1}", true)}", "Part ${index + 1}"), style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant)
                    lines.forEach { line ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            TokenLine(line, lesson, MaterialTheme.typography.bodyLarge) { token -> opened = lesson.tokenCard(token, line) }
                            if(translations && line.s("translationFa").isNotBlank()) PersianText(line.s("translationFa"),
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    opened?.let { word -> EssentialWordSheet(model, lesson, word) { opened = null } }
}

/** Under the practice result: the lesson is complete (green), or how many right answers completing it takes. */
@Composable private fun LessonStatusNote(best: Pair<Int, Int>) {
    val done = essentialLessonStatus(best) == LessonStatus.DONE
    val need = lessonPassCount(best.second)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if(done) AppIcon(UiIcons.CheckFilled, null, Modifier.size(18.dp), tint = LessonDoneColor)
        PersianText(if(done) tr("این درس تکمیل شد.", "This lesson is complete.")
            else tr("برای تکمیل درس دست‌کم ${digits("$need", true)} از ${digits("${best.second}", true)} پاسخ درست لازم است.",
                "Completing the lesson takes at least $need of ${best.second} right answers."),
            style = MaterialTheme.typography.labelLarge, color = if(done) LessonDoneColor else LessonPartialColor)
    }
}

/** The Leitner mark on a word card: the same round bookmark button as song learning cards. */
@Composable private fun LeitnerMark(saved: Boolean, toggle: () -> Unit) = ItemBookmarkButton(saved, toggle)

/** "Add all 12 words to Leitner" (or how many are already in the box). */
@Composable private fun LessonLeitnerAction(model: AppModel, lesson: EssentialLesson, leitner: Set<String>) {
    val ids = lesson.words.map { it.s("lexemeId") }.filter(String::isNotBlank)
    val inBox = ids.count { essentialWordKey(lesson.songId, it) in leitner }
    val fa = LocalFa.current
    if(inBox < ids.size) PressTextButton({ model.addEssentialLessonToLeitner(lesson.songId, ids) }) {
        AppIcon(UiIcons.Bookmark, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(if(inBox == 0) tr("افزودن هر ${digits("${ids.size}", true)} واژه به لایتنر", "Add all ${ids.size} words to Leitner")
            else tr("افزودن بقیهٔ واژه‌ها به لایتنر (${digits("$inBox", fa)} از ${digits("${ids.size}", fa)} در جعبه)",
                "Add the rest to Leitner ($inBox of ${ids.size} in the box)"))
    } else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
        AppIcon(UiIcons.BookmarkFilled, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(6.dp))
        Text(tr("همهٔ واژه‌های این درس در لایتنر هستند.", "All of this lesson’s words are in Leitner."),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/** Pronunciation on a 504/1100 card in the Leitner deck: a soft grey circle on the white card, blue while it plays. */
@Composable internal fun EssentialReviewAudio(model: AppModel, lesson: JsonObject, word: JsonObject) {
    val speaking by model.speaking.collectAsStateWithLifecycle()
    val key = speakKey(word)
    val playing = speaking == key
    val reduced = LocalReducedMotion.current
    val idle = leitnerChip()
    val container by animateColorAsState(if(playing) ReviewBlue else idle,
        if(reduced) snap() else tween(180), label = "review-speak-container")
    val ink by animateColorAsState(if(playing) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        if(reduced) snap() else tween(180), label = "review-speak-ink")
    Surface(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button) {
        model.speak(word.s("lemma"), lesson.s("locale", "en-US"), key)
    }, shape = CircleShape, color = container, contentColor = ink) {
        Box(contentAlignment = Alignment.Center) {
            AppIcon(if(playing) UiIcons.VolumeFilled else UiIcons.Volume, tr("تلفظ", "Pronounce"), Modifier.size(18.dp))
        }
    }
}
