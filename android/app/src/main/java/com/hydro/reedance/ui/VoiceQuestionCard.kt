package com.hydro.reedance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
import com.hydro.reedance.domain.BidiText
import com.hydro.reedance.domain.VOICE_BLANK
import com.hydro.reedance.domain.VoiceAnswer
import com.hydro.reedance.domain.VoiceCheckType
import com.hydro.reedance.domain.VoiceGrade
import com.hydro.reedance.domain.voiceCorrectAnswerText
import com.hydro.reedance.domain.voiceFillBlank
import com.hydro.reedance.domain.voiceMatchRightOrder
import kotlin.random.Random

/**
 * A teacher voices question (SONG_VOICES_FA.md §6.4) in the iOS look of the app: a small grey counter, the question in
 * semibold, the answers as an inset grouped list with hairline separators (or capsule chips for `order` and `match`),
 * «نمی‌دونم» as a plain tinted button, and after the answer a result row (✓ / ✕), the right answer and the
 * explanation. Everything is set in Estedad (the app font); labels follow the app language, and each content text takes
 * its own direction like `dir="auto"` (English left to right, Persian right to left).
 */
@Immutable internal data class VoiceTints(val tint: Color, val good: Color, val bad: Color, val group: Color, val raised: Color,
    val separator: Color, val secondary: Color)

@Composable internal fun voiceTints(): VoiceTints {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    // iOS system green/red; the app's own blue as the tint.
    return VoiceTints(tint = colors.primary, good = if(dark) Color(0xFF30D158) else Color(0xFF248A3D),
        bad = if(dark) Color(0xFFFF453A) else Color(0xFFD70015), group = colors.surfaceContainerLow, raised = colors.surfaceContainerHigh,
        separator = colors.outlineVariant.copy(alpha = .55f), secondary = colors.onSurfaceVariant)
}

internal val VoiceGroupShape = RoundedCornerShape(12.dp)
private val VoiceButtonShape = RoundedCornerShape(12.dp)

/** Content text laid out and aligned by its own letters (BidiText.lineRtl: any Persian -> RTL), in the app font. */
@Composable internal fun VoiceAutoText(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = Color.Unspecified) {
    val rtl = BidiText.lineRtl(text) == true
    CompositionLocalProvider(LocalLayoutDirection provides if(rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Text(if(rtl) text.split('\n').joinToString("\n") { BidiText.anchorLatin(it) } else text, modifier, color = color,
            style = style.copy(textDirection = if(rtl) TextDirection.Rtl else TextDirection.Ltr, textAlign = TextAlign.Start))
    }
}

/* ---------------------------------------------------------------- iOS buttons */

@Composable internal fun VoiceFilledButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null) {
    PressButton(onClick, modifier.heightIn(min = 50.dp), enabled = enabled, shape = VoiceButtonShape) {
        leading?.let { it(); Spacer(Modifier.width(6.dp)) }
        Text(text, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
    }
}

@Composable internal fun VoiceTintedButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null) {
    val tint = MaterialTheme.colorScheme.primary
    PressButton(onClick, modifier.heightIn(min = 50.dp), enabled = enabled, shape = VoiceButtonShape,
        colors = ButtonDefaults.buttonColors(containerColor = tint.copy(alpha = .12f), contentColor = tint,
            disabledContainerColor = tint.copy(alpha = .06f), disabledContentColor = tint.copy(alpha = .4f))) {
        leading?.let { it(); Spacer(Modifier.width(6.dp)) }
        Text(text, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), textAlign = TextAlign.Center)
    }
}

@Composable private fun VoicePlainButton(text: String, onClick: () -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    PressTextButton(onClick, modifier.heightIn(min = 44.dp), enabled = enabled) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = if(enabled) MaterialTheme.colorScheme.primary else voiceTints().secondary)
    }
}

/* ---------------------------------------------------------------- grouped list */

private enum class RowMark { None, Picked, Right, Wrong }

@Composable private fun GroupedList(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(VoiceGroupShape).background(voiceTints().group), content = content)
}

@Composable private fun GroupedRow(text: String, mark: RowMark, enabled: Boolean, last: Boolean, state: String, onClick: () -> Unit) {
    val tints = voiceTints()
    val ink = when(mark) {
        RowMark.Right -> tints.good
        RowMark.Wrong -> tints.bad
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp)
            .background(if(mark == RowMark.Picked) tints.tint.copy(alpha = .10f) else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { if(state.isNotEmpty()) stateDescription = state }
            .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            VoiceAutoText(text, Modifier.weight(1f), MaterialTheme.typography.bodyLarge, ink)
            when(mark) {
                RowMark.Right -> AppIcon(UiIcons.Check, null, Modifier.size(18.dp), tint = tints.good)
                RowMark.Wrong -> Text("✕", style = MaterialTheme.typography.titleMedium, color = tints.bad)
                RowMark.Picked -> AppIcon(UiIcons.Check, null, Modifier.size(18.dp), tint = tints.tint)
                RowMark.None -> {}
            }
        }
        if(!last) HorizontalDivider(Modifier.padding(start = 16.dp), thickness = .5.dp, color = tints.separator)
    }
}

/* ---------------------------------------------------------------- the card */

/**
 * [order] is the shuffled chunk order of an `order` question (kept by the tab so it does not reshuffle). [footer] is the
 * row under the result («دوباره گوش بده», «سؤال بعدی» / «پایان باکس»).
 */
@Composable internal fun VoiceQuestionCard(id: String, check: VoiceCheckType, order: List<String>, counter: String, answer: VoiceAnswer?,
    grade: VoiceGrade?, headline: String?, submit: (VoiceAnswer) -> Unit, listenLine: (String) -> Unit, footer: @Composable () -> Unit) {
    val tints = voiceTints()
    val locked = grade != null
    val dontKnow = tr("نمی‌دونم", "I don't know")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(counter, style = MaterialTheme.typography.labelLarge, color = tints.secondary)
        if(check.questionFa.isNotBlank()) VoiceAutoText(check.questionFa, Modifier.fillMaxWidth(),
            MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        when(check) {
            is VoiceCheckType.Choice -> OptionList(check.options.map { it.id to it.text }, check.correctId, answer, locked, submit)
            is VoiceCheckType.Listen -> {
                VoiceTintedButton(tr("گوش دادن به این خط", "Listen to the line"), { listenLine(check.lineId) }, Modifier.fillMaxWidth(),
                    leading = { AppIcon(UiIcons.VolumeFilled, null, Modifier.size(18.dp)) })
                OptionList(check.options.map { it.id to it.text }, check.correctId, answer, locked, submit)
            }
            is VoiceCheckType.TrueFalse -> {
                StatementCard(check.statement)
                val given = (answer as? VoiceAnswer.TrueFalse)?.value
                val labels = listOf(true to tr("درسته", "True"), false to tr("غلطه", "False"))
                GroupedList {
                    labels.forEachIndexed { index, (value, label) ->
                        GroupedRow(label, markFor(locked, value == check.answer, given == value), !locked, index == labels.lastIndex,
                            "") { submit(VoiceAnswer.TrueFalse(value)) }
                    }
                }
            }
            is VoiceCheckType.Blank -> VoiceBlankInput(id, check, answer, locked, submit)
            is VoiceCheckType.Match -> VoiceMatchInput(id, check, answer, grade, submit)
            is VoiceCheckType.Order -> VoiceOrderInput(id, check, order, answer, grade, submit)
        }
        if(!locked) VoicePlainButton(dontKnow, { submit(VoiceAnswer.DontKnow) }, true, Modifier.align(Alignment.CenterHorizontally))
        if(grade != null) VoiceResultPanel(check, grade, headline.orEmpty())
        if(grade != null) footer()
    }
}

private fun markFor(locked: Boolean, right: Boolean, picked: Boolean): RowMark = when {
    !locked -> if(picked) RowMark.Picked else RowMark.None
    right -> RowMark.Right
    picked -> RowMark.Wrong
    else -> RowMark.None
}

@Composable private fun OptionList(options: List<Pair<String, String>>, correctId: String, answer: VoiceAnswer?, locked: Boolean,
    submit: (VoiceAnswer) -> Unit) {
    val picked = (answer as? VoiceAnswer.Option)?.id
    val right = tr("پاسخ درست", "Correct answer")
    val wrong = tr("پاسخ اشتباه", "Incorrect answer")
    GroupedList {
        options.forEachIndexed { index, (id, text) ->
            val mark = markFor(locked, id == correctId, picked == id)
            GroupedRow(text, mark, !locked, index == options.lastIndex,
                when(mark) { RowMark.Right -> right; RowMark.Wrong -> wrong; else -> "" }) { submit(VoiceAnswer.Option(id)) }
        }
    }
}

@Composable private fun StatementCard(text: String) {
    Box(Modifier.fillMaxWidth().clip(VoiceGroupShape).background(voiceTints().group).padding(horizontal = 16.dp, vertical = 14.dp)) {
        VoiceAutoText(text, Modifier.fillMaxWidth(), MaterialTheme.typography.titleMedium)
    }
}

@Composable private fun VoiceBlankInput(id: String, check: VoiceCheckType.Blank, answer: VoiceAnswer?, locked: Boolean, submit: (VoiceAnswer) -> Unit) {
    val blankLabel = tr("جای خالی", "blank")
    Box(Modifier.semantics { contentDescription = check.text.replace(VOICE_BLANK, blankLabel) }) {
        StatementCard(check.text.replace(VOICE_BLANK, "_____"))
    }
    val given = (answer as? VoiceAnswer.Text)?.value
    val options = check.options
    if(options != null) {
        GroupedList {
            options.forEachIndexed { index, option ->
                GroupedRow(option, markFor(locked, option == check.answers.first(), given == option), !locked, index == options.lastIndex, "") {
                    submit(VoiceAnswer.Text(option))
                }
            }
        }
    } else {
        var typed by rememberSaveable(id) { mutableStateOf("") }
        val tints = voiceTints()
        TextField(if(locked) given.orEmpty() else typed, { typed = it }, Modifier.fillMaxWidth(), enabled = !locked, singleLine = true,
            placeholder = { Text(tr("جواب رو بنویس", "Type your answer"), color = tints.secondary) },
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content), shape = VoiceGroupShape,
            colors = TextFieldDefaults.colors(focusedContainerColor = tints.group, unfocusedContainerColor = tints.group,
                disabledContainerColor = tints.group, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent, disabledTextColor = MaterialTheme.colorScheme.onSurface))
        if(!locked) VoiceFilledButton(tr("بررسی", "Check"), { submit(VoiceAnswer.Text(typed)) }, Modifier.fillMaxWidth(), enabled = typed.isNotBlank())
    }
}

/** `match`: tap a row, then the meaning chip that belongs to it; tap a paired row to undo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun VoiceMatchInput(id: String, check: VoiceCheckType.Match, answer: VoiceAnswer?, grade: VoiceGrade?, submit: (VoiceAnswer) -> Unit) {
    val tints = voiceTints()
    val locked = grade != null
    val rightOrder = remember(id) { voiceMatchRightOrder(check.pairs, Random(id.hashCode())) }
    val chosen = remember(id) { mutableStateMapOf<String, String>() } // left pair id -> pair id of the chosen right side
    var active by remember(id) { mutableStateOf(check.pairs.firstOrNull()?.id) }
    val shown: Map<String, String> = if(locked) (answer as? VoiceAnswer.Pairs)?.chosen.orEmpty() else chosen
    val rights = check.pairs.associate { it.id to it.right }
    val choose = tr("انتخاب کن", "Choose")
    GroupedList {
        check.pairs.forEachIndexed { index, pair ->
            val picked = shown[pair.id]
            val wrong = locked && pair.id in grade!!.wrongPairs
            val isActive = !locked && active == pair.id
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 50.dp)
                    .background(if(isActive) tints.tint.copy(alpha = .10f) else Color.Transparent)
                    .clickable(enabled = !locked, role = Role.Button) { chosen.remove(pair.id); active = pair.id }
                    .semantics { selected = isActive }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    VoiceAutoText(pair.left, Modifier.weight(1f))
                    val label = picked?.let { rights[it] } ?: choose
                    val ink = when {
                        !locked -> if(picked != null) tints.tint else tints.secondary
                        wrong -> tints.bad
                        else -> tints.good
                    }
                    Box(Modifier.clip(CircleShape).background(ink.copy(alpha = .12f)).padding(horizontal = 12.dp, vertical = 6.dp)) {
                        VoiceAutoText(label, style = MaterialTheme.typography.bodyMedium, color = ink)
                    }
                }
                if(wrong) Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                    VoiceAutoText("✓ ${pair.right}", style = MaterialTheme.typography.bodySmall, color = tints.good)
                }
                if(index < check.pairs.lastIndex) HorizontalDivider(Modifier.padding(start = 16.dp), thickness = .5.dp, color = tints.separator)
            }
        }
    }
    if(!locked) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rightOrder.forEach { rightId ->
                val used = rightId in chosen.values
                Chip(rights.getValue(rightId), filled = false, enabled = !used) {
                    val target = active?.takeIf { it !in chosen } ?: check.pairs.firstOrNull { it.id !in chosen }?.id ?: return@Chip
                    chosen[target] = rightId
                    active = check.pairs.firstOrNull { it.id !in chosen }?.id
                }
            }
        }
        VoiceFilledButton(tr("بررسی", "Check"), { submit(VoiceAnswer.Pairs(chosen.toMap())) }, Modifier.fillMaxWidth(),
            enabled = chosen.size == check.pairs.size)
    }
}

/** `order`: tap the chips in order to build the sentence; tap a placed chip to take it back. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun VoiceOrderInput(id: String, check: VoiceCheckType.Order, order: List<String>, answer: VoiceAnswer?, grade: VoiceGrade?,
    submit: (VoiceAnswer) -> Unit) {
    val tints = voiceTints()
    val locked = grade != null
    val built = remember(id) { mutableStateListOf<String>() }
    val placed: List<String> = if(locked) (answer as? VoiceAnswer.Sequence)?.ids.orEmpty() else built
    val labels = check.chunks.associate { it.id to it.text }
    val ltr = check.chunks.none { BidiText.lineRtl(it.text) == true }
    val edge = when {
        !locked -> tints.separator
        grade!!.correct -> tints.good
        else -> tints.bad
    }
    CompositionLocalProvider(LocalLayoutDirection provides if(ltr) LayoutDirection.Ltr else LayoutDirection.Rtl) {
        FlowRow(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(VoiceGroupShape).background(tints.group)
            .border(1.dp, edge, VoiceGroupShape).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if(placed.isEmpty()) Text(tr("جمله رو اینجا بساز", "Build the sentence here"), Modifier.padding(6.dp), color = tints.secondary)
            placed.forEachIndexed { index, chunk ->
                Chip(labels[chunk].orEmpty(), filled = true, enabled = !locked) { built.removeAt(index) }
            }
        }
        if(!locked) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            order.filter { it !in built }.forEach { chunk -> Chip(labels[chunk].orEmpty(), filled = false, enabled = true) { built.add(chunk) } }
        }
    }
    if(!locked) VoiceFilledButton(tr("بررسی", "Check"), { submit(VoiceAnswer.Sequence(built.toList())) }, Modifier.fillMaxWidth(),
        enabled = built.size == check.chunks.size)
}

/** A capsule token (iOS style): tinted when placed, grey to pick. */
@Composable private fun Chip(text: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val tints = voiceTints()
    val ink = if(filled) tints.tint else MaterialTheme.colorScheme.onSurface
    Surface(Modifier.clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick), shape = CircleShape,
        color = if(filled) tints.tint.copy(alpha = .14f) else tints.raised, contentColor = ink) {
        Box(Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            VoiceAutoText(text, style = MaterialTheme.typography.bodyLarge, color = if(enabled || filled) ink else ink.copy(alpha = .35f))
        }
    }
}

/** The result row: ✓ / ✕ in a circle with the headline, then the right answer (when missed) and the explanation. */
@Composable private fun VoiceResultPanel(check: VoiceCheckType, grade: VoiceGrade, headline: String) {
    val tints = voiceTints()
    val ink = if(grade.correct) tints.good else if(grade.dontKnow) tints.secondary else tints.bad
    val resultLabel = tr("نتیجه: ", "Result: ") + headline
    Column(Modifier.fillMaxWidth().clip(VoiceGroupShape).background(ink.copy(alpha = .08f)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = resultLabel },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(ink), contentAlignment = Alignment.Center) {
                if(grade.correct) AppIcon(UiIcons.Check, null, Modifier.size(16.dp), tint = Color.White)
                else Text(if(grade.dontKnow) "?" else "✕", style = MaterialTheme.typography.titleSmall, color = Color.White)
            }
            Text(headline, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = ink)
        }
        if(!grade.correct && check !is VoiceCheckType.Match) {
            Text(tr("جواب درست", "Correct answer"), style = MaterialTheme.typography.labelMedium, color = tints.secondary)
            val right = when(check) {
                is VoiceCheckType.TrueFalse -> if(check.answer) tr("درسته", "True") else tr("غلطه", "False")
                is VoiceCheckType.Blank -> voiceFillBlank(check.text, check.answers.first())
                else -> voiceCorrectAnswerText(check)
            }
            VoiceAutoText(right, Modifier.fillMaxWidth(), MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold))
        }
        if(check.explainFa.isNotBlank()) VoiceAutoText(check.explainFa, Modifier.fillMaxWidth(), MaterialTheme.typography.bodyMedium, tints.secondary)
    }
}
