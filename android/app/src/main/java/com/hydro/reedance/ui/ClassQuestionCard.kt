package com.hydro.reedance.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hydro.reedance.domain.*
import kotlin.random.Random

/*
 * The song class question card (SONG_CLASS_FA.md §5.4, §6.1.4): rises over the board and accepts one answer from the
 * first word of the prompt; then it is locked and shows the result (✓ / ✗, the right answer, explainFa). No timer.
 * Every type also works by tapping in order with TalkBack (match: tap left then right; order: tap chunks in order).
 */

private val QuestionShape = RoundedCornerShape(20.dp)
private val OptionShape = RoundedCornerShape(14.dp)

/** Distinct pair colours for the match lines (flat, from the board palette). */
private fun pairColor(index: Int, colors: BoardColors): Color =
    listOf(colors.accent, colors.good, Color(0xFFE8710A), Color(0xFF9334E6), Color(0xFF12A4AF))[index % 5]

/**
 * The teacher voices tab (SONG_VOICES_FA.md §6.4, §10.6) uses the same card inside its scrolling list: [scrollable]
 * false, its own [headline] after an answer (a short praise, «بیشتر دقت کن» or «اشکالی نداره»), no right-answer line
 * when the answer was right, and a [footer] row («دوباره گوش بده», «سؤال بعدی» / «پایان باکس»).
 */
@Composable internal fun ClassQuestionCard(question: ClassQuestion, env: BoardEnv, waitingTap: Boolean, submit: (ClassAnswer) -> Unit,
    listenAgain: (String) -> Unit, proceed: () -> Unit, modifier: Modifier = Modifier, scrollable: Boolean = true,
    headline: ((ClassGrade) -> String)? = null, rightAnswerWhenCorrect: Boolean = true, footer: (@Composable ColumnScope.() -> Unit)? = null) {
    val colors = env.colors
    val check = question.step.check
    val locked = question.answer != null || question.resultOnly
    Column(modifier.fillMaxWidth().clip(QuestionShape).background(MaterialTheme.colorScheme.surface)
        .border(1.dp, colors.line, QuestionShape).then(if(scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PersianText(check.questionFa, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface))
        val grade = question.grade
        if(grade == null) {
            QuestionInput(question, env, locked, submit, listenAgain)
        } else {
            ClassResult(check, question.answer, grade, env, headline?.invoke(grade), rightAnswerWhenCorrect)
            if(question.resultOnly && waitingTap) {
                PressButton(proceed, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("ادامه") }
            }
            footer?.invoke(this)
        }
    }
}

@Composable private fun targetStyle(env: BoardEnv, size: Int = 20): TextStyle =
    TextStyle(fontFamily = env.targetFamily, fontSize = size.sp, color = MaterialTheme.colorScheme.onSurface,
        textDirection = TextDirection.Ltr, textAlign = TextAlign.Left)

@Composable private fun Ltr(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

/** Persian check text: the app font, right to left. */
@Composable private fun persianStyle(size: Int = 18): TextStyle =
    MaterialTheme.typography.bodyLarge.copy(fontSize = size.sp, color = MaterialTheme.colorScheme.onSurface,
        textDirection = TextDirection.Rtl, textAlign = TextAlign.Right)

/** Style for a check text in whichever language it is written: direction by the app-wide line rule (BidiText.lineRtl). */
@Composable private fun autoStyle(text: String, env: BoardEnv, size: Int = 20): TextStyle =
    if(BidiText.lineRtl(text) == true) persianStyle(size - 2) else targetStyle(env, size)

/**
 * A check text (truefalse statement, blank sentence, answers) laid out by its letters (BidiText.lineRtl): any Persian makes it right
 * to left, also when it starts with an English phrase, in the app font, with English phrases anchored (BidiText.anchorLatin); the song's language is left to right.
 */
@Composable private fun AutoText(text: String, env: BoardEnv, size: Int, modifier: Modifier = Modifier) {
    if(BidiText.lineRtl(text) == true) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Text(text.split('\n').joinToString("\n") { BidiText.anchorLatin(it) }, modifier.fillMaxWidth(), style = persianStyle(size - 2))
        }
    } else Ltr { Text(text, modifier.fillMaxWidth(), style = targetStyle(env, size)) }
}

@Composable private fun DontKnowButton(locked: Boolean, submit: (ClassAnswer) -> Unit, modifier: Modifier = Modifier) {
    PressOutlinedButton({ submit(ClassAnswer.DontKnow) }, modifier.heightIn(min = 48.dp), enabled = !locked) { Text(CLASS_DONT_KNOW_FA) }
}

@Composable private fun OptionButton(text: String, style: TextStyle, locked: Boolean, onClick: () -> Unit) {
    PressOutlinedButton(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !locked, shape = OptionShape) {
        Text(text, Modifier.fillMaxWidth(), style = style.copy(textAlign = if(style.textDirection == TextDirection.Rtl) TextAlign.Right else TextAlign.Left))
    }
}

@Composable private fun QuestionInput(question: ClassQuestion, env: BoardEnv, locked: Boolean, submit: (ClassAnswer) -> Unit, listenAgain: (String) -> Unit) {
    when(val check = question.step.check) {
        is ClassCheck.Choice -> {
            check.options.forEach { option -> OptionButton(option.text, optionStyle(option.text, env), locked) { submit(ClassAnswer.Option(option.id)) } }
            DontKnowButton(locked, submit, Modifier.fillMaxWidth())
        }
        is ClassCheck.Listen -> {
            PressButton({ listenAgain(check.listen) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                AppIcon(UiIcons.VolumeFilled, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("دوباره بشنو")
            }
            check.options.forEach { option -> OptionButton(option.text, optionStyle(option.text, env), locked) { submit(ClassAnswer.Option(option.id)) } }
            DontKnowButton(locked, submit, Modifier.fillMaxWidth())
        }
        is ClassCheck.TrueFalse -> {
            AutoText(check.statement, env, 22)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PressButton({ submit(ClassAnswer.TrueFalse(true)) }, Modifier.weight(1f).heightIn(min = 52.dp), enabled = !locked) { Text(CLASS_TRUE_FA) }
                PressButton({ submit(ClassAnswer.TrueFalse(false)) }, Modifier.weight(1f).heightIn(min = 52.dp), enabled = !locked) { Text(CLASS_FALSE_FA) }
            }
            DontKnowButton(locked, submit, Modifier.fillMaxWidth())
        }
        is ClassCheck.Blank -> {
            AutoText(check.text, env, 22, Modifier.semantics { contentDescription = check.text.replace(CLASS_BLANK, "جای خالی") })
            val options = check.options
            if(options != null) {
                options.forEach { option -> OptionButton(option, optionStyle(option, env), locked) { submit(ClassAnswer.Text(option)) } }
                DontKnowButton(locked, submit, Modifier.fillMaxWidth())
            } else {
                var typed by rememberSaveable(question.step.id) { mutableStateOf("") }
                PracticeTypingField(typed, !locked) { typed = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PressButton({ submit(ClassAnswer.Text(typed)) }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !locked && typed.isNotBlank()) { Text("ثبت") }
                    DontKnowButton(locked, submit, Modifier.weight(1f))
                }
            }
        }
        is ClassCheck.Match -> MatchInput(question.step.id, check, env, locked, submit)
        is ClassCheck.Order -> OrderInput(question.step.id, check, question.order, env, locked, submit)
    }
}

@Composable private fun optionStyle(text: String, env: BoardEnv): TextStyle =
    autoStyle(text, env)

/** `match`: two columns; tap a song-language item, then its Persian meaning — a line joins them. Tap a joined item to undo. */
@Composable private fun MatchInput(stepId: String, check: ClassCheck.Match, env: BoardEnv, locked: Boolean, submit: (ClassAnswer) -> Unit) {
    val colors = env.colors
    val rightOrder = remember(stepId) { classMatchRightOrder(check.pairs, Random(stepId.hashCode())) }
    val chosen = remember(stepId) { mutableStateMapOf<String, String>() } // left pair id → right pair id
    var selected by remember(stepId) { mutableStateOf<String?>(null) }
    val bounds = remember(stepId) { mutableStateMapOf<String, Rect>() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val pairIndex = check.pairs.withIndex().associate { it.value.id to it.index }
    Ltr {
        Row(Modifier.fillMaxWidth().onGloballyPositioned { origin = it.boundsInRoot().topLeft }.drawBehind {
            chosen.forEach { (left, right) ->
                val a = bounds["l:$left"] ?: return@forEach
                val b = bounds["r:$right"] ?: return@forEach
                drawLine(pairColor(pairIndex[left] ?: 0, colors), Offset(a.right - origin.x, a.center.y - origin.y),
                    Offset(b.left - origin.x, b.center.y - origin.y), strokeWidth = 3.dp.toPx())
            }
        }, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                check.pairs.forEach { pair ->
                    val joined = chosen[pair.id]
                    val color = if(joined != null) pairColor(pairIndex.getValue(pair.id), colors) else null
                    val state = joined?.let { id -> "وصل به " + check.pairs.first { it.id == id }.right } ?: "وصل نشده"
                    MatchItem(pair.left, autoStyle(pair.left, env, 19), selected == pair.id, color, locked, state,
                        Modifier.onGloballyPositioned { bounds["l:${pair.id}"] = it.boundsInRoot() }) {
                        if(joined != null) chosen.remove(pair.id)
                        selected = if(selected == pair.id) null else pair.id
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rightOrder.forEach { id ->
                    val pair = check.pairs.first { it.id == id }
                    val owner = chosen.entries.firstOrNull { it.value == id }?.key
                    val color = owner?.let { pairColor(pairIndex.getValue(it), colors) }
                    val state = owner?.let { o -> "وصل به " + check.pairs.first { it.id == o }.left } ?: "وصل نشده"
                    MatchItem(pair.right, MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Rtl,
                        textAlign = TextAlign.Right, color = MaterialTheme.colorScheme.onSurface), false, color, locked, state,
                        Modifier.onGloballyPositioned { bounds["r:$id"] = it.boundsInRoot() }) {
                        val left = selected
                        if(owner != null) chosen.remove(owner)
                        if(left != null) { chosen[left] = id; selected = null }
                    }
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PressButton({ submit(ClassAnswer.Pairs(chosen.toMap())) }, Modifier.weight(1f).heightIn(min = 48.dp),
            enabled = !locked && chosen.size == check.pairs.size) { Text("ثبت") }
        DontKnowButton(locked, submit, Modifier.weight(1f))
    }
}

@Composable private fun MatchItem(text: String, style: TextStyle, selected: Boolean, color: Color?, locked: Boolean, state: String,
    modifier: Modifier, onClick: () -> Unit) {
    val outline = MaterialTheme.colorScheme.outlineVariant
    Box(modifier.fillMaxWidth().heightIn(min = 48.dp).clip(OptionShape)
        .background(if(selected) MaterialTheme.colorScheme.primary.copy(alpha = .12f) else Color.Transparent)
        .border(if(color != null || selected) 2.dp else 1.dp, color ?: if(selected) MaterialTheme.colorScheme.primary else outline, OptionShape)
        .clickable(enabled = !locked, role = Role.Button, onClick = onClick)
        .semantics { this.selected = selected; stateDescription = state }
        .padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
        Text(text, Modifier.fillMaxWidth(), style = style)
    }
}

/** `order`: tap the chunks in order to fill the answer line; tap a placed chunk to send it back. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun OrderInput(stepId: String, check: ClassCheck.Order, shuffled: List<String>, env: BoardEnv, locked: Boolean, submit: (ClassAnswer) -> Unit) {
    val placed = remember(stepId) { mutableStateListOf<String>() }
    val text = check.chunks.associate { it.id to it.text }
    val outline = MaterialTheme.colorScheme.outlineVariant
    // The answer line runs in the sentence's own direction (dir="auto" on the chunks in their right order).
    val rtl = BidiText.lineRtl(check.chunks.joinToString(" ") { it.text }) == true
    CompositionLocalProvider(LocalLayoutDirection provides if(rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(OptionShape).border(1.dp, outline, OptionShape)
                .semantics { contentDescription = "خط جواب: " + placed.joinToString(" ") { text.getValue(it) } }.padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                placed.forEach { id -> Chunk(text.getValue(id), autoStyle(text.getValue(id), env, 19), true, locked) { placed.remove(id) } }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                shuffled.filter { it !in placed }.forEach { id -> Chunk(text.getValue(id), autoStyle(text.getValue(id), env, 19), false, locked) { placed.add(id) } }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PressButton({ submit(ClassAnswer.Sequence(placed.toList())) }, Modifier.weight(1f).heightIn(min = 48.dp),
            enabled = !locked && placed.size == check.chunks.size) { Text("ثبت") }
        DontKnowButton(locked, submit, Modifier.weight(1f))
    }
}

@Composable private fun Chunk(text: String, style: TextStyle, placed: Boolean, locked: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.heightIn(min = 48.dp).clip(OptionShape)
        .background(if(placed) scheme.primary.copy(alpha = .12f) else scheme.surfaceContainerHigh)
        .clickable(enabled = !locked, role = Role.Button, onClick = onClick)
        .semantics { stateDescription = if(placed) "در خط جواب" else "بیرون از خط جواب" }
        .padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(text, style = style)
    }
}

/** The result card (§5.4, §6.3): a small shake for ✗ and a green tick for ✓, 400 ms; no confetti. */
@Composable private fun ClassResult(check: ClassCheck, answer: ClassAnswer?, grade: ClassGrade, env: BoardEnv, headline: String? = null,
    rightAnswerWhenCorrect: Boolean = true) {
    val colors = env.colors
    val motion = remember { Animatable(0f) }
    LaunchedEffect(grade) {
        if(env.reduced) { motion.snapTo(0f); motion.animateTo(1f, tween(ClassMotion.REDUCED_FADE_MS)) }
        else if(grade.correct) { motion.snapTo(0f); motion.animateTo(1f, tween(ClassMotion.RESULT_MS)) }
        else motion.animateTo(0f, keyframes {
            durationMillis = ClassMotion.RESULT_MS
            -10f at 50; 10f at 120; -8f at 190; 6f at 260; -3f at 330
        })
    }
    val status = headline ?: when {
        grade.correct -> "درسته"
        grade.dontKnow -> CLASS_DONT_KNOW_FA
        else -> "غلطه"
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "نتیجه: $status" }.graphicsLayer {
            when {
                env.reduced -> alpha = motion.value
                grade.correct -> { val s = .6f + .4f * motion.value; scaleX = s; scaleY = s }
                else -> translationX = motion.value.dp.toPx()
            }
        }) {
        Text(if(grade.correct) "✓" else "✗", Modifier.size(40.dp).clip(CircleShape)
            .background((if(grade.correct) colors.good else colors.bad).copy(alpha = .16f)).padding(top = 2.dp),
            style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, color = if(grade.correct) colors.good else colors.bad)
        Text(status, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = if(grade.correct) colors.good else colors.bad)
    }
    if(!grade.correct && answer != null && answer != ClassAnswer.DontKnow) {
        AnswerLine("✗ جواب تو", classGivenAnswerText(check, answer), colors.bad, env)
    }
    if(!grade.correct || rightAnswerWhenCorrect) AnswerLine("✓ جواب درست", classCorrectAnswerText(check), colors.good, env)
    PersianText(check.explainFa, style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
}

@Composable private fun AnswerLine(label: String, value: String, color: Color, env: BoardEnv) {
    Column(Modifier.fillMaxWidth().clip(OptionShape).border(BorderStroke(1.dp, color.copy(alpha = .5f)), OptionShape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = color)
        AutoText(value, env, 20)
    }
}
