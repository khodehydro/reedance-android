package com.hydro.reedance.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.Grade

/** Explicit disabled colors keep submitted answers readable instead of fading feedback away. */
@Composable internal fun PracticeChoices(question: JsonObject, optionIds: List<String>, selected: String?, result: Grade?, busy: Boolean,
    persian: Boolean = LearningLanguage.persian, onSelect: (String) -> Unit) {
    val fa = persian
    val optionsById = question.a("options").associateBy { it.s("id") }
    optionIds.forEach { id ->
        val option = optionsById.getValue(id)
        val correct = result != null && id == question.s("correctId")
        val wrong = result != null && id == selected && !correct
        // Soft tiles in the app's look: the page colour's light wash, light green when right, light red when wrong;
        // the text stays dark and the mark carries the colour.
        val surface = MaterialTheme.colorScheme.surface
        val background = when {
            correct -> UiTint.Green.copy(alpha = .16f).compositeOver(surface)
            wrong -> UiTint.Red.copy(alpha = .14f).compositeOver(surface)
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        }
        val foreground = MaterialTheme.colorScheme.onSurface
        val markColor = when { correct -> UiTint.Green; wrong -> UiTint.Red; else -> MaterialTheme.colorScheme.primary }
        val state = when {
            correct -> tr("پاسخ درست", "Correct answer")
            wrong -> tr("پاسخ اشتباه", "Incorrect answer")
            else -> ""
        }
        PressOutlinedButton({ onSelect(id) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { stateDescription = state },
            enabled = result == null && !busy, shape = InsetControlShape, border = null,
            colors = ButtonDefaults.outlinedButtonColors(containerColor = background, contentColor = foreground,
                disabledContainerColor = background, disabledContentColor = foreground)) {
            // Same option row as ReeTalk: the marker leads in the reading direction of the option text.
            val text = option.s(if(fa) "fa" else "en").ifBlank { option.s("fa") }
            val marker = if(correct) "✓" else if(wrong) "✕" else if(selected == id) "●" else null
            val direction = if(learningCellRtl(text)) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    marker?.let { Text(it, color = markColor, fontWeight = FontWeight.Black) }
                    PersianText(text, Modifier.weight(1f), color = foreground)
                }
            }
        }
    }
}
