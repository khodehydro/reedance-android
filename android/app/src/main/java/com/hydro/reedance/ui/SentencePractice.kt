package com.hydro.reedance.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.Grade
import com.hydro.reedance.domain.isForeignLyric
import com.hydro.reedance.domain.foreignLyricIds
import com.hydro.reedance.domain.teachingVocabulary
import com.hydro.reedance.domain.normalizeAnswer

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun SentenceOrder(question: JsonObject, order: List<String>, answer: List<String>, result: Grade?, busy: Boolean, distractors: Map<String, String> = emptyMap(), persianAnswer: Boolean = false, onAnswer: (List<String>) -> Unit) {
    val chunks = question.a("chunks")
    val labels = chunks.associate { it.s("id") to it.s("text") } + distractors
    val editable = result == null && !busy
    val background = when(result?.correct) {
        true -> androidx.compose.ui.graphics.Color(0xFF176B3A)
        false -> androidx.compose.ui.graphics.Color(0xFFA82232)
        null -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val foreground = if(result != null) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.onSurface
    CompositionLocalProvider(LocalLayoutDirection provides if(persianAnswer) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = background, contentColor = foreground) {
            FlowRow(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // The hint sits centred: the box may be laid out left to right (an English sentence) under a Persian hint.
                if(answer.isEmpty()) Text(tr("جمله رو اینجا بساز", "Build your sentence here"), Modifier.fillMaxWidth().padding(12.dp),
                    color = foreground.copy(alpha = .6f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                answer.forEachIndexed { index, id ->
                    PressOutlinedButton({ onAnswer(answer.filterIndexed { i, _ -> i != index }) }, enabled = editable,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = foreground, disabledContentColor = foreground),
                        shape = NestedTileShape) {
                        Text(labels.getValue(id))
                    }
                }
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            order.filter { it !in answer }.forEach { id ->
                PressOutlinedButton({ onAnswer(answer + id) }, enabled = editable && answer.size < chunks.size, shape = NestedTileShape) {
                    Text(labels.getValue(id))
                }
            }
        }
    }
}

/** Use supplied full translations; never invent a translation or reveal an explanation as a hint. */
internal fun typingSentenceMeaning(question: JsonObject, lesson: JsonObject, fa: Boolean = LearningLanguage.persian): String {
    question.tr("translation", fa).takeIf { it.isNotBlank() }?.let { return it }
    question.tr("contextTranslation", fa).takeIf { it.isNotBlank() }?.let { return it }
    val context = question.s("context")
    val candidates = question.strings("accepted").map { context.replace(Regex("_{2,}"), it) } + context
    val normalized = candidates.map { normalizeAnswer(it) }.toSet()
    val examples = lesson.teachingVocabulary().map { it.obj("example") }
    val foreign = lesson.foreignLyricIds()
    val lines = lesson.a("lyrics").filterNot(lesson::isForeignLyric) +
        lesson.a("sentences").filterNot { it.s("lineId") in foreign } + examples // idioms and expressions are in sentences (1.0.74)
    return lines.firstOrNull { normalizeAnswer(it.s("text")) in normalized && it.tr("translation", fa).isNotBlank() }
        ?.tr("translation", fa).orEmpty()
}
