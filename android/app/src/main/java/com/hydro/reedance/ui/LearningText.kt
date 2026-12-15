package com.hydro.reedance.ui

import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import com.hydro.reedance.domain.BidiText

// Screens that opt in (the song quiz) align song-language fields such as Foreign() lines and table
// cells by their own text instead of forcing LTR/centre. PersianText always aligns each paragraph by its text.
internal val LocalOwnTextAlignment = staticCompositionLocalOf { false }

private val rtlParagraph = ParagraphStyle(textDirection = TextDirection.Rtl, textAlign = TextAlign.Right)
private val ltrParagraph = ParagraphStyle(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left)

/**
 * Teaching text that may mix Persian and English, even within one line. Each paragraph takes its direction
 * from its own letters (any Persian letter: RTL, right-aligned; otherwise LTR, left-aligned), and English
 * phrases inside Persian lines keep their own blanks and end punctuation ([BidiText.anchorLatin]).
 * [persian] = false: the text is English wording that may quote a Persian word ([BidiText.paragraphRtl]).
 */
internal fun bidiParagraphs(text: String, persian: Boolean = true): AnnotatedString = buildAnnotatedString {
    val lines = text.split('\n')
    lines.forEachIndexed { index, raw ->
        val rtl = BidiText.paragraphRtl(raw, persian)
        val line = if(rtl) BidiText.anchorLatin(raw) else raw
        val start = length
        append(line)
        if(index < lines.lastIndex) append('\n')
        // Unicode bidi still orders the English and Persian runs within each paragraph.
        if(length > start) addStyle(if(rtl) rtlParagraph else ltrParagraph, start, length)
    }
}

/** [persian]: the wording's language when it's known (a question in English may quote a Persian word). */
@Composable internal fun PersianText(text: String, modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current, color: Color = Color.Unspecified, fillWidth: Boolean = true, persian: Boolean = true) {
    val width = if(fillWidth) modifier.fillMaxWidth() else modifier
    val paragraphs = remember(text, persian) { bidiParagraphs(text, persian) }
    Text(paragraphs, width, color = color, style = style)
}

/** Direction for mixed table cells: explicit exporter direction wins; otherwise inspect actual text. */
internal fun learningCellRtl(text: String, explicit: String = "", persian: Boolean = true): Boolean = when(explicit) {
    "rtl" -> true
    "ltr" -> false
    else -> BidiText.paragraphRtl(text, persian)
}

@Composable internal fun LearningCell(text: String, explicit: String, style: TextStyle, modifier: Modifier = Modifier.width(152.dp)) {
    val rtl = learningCellRtl(text, explicit)
    val directional = LocalOwnTextAlignment.current
    Text(if(rtl) BidiText.anchorLatin(text) else text, modifier.then(if(directional) Modifier.fillMaxWidth() else Modifier).padding(12.dp),
        style = style.forIpa(text).copy(textDirection = if(rtl) TextDirection.Rtl else TextDirection.Ltr,
            textAlign = if(!directional) TextAlign.Center else if(rtl) TextAlign.Right else TextAlign.Left))
}

/** The answer is in the song language (currently LTR), never mirrored by an RTL interface. */
@Composable internal fun PracticeTypingField(value: String, enabled: Boolean, onValueChange: (String) -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
    ) {
        OutlinedTextField(value, onValueChange, Modifier.fillMaxWidth(), enabled = enabled && LocalDeckInteractive.current,
            label = { Text(tr("پاسخ", "Answer")) },
            shape = InsetControlShape, singleLine = true,
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left))
    }
}
