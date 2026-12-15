package com.hydro.reedance.install

import com.google.gson.*
import com.hydro.reedance.data.*

/** Evaluator for the bundled contract's JSON-schema vocabulary; no remote refs. */
class LessonValidation(private val root: JsonObject) {
    fun validate(value: JsonElement) { check(value, root, 0) }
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
            if(s.get("additionalProperties")?.asBoolean == false) require(obj.keySet().all { props.has(it) })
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
        if(lines.none { it.has("startMs") || it.has("endMs") }) return // Legacy narration.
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
     * Studio 1.0.28 `release`: the version inside the pack must be the one the pack is installed as (the `vNNNNNN`
     * of the file name, or the signed manifest's code). A lesson without the block (before 1.0.31) is accepted.
     */
    fun release(lesson: JsonObject, contentVersionCode: Long) {
        if(!lesson.has("release")) return
        require(lesson.obj("release").n("contentVersionCode") == contentVersionCode) {
            "نسخهٔ داخل بسته با نام فایل یکی نیست / Pack release version does not match the file name"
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
        for(section in listOf("lyrics", "grammar", "idioms", "sentences", "questions")) {
            val ids = lesson.a(section).map { it.s("id") }; require(ids.toSet().size == ids.size)
        }
        for(section in listOf("sentences", "idioms")) lesson.a(section).forEach { item ->
            if(item.has("lineId")) require(item.s("lineId") in lineIds)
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
                // Offline speaking (docs/interop/PRACTICE_GAMES_FA.md §2): something to say, no repeated alternatives,
                // a line to model it that is sung in the song's language.
                "speak" -> {
                    val texts = (listOf(q.s("text")) + q.strings("accepted")).map { com.hydro.reedance.domain.speechWords(it, lesson.s("locale")).joinToString(" ") }
                    require(texts.none { it.isBlank() } && texts.toSet().size == texts.size) { "Invalid speak question" }
                    if(q.has("lineId")) require(q.s("lineId") !in foreignIds) { "Speak line in another language" }
                }
            }
        }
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
                "idioms" to ("idiomId" to lesson.a("idioms").map { it.s("id") }.toSet()),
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
        // "Complete while playing" (PRACTICE_GAMES_FA.md §3): each level names existing lines of the song's language once,
        // and every hidden index is a real token of its line that has a word in it.
        if(lesson.has("gapFill")) {
            val lyrics = lesson.a("lyrics").associateBy { it.s("id") }
            val levels = lesson.obj("gapFill").obj("levels")
            require(levels.keySet().isNotEmpty()) { "Empty gapFill" }
            levels.keySet().forEach { level ->
                val rows = levels.getAsJsonArray(level).map { it.asJsonObject }
                require(rows.map { it.s("lineId") }.distinct().size == rows.size) { "Repeated gapFill line" }
                rows.forEach { row ->
                    val line = lyrics[row.s("lineId")]
                    require(line != null && row.s("lineId") !in foreignIds) { "Unknown gapFill line" }
                    val tokens = line.a("tokens")
                    row.getAsJsonArray("tokens").forEach { index ->
                        val i = index.asInt
                        require(i in tokens.indices && tokens[i].s("surface").any(Char::isLetterOrDigit)) { "Invalid gapFill token" }
                    }
                }
            }
        }
        // Studio 1.0.46 song class (docs/interop/SONG_CLASS_FA.md §10): S1–S16 and L1–L2; a lesson without it is unchanged.
        ClassValidation.validate(lesson)
        // Studio 1.0.48 teacher voices (docs/interop/SONG_VOICES_FA.md §7.2): V1–V12; a lesson without them is unchanged.
        VoiceValidation.validate(lesson)
    }
}
