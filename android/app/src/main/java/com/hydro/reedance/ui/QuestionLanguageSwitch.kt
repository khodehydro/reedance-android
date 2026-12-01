package com.hydro.reedance.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable internal fun QuestionLanguageSwitch(persian: Boolean, onLanguage: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val thumb by animateDpAsState(if(persian) 42.dp else 0.dp,
        animationSpec = if(reduced) snap() else tween(160), label = "Question language")
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.clip(CircleShape).background(colors.surfaceContainerHigh)
            .border(1.dp, colors.outlineVariant, CircleShape).selectableGroup().padding(3.dp)) {
            Box(Modifier.offset(x = thumb).size(42.dp, 36.dp).background(colors.primary, CircleShape))
            Row {
                listOf(false, true).forEach { fa ->
                    val selected = persian == fa
                    Box(Modifier.size(42.dp, 36.dp).clip(CircleShape)
                        .selectable(selected, role = Role.RadioButton) { onLanguage(fa) }
                        .semantics { contentDescription = if(fa) "فارسی" else "English" },
                        contentAlignment = Alignment.Center) {
                        Text(if(fa) "Fa" else "En", style = MaterialTheme.typography.labelMedium,
                            color = if(selected) colors.onPrimary else colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
