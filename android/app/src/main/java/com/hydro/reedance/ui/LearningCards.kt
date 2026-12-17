package com.hydro.reedance.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.LessonAccess
import com.hydro.reedance.domain.LessonKinds
import com.hydro.reedance.domain.teachingVocabulary

/** A low-noise hierarchy using theme roles rather than fixed light-only pastel backgrounds. */
@Composable internal fun LearningSection(label: String, accent: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape,
        color = if(accent) colors.secondaryContainer else colors.surfaceContainerLow,
        contentColor = if(accent) colors.onSecondaryContainer else colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .4f))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PersianText(label, style = MaterialTheme.typography.labelSmall,
                color = if(accent) colors.onSecondaryContainer.copy(alpha = .8f) else colors.onSurfaceVariant)
            content()
        }
    }
}

@Composable internal fun WordLearningContent(word: JsonObject, showTables: Boolean = true, onRelatedWord: ((String) -> Unit)? = null) {
    val fa = LearningLanguage.persian
    val part = word.tr("part", fa)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { Foreign(word.s("lemma"), large = true) }
            if(part.isNotBlank()) PartOfSpeechBadge(part)
        }
        word.tr("translation", fa).takeIf { it.isNotBlank() }?.let { meaning ->
            LearningSection("معنی", accent = true) {
                PersianText(meaning, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
            }
        }
        if(listOf("ipa", "reading", "faReading").any { word.s(it).isNotBlank() }) {
            LearningSection("تلفظ نوشتاری") { WrittenPronunciation(word) }
        }
        RelatedWordSections(word, onRelatedWord)
        LearningExample(word.obj("example"))
        if(showTables) word.a("tables").forEach { LearningTable(it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun RelatedWordSections(word: JsonObject, onOpen: ((String) -> Unit)? = null) {
    for(kind in listOf("synonyms", "antonyms")) {
        val entries = word.a(kind)
        if(entries.isEmpty()) continue
        val synonyms = kind == "synonyms"
        LearningSection(if(synonyms) "مترادف‌ها" else "متضادها") {
            val colors = MaterialTheme.colorScheme
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    entries.forEach { entry ->
                        val id = entry.s("lexemeId")
                        val action = if(id.isNotBlank() && onOpen != null) Modifier.clickable { onOpen(id) } else Modifier
                        Surface(Modifier.widthIn(max = 184.dp), shape = InsetControlShape,
                            color = if(synonyms) colors.secondaryContainer else colors.surface,
                            contentColor = if(synonyms) colors.onSecondaryContainer else colors.onSurface,
                            border = if(synonyms) null else BorderStroke(1.dp, colors.outlineVariant)) {
                            Column(action.heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Foreign(entry.s("text"))
                                }
                                PersianText(entry.s("translationFa"))
                                for(field in listOf("faReading", "noteFa")) {
                                    entry.s(field).takeIf { it.isNotBlank() }?.let {
                                        PersianText(it, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun openRelatedSongWord(source: JsonObject, id: String, access: LessonAccess,
    onUnlock: () -> Unit, onOpen: (JsonObject) -> Unit) {
    val words = source.teachingVocabulary()
    val index = words.indexOfFirst { it.s("lexemeId") == id }
    if(index < 0) return
    if(index < access.limit("vocabulary")) onOpen(words[index]) else onUnlock()
}

@Composable internal fun SongWordLearningSheet(model: AppModel, source: JsonObject?, word: JsonObject,
    access: LessonAccess, onUnlock: () -> Unit, onOpen: (JsonObject) -> Unit, onDismiss: () -> Unit,
    save: @Composable () -> Unit = {}) {
    ReedanceBottomSheet(onDismissRequest = onDismiss) {
        key(word) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                WordLearningContent(word, showTables = !access.locked, onRelatedWord = source?.let { lesson ->
                    { id -> openRelatedSongWord(lesson, id, access, onUnlock, onOpen) }
                })
                CardFooter(source?.let { lesson -> { SongCardAudio(model, lesson, word, "vocabulary", access, onUnlock, tonal = true) } }) { save() }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable internal fun LearningExample(example: JsonObject) {
    val original = example.s("text")
    val translation = example.tr("translation", LearningLanguage.persian)
    if(original.isNotBlank() || translation.isNotBlank()) LearningSection("مثال در جمله") {
        if(original.isNotBlank()) Foreign(original)
        if(original.isNotBlank() && translation.isNotBlank()) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
        if(translation.isNotBlank()) PersianText(translation, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * One item of "Sentences & expressions" (Studio 1.0.74 `sentences[]`, songs and ReeView cards): its kind label (useful
 * sentence, idiom, expression, phrasal verb, slang), the text, the meaning, the word-for-word meaning when the pack has
 * one (`literalFa`/`literalEn`, idioms) and the context.
 */
@Composable internal fun PhraseLearningContent(phrase: JsonObject) {
    val fa = LearningLanguage.persian
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LessonKinds.sentenceLabel(phrase.s("kind"), fa).takeIf { it.isNotBlank() }?.let { KindLabel(it) }
        if(phrase.s("text").isNotBlank()) Foreign(phrase.s("text"), large = true)
        phrase.tr("translation", fa).takeIf { it.isNotBlank() }?.let { meaning ->
            LearningSection("معنی", accent = true) {
                PersianText(meaning, style = MaterialTheme.typography.titleMedium)
                phrase.tr("literal", fa).takeIf { it.isNotBlank() }?.let { literal ->
                    PersianText((if(fa) "کلمه‌به‌کلمه: " else "Word for word: ") + literal, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        phrase.tr("context", fa).takeIf { it.isNotBlank() }?.let { context ->
            LearningSection("کاربرد") { PersianText(context) }
        }
        LearningExample(phrase.obj("example"))
    }
}

/** The kind of a sentence or a note, small above its card (the tab's colour via TabTinted). */
@Composable internal fun KindLabel(label: String) {
    PersianText(label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
}

/**
 * A note (Studio 1.0.74 `notes[]` of a song, or a ReeView card's): its kind label, title and body, in the learning
 * language (Persian; the English fields only when learning in English or when the Persian one is missing).
 */
@Composable internal fun LessonNoteContent(note: JsonObject) {
    val fa = LearningLanguage.persian
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LessonKinds.noteLabel(note.s("kind"), fa).takeIf { it.isNotBlank() }?.let { KindLabel(it) }
        PersianText(learningFa(note, "title"), style = MaterialTheme.typography.titleLarge)
        learningFa(note, "body").takeIf { it.isNotBlank() }?.let { PersianText(it) }
    }
}
