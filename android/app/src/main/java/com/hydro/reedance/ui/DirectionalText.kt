package com.hydro.reedance.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.basicMarquee
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import com.hydro.reedance.domain.BidiText
import com.hydro.reedance.domain.PersianDigits
import androidx.compose.foundation.text.InlineTextContent

/*
 * Mixed Persian/English text, app wide.
 *
 * Compose lays every paragraph out in the *interface* direction unless told otherwise. A Persian sentence that
 * starts with an English phrase was therefore laid out LTR in the English interface («» and "—" landed on the
 * wrong side, the Persian part read backwards), and an English line in the Persian interface lost its "?" to the
 * other end.
 *
 * These `Text` overloads live in the `ui` package, so they take precedence over `androidx.compose.material3.Text`
 * for every screen here (same-package declarations win over star imports; do not import material3.Text
 * explicitly). Each line gets its direction from its own letters ([BidiText.lineRtl]): Persian hosts English,
 * plain English stays LTR, digits/symbols follow the interface. Alignment is unchanged: Start/End keep meaning
 * the interface's start/end, so layouts do not move; only the reading order inside the line is fixed.
 *
 * A caller that sets `textDirection` itself, or passes text with its own paragraph styles ([PersianText]),
 * is left untouched. Values placed into sentences of the other language should be wrapped with
 * [BidiText.isolate].
 *
 * In the Persian interface the digits are Persian too ([PersianDigits.localize]): Persian and number-only lines get
 * ۰…۹, English lines and codes like "B1" keep theirs. Same length, so layout offsets do not move.
 */

/** [text] with Persian digits in the Persian interface ([PersianDigits.localize]); unchanged in English. */
@Composable internal fun localDigits(text: String): String {
    val fa = LocalFa.current
    return remember(text, fa) { if(fa) PersianDigits.localize(text) else text }
}

/** Styled text with Persian digits in the Persian interface; spans keep their offsets (same length). */
@Composable private fun localDigits(text: AnnotatedString): AnnotatedString {
    val fa = LocalFa.current
    return remember(text, fa) {
        val shown = if(fa) PersianDigits.localize(text.text) else text.text
        // Annotations (inline content, links) would be lost by rebuilding, so such text is left as it is.
        if(shown == text.text || text.getStringAnnotations(0, text.length).isNotEmpty()) text
        else AnnotatedString(shown, text.spanStyles, text.paragraphStyles)
    }
}

/** Interface-relative alignment made absolute, so a different paragraph direction does not move the text. */
private fun absoluteAlign(align: TextAlign, layout: LayoutDirection): TextAlign = when(align) {
    TextAlign.Unspecified, TextAlign.Start -> if(layout == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
    TextAlign.End -> if(layout == LayoutDirection.Rtl) TextAlign.Left else TextAlign.Right
    else -> align
}

private fun directionOf(rtl: Boolean) = if(rtl) TextDirection.Rtl else TextDirection.Ltr

/** How one text should be laid out: a single direction, or one per line when its lines differ. */
private class DirectionPlan(val single: TextDirection?, val perLine: List<Boolean?>?)

private fun planDirections(text: String, layout: LayoutDirection): DirectionPlan? {
    val lines = text.split('\n')
    val rtl = lines.map(BidiText::lineRtl)
    if(rtl.all { it == null }) return null
    val interfaceRtl = layout == LayoutDirection.Rtl
    val resolved = rtl.map { it ?: interfaceRtl }
    return if(resolved.distinct().size == 1) DirectionPlan(directionOf(resolved.first()), null) else DirectionPlan(null, rtl)
}

/** Adds one paragraph direction per line (lines without letters keep the interface direction). */
private fun withLineDirections(text: AnnotatedString, perLine: List<Boolean?>): AnnotatedString = buildAnnotatedString {
    append(text)
    var start = 0
    text.text.split('\n').forEachIndexed { index, line ->
        // Like bidiParagraphs: a line's range includes its own line break.
        val end = minOf(start + line.length + 1, text.length)
        perLine.getOrNull(index)?.let { rtl -> if(line.isNotEmpty()) addStyle(ParagraphStyle(textDirection = directionOf(rtl)), start, end) }
        start = end
    }
}

@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    StringText(localDigits(text), modifier, color, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration,
        textAlign, lineHeight, overflow, softWrap, maxLines, minLines, onTextLayout, style)
}

@Composable
private fun StringText(
    text: String,
    modifier: Modifier,
    color: Color,
    fontSize: TextUnit,
    fontStyle: FontStyle?,
    fontWeight: FontWeight?,
    fontFamily: FontFamily?,
    letterSpacing: TextUnit,
    textDecoration: TextDecoration?,
    textAlign: TextAlign?,
    lineHeight: TextUnit,
    overflow: TextOverflow,
    softWrap: Boolean,
    maxLines: Int,
    minLines: Int,
    onTextLayout: ((TextLayoutResult) -> Unit)?,
    style: TextStyle,
) {
    val layout = LocalLayoutDirection.current
    val plan = remember(text, layout, style.textDirection) {
        if(style.textDirection != TextDirection.Unspecified) null else planDirections(text, layout)
    }
    if(plan == null) {
        androidx.compose.material3.Text(text, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
            fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration,
            textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
            onTextLayout = onTextLayout, style = style)
        return
    }
    val align = absoluteAlign(textAlign ?: style.textAlign, layout)
    // Offsets matter to callers that read the layout, so only plain display text gets the invisible anchors.
    val shown = remember(text, onTextLayout == null) { if(onTextLayout == null) BidiText.display(text) else text }
    val perLine = plan.perLine
    if(perLine == null) {
        androidx.compose.material3.Text(shown, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
            fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration,
            textAlign = align, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
            onTextLayout = onTextLayout, style = style.copy(textDirection = plan.single ?: TextDirection.Unspecified))
    } else {
        // display() only inserts marks inside lines, so the line structure (and plan.perLine) still matches.
        val paragraphs = remember(shown, perLine) { withLineDirections(AnnotatedString(shown), perLine) }
        androidx.compose.material3.Text(paragraphs, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
            fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration,
            textAlign = align, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
            onTextLayout = onTextLayout ?: {}, style = style)
    }
}

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) {
    val text = localDigits(text)
    val layout = LocalLayoutDirection.current
    // Styled text keeps its characters (spans and click offsets stay valid); only paragraph directions are added.
    val plan = remember(text, layout, style.textDirection) {
        if(style.textDirection != TextDirection.Unspecified || text.paragraphStyles.isNotEmpty()) null
        else planDirections(text.text, layout)
    }
    val align = if(plan == null) textAlign else absoluteAlign(textAlign ?: style.textAlign, layout)
    val shown = remember(text, plan) { plan?.perLine?.let { withLineDirections(text, it) } ?: text }
    val shownStyle = plan?.single?.let { style.copy(textDirection = it) } ?: style
    androidx.compose.material3.Text(shown, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
        fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration,
        textAlign = align, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
        inlineContent = inlineContent, onTextLayout = onTextLayout, style = shownStyle)
}

/**
 * For text that should also be *aligned* by its own letters (what `TextDirection.Content` does), but with the app's
 * line rule instead of the first letter: a Persian line that starts with an English word is still RTL.
 */
internal fun contentDirection(text: CharSequence): TextDirection = when(BidiText.lineRtl(text)) {
    true -> TextDirection.Rtl
    false -> TextDirection.Ltr
    null -> TextDirection.Content
}

/**
 * One line that scrolls sideways on its own when it doesn't fit (a long song name in the mini players); short text
 * just sits still. It scrolls in the text's own direction: a Persian name starts from its beginning on the right.
 */
@Composable
internal fun MarqueeText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    val rtl = remember(text) { BidiText.lineRtl(text) } ?: (LocalLayoutDirection.current == LayoutDirection.Rtl)
    CompositionLocalProvider(LocalLayoutDirection provides if(rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Text(text, modifier.basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 1600, initialDelayMillis = 1600),
            color = color, fontWeight = fontWeight, maxLines = 1, softWrap = false, style = style)
    }
}
