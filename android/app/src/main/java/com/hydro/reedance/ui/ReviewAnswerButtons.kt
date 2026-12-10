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

private val AnswerShape = RoundedCornerShape(18.dp)

/** Two equal answer pills; [selected] keeps a ring on the chosen one while the answer is saved. */
@Composable internal fun ReviewAnswerButtons(enabled: Boolean, selected: ReviewGrade? = null, onAnswer: (ReviewGrade) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top) {
        gradeOptions.forEach { option ->
            EmojiGradeButton(option, enabled, option.grade == selected, Modifier.weight(1f)) { onAnswer(option.grade) }
        }
    }
}

@Composable private fun EmojiGradeButton(option: GradeOption, enabled: Boolean, selected: Boolean,
    modifier: Modifier, onClick: () -> Unit) {
    val palette = leitnerColors()
    val know = option.grade == ReviewGrade.Know
    val container = if(know) palette.know else palette.repeat
    val ink = if(know) palette.knowInk else palette.repeatInk
    val active = enabled && LocalDeckInteractive.current
    val ring by animateColorAsState(if(selected) ink.copy(alpha = .55f) else Color.Transparent, tween(160), label = "Grade ring")
    val label = tr(option.fa, option.en)
    val source = remember { MutableInteractionSource() }
    Row(modifier.heightIn(min = 56.dp).alpha(if(enabled || selected) 1f else .5f)
        .shadow(if(palette.dark || !(enabled || selected)) 0.dp else 3.dp, AnswerShape, clip = false)
        .clip(AnswerShape).background(container).border(2.dp, ring, AnswerShape)
        .clickable(source, rememberPressFeedback(), enabled = active, role = Role.Button, onClickLabel = label, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
            fontWeight = if(selected) FontWeight.Black else FontWeight.Bold, color = ink)
        Spacer(Modifier.width(8.dp))
        option.icon?.let { AppIcon(it, null, Modifier.size(18.dp), tint = ink) }
        option.emoji?.let { Text(it, Modifier.clearAndSetSemantics { }, fontSize = 18.sp) }
    }
}
