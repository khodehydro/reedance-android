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
 */
internal object BidiText {
    const val LRM = '\u200E'
    private const val SENTENCE_END = "?!.…"

    private fun direction(ch: Char) = Character.getDirectionality(ch)
    fun isRtl(ch: Char): Boolean = direction(ch).let {
        it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
    }
    fun isLtr(ch: Char): Boolean = direction(ch) == Character.DIRECTIONALITY_LEFT_TO_RIGHT

    /** True when the text contains any Persian/Arabic (strong RTL) letter. */
    fun hasRtl(text: CharSequence): Boolean = text.any(::isRtl)

    /**
     * Direction like HTML `dir="auto"` (what Studio uses): the first strong letter decides; digits, punctuation and
     * «» are neutral; text without any strong letter is LTR. Song class check texts may be Persian or the song's
     * language (SONG_CLASS_FA.md §4.11).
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
