package com.hydro.reedance.install

import com.google.gson.JsonObject
import com.hydro.reedance.contract.PackVerifier
import com.hydro.reedance.data.*

/**
 * Teaching languages (docs/interop/TEACHING_LANGUAGES_FA.md, Studio 1.0.75): a song pack may carry up to ten
 * `lang-XX.json` entries next to `lesson.json`. Each one is a whole lesson whose `*Fa` slots hold language XX; the
 * `*En` slots stay English. Persian and English are the base lesson itself, so they never need a file.
 *
 * A language file never decides whether a pack installs: [StrictPackZip] only checks its name, size and count, and
 * the file is checked when it is opened ([select]). A broken one falls back to `lesson.json` without a word to the
 * learner (§6), and is logged for debugging.
 */
object TeachingLanguages {
    /** §7: at most ten language files in one pack. */
    const val MAX_ENTRIES = 10
    private val entry = Regex("lang-([a-z]{2,3})\\.json")
    /** Persian travels in the base `*Fa` slots and English in the base `*En` slots. */
    private val base = setOf("fa", "en")

    fun isEntry(name: String) = entry.matches(name)
    /** The language code of a `lang-XX.json` entry name, or null for any other name. */
    fun code(name: String): String? = entry.matchEntire(name)?.groupValues?.get(1)
    fun fileName(language: String) = "lang-$language.json"

    /** Languages offered by an installed pack: its `lang-XX.json` file names (the catalog has no list yet, §8). */
    fun available(names: Iterable<String>): List<String> = names.mapNotNull(::code).filter { it !in base }.distinct().sorted()

    /**
     * The lesson to show and which slot to read, for the learner's teaching [language]:
     * - `fa` → `lesson.json`, `*Fa`;
     * - `en` → `lesson.json`, `*En`;
     * - `X` with a sound `lang-X.json` → that file as the whole lesson, `*Fa` (= text in X);
     * - `X` with no file, or a broken one → `lesson.json`, `*En` (the best fallback for someone who does not read
     *   Persian). A broken file is reported to [log]; the pack is never refused because of it.
     */
    fun select(baseLesson: JsonObject, language: String, version: Long, validator: LessonValidation,
        read: (String) -> ByteArray?, log: (String) -> Unit = {}): TeachingLesson {
        if(language == "fa") return TeachingLesson(baseLesson, null, persianSlots = true)
        if(language == "en" || code(fileName(language)) == null) return TeachingLesson(baseLesson, null, persianSlots = false)
        val name = fileName(language)
        val bytes = try { read(name) } catch(e: Exception) { log("$name: ${e.message}"); null }
            ?: return TeachingLesson(baseLesson, null, persianSlots = false)
        return try {
            val lesson = PackVerifier.strictJson(bytes, 4 * 1024 * 1024)
            validator.validate(lesson); validator.semantics(lesson); validator.release(lesson, version)
            sameSong(baseLesson, lesson)?.let { problem -> throw IllegalArgumentException(problem) }
            TeachingLesson(lesson, language, persianSlots = true)
        } catch(e: Exception) {
            log("$name: ${e.message}")
            TeachingLesson(baseLesson, null, persianSlots = false)
        }
    }

    /**
     * A language file must be the same song as the base: identity (§6), the lines in the same order (their timings come
     * from the base timeline, §1) and the very media files of the pack. Null when it is; otherwise the reason.
     */
    fun sameSong(base: JsonObject, lesson: JsonObject): String? {
        for(key in listOf("songId", "targetLanguage", "locale")) {
            if(lesson.s(key) != base.s(key)) return "$key differs from lesson.json"
        }
        if(lesson.a("lyrics").map { it.s("id") } != base.a("lyrics").map { it.s("id") }) return "lyric line ids differ from lesson.json"
        if(lesson.get("media") != base.get("media")) return "media differs from lesson.json"
        return null
    }
}

/** What [TeachingLanguages.select] chose: the lesson, the language file it came from (null = `lesson.json`), the slot. */
data class TeachingLesson(val lesson: JsonObject, val languageFile: String?, val persianSlots: Boolean)
