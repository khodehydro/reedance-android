package com.hydro.reedance.domain

/**
 * Display helpers for paragraphs that mix Persian with English.
 *
 * A paragraph's direction comes from its own text: any Persian/Arabic letter makes it RTL, otherwise it is
 * LTR. Forcing RTL on a purely English sentence moves its trailing punctuation or blank to the wrong end
 * ("?What does it mean", "___ make this desert").
 *
 * Inside an RTL paragraph, the Unicode bidi algorithm gives neutral characters at the edge of an English
 * phrase to the Persian side. That is right for Persian punctuation such as `:` or `«»`, but it separates
 * an English phrase from its own blank (`___`) and from the `?`, `!`, `.` or `…` that end it. Invisible
 * left-to-right marks (U+200E) keep those with the English words. The visible text is unchanged.
 *
 * The opposite also happens: a Persian separator between two English stretches ("hear ___ calling: I یا me؟") is given
 * to the English side, so the two stretches merge into one left-to-right run ("hear ___ calling: I") and the Persian
 * sentence reads out of order. An invisible right-to-left mark (U+200F) after such a separator keeps it Persian.
 */
internal object BidiText {
    const val LRM = '\u200E'
    const val RLM = '\u200F'
    private const val PERSIAN_COMMA = '\u060C'
    private const val SENTENCE_END = "?!.…"

    private fun direction(ch: Char) = Character.getDirectionality(ch)
    fun isRtl(ch: Char): Boolean = direction(ch).let {
        it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
    }
    fun isLtr(ch: Char): Boolean = direction(ch) == Character.DIRECTIONALITY_LEFT_TO_RIGHT

    /** True when the text contains any Persian/Arabic (strong RTL) letter. */
    fun hasRtl(text: CharSequence): Boolean = text.any(::isRtl)

    // Directional isolates (Unicode 6.3): a value placed inside a sentence of the other language keeps its own
    // order and does not pull the sentence's punctuation or numbers to its side. Invisible.
    const val LRI = '\u2066'
    const val RLI = '\u2067'
    const val FSI = '\u2068'
    const val PDI = '\u2069'

    /**
     * Paragraph direction of one line of mixed text, the rule used everywhere in the app:
     * - any Persian/Arabic letter: RTL. Persian is the language that hosts English words and phrases
     *   («کلمهٔ hello یعنی سلام», "Can't help it — «کمک» اینجا معنی نمی‌دهد");
     * - otherwise any Latin (strong LTR) letter: LTR, so an English sentence keeps its "?" and "." at its own end
     *   even in the Persian interface;
     * - no letters at all (digits, symbols): null, i.e. the interface direction.
     * Text inside isolates ([isolate]) is skipped: an English sentence with a Persian name in it stays English.
     */
    fun lineRtl(line: CharSequence): Boolean? {
        var depth = 0
        var ltr = false
        for(c in line) {
            when(c) {
                LRI, RLI, FSI -> depth++
                PDI -> if(depth > 0) depth--
                else -> if(depth == 0) {
                    if(isRtl(c)) return true
                    if(!ltr && isLtr(c)) ltr = true
                }
            }
        }
        return if(ltr) false else null
    }

    /**
     * Paragraph direction of one line whose language is known — a question card's wording or an answer option:
     * - [persian] wording hosts English words and phrases: any Persian letter makes the line RTL (as [lineRtl]),
     *   so «quiet در متن یعنی چی؟» stays a right-to-left sentence that starts with an English word;
     * - English wording that quotes a Persian word stays LTR ("Which word means «آرام»?" keeps its "?" at its
     *   end); only a line of Persian letters alone (a meaning on its own line) is RTL.
     */
    fun paragraphRtl(line: CharSequence, persian: Boolean = true): Boolean =
        if(persian) hasRtl(line) else hasRtl(line) && line.none(::isLtr)

    /**
     * Wraps a value (a name, a title) that is placed into a sentence: the value is laid out in its own direction
     * and does not decide or disturb the direction of the sentence around it.
     */
    fun isolate(text: String): String = when {
        text.isEmpty() -> text
        hasRtl(text) -> "$RLI$text$PDI"
        else -> "$LRI$text$PDI"
    }

    /**
     * Ready-to-show form of a single line for [lineRtl] RTL lines: English-owned blanks and end marks are
     * anchored ([anchorLatin]). Other lines are returned unchanged.
     */
    fun display(text: String): String =
        if(!hasRtl(text) || text.none(::isLtr)) text
        else text.split('\n').joinToString("\n") { if(lineRtl(it) == true) anchorLatin(it) else it }

    /**
     * Direction like HTML `dir="auto"` (what Studio uses): the first strong letter decides; digits, punctuation and
     * «» are neutral; text without any strong letter is LTR. Teacher-voice question texts may be Persian or the song's
     * language (SONG_VOICES_FA.md).
     */
    fun autoRtl(text: CharSequence): Boolean {
        for(c in text) { if(isRtl(c)) return true; if(isLtr(c)) return false }
        return false
    }

    /** Strong direction of the nearest letter before [index] (exclusive); null when none. */
    private fun strongBefore(text: String, index: Int): Boolean? {
        for(i in index - 1 downTo 0) { val c = text[i]; if(isRtl(c)) return true; if(isLtr(c)) return false }
        return null
    }

    /** Strong direction of the nearest letter at or after [index]; null when none. */
    private fun strongAfter(text: String, index: Int): Boolean? {
        for(i in index until text.length) { val c = text[i]; if(isRtl(c)) return true; if(isLtr(c)) return false }
        return null
    }

    /** True when [index] is inside «…» or a pair of straight or curly double quotes. */
    private fun insideQuote(text: String, index: Int): Boolean {
        val before = text.substring(0, index)
        val guillemets = before.count { it == '«' } > before.count { it == '»' }
        val curly = before.count { it == '“' } > before.count { it == '”' }
        return guillemets || curly || before.count { it == '"' } % 2 == 1
    }

    /**
     * Anchor English-owned neutrals to their English phrase inside one RTL paragraph (no line breaks).
     * LTR paragraphs and text without English letters are returned unchanged.
     */
    fun anchorLatin(line: String): String {
        if(!hasRtl(line) || line.none(::isLtr)) return line
        val out = StringBuilder(line.length + 8)
        var i = 0
        while(i < line.length) {
            val c = line[i]
            when {
                // A gap-fill blank next to English words belongs to that English sentence.
                c == '_' -> {
                    var end = i
                    while(end < line.length && line[end] == '_') end++
                    val english = strongBefore(line, i) == false || strongAfter(line, end) == false
                    if(english) out.append(LRM).append(line, i, end).append(LRM) else out.append(line, i, end)
                    i = end
                }
                // "hear ___ calling: I یا me؟": a colon (followed by a space) or a Persian comma between two English
                // stretches separates them in the Persian sentence — unless it's inside a quote, where it's English.
                (c == ':' && line.getOrNull(i + 1)?.isWhitespace() == true && !insideQuote(line, i)) || c == PERSIAN_COMMA -> {
                    out.append(c)
                    if(strongBefore(line, i) == false && strongAfter(line, i + 1) == false) out.append(RLM)
                    i++
                }
                // "save me? …" / "found me. …": the English phrase keeps its own ending when Persian follows.
                c in SENTENCE_END -> {
                    var end = i
                    while(end < line.length && line[end] in SENTENCE_END) end++
                    val previous = line.getOrNull(i - 1)
                    val afterEnglish = previous != null && (isLtr(previous) || previous == '_')
                    out.append(line, i, end)
                    if(afterEnglish && strongAfter(line, end) == true) out.append(LRM)
                    i = end
                }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString()
    }
}
