package com.hydro.reedance.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hydro.reedance.domain.ReviewGrade

internal val ReviewGreen = Color(0xFF2DBE4E)

private data class GradeOption(val grade: ReviewGrade, val emoji: String, val fa: String, val en: String)

private val gradeOptions = listOf(
    GradeOption(ReviewGrade.Hard, "😞", "سخت", "Hard"),
    GradeOption(ReviewGrade.Medium, "🙂", "متوسط", "Medium"),
    GradeOption(ReviewGrade.Easy, "😆", "آسان", "Easy")
)

/** Three emoji grades; [selected] keeps a green ring on the chosen face while the answer is saved. */
@Composable internal fun ReviewAnswerButtons(enabled: Boolean, selected: ReviewGrade? = null, onAnswer: (ReviewGrade) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Top) {
        gradeOptions.forEach { option ->
            EmojiGradeButton(option, enabled, option.grade == selected, Modifier.weight(1f)) { onAnswer(option.grade) }
        }
    }
}

@Composable private fun EmojiGradeButton(option: GradeOption, enabled: Boolean, selected: Boolean,
    modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val active = enabled && LocalDeckInteractive.current
    val ring by animateColorAsState(if(selected) ReviewGreen else Color.Transparent, tween(160), label = "Grade ring")
    val label = tr(option.fa, option.en)
    val source = remember { MutableInteractionSource() }
    Column(modifier.clip(MaterialTheme.shapes.medium)
        .clickable(source, rememberPressFeedback(), enabled = active, role = Role.Button, onClickLabel = label, onClick = onClick)
        .padding(vertical = 6.dp).alpha(if(enabled || selected) 1f else .45f),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(68.dp).border(2.5.dp, ring, CircleShape).padding(5.dp).clip(CircleShape)
            .background(if(dark) colors.surfaceContainerHigh else Color(0xFFEFF2FA)),
            contentAlignment = Alignment.Center) {
            Text(option.emoji, Modifier.clearAndSetSemantics { }, fontSize = 30.sp, textAlign = TextAlign.Center)
        }
        Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
            fontWeight = if(selected) FontWeight.Bold else FontWeight.Medium,
            color = if(selected) ReviewGreen else colors.onSurfaceVariant)
    }
}
