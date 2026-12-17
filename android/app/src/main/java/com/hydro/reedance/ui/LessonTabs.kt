package com.hydro.reedance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/*
 * The song page's tab ids (Studio 1.0.74). Shown in this order: lyrics | grammar | notes (only when the lesson has
 * `notes`) | words | sentences & expressions | voices (only with `voices`) | quiz. An id is not a position.
 */
internal const val GRAMMAR_TAB = 1
internal const val WORDS_TAB = 2
/** «جمله‌ها و اصطلاحات»: the lesson's one `sentences` list (useful sentences, idioms, expressions, phrasal verbs, slang). */
internal const val SENTENCES_TAB = 3
/** The teacher voices tab. */
internal const val VOICES_TAB = 4
/** The song quiz: an in-page tab like the others (it used to open a page of its own). */
internal const val QUIZ_TAB = 5
/** «نکته‌ها»: the lesson's `notes` (culture, colloquial speech, pronunciation…; not grammar). */
internal const val NOTES_TAB = 6

/** The colour of a song page tab: its chip's, and its cards' (TabTinted). */
internal fun songTabTint(tab: Int): Color = when(tab) {
    GRAMMAR_TAB -> TabTint.Grammar
    NOTES_TAB -> TabTint.Notes
    WORDS_TAB -> TabTint.Words
    SENTENCES_TAB -> TabTint.Expressions
    VOICES_TAB -> TabTint.Voices
    QUIZ_TAB -> TabTint.Questions
    else -> TabTint.Songs
}

/** Shared tile styling for playback tabs and their sibling actions. */
@Composable internal fun LessonTabs(tab: Int, onTab: (Int) -> Unit, mode: Int, onMode: (Int) -> Unit,
    single: Boolean, onLayout: () -> Unit, onQuiz: () -> Unit, onStory: (() -> Unit)?, compact: Boolean = false,
    autoScroll: Boolean = true, onAutoScroll: ((Boolean) -> Unit)? = null, voices: Boolean = false, notes: Boolean = false) {
    // Teacher voices (SONG_VOICES_FA.md §6): an in-page tab (VOICES_TAB) only for a lesson that carries `voices`; the
    // notes tab (NOTES_TAB) only for one with `notes`.
    val tabs = listOfNotNull(
        PillOption(tr("لیریک", "Lyrics"), UiIcons.Lyrics, filledIcon = UiIcons.LyricsFilled, color = TabTint.Songs),
        PillOption(tr("گرامر", "Grammar"), UiIcons.Notes, filledIcon = UiIcons.NotesFilled, color = TabTint.Grammar),
        if(notes) PillOption(tr("نکته‌ها", "Notes"), UiIcons.Bulb, filledIcon = UiIcons.Bulb, color = TabTint.Notes) else null,
        PillOption(tr("لغت‌ها", "Words"), UiIcons.Words, filledIcon = UiIcons.WordsFilled, color = TabTint.Words),
        PillOption(tr("جمله‌ها و اصطلاحات", "Sentences & expressions"), UiIcons.Phrases, filledIcon = UiIcons.PhrasesFilled, color = TabTint.Expressions),
        if(voices) PillOption(tr("ویس‌ها", "Voices"), UiIcons.Comment, filledIcon = UiIcons.CommentFilled, color = TabTint.Voices) else null,
        PillOption(tr("آزمون", "Quiz"), UiIcons.Quiz, filledIcon = UiIcons.QuizFilled, color = TabTint.Questions)
    )
    // Each tile's tab id, whichever tiles are shown.
    val ids = listOfNotNull(0, GRAMMAR_TAB, if(notes) NOTES_TAB else null, WORDS_TAB, SENTENCES_TAB, if(voices) VOICES_TAB else null, QUIZ_TAB)
    val modes = listOf(
        PillOption(tr("متن اصلی", "Original"), UiIcons.Original, filledIcon = UiIcons.OriginalFilled),
        PillOption(tr("ترجمهٔ خطی", "Line by line"), UiIcons.Lines, filledIcon = UiIcons.LinesFilled),
        PillOption(tr("کلمه‌به‌کلمه", "Word by word"), UiIcons.WordMode, filledIcon = UiIcons.WordModeFilled)
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().clip(GroupedCardShape).background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(4.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tabs.forEachIndexed { index, option ->
                val id = ids[index]
                // The quiz is a tab like the others; [onQuiz] decides (the subscription info for a locked song, else the tab).
                LessonTab(option, tabColor(option, index), tab == id, Modifier.weight(1f), compact = compact) {
                    if(id == QUIZ_TAB) onQuiz() else onTab(id)
                }
            }
            if(onStory != null) {
                LessonTab(PillOption(tr("داستان", "Story"), UiIcons.HeadphonesFilled), TabTint.Stories, false, Modifier.weight(1f),
                    action = true, compact = compact, onClick = onStory)
            }
        }
        if(tab == 0) {
            val current = modes[mode]
            val layoutLabel = if(single) tr("تک‌خطی", "Single line") else tr("لیست خط‌ها", "Lyrics list")
            val layoutAction = if(single) tr("نمایش لیستی لیریک", "Show lyrics list") else tr("نمایش تکی لیریک", "Show single lyric")
            val autoLabel = tr("اسکرول خودکار", "Auto-scroll")
            val autoAction = tr("اسکرول خودکار لیریک", "Auto-scroll lyrics")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val modeLabel = tr("نمایش متن: ", "Lyrics: ") + current.label
                LyricControl(current.icon ?: UiIcons.Original, modeLabel, modeLabel, compact, Modifier.weight(1f)
                    .clickable(role = Role.Button) { onMode((mode + 1) % modes.size) })
                LyricControl(if(single) UiIcons.Lines else UiIcons.Notes, layoutLabel, layoutAction, compact,
                    Modifier.weight(1f).semantics { stateDescription = layoutLabel }
                        .clickable(role = Role.Button, onClick = onLayout))
                if(onAutoScroll != null) {
                    LyricControl(com.hydro.reedance.R.drawable.uicon_lyric_autoscroll, autoLabel, autoAction, compact,
                        Modifier.weight(1f).toggleable(value = !single && autoScroll, enabled = !single,
                            role = Role.Switch, onValueChange = onAutoScroll), enabled = !single, active = !single && autoScroll)
                }
            }
        }
    }
}

/**
 * The song page's tab row for any list of tabs (ReeView card tabs, REEVIEW_ANDROID_FA.md §10.5): same tile, same
 * container; [selected] is an index into [tabs].
 */
@Composable internal fun LessonTabRow(tabs: List<PillOption>, selected: Int, onTab: (Int) -> Unit, compact: Boolean = false) {
    Row(Modifier.fillMaxWidth().clip(GroupedCardShape).background(MaterialTheme.colorScheme.surfaceContainer)
        .padding(4.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        tabs.forEachIndexed { index, option ->
            LessonTab(option, tabColor(option, index), selected == index, Modifier.weight(1f), compact = compact) { onTab(index) }
        }
    }
}

@Composable internal fun LyricControl(icon: Int, label: String, description: String, compact: Boolean,
    modifier: Modifier, enabled: Boolean = true, active: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.clip(InsetControlShape).semantics { contentDescription = description }, shape = InsetControlShape,
        color = if(active) colors.surfaceContainerHigh else colors.surfaceContainerLow,
        contentColor = if(enabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha = .55f)) {
        Column(Modifier.fillMaxWidth().heightIn(min = if(compact) 48.dp else 68.dp).padding(5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
            AppIcon(icon, null, Modifier.size(18.dp))
            if(!compact) Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
        }
    }
}

/**
 * A tile of the song page's tab track, in the colour-chip look (ColorTabs.kt): the open tab filled with its [tint] in
 * white, the others with the icon in their colour. An [action] (quiz, class, story) opens something instead.
 */
@Composable private fun LessonTab(option: PillOption, tint: Color, selected: Boolean, modifier: Modifier, action: Boolean = false,
    compact: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = if(action) Modifier.clickable(role = Role.Button, onClick = onClick)
        else Modifier.selectable(selected, role = Role.Tab, onClick = onClick)
    val fill by animatedTabFill(selected, tint, Color.Transparent)
    val ink by animatedTabInk(selected, colors.onSurfaceVariant)
    Surface(modifier.then(interaction).then(if(compact) Modifier.semantics { contentDescription = option.label } else Modifier), shape = InsetControlShape,
        color = fill, contentColor = ink) {
        Column(Modifier.fillMaxWidth().heightIn(min = if(compact) 48.dp else 72.dp).padding(horizontal = 3.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
            (if(selected) option.filledIcon ?: option.icon else option.icon)?.let { AppIcon(it, null, Modifier.size(18.dp), if(selected) Color.White else tint) }
            if(!compact) Text(option.label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, color = ink,
                fontWeight = if(selected) FontWeight.Bold else FontWeight.Normal)
        }
    }
}
