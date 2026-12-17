package com.hydro.reedance.ui

import com.hydro.reedance.domain.TARGET_LANGUAGES
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private val songLanguages = TARGET_LANGUAGES

/** The flag of the chosen song language (the Account tab's «زبان آهنگ‌ها» row). */
internal fun songLanguageFlag(targetLanguage: String): Int =
    (songLanguages.firstOrNull { it.code == targetLanguage } ?: songLanguages.first()).flag

/**
 * The song-language list (seven languages; the ones not launched yet are «به‌زودی» and can't be chosen). Opened from the
 * Account tab since the main tabs lost their header; [onLanguage] runs after the sheet has slid away.
 */
@Composable internal fun SongLanguageSheet(targetLanguage: String, onLanguage: (String) -> Unit, onDismiss: () -> Unit) {
    val selected = songLanguages.firstOrNull { it.code == targetLanguage } ?: songLanguages.first()
    ReedanceBottomSheet(onDismissRequest = onDismiss) {
        val dismissSheet = LocalSheetDismiss.current
        // Seven languages: the list scrolls so the last row stays reachable on small screens and large fonts.
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("زبان آهنگ‌ها", "Song language"), style = MaterialTheme.typography.titleLarge)
            Text(tr("می‌خوای با آهنگ‌های کدوم زبان یاد بگیری؟", "Which language would you like to learn through music?"), style = MaterialTheme.typography.bodyMedium)
            songLanguages.forEach { language ->
                val name = languageDisplayName(language.code)
                val comingSoon = !language.launched
                Row(Modifier.fillMaxWidth().alpha(if (comingSoon) 0.72f else 1f).clip(CircleShape).selectable(
                    selected = language.code == selected.code,
                    role = Role.RadioButton,
                    enabled = !comingSoon,
                    onClick = { dismissSheet { onLanguage(language.code) } }
                ).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Image(painterResource(language.flag), null, Modifier.size(36.dp).clip(CircleShape))
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (comingSoon) {
                        Text(tr("به‌زودی", "Coming soon"), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        PressRadioButton(language.code == selected.code, null)
                    }
                }
            }
        }
    }
}
