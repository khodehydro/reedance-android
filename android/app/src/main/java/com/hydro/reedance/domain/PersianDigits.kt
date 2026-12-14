package com.hydro.reedance.domain

/**
 * Persian digits (۰…۹) for the Persian interface, applied app wide by the `ui.Text` overloads.
 *
 * The rule, per line:
 * - a line with a Persian letter, or with no letters at all ("3:20", "12", "+13"), shows Persian digits;
 * - a line in another script (English or any non-Persian letters: a song title such as "7 Rings", a lyric, an
 *   example sentence) keeps its own Western digits, because the number belongs to that text;
 * - a digit run written against a Latin letter ("B1", "MP3", "4K", an invite code "RD3K9X2A") is part of that word
 *   and is kept as it is, also inside a Persian line.
 * Text inside directional isolates ([BidiText.isolate]) does not decide the line, like [BidiText.lineRtl].
 *
 * Extended Arabic-Indic digits have the same bidi class as 0…9 (EN) and are single UTF-16 units, so line direction,
 * text length and every span/click offset stay exactly the same.
 */
internal object PersianDigits {
    private const val DIGITS = "۰۱۲۳۴۵۶۷۸۹"

    private fun latinLetter(c: Char) = c.isLetter() && !BidiText.isRtl(c)

    /** True when this line's digits should be Persian (see the class rule). */
    private fun localizes(line: CharSequence): Boolean {
        var depth = 0
        var latin = false
        for(c in line) {
            when(c) {
                BidiText.LRI, BidiText.RLI, BidiText.FSI -> depth++
                BidiText.PDI -> if(depth > 0) depth--
                else -> if(depth == 0) {
                    if(BidiText.isRtl(c)) return true
                    if(latinLetter(c)) latin = true
                }
            }
        }
        return !latin
    }

    private fun localizeLine(line: String): String {
        if(line.none { it in '0'..'9' } || !localizes(line)) return line
        val out = StringBuilder(line)
        var i = 0
        while(i < line.length) {
            if(line[i] !in '0'..'9') { i++; continue }
            var end = i
            while(end < line.length && line[end] in '0'..'9') end++
            val attached = (i > 0 && latinLetter(line[i - 1])) || (end < line.length && latinLetter(line[end]))
            if(!attached) for(k in i until end) out.setCharAt(k, DIGITS[line[k] - '0'])
            i = end
        }
        return out.toString()
    }

    /** [text] with Persian digits where the rule asks for them; the same length as [text]. */
    fun localize(text: String): String =
        if(text.none { it in '0'..'9' }) text
        else text.split('\n').joinToString("\n", transform = ::localizeLine)

    /** Every 0…9 as ۰…۹, no rule: for values that are always shown in Persian (a count on a badge). */
    fun all(text: String): String = text.map { if(it in '0'..'9') DIGITS[it - '0'] else it }.joinToString("")
}
