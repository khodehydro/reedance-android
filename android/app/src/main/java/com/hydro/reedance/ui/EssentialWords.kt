package com.hydro.reedance.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

private enum class LessonPart { WORDS, SENTENCES, STORY, PRACTICE, SPELLING }

@Composable internal fun EssentialWordsScreen(model: AppModel) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scoresStore = remember(context) { EssentialScores(context) }
    var scores by remember { mutableStateOf<Map<String, Pair<Int, Int>>>(emptyMap()) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val book by produceState<EssentialWordsBook?>(null, attempt) {
        failed = false
        value = try {
            scores = withContext(Dispatchers.IO) { scoresStore.load() }
            model.essentialWords()
        } catch(cancelled: CancellationException) { throw cancelled }
        catch(_: Exception) { failed = true; null }
    }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var part by rememberSaveable { mutableStateOf(LessonPart.WORDS) }
    val loaded = book
    val open = openId?.let { id -> loaded?.lesson(id) }
    BackHandler(open != null) { openId = null }
    when {
        settings.targetLanguage != EssentialWordsLanguage -> Column(Modifier.fillMaxSize().padding(24.dp)) {
            Heading(tr("۵۰۴ واژهٔ ضروری", "504 Essential Words"),
                tr("این بخش برای انگلیسی است. زبان آموزشی را از بالای صفحهٔ خانه روی انگلیسی بگذار.",
                    "This section is for English. Switch the learning language to English from the top of Home."))
        }
        failed -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Heading(tr("۵۰۴ واژهٔ ضروری", "504 Essential Words"), tr("بارگیری درس‌ها ممکن نبود.", "Could not load the lessons."))
            Action(tr("تلاش دوباره", "Try again")) { attempt++ }
        }
        loaded == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        open == null -> EssentialLessonList(loaded, scores) { lesson -> part = LessonPart.WORDS; openId = lesson.songId }
        else -> key(open.songId) {
            EssentialLessonScreen(model, open, part, { part = it }, scores[open.songId],
                next = loaded.lessons.firstOrNull { it.number == open.number + 1 },
                onScore = { correct, total -> scores = scoresStore.save(open.songId, correct, total) },
                openLesson = { lesson -> part = LessonPart.WORDS; openId = lesson.songId },
                close = { openId = null })
        }
    }
}

@Composable private fun EssentialLessonList(book: EssentialWordsBook, scores: Map<String, Pair<Int, Int>>, open: (EssentialLesson) -> Unit) {
    val fa = LocalFa.current
    val done = book.lessons.count { scores[it.songId] != null }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp,
        bottom = 24.dp + LocalOverlayBottomInset.current), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "heading") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Heading(tr("۵۰۴ واژهٔ ضروری", "504 Essential Words"),
                    tr("${digits("${book.lessons.size}", true)} درس، هر درس ۱۲ واژه با معنی، جمله، داستان، تمرین و املا.",
                        "${book.lessons.size} lessons of 12 words, each with meanings, sentences, a story, practice and spelling."))
                LinearProgressIndicator(progress = { if(book.lessons.isEmpty()) 0f else done / book.lessons.size.toFloat() },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(InsetControlShape), color = EssentialWordsColor)
                Text(tr("${digits("$done", true)} از ${digits("${book.lessons.size}", true)} درس تمرین شده",
                    "$done of ${book.lessons.size} lessons practised"),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        book.levels.forEach { (level, lessons) ->
            item(key = "level:$level") {
                Text(levelTitle(level), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
            }
            items(lessons, key = { it.songId }) { lesson -> EssentialLessonRow(lesson, scores[lesson.songId], fa) { open(lesson) } }
        }
        item(key = "notice") {
            val notice = if(fa) book.noticeFa else book.noticeEn
            if(notice.isNotBlank()) PersianText(notice, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun levelTitle(level: String): String = when(level) {
    "B1" -> tr("سطح B1 · متوسط", "Level B1 · Intermediate")
    "B2" -> tr("سطح B2 · بالاتر از متوسط", "Level B2 · Upper intermediate")
    "C1" -> tr("سطح C1 · پیشرفته", "Level C1 · Advanced")
    else -> level
}

@Composable private fun EssentialLessonRow(lesson: EssentialLesson, score: Pair<Int, Int>?, fa: Boolean, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().clip(GroupedCardShape).clickable(role = Role.Button, onClick = open),
        shape = GroupedCardShape, color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .4f))) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = NestedTileShape, color = EssentialWordsColor, contentColor = Color.White) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    Text(digits("%02d".format(lesson.number), fa), style = MaterialTheme.typography.titleMedium)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(tr("درس ${digits("${lesson.number}", true)}", "Lesson ${lesson.number}") + " · " + lesson.storyTitle,
                    style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(lesson.words.joinToString(" · ") { it.s("lemma") }, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 2)
            }
            if(score != null) {
                val perfect = score.first == score.second
                Surface(shape = InsetControlShape, color = if(perfect) EssentialWordsColor else colors.surfaceContainerHigh,
                    contentColor = if(perfect) Color.White else colors.onSurface) {
                    Text(digits("${score.first}/${score.second}", fa), Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable private fun EssentialLessonScreen(model: AppModel, lesson: EssentialLesson, part: LessonPart, setPart: (LessonPart) -> Unit,
    score: Pair<Int, Int>?, next: EssentialLesson?, onScore: (Int, Int) -> Unit, openLesson: (EssentialLesson) -> Unit, close: () -> Unit) {
    val parts = LessonPart.entries
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(tr("درس ${digits("${lesson.number}", true)}", "Lesson ${lesson.number}") + " · " + lesson.level,
                        style = MaterialTheme.typography.titleLarge)
                    Text(lesson.storyTitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                PressTextButton(close) { Text(tr("همهٔ درس‌ها", "All lessons")) }
            }
            SegmentedControl(parts.map { SegmentOption(partLabel(it)) }, parts.indexOf(part), { setPart(parts[it]) })
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when(part) {
                LessonPart.WORDS -> EssentialWordList(model, lesson)
                LessonPart.SENTENCES -> EssentialSentences(model, lesson)
                LessonPart.STORY -> EssentialStory(lesson)
                LessonPart.PRACTICE -> {
                    var round by remember { mutableIntStateOf(0) }
                    var lastScore by remember { mutableStateOf<Pair<Int, Int>?>(null) }
                    key(round) {
                        LessonPracticeSession(model, lesson.questions, PracticeProgressStore.songKey(lesson.songId, EssentialWordsLanguage),
                            onFinished = { correct, total -> lastScore = correct to total; onScore(correct, total) }) {
                            val best = score ?: lastScore
                            if(best != null) Text(tr("بهترین نتیجهٔ این درس: ${digits("${best.first}/${best.second}", true)}",
                                "Best result for this lesson: ${best.first}/${best.second}"), style = MaterialTheme.typography.labelLarge)
                            Action(tr("املای واژه‌های این درس", "Spell this lesson’s words")) { setPart(LessonPart.SPELLING) }
                            PressOutlinedButton({ round++ }) { Text(tr("تمرین دوباره", "Practise again")) }
                            if(next != null) PressOutlinedButton({ openLesson(next) }) {
                                Text(tr("درس بعد (${digits("${next.number}", true)})", "Next lesson (${next.number})"))
                            }
                        }
                    }
                }
                LessonPart.SPELLING -> {
                    val words = remember(lesson) { lesson.spellingWords() }
                    WordSetSpelling(words, EssentialWordsLanguage)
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
    val fa = LearningLanguage.persian
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp,
        bottom = 24.dp + LocalOverlayBottomInset.current), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(lesson.words, key = { it.s("lexemeId").ifBlank { it.s("lemma") } }) { word ->
            val colors = MaterialTheme.colorScheme
            Surface(Modifier.fillMaxWidth().clip(GroupedCardShape).clickable(role = Role.Button) { opened = word },
                shape = GroupedCardShape, color = colors.surfaceContainerLow,
                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .4f))) {
                Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f, fill = false)) { Foreign(word.s("lemma")) }
                            word.tr("part", fa).takeIf { it.isNotBlank() }?.let { PartOfSpeechBadge(it) }
                        }
                        PersianText(word.tr("translation", fa), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                        listOf(word.s("faReading"), word.s("ipa")).filter { it.isNotBlank() }.joinToString("  ·  ").takeIf { it.isNotBlank() }?.let {
                            PersianText(it, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        }
                    }
                    PressIconButton({ model.speak(word.s("lemma"), lesson.source.s("locale", "en-US")) }) {
                        AppIcon(UiIcons.Volume, tr("تلفظ", "Pronounce"), Modifier.size(20.dp))
                    }
                }
            }
        }
    }
    opened?.let { word ->
        ReedanceBottomSheet(onDismissRequest = { opened = null }) {
            key(word) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    WordLearningContent(word)
                    PressOutlinedButton({ model.speak(word.s("lemma"), lesson.source.s("locale", "en-US")) }) {
                        AppIcon(UiIcons.Volume, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("شنیدن تلفظ", "Hear it"))
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable private fun EssentialSentences(model: AppModel, lesson: EssentialLesson) {
    val fa = LearningLanguage.persian
    val extras = remember(lesson) { lesson.source.a("idioms") + lesson.source.a("sentences") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp,
        bottom = 24.dp + LocalOverlayBottomInset.current), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(lesson.sentences, key = { "line:" + it.s("id") }) { line ->
            LearningSection(tr("جملهٔ ${digits(line.s("id").substringAfterLast('-'), true)}", "Sentence ${line.s("id").substringAfterLast('-')}")) {
                Row(verticalAlignment = Alignment.Top) {
                    Box(Modifier.weight(1f)) { Foreign(line.s("text")) }
                    PressIconButton({ model.speak(line.s("text"), lesson.source.s("locale", "en-US")) }, Modifier.size(40.dp)) {
                        AppIcon(UiIcons.Volume, tr("شنیدن", "Listen"), Modifier.size(18.dp))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                PersianText(line.tr("translation", fa), style = MaterialTheme.typography.bodyMedium)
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
}

@Composable private fun EssentialStory(lesson: EssentialLesson) {
    var translations by rememberSaveable { mutableStateOf(true) }
    val colors = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp,
        bottom = 24.dp + LocalOverlayBottomInset.current), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "title") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Foreign(lesson.storyTitle, large = true)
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
                            Foreign(line.s("text"))
                            if(translations && line.s("translationFa").isNotBlank()) PersianText(line.s("translationFa"),
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
