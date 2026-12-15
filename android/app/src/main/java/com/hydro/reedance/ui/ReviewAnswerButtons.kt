package com.hydro.reedance.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hydro.reedance.domain.ReviewGrade

internal val ReviewGreen = Color(0xFF2DBE4E)

/** [icon] or [emoji] beside the label: "Don't know ⟲" (white) and "I know it 👍" (pink), as in the Leitner mockup. */
private data class GradeOption(val grade: ReviewGrade, val icon: Int?, val emoji: String?, val fa: String, val en: String)

private val gradeOptions = listOf(
    GradeOption(ReviewGrade.DontKnow, UiIcons.Repeat, null, "بلد نیستم", "Don't know"),
    GradeOption(ReviewGrade.Know, null, "👍", "بلدم", "I know it")
)

/** The adaptive schedule's finer answers (domain/Leitner.kt), smaller, under the two main ones. */
private val fineGradeOptions = listOf(
    GradeOption(ReviewGrade.Hard, null, "😅", "سخت بود", "Hard"),
    GradeOption(ReviewGrade.Easy, null, "⚡", "خیلی راحت", "Easy")
)

private val AnswerShape = RoundedCornerShape(18.dp)
private val FineAnswerShape = RoundedCornerShape(14.dp)

/**
 * Two equal answer pills, and under them "Hard" and "Easy" for the adaptive schedule; [selected] keeps a ring on the
 * chosen one while the answer is saved. [intervals] (days per answer, AppModel.reviewIntervals) shows when the word
 * comes back after each answer ("۱۳ روز").
 */
@Composable internal fun ReviewAnswerButtons(enabled: Boolean, selected: ReviewGrade? = null,
    intervals: Map<ReviewGrade, Int> = emptyMap(), onAnswer: (ReviewGrade) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            gradeOptions.forEach { option ->
                EmojiGradeButton(option, enabled, option.grade == selected, intervals[option.grade], Modifier.weight(1f)) { onAnswer(option.grade) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            fineGradeOptions.forEach { option ->
                FineGradeButton(option, enabled, option.grade == selected, intervals[option.grade], Modifier.weight(1f)) { onAnswer(option.grade) }
            }
        }
    }
}

/** "1 day", "13 days", "4 months": when the word comes back. */
@Composable internal fun reviewIntervalLabel(days: Int): String = when {
    days < 1 -> tr("همین الان", "now")
    days < 45 -> tr("${appNumber(days)} روز", if(days == 1) "1 day" else "$days days")
    days < 330 -> (days / 30.0).let { months -> val m = kotlin.math.round(months).toInt(); tr("${appNumber(m)} ماه", if(m == 1) "1 month" else "$m months") }
    else -> tr("یه سال", "1 year")
}

@Composable private fun EmojiGradeButton(option: GradeOption, enabled: Boolean, selected: Boolean, days: Int?,
    modifier: Modifier, onClick: () -> Unit) {
    val palette = leitnerColors()
    val know = option.grade == ReviewGrade.Know
    val container = if(know) palette.know else palette.repeat
    val ink = if(know) palette.knowInk else palette.repeatInk
    val active = enabled && LocalDeckInteractive.current
    val ring by animateColorAsState(if(selected) ink.copy(alpha = .55f) else Color.Transparent, tween(160), label = "Grade ring")
    val label = tr(option.fa, option.en)
    val source = remember { MutableInteractionSource() }
    Column(modifier.heightIn(min = 56.dp).alpha(if(enabled || selected) 1f else .5f)
        .clip(AnswerShape).background(container).border(2.dp, ring, AnswerShape)
        .clickable(source, rememberPressFeedback(), enabled = active, role = Role.Button, onClickLabel = label, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
                fontWeight = if(selected) FontWeight.Black else FontWeight.Bold, color = ink)
            Spacer(Modifier.width(8.dp))
            option.icon?.let { AppIcon(it, null, Modifier.size(18.dp), tint = ink) }
            option.emoji?.let { Text(it, Modifier.clearAndSetSemantics { }, fontSize = 18.sp) }
        }
        days?.let { Text(reviewIntervalLabel(it), style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = .7f)) }
    }
}

@Composable private fun FineGradeButton(option: GradeOption, enabled: Boolean, selected: Boolean, days: Int?,
    modifier: Modifier, onClick: () -> Unit) {
    val palette = leitnerColors()
    val ink = palette.repeatInk
    val active = enabled && LocalDeckInteractive.current
    val ring by animateColorAsState(if(selected) ink.copy(alpha = .55f) else ink.copy(alpha = .12f), tween(160), label = "Fine grade ring")
    val label = tr(option.fa, option.en)
    val source = remember { MutableInteractionSource() }
    Row(modifier.heightIn(min = 44.dp).alpha(if(enabled || selected) 1f else .5f)
        .clip(FineAnswerShape).background(palette.repeat.copy(alpha = .7f)).border(1.5.dp, ring, FineAnswerShape)
        .clickable(source, rememberPressFeedback(), enabled = active, role = Role.Button, onClickLabel = label, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        option.emoji?.let { Text(it, Modifier.clearAndSetSemantics { }, fontSize = 15.sp) }
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if(selected) FontWeight.Black else FontWeight.Bold, color = ink)
        days?.let {
            Spacer(Modifier.width(6.dp))
            Text("· ${reviewIntervalLabel(it)}", style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = .65f))
        }
    }
}
