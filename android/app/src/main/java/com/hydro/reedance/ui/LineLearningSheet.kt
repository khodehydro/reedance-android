package com.hydro.reedance.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.LessonAccess
import com.hydro.reedance.domain.lineLearning
import kotlinx.coroutines.launch

@Composable internal fun LineLearningSheet(model: AppModel, lesson: JsonObject, line: JsonObject, access: LessonAccess, onUnlock: () -> Unit, onWord: (JsonObject) -> Unit, dismiss: () -> Unit) {
    val learning = remember(lesson, line, access) { lineLearning(lesson, line, access) }
    // Four tabs (LINE_LEARNING_SHEET_FA.md, Studio 1.0.74), each in its song tab's colour.
    val labels = listOf(tr("گرامر", "Grammar"), tr("نکته‌ها", "Notes"), tr("جمله‌ها و اصطلاحات", "Sentences & expressions"), tr("لغات", "Words"))
    val tints = listOf(TabTint.Grammar, TabTint.Notes, TabTint.Expressions, TabTint.Words)
    val pager = rememberPagerState(initialPage = learning.firstTab) { labels.size }
    val scope = rememberCoroutineScope()
    ReedanceBottomSheet(dismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.8f).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("یادگیری این خط", "Learn this line"), style = MaterialTheme.typography.titleLarge)
            Foreign(line.s("text"), large = true)
            PersianText(line.tr("translation", LearningLanguage.persian),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExpandedPillTabs(labels.zip(tints) { label, tint -> PillOption(label, color = tint) }, pager.currentPage) { target ->
                scope.launch { pager.animateScrollToPage(target) }
            }
            HorizontalPager(pager, modifier = Modifier.fillMaxWidth().weight(1f)) { page -> TabTinted(tints[page]) { // each page in its tab chip's colour (ColorTabs.kt)
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)) {
                    when(page) {
                        0 -> items(learning.grammar) { note -> LearningNote(note, audio = { SongCardAudio(model, lesson, note, "grammar", access, onUnlock, page == pager.currentPage, tonal = true) }) { ShareableSaveAction(model, lesson, note, "grammar", note.s("id"), !access.locked) } }
                        1 -> items(learning.notes) { note -> Panel {
                            LessonNoteContent(note)
                            CardFooter({ SongCardAudio(model, lesson, note, "notes", access, onUnlock, page == pager.currentPage, tonal = true) }) {
                                ShareableSaveAction(model, lesson, note, "notes", note.s("id"), !access.locked)
                            }
                        } }
                        2 -> items(learning.sentences) { phrase -> Panel {
                            PhraseLearningContent(phrase)
                            CardFooter({ SongCardAudio(model, lesson, phrase, "sentences", access, onUnlock, page == pager.currentPage, tonal = true) }) {
                                ShareableSaveAction(model, lesson, phrase, "sentences", phrase.s("id"), !access.locked)
                            }
                        } }
                        else -> items(learning.words) { word -> Panel {
                            WordLearningContent(word, showTables = !access.locked, onRelatedWord = { id ->
                                openRelatedSongWord(lesson, id, access, { dismiss(); onUnlock() }, onWord)
                            })
                            CardFooter({ SongCardAudio(model, lesson, word, "vocabulary", access, onUnlock, page == pager.currentPage, tonal = true) }) {
                                if(word.s("lexemeId").isNotBlank()) ShareableSaveAction(model, lesson, word, "vocabulary", word.s("lexemeId"), !access.locked)
                            }
                        } }
                    }
                    val empty = when(page) {
                        0 -> learning.grammar.isEmpty()
                        1 -> learning.notes.isEmpty()
                        2 -> learning.sentences.isEmpty()
                        else -> learning.words.isEmpty()
                    }
                    if(empty) item { Text(tr("برای این خط در این بخش محتوایی در دسترس نیست.", "Nothing is available for this line in this section."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }}
        }
    }
}
