package com.hydro.reedance.install

import com.google.gson.*
import com.hydro.reedance.data.*

/** Evaluator for the bundled contract's JSON-schema vocabulary; no remote refs. */
class LessonValidation(private val root: JsonObject) {
    private val requiresAccess = root.getAsJsonArray("required")?.any { it.isJsonPrimitive && it.asString == "access" } == true
    fun validate(value: JsonElement) {
        if(value.isJsonObject) emptyPracticeLists(value.asJsonObject)
        // `access` first, with its own reason (PREMIUM_ACCESS_ANDROID_FA.md §3): the schema alone says only "Failed
        // requirement." for a missing or wrong one. Only for schemas that require it (the lesson's).
        if(value.isJsonObject && requiresAccess) com.hydro.reedance.domain.PackAccessReader.read(value.asJsonObject)
        check(value, root, 0)
    }

    /**
     * An empty gapFill level or echo list would fail the schema's minItems with no path; say where it is
     * (ANDROID_PACKS_HANDOFF_FA.md §B4 rules 9 and 13). Only lists are looked at: any other shape is the schema's job.
     */
    private fun emptyPracticeLists(lesson: JsonObject) {
        (lesson.get("gapFill") as? JsonObject)?.get("levels")?.let { it as? JsonObject }?.entrySet()?.forEach { (level, rows) ->
            require(!(rows.isJsonArray && rows.asJsonArray.isEmpty)) { "gapFill.levels.$level: an empty level must be removed" }
        }
        (lesson.get("echo") as? JsonObject)?.get("lineIds")?.let { ids ->
            require(!(ids.isJsonArray && ids.asJsonArray.isEmpty)) { "echo.lineIds: at least one line" }
        }
    }
    private fun check(v: JsonElement, s: JsonObject, depth: Int): Set<String> {
        require(depth < 80)
        val evaluated = mutableSetOf<String>()
        if(s.has("\$ref")) {
            val ref = s.s("\$ref"); require(ref.startsWith("#/\$defs/"))
            evaluated += check(v, root.obj("\$defs").getAsJsonObject(ref.removePrefix("#/\$defs/")), depth + 1)
        }
        s.getAsJsonArray("allOf")?.forEach { evaluated += check(v, it.asJsonObject, depth + 1) }
        s.getAsJsonArray("oneOf")?.let { choices ->
            val matches = choices.mapNotNull { candidate ->
                try { check(v, candidate.asJsonObject, depth + 1) } catch(_: IllegalArgumentException) { null }
            }
            require(matches.size == 1) { "Schema oneOf mismatch" }; evaluated += matches.single()
        }
        if(s.has("const")) require(v == s.get("const"))
        s.getAsJsonArray("enum")?.let { require(it.any { item -> item == v }) }
        when(s.s("type")) {
            "object" -> require(v.isJsonObject)
            "array" -> require(v.isJsonArray)
            "string" -> require(v.isJsonPrimitive && v.asJsonPrimitive.isString)
            "boolean" -> require(v.isJsonPrimitive && v.asJsonPrimitive.isBoolean)
            "integer" -> require(v.isJsonPrimitive && v.asJsonPrimitive.isNumber && v.asBigDecimal.stripTrailingZeros().scale() <= 0)
            "" -> Unit
            else -> error("Unsupported schema type")
        }
        if(v.isJsonObject) {
            val obj = v.asJsonObject
            s.getAsJsonArray("required")?.forEach { require(obj.has(it.asString)) }
            val props = s.getAsJsonObject("properties") ?: JsonObject()
            props.entrySet().forEach { (key, schema) -> if(obj.has(key)) { check(obj.get(key), schema.asJsonObject, depth + 1); evaluated += key } }
            // Names the field, so a removed key (e.g. the song class's `class`, Studio 1.0.67) says why the pack is refused.
            if(s.get("additionalProperties")?.asBoolean == false) require(obj.keySet().all { props.has(it) }) {
                "Unknown field \"${obj.keySet().first { !props.has(it) }}\" (schema: additionalProperties false)"
            }
            if(s.get("unevaluatedProperties")?.asBoolean == false) require(obj.keySet().all { it in evaluated })
        }
        if(v.isJsonArray) {
            val arr = v.asJsonArray
            require(arr.size().toLong() in s.n("minItems", 0)..s.n("maxItems", Long.MAX_VALUE))
            if(s.get("uniqueItems")?.asBoolean == true) require(arr.toList().toSet().size == arr.size())
            s.getAsJsonObject("items")?.let { schema -> arr.forEach { check(it, schema, depth + 1) } }
        }
        if(v.isJsonPrimitive && v.asJsonPrimitive.isString) {
            val text = v.asString
            require(text.codePointCount(0, text.length).toLong() in s.n("minLength", 0)..s.n("maxLength", Long.MAX_VALUE))
            if(s.has("pattern")) require(Regex(s.s("pattern")).containsMatchIn(text))
        }
        if(v.isJsonPrimitive && v.asJsonPrimitive.isNumber) {
            if(s.has("minimum")) require(v.asBigDecimal >= s.get("minimum").asBigDecimal)
            if(s.has("maximum")) require(v.asBigDecimal <= s.get("maximum").asBigDecimal)
        }
        return evaluated
    }
    private fun validateStoryTiming(lesson: JsonObject) {
        val pages = lesson.obj("story").getAsJsonArray("pages") ?: return
        val lines = pages.filter { it.isJsonObject }.flatMap { it.asJsonObject.a("lines") }
        if(lines.none { it.has("startMs") || it.has("endMs") }) return // An untimed story: nothing to sync.
        val media = lesson.obj("media")
        require(media.has("storyAudio")) { "Story timing requires narration" }
        require(pages.all { it.isJsonObject }) { "Timed story requires line pages" }
        val duration = media.obj("storyAudio").n("durationMs").toBigDecimal()
        var previousEnd = java.math.BigDecimal.ZERO
        for(line in lines) {
            require(line.has("startMs") && line.has("endMs")) { "Incomplete story timing" }
            val start = line.get("startMs").asBigDecimal
            val end = line.get("endMs").asBigDecimal
            require(start >= previousEnd && start < end && end <= duration) { "Invalid story timing range or order" }
            previousEnd = end
        }
    }

    /**
     * `release` (Studio 1.0.72): mandatory in a song pack, and its `contentVersionCode` must be the version the pack is
     * installed as (the catalog `packageVersion`, and a versioned file name). A lesson without the block is refused.
     */
    fun release(lesson: JsonObject, contentVersionCode: Long) {
        require(lesson.has("release")) {
            "این بسته شمارهٔ نسخه (release) نداره؛ با استودیوی جدید دوباره خروجی بگیر / This pack has no release block; re-export it with the current Studio"
        }
        require(lesson.obj("release").n("contentVersionCode") == contentVersionCode) {
            "نسخهٔ داخل بسته با نسخهٔ نصب یکی نیست / Pack release version does not match"
        }
    }

    /**
     * Practice rules of the pack architecture (ANDROID_PACKS_HANDOFF_FA.md §B4 rules 1–13), the same list as the
     * Studio's `practiceIssues` + `publishedPracticeIssues` (src/shared/practice.ts). Messages carry the field path.
     */
    private fun practice(lesson: JsonObject, foreignIds: Set<String>) {
        val locale = lesson.s("locale")
        val lyrics = lesson.a("lyrics")
        val lineIndex = lyrics.withIndex().associate { (i, line) -> line.s("id") to i }
        val duration = lesson.obj("media").obj("audio").n("durationMs")
        fun isWord(text: String) = text.any(Char::isLetterOrDigit)
        fun JsonObject.int(key: String): Long? = get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.asBigDecimal?.takeIf { it.stripTrailingZeros().scale() <= 0 }?.toLong()
        lesson.a("questions").forEachIndexed { index, q ->
            val path = "questions[$index]"
            val type = q.s("type")
            if(q.has("listen")) {
                val listen = q.obj("listen")
                // 1. Only choice, order and typing questions are listening questions.
                require(type in setOf("choice", "order", "typing")) { "$path.listen: a $type question cannot be a listening question" }
                // 2. One to four known, song-language lines, consecutive and in order.
                val ids = listen.strings("lineIds")
                require(ids.size in 1..4) { "$path.listen.lineIds: a listening question plays 1–4 lines" }
                ids.forEachIndexed { at, id ->
                    require(id in lineIndex) { "$path.listen.lineIds[$at]: unknown line \"$id\"" }
                    require(id !in foreignIds) { "$path.listen.lineIds[$at]: line \"$id\" is in another language" }
                }
                val expected = com.hydro.reedance.domain.expectedClip(lesson, ids)
                requireNotNull(expected) { "$path.listen.lineIds: the lines must be consecutive lyric lines, in order" }
                // 3. The clip times are present and equal to the lyric timing.
                val start = listen.int("startMs"); val end = listen.int("endMs")
                require(start != null && end != null) { "$path.listen: startMs and endMs are required" }
                require(start == expected.first && end == expected.second) {
                    "$path.listen: clip $start–$end does not match the lyric timing (${expected.first}–${expected.second})"
                }
                // 4. Inside the audio and at most 30 s.
                require(end <= duration) { "$path.listen.endMs: the clip ends after the audio" }
                require(end - start <= 30_000) { "$path.listen: the clip is longer than 30 s" }
                // 5. A listening order question doesn't show the sentence.
                if(type == "order") require(q.s("context").isBlank()) { "$path.context: a listening order question must not show the sentence" }
            }
            if(type == "order") {
                val persian = q.s("chunksLanguage") == "fa"
                val keyLocale = if(persian) "fa" else locale
                val chunkIds = q.a("chunks").map { it.s("id") }.toSet()
                val chunkKeys = q.a("chunks").map { com.hydro.reedance.domain.practiceKey(it.s("text"), keyLocale) }.toSet()
                // 6. Wrong pieces: own ids, a text, never equal to a right piece; no presentationOrder with them.
                val seen = hashSetOf<String>()
                q.a("extraChunks").forEachIndexed { at, extra ->
                    val id = extra.s("id")
                    require(id !in chunkIds && seen.add(id)) { "$path.extraChunks[$at].id: piece id \"$id\" is used twice" }
                    val key = com.hydro.reedance.domain.practiceKey(extra.s("text"), keyLocale)
                    require(key.isNotEmpty()) { "$path.extraChunks[$at].text: a wrong piece needs a text" }
                    require(key !in chunkKeys) { "$path.extraChunks[$at].text: wrong piece equals a right piece" }
                }
                if(q.a("extraChunks").isNotEmpty()) require(!q.has("presentationOrder")) { "$path.presentationOrder: not allowed with extraChunks" }
                // 7. Pieces in the song's language need the Persian meaning, in every pack.
                if(!persian) require(q.s("translationFa").isNotBlank()) { "$path.translationFa: an order question needs its Persian meaning" }
            }
            // 8. Something to say, no empty or repeated alternative, minScore a whole number from 30 to 100.
            if(type == "speak") {
                require(q.s("text").trim().split(Regex("[\\s\\p{Z}]+")).any(::isWord)) { "$path.text: a speaking question needs a sentence to say" }
                val targets = (listOf(q.s("text")) + q.strings("accepted")).map { com.hydro.reedance.domain.practiceKey(it, locale) }
                require(targets.none { it.isEmpty() }) { "$path.accepted: accepted answers cannot be empty" }
                require(targets.toSet().size == targets.size) { "$path.accepted: accepted answers repeat the text or each other" }
                if(q.has("minScore")) require(q.int("minScore") in 30L..100L) { "$path.minScore: a whole number from 30 to 100" }
            }
        }
        if(lesson.has("gapFill")) {
            val levels = lesson.obj("gapFill").obj("levels")
            // 9. At least one level with lines; a level that is there is not empty.
            require(levels.keySet().any { levels.getAsJsonArray(it)?.size() ?: 0 > 0 }) { "gapFill.levels: at least one level with lines" }
            levels.keySet().forEach { level ->
                val rows = levels.getAsJsonArray(level).map { it.asJsonObject }
                require(rows.isNotEmpty()) { "gapFill.levels.$level: an empty level must be removed" }
                val seen = hashSetOf<String>()
                var previous = -1
                rows.forEachIndexed { at, row ->
                    val path = "gapFill.levels.$level[$at]"
                    // 10. A known song-language line, once per level, in lyric order.
                    val id = row.s("lineId")
                    val lineAt = requireNotNull(lineIndex[id]) { "$path.lineId: unknown line \"$id\"" }
                    require(id !in foreignIds) { "$path.lineId: line \"$id\" is in another language" }
                    require(seen.add(id)) { "$path.lineId: line \"$id\" appears twice in this level" }
                    require(lineAt > previous) { "$path.lineId: lines must follow the lyric order" }
                    previous = lineAt
                    // 11. At least one hidden token, unique, each a word token of the line.
                    val tokens = lyrics[lineAt].a("tokens")
                    val hidden = row.getAsJsonArray("tokens")?.map { it.asInt }.orEmpty()
                    require(hidden.isNotEmpty()) { "$path.tokens: hide at least one word" }
                    require(hidden.toSet().size == hidden.size) { "$path.tokens: a token is hidden twice" }
                    hidden.forEachIndexed { t, i ->
                        require(i in tokens.indices) { "$path.tokens[$t]: token $i is not in line \"$id\"" }
                        require(isWord(tokens[i].s("surface"))) { "$path.tokens[$t]: token $i is punctuation, not a word" }
                    }
                    // 12. Easy and medium: at least three wrong words. All: unique, not empty, never a hidden word.
                    val distractors = row.strings("distractors")
                    if(level != "hard") require(distractors.size >= 3) { "$path.distractors: easy and medium lines need at least 3 wrong choices" }
                    val keys = distractors.map { com.hydro.reedance.domain.practiceKey(it, locale) }
                    require(keys.none { it.isEmpty() }) { "$path.distractors: a wrong choice cannot be empty" }
                    require(keys.toSet().size == keys.size) { "$path.distractors: wrong choices repeat each other" }
                    val hiddenKeys = hidden.map { com.hydro.reedance.domain.practiceKey(tokens[it].s("surface"), locale) }.toSet()
                    keys.forEachIndexed { d, key -> require(key !in hiddenKeys) { "$path.distractors[$d]: wrong choice \"${distractors[d]}\" is a hidden word of the line" } }
                }
            }
        }
        // 13. Echo: at least one known song-language line, no repeats, lyric order, each with a real word to say.
        if(lesson.has("echo")) {
            val ids = lesson.obj("echo").strings("lineIds")
            require(ids.isNotEmpty()) { "echo.lineIds: at least one line" }
            val seen = hashSetOf<String>()
            var previous = -1
            ids.forEachIndexed { at, id ->
                val path = "echo.lineIds[$at]"
                val lineAt = requireNotNull(lineIndex[id]) { "$path: unknown line \"$id\"" }
                require(id !in foreignIds) { "$path: line \"$id\" is in another language" }
                require(seen.add(id)) { "$path: line \"$id\" is listed twice" }
                require(lineAt > previous) { "$path: lines must follow the lyric order" }
                previous = lineAt
                require(com.hydro.reedance.domain.echoRealWords(lyrics[lineAt].s("text"), locale).isNotEmpty()) { "$path: line \"$id\" has no word to say" }
            }
        }
    }

    fun semantics(lesson: JsonObject) {
        validateStoryTiming(lesson)
        val lang = lesson.s("targetLanguage")
        require(lesson.s("locale").startsWith("$lang-"))
        // Do not silently reinterpret learning history without a migration implementation.
        require(lesson.a("idAliases").isEmpty()) { "ID alias migration requires an app update" }
        fun tables(items: List<JsonObject>) {
            items.forEach { table ->
                val columns = table.getAsJsonArray("columns").size()
                table.getAsJsonArray("rows").forEach { require(it.asJsonArray.size() == columns) }
            }
        }
        tables(lesson.a("vocabularyTables"))
        lesson.a("vocabulary").forEach { word ->
            val key = word.s("normalizedKey")
            require(key == java.text.Normalizer.normalize(key, java.text.Normalizer.Form.NFC).lowercase(java.util.Locale.forLanguageTag(lesson.s("locale"))))
            tables(word.a("tables"))
        }
        val words = lesson.a("vocabulary").map { it.s("lexemeId") }
        require(words.toSet().size == words.size && words.all { it.startsWith("$lang:") })
        val knownWords = words.toSet()
        fun relationKey(text: String) = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)
            .lowercase(java.util.Locale.ROOT).trim()
        lesson.a("vocabulary").forEach { word ->
            val own = relationKey(word.s("lemma"))
            val seen = hashSetOf<String>()
            for(kind in listOf("synonyms", "antonyms")) {
                val relatedWords = word.a(kind)
                if(word.has(kind)) require(relatedWords.size in 1..8)
                relatedWords.forEach { related ->
                    val key = relationKey(related.s("text"))
                    require(key.isNotBlank() && key != own && seen.add(key)) { "Invalid or repeated $kind entry" }
                    if(related.has("lexemeId")) {
                        val id = related.s("lexemeId")
                        require(id.startsWith("$lang:") && id != word.s("lexemeId") && id in knownWords) {
                            "Invalid $kind vocabulary link"
                        }
                    }
                }
            }
        }
        val lineIds = lesson.a("lyrics").map { it.s("id") }.toSet()
        val foreignIds = lesson.a("lyrics").filter {
            com.hydro.reedance.domain.alternateLyricLanguage(lang, it.s("language")) != null
        }.map { it.s("id") }.toSet()
        lesson.a("grammar").filter { it.has("lineIds") }.forEach { card ->
            val refs = card.strings("lineIds")
            require(refs.size in 1..50 && refs.distinct().size == refs.size && refs.all { it in lineIds && it !in foreignIds })
        }
        val duration = lesson.obj("media").obj("audio").n("durationMs")
        var previous = -1L
        lesson.a("lyrics").forEach { line ->
            val start = line.n("startMs"); require(start > previous && start < duration); previous = start
            if(line.has("endMs")) require(line.n("endMs") in (start + 1)..duration)
            line.a("tokens").forEach { if(it.has("lexemeId")) require(it.s("lexemeId") in words) }
        }
        for(section in listOf("lyrics", "grammar", "sentences", "notes", "questions")) {
            val ids = lesson.a(section).map { it.s("id") }; require(ids.toSet().size == ids.size) { "Duplicate $section id" }
        }
        // Studio 1.0.74: "Sentences & expressions" (one list, `kind`) and "Notes" (not grammar) link lines of the song's
        // own language only: a line in another language teaches nothing (LINE_LEARNING_SHEET_FA.md §1).
        lesson.a("sentences").forEach { item ->
            if(item.has("lineId")) require(item.s("lineId") in lineIds && item.s("lineId") !in foreignIds) { "Sentence links an unknown line" }
        }
        lesson.a("notes").filter { it.has("lineIds") }.forEach { note ->
            val refs = note.strings("lineIds")
            require(refs.size in 1..50 && refs.distinct().size == refs.size && refs.all { it in lineIds && it !in foreignIds }) { "Note links an unknown line" }
        }
        lesson.a("questions").forEach { q ->
            if(q.has("lineId")) require(q.s("lineId") in lineIds)
            require(q.strings("relatedLexemeIds").all { it in words })
            q.a("pairs").forEach { if(it.has("lexemeId")) require(it.s("lexemeId") in words) }
            when(q.s("type")) {
                "typing" -> {
                    val accepted = q.strings("accepted").map {
                        java.text.Normalizer.normalize(it, java.text.Normalizer.Form.NFC).trim()
                            .lowercase(java.util.Locale.forLanguageTag(lesson.s("locale"))).trimEnd('.', '!', '?', ',', '…')
                    }
                    require(accepted.none { it.isBlank() } && accepted.toSet().size == accepted.size)
                }
                "choice" -> { val ids = q.a("options").map { it.s("id") }; require(ids.toSet().size == ids.size && q.s("correctId") in ids) }
                "match" -> { val ids = q.a("pairs").map { it.s("id") }; require(ids.toSet().size == ids.size && (!q.has("meaningOrder") || q.strings("meaningOrder").toSet() == ids.toSet())) }
                "order" -> { val ids = q.a("chunks").map { it.s("id") }; require(ids.toSet().size == ids.size && (!q.has("presentationOrder") || q.strings("presentationOrder").toSet() == ids.toSet())) }
                // Offline speaking (docs/interop/PRACTICE_GAMES_FA.md §2): a line to model it that is sung in the song's
                // language; the text itself is checked by §B4 rule 8 in practice().
                "speak" -> if(q.has("lineId")) require(q.s("lineId") !in foreignIds) { "Speak line in another language" }
            }
        }
        practice(lesson, foreignIds)
        // Studio 1.0.30 song words in the story: a story word may link only a card that is heard in the song,
        // i.e. a vocabulary entry linked from a token on a song-language lyric line (same rule as the studio).
        val songWords = lesson.a("lyrics").filter { it.s("id") !in foreignIds }
            .flatMap { line -> line.a("tokens").mapNotNull { it.s("lexemeId").ifBlank { null } } }.toSet()
        if(lesson.has("story") && lesson.get("story").isJsonObject) {
            lesson.obj("story").getAsJsonArray("pages")?.filter { it.isJsonObject }?.forEach { page ->
                page.asJsonObject.a("lines").forEach { line ->
                    line.a("words").forEach { word ->
                        if(word.has("lexemeId")) {
                            val id = word.s("lexemeId")
                            require(id in knownWords) { "Unknown story word" }
                            require(id in songWords) { "Story word not in the song" }
                        }
                    }
                }
            }
        }
        // Studio 1.0.26 `highlights`: an ordered pick of existing cards. Optional; a lesson without it is unchanged.
        if(lesson.has("highlights")) {
            val highlights = lesson.obj("highlights")
            val targets = mapOf(
                "vocabulary" to ("lexemeId" to knownWords),
                "grammar" to ("grammarId" to lesson.a("grammar").map { it.s("id") }.toSet()),
                "sentences" to ("sentenceId" to lesson.a("sentences").map { it.s("id") }.toSet()),
            )
            require(targets.keys.any { highlights.a(it).isNotEmpty() }) { "Empty highlights" }
            targets.forEach { (list, target) ->
                val (field, known) = target
                val refs = highlights.a(list).map { it.s(field) }
                require(refs.distinct().size == refs.size) { "Repeated $list highlight" }
                require(refs.all { it in known }) { "Unknown $list highlight" }
            }
        }
        // Studio 1.0.48 teacher voices (docs/interop/SONG_VOICES_FA.md §7.2): V1–V12; a lesson without them is unchanged.
        VoiceValidation.validate(lesson)
    }
}
