package com.hydro.reedance.domain

/**
 * Studio 1.0.74 kinds of a lesson's "Sentences & expressions" (`sentences[].kind`) and "Notes" (`notes[].kind`), with
 * the desktop's labels exactly (`SENTENCE_KIND_LABELS` / `NOTE_KIND_LABELS` in src/shared/types.ts), in their order.
 * Songs and ReeView cards share both lists (REEVIEW_ANDROID_FA.md §4.2).
 */
internal object LessonKinds {
    /** Sentence kinds: Persian and English label. */
    val sentences: Map<String, Pair<String, String>> = linkedMapOf(
        "sentence" to ("جملهٔ کاربردی" to "Useful sentence"),
        "idiom" to ("اصطلاح" to "Idiom"),
        "expression" to ("عبارت ثابت" to "Expression"),
        "phrasalVerb" to ("فعل عبارتی" to "Phrasal verb"),
        "slang" to ("عامیانه" to "Slang"),
    )

    /** Note kinds: Persian and English label. */
    val notes: Map<String, Pair<String, String>> = linkedMapOf(
        "culture" to ("نکتهٔ فرهنگی" to "Culture"),
        "background" to ("پیش‌زمینه" to "Background"),
        "colloquial" to ("محاوره و شکسته" to "Colloquial"),
        "pronunciation" to ("تلفظ" to "Pronunciation"),
        "usage" to ("کاربرد واقعی" to "Usage"),
        "mistake" to ("اشتباه رایج فارسی‌زبان‌ها" to "Common mistake"),
        "humor" to ("شوخی و طعنه" to "Humor"),
        "listening" to ("شنیدن (وصل‌گویی، حذف)" to "Listening"),
    )

    /** The label of a sentence [kind] ("" for an unknown one; the schema refuses those). */
    fun sentenceLabel(kind: String, fa: Boolean): String = sentences[kind]?.let { if(fa) it.first else it.second }.orEmpty()

    /** The label of a note [kind] ("" for an unknown one). */
    fun noteLabel(kind: String, fa: Boolean): String = notes[kind]?.let { if(fa) it.first else it.second }.orEmpty()

    /** The sentence kinds present in [items], in the label order (the filter chips of the sentences tab), with their counts. */
    fun sentenceKindsIn(items: List<com.google.gson.JsonObject>): List<Pair<String, Int>> {
        val counts = items.groupingBy { it.get("kind")?.takeIf { k -> k.isJsonPrimitive }?.asString.orEmpty() }.eachCount()
        return sentences.keys.mapNotNull { kind -> counts[kind]?.let { kind to it } }
    }
}
