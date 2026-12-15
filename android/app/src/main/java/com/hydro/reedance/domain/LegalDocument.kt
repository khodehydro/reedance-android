package com.hydro.reedance.domain

/**
 * The privacy policy and terms of use (`assets/legal/terms_privacy_fa.txt` / `_en.txt`), a plain text format:
 * `# ` the title, `@ ` the version line, `## ` a section, `### ` a sub-section, `- ` a list item, any other line a
 * paragraph; blank lines are skipped. The Persian text is the binding one (its last section says so).
 */
internal sealed class LegalBlock {
    abstract val text: String
    data class Title(override val text: String) : LegalBlock()
    data class Meta(override val text: String) : LegalBlock()
    data class Section(override val text: String) : LegalBlock()
    data class SubSection(override val text: String) : LegalBlock()
    data class Item(override val text: String) : LegalBlock()
    data class Paragraph(override val text: String) : LegalBlock()
}

internal object LegalDocument {
    const val PersianAsset = "legal/terms_privacy_fa.txt"
    const val EnglishAsset = "legal/terms_privacy_en.txt"

    fun asset(persian: Boolean): String = if(persian) PersianAsset else EnglishAsset

    fun parse(source: String): List<LegalBlock> = source.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
        when {
            line.startsWith("### ") -> LegalBlock.SubSection(line.removePrefix("### ").trim())
            line.startsWith("## ") -> LegalBlock.Section(line.removePrefix("## ").trim())
            line.startsWith("# ") -> LegalBlock.Title(line.removePrefix("# ").trim())
            line.startsWith("@ ") -> LegalBlock.Meta(line.removePrefix("@ ").trim())
            line.startsWith("- ") -> LegalBlock.Item(line.removePrefix("- ").trim())
            else -> LegalBlock.Paragraph(line)
        }
    }.toList()
}

/**
 * The user's explicit acceptance: setup's sign-in step can't send the code until the box is ticked, and the accepted
 * [CurrentVersion] with its time is kept on the device (a record of consent). Raise [CurrentVersion] together with
 * the version line of both texts when the terms change.
 */
internal object LegalConsent {
    const val CurrentVersion = 1
    private const val Prefs = "reedance_legal"

    fun acceptedVersion(context: android.content.Context): Int =
        context.getSharedPreferences(Prefs, android.content.Context.MODE_PRIVATE).getInt("accepted_version", 0)

    fun accepted(context: android.content.Context): Boolean = acceptedVersion(context) >= CurrentVersion

    fun accept(context: android.content.Context, nowMs: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(Prefs, android.content.Context.MODE_PRIVATE).edit()
            .putInt("accepted_version", CurrentVersion).putLong("accepted_at_ms", nowMs).apply()
    }
}
