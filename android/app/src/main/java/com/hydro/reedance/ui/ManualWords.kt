package com.hydro.reedance.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.comments.JalaliText
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.FreeManualWords
import com.hydro.reedance.domain.PremiumEntitlement

/**
 * Words of the learner's own (no song, no film, no book): the form that types one in and the list of the ones already
 * there. A Premium feature with a free allowance ([FreeManualWords]); a typed word becomes a Leitner card exactly like a
 * word marked in a lesson — same boxes, same schedule, same widget (data/ManualWordsStore, data/AppModel.addManualWord).
 */
@Composable internal fun ManualWordsSheet(model: AppModel, onDismiss: () -> Unit) {
    val words by model.manualWordList.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val fa = LocalFa.current
    var word by remember { mutableStateOf("") }
    var meaning by remember { mutableStateOf("") }
    var example by remember { mutableStateOf("") }
    val left = (FreeManualWords - words.size).coerceAtLeast(0)
    // The free allowance is spent: the button offers the subscription instead of adding (nothing is stored).
    val full = !subscribed && left == 0
    ReedanceBottomSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("افزودن واژه به لایتنر", "Add a word to Leitner"), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
                Text(tr("واژه‌ای که تو آهنگ، فیلم یا کتاب نبود؛ خودت می‌نویسی و مثل بقیه تو جعبه‌ها مرورش می‌کنی.",
                    "A word that is in no song, film or book: type it in and review it in the boxes like the rest."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // The word in the language being learned reads left to right; the meaning is Persian (like every card).
            androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                OutlinedTextField(word, { word = it }, Modifier.fillMaxWidth(), singleLine = true, shape = InsetControlShape,
                    label = { Text(tr("واژه", "Word")) })
            }
            OutlinedTextField(meaning, { meaning = it }, Modifier.fillMaxWidth(), singleLine = true, shape = InsetControlShape,
                label = { Text(tr("معنی", "Meaning")) })
            OutlinedTextField(example, { example = it }, Modifier.fillMaxWidth(), minLines = 1, maxLines = 3, shape = InsetControlShape,
                label = { Text(tr("جملهٔ نمونه، اختیاری", "An example sentence (optional)")) })
            if(!subscribed) Text(
                if(left > 0) tr("${JalaliText.digits(left, true)} واژهٔ دستی رایگان مانده", "$left free words left")
                else tr("۱۰ واژهٔ رایگان تمام شد", "All 10 free words are used"),
                style = MaterialTheme.typography.labelMedium,
                color = if(full) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            PressButton({ if(full) model.premiumRequired.tryEmit(Unit) else {
                model.addManualWord(word, meaning, example)
                word = ""; meaning = ""; example = ""
            } }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = full || (word.isNotBlank() && meaning.isNotBlank()),
                shape = InsetControlShape) {
                AppIcon(if(full) UiIcons.Crown else UiIcons.Box, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if(full) tr("سقف واژه‌های رایگان — دیدن پریمیوم", "Free words used up — see Premium")
                    else tr("افزودن به لایتنر", "Add to Leitner"))
            }
            if(words.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(if(fa) "واژه‌های خودت (${JalaliText.digits(words.size, true)})" else "Your own words (${words.size})",
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Panel {
                    words.reversed().forEachIndexed { index, entry ->
                        if(index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Foreign(entry.word)
                                Text(entry.meaning, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            PressIconButton({ model.removeManualWord(entry.id) }) {
                                AppIcon(UiIcons.Trash, tr("برداشتن از لایتنر", "Remove from Leitner"), Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
