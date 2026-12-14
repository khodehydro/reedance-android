package com.hydro.reedance.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.HighlightItem
import com.hydro.reedance.domain.LessonAccess
import com.hydro.reedance.domain.LessonHighlights
import com.hydro.reedance.domain.reason

/**
 * "Only highlights" in the Notes / Words / Phrases tabs, shared by every song and kept across restarts.
 * Off by default: the full lesson stays the normal view.
 */
internal class SongHighlightPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("song_highlights", Context.MODE_PRIVATE)
    var onlyHighlights: Boolean
        get() = prefs.getBoolean(ONLY, false)
        set(value) { if(value != onlyHighlights) prefs.edit().putBoolean(ONLY, value).apply() }

    private companion object { const val ONLY = "onlyHighlights" }
}

private const val PersianDigits = "۰۱۲۳۴۵۶۷۸۹"
@Composable private fun localNumber(value: Int): String =
    tr(value.toString().map { PersianDigits[it - '0'] }.joinToString(""), value.toString())

@Composable private fun highlightSummary(highlights: LessonHighlights): String = listOfNotNull(
    highlights.vocabulary.size.takeIf { it > 0 }?.let { tr("${localNumber(it)} لغت", if(it == 1) "1 word" else "$it words") },
    highlights.grammar.size.takeIf { it > 0 }?.let { tr("${localNumber(it)} گرامر", if(it == 1) "1 grammar point" else "$it grammar points") },
    highlights.idioms.size.takeIf { it > 0 }?.let { tr("${localNumber(it)} اصطلاح", if(it == 1) "1 expression" else "$it expressions") },
    highlights.sentences.size.takeIf { it > 0 }?.let { tr("${localNumber(it)} جمله", if(it == 1) "1 sentence" else "$it sentences") },
).joinToString(" · ")

/** Under the lesson tabs: "★ This song's essentials · 8 words · 2 grammar points". Opens [SongHighlightsSheet]. */
@Composable internal fun SongHighlightsEntry(highlights: LessonHighlights, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val title = tr("مهم‌ترین‌های این آهنگ", "This song's essentials")
    val summary = highlightSummary(highlights)
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$title، $summary" },
        shape = InsetControlShape, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(colors.primary), contentAlignment = Alignment.Center) {
                AppIcon(UiIcons.Star, null, Modifier.size(18.dp), tint = colors.onPrimary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(summary, style = MaterialTheme.typography.labelMedium, color = colors.onSecondaryContainer.copy(alpha = .78f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            AppIcon(UiIcons.Back, null, Modifier.size(18.dp).rotate(180f), tint = colors.onSecondaryContainer.copy(alpha = .7f))
        }
    }
}

/** Top of the Notes / Words / Phrases tabs, only for a lesson that has highlights. */
@Composable internal fun HighlightsOnlyChip(on: Boolean, onToggle: (Boolean) -> Unit) {
    val label = tr("فقط مهم‌ها", "Highlights only")
    val state = if(on) tr("روشن", "On") else tr("خاموش", "Off")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        PressFilterChip(selected = on, onClick = { onToggle(!on) },
            modifier = Modifier.semantics { stateDescription = state },
            label = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppIcon(if(on) UiIcons.CheckFilled else UiIcons.Star, null, Modifier.size(16.dp))
                    Text(label)
                }
            })
    }
}

/** A highlights list that is empty for this tab while the filter is on. */
@Composable internal fun HighlightsEmptyNote() {
    Text(tr("در این بخش موردی به‌عنوان «مهم» انتخاب نشده است. برای دیدن همه، «فقط مهم‌ها» را خاموش کن.",
        "Nothing in this section is marked as a highlight. Turn off “Highlights only” to see everything."),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * Rank and reason above a highlighted card. With [summary], it also names the card (word, grammar title
 * or phrase) so the essentials sheet reads as a short list; tapping it expands the full card.
 */
@Composable private fun HighlightStrip(rank: Int, item: HighlightItem, summary: Boolean = false,
    expanded: Boolean = false, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val reason = item.reason(LocalFa.current)
    val rankLabel = tr("مورد مهم شمارهٔ ${localNumber(rank)}", "Highlight number $rank")
    // The back arrow is auto-mirrored: it points at the start edge, so "down" depends on the direction.
    val down = if(LocalLayoutDirection.current == LayoutDirection.Rtl) 90f else 270f
    val action = if(onClick == null) Modifier else Modifier.clickable(role = Role.Button,
        onClickLabel = if(expanded) tr("بستن", "Collapse") else tr("باز کردن", "Expand"), onClick = onClick)
    Surface(Modifier.fillMaxWidth().clip(InsetControlShape).then(action)
        .semantics { stateDescription = rankLabel },
        shape = InsetControlShape, color = if(summary) colors.surfaceContainer else colors.secondaryContainer.copy(alpha = .55f),
        contentColor = colors.onSurface) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if(summary) 12.dp else 8.dp),
            verticalAlignment = if(summary) Alignment.Top else Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(colors.primary), contentAlignment = Alignment.Center) {
                Text(localNumber(rank), style = MaterialTheme.typography.labelLarge, color = colors.onPrimary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if(summary) {
                    val card = item.card
                    when(item.type) {
                        "grammar" -> {
                            PersianText(card.tr("title", true), style = MaterialTheme.typography.titleMedium)
                            card.tr("tag", true).takeIf { it.isNotBlank() }?.let {
                                PersianText(it, style = MaterialTheme.typography.labelMedium, color = colors.primary)
                            }
                        }
                        else -> {
                            Foreign(card.s(if(item.type == "vocabulary") "lemma" else "text"))
                            card.tr("translation", LearningLanguage.persian).takeIf { it.isNotBlank() }?.let {
                                PersianText(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
                if(reason.isNotBlank()) Text(reason, style = MaterialTheme.typography.bodySmall,
                    color = if(summary) colors.onSurfaceVariant else colors.onSecondaryContainer)
                else if(!summary) Text(tr("از مهم‌ترین‌های این آهنگ", "One of this song's essentials"),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSecondaryContainer)
            }
            if(onClick != null) AppIcon(UiIcons.Back, null, Modifier.size(16.dp).rotate(if(expanded) down + 180f else down),
                tint = colors.onSurfaceVariant)
        }
    }
}

/** The full card of a highlight, exactly as its own tab shows it (audio, share and bookmark included). */
@Composable internal fun SongHighlightCard(model: AppModel, data: JsonObject, item: HighlightItem, access: LessonAccess,
    onUnlock: () -> Unit, onWord: (JsonObject) -> Unit) {
    val card = item.card
    val open = item.unlocked(access)
    when(item.type) {
        "grammar" -> LearningNote(card, audio = { SongCardAudio(model, data, card, "grammar", access, onUnlock, open, tonal = true) }) {
            ShareableSaveAction(model, data, card, "grammar", item.id, !access.preview)
        }
        "vocabulary" -> Panel {
            WordLearningContent(card, showTables = !access.preview, onRelatedWord = { id ->
                openRelatedSongWord(data, id, access, onUnlock, onWord)
            })
            CardFooter({ SongCardAudio(model, data, card, "vocabulary", access, onUnlock, open, tonal = true) }) {
                ShareableSaveAction(model, data, card, "vocabulary", item.id, !access.preview)
            }
        }
        else -> Panel {
            PhraseLearningContent(card)
            CardFooter({ SongCardAudio(model, data, card, item.type, access, onUnlock, open, tonal = true) }) {
                ShareableSaveAction(model, data, card, item.type, item.id, !access.preview)
            }
        }
    }
}

/** A highlight in a tab while "Highlights only" is on: rank and reason, then the usual card. */
@Composable internal fun HighlightedLessonCard(model: AppModel, data: JsonObject, rank: Int, item: HighlightItem,
    access: LessonAccess, onUnlock: () -> Unit, onWord: (JsonObject) -> Unit) {
    val content: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HighlightStrip(rank, item)
            SongHighlightCard(model, data, item, access, onUnlock, onWord)
        }
    }
    // Locked by the card's place in its own tab, never by its rank: highlights don't widen the preview.
    if(item.unlocked(access)) content() else LockedLessonItem(onUnlock = onUnlock) { content() }
}

private class HighlightSection(val title: String, val items: List<HighlightItem>, val tint: androidx.compose.ui.graphics.Color, val icon: Int)

/** "This song's essentials": the four lists in contract order, each a numbered list that expands to full cards. */
@Composable internal fun SongHighlightsSheet(model: AppModel, data: JsonObject, highlights: LessonHighlights,
    access: LessonAccess, onUnlock: () -> Unit, onWord: (JsonObject) -> Unit, dismiss: () -> Unit) {
    // Each list in the colour of the song page chip it comes from (LessonTabs.kt): words purple, grammar in the notes'
    // teal, expressions and sentences in the phrases' amber — the rank, title, rows and opened cards alike.
    val sections = listOf(
        HighlightSection(tr("لغت‌ها", "Words"), highlights.vocabulary, TabTint.Words, UiIcons.WordsFilled),
        HighlightSection(tr("گرامر", "Grammar"), highlights.grammar, TabTint.Notes, UiIcons.NotesFilled),
        HighlightSection(tr("اصطلاح‌ها", "Expressions"), highlights.idioms, TabTint.Phrases, UiIcons.PhrasesFilled),
        HighlightSection(tr("جمله‌ها", "Sentences"), highlights.sentences, TabTint.Phrases, UiIcons.PhrasesFilled),
    ).filter { it.items.isNotEmpty() }
    ReedanceBottomSheet(dismiss) {
        LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.88f).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 28.dp)) {
            item(key = "highlights-title") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("مهم‌ترین‌های این آهنگ", "This song's essentials"), style = MaterialTheme.typography.titleLarge)
                    Text(tr("وقت کم داری؟ فقط همین‌ها را به ترتیب یاد بگیر. برای جزئیات روی هر مورد بزن.",
                        "Short on time? Learn just these, in order. Tap an item for the full card."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            sections.forEach { section ->
                val items = section.items
                val tint = section.tint
                item(key = "highlights-${items.first().type}") {
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppIcon(section.icon, null, Modifier.size(18.dp), tint = tint)
                        Text(section.title, style = MaterialTheme.typography.titleMedium, color = tint, fontWeight = FontWeight.Bold)
                    }
                }
                itemsIndexed(items, key = { _, it -> "highlight-${it.type}-${it.id}" }) { index, item -> TabTinted(tint) {
                    var expanded by rememberSaveable(item.type, item.id) { mutableStateOf(false) }
                    val open = item.unlocked(access)
                    val row: @Composable () -> Unit = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HighlightStrip(index + 1, item, summary = true, expanded = expanded && open,
                                onClick = { if(open) expanded = !expanded else onUnlock() })
                            if(expanded && open) SongHighlightCard(model, data, item, access, onUnlock, onWord)
                        }
                    }
                    if(open) row() else LockedLessonItem(onUnlock = onUnlock) { row() }
                } }
            }
        }
    }
}
