package com.hydro.reedance.install

import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.normalizeClassAnswer

/**
 * Teacher voices semantic rules V1–V12 (docs/interop/SONG_VOICES_FA.md §7.2), run by [LessonValidation.semantics]
 * after the merged schema accepted the lesson. A line-by-line port of the Studio's `validateVoicesSemantics` for a
 * published lesson; the pack files (hash, mime, magic and duration) are checked by PackInstaller.
 * Every message names its rule and is bilingual; one violation rejects the whole pack.
 */
internal object VoiceValidation {
    private fun rule(id: String, ok: Boolean, fa: String, en: String) {
        require(ok) { "[$id] ویس‌ها: $fa / Voices: $en" }
    }

    /** Arabic-script letters U+0600–06FF, the Studio's `PERSIAN` (V9). */
    private fun persian(text: String) = text.any { it in '\u0600'..'\u06FF' }
    private fun sequential(ids: List<String>, prefix: String) = ids.withIndex().all { (index, id) -> id == "$prefix-${index + 1}" }
    private fun duplicates(values: List<String>) = values.groupBy { it }.filter { it.value.size > 1 }.keys
    private val mimeByExtension = mapOf("mp3" to "audio/mpeg", "m4a" to "audio/mp4", "wav" to "audio/wav")
    private val audioPath = Regex("^voice-(v-[1-6])\\.(mp3|m4a|wav)$")

    fun validate(lesson: JsonObject) {
        if(!lesson.has("voices")) return
        val voices = lesson.obj("voices")
        val locale = lesson.s("locale")
        fun norm(value: String) = normalizeClassAnswer(value, locale)
        val lineText = lesson.a("lyrics").associate { it.s("id") to it.s("text") }
        fun knownLine(id: String) = lineText[id]?.isNotBlank() == true
        val lexemes = lesson.a("vocabulary").map { it.s("lexemeId") }.toSet()
        val grammar = lesson.a("grammar").map { it.s("id") }.toSet()
        val idioms = lesson.a("idioms").map { it.s("id") }.toSet()
        val sentences = lesson.a("sentences").map { it.s("id") }.toSet()
        val boxes = voices.a("boxes")

        // V1
        val repeated = duplicates(boxes.map { it.s("id") })
        rule("V1", repeated.isEmpty(), "شناسهٔ تکراری باکس: $repeated", "duplicate box id $repeated")

        boxes.forEach { box ->
            val id = box.s("id")
            // V2, V3, V4
            box.strings("lineIds").forEach {
                rule("V2", knownLine(it), "سطر $it در باکس $id در لیریک نیست یا خالی است", "lineIds of $id: unknown or empty lyric line $it")
            }
            val links = box.obj("links")
            listOf(Triple("lexemeIds", lexemes, "واژه"), Triple("grammarIds", grammar, "گرامر"), Triple("idiomIds", idioms, "اصطلاح"),
                Triple("sentenceIds", sentences, "جمله")).forEach { (field, known, what) ->
                links.strings(field).forEach {
                    rule("V3", it in known, "پیوند $what ناموجود $it در باکس $id", "links.$field of $id: unknown $it")
                }
            }
            val linkCount = listOf("lexemeIds", "grammarIds", "idiomIds", "sentenceIds").sumOf { links.strings(it).size }
            rule("V4", box.strings("lineIds").isNotEmpty() || linkCount > 0, "باکس $id به آهنگ وصل نیست: یک سطر یا یک پیوند لازم است",
                "box $id is not tied to the song: add a lyric line (lineIds) or a link")

            // V9
            listOf("titleFa", "noteFa").forEach { field ->
                val value = box.s(field)
                rule("V9", value.isBlank() || persian(value), "$field باکس $id حرف فارسی ندارد", "$field of $id has no Persian letter")
            }
            box.a("examples").forEachIndexed { index, example ->
                rule("V9", !persian(example.s("text")), "متن مثال ${index + 1} باکس $id باید به زبان آهنگ باشد",
                    "example ${index + 1} of $id must be in the song language (it has Persian letters)")
                val meaning = example.s("meaningFa")
                rule("V9", meaning.isBlank() || persian(meaning), "meaningFa مثال ${index + 1} باکس $id حرف فارسی ندارد",
                    "meaningFa of example ${index + 1} of $id has no Persian letter")
            }

            val audio = box.obj("audio")
            box.a("checks").forEachIndexed { index, check ->
                val at = "$id سؤال ${index + 1}"
                val atEn = "$id check ${index + 1}"
                listOf("questionFa", "explainFa").forEach { field ->
                    val value = check.s(field)
                    rule("V9", value.isBlank() || persian(value), "$field در $at حرف فارسی ندارد", "$field of $atEn has no Persian letter")
                }
                when(val type = check.s("type")) {
                    "choice", "listen" -> {
                        val options = check.a("options")
                        val ids = options.map { it.s("id") }
                        rule("V5", sequential(ids, "o"), "$at: شناسهٔ گزینه‌ها باید o-1، o-2، … به ترتیب باشد", "$atEn: option ids must be o-1, o-2, … in order")
                        rule("V5", check.s("correctId") in ids, "$at: correctId در گزینه‌ها نیست", "$atEn: correctId ${check.s("correctId")} is not an option")
                        rule("V5", duplicates(options.map { norm(it.s("text")) }).isEmpty(), "$at: متن گزینه‌ها تکراری است", "$atEn: option texts must be distinct")
                        if(type == "listen") rule("V2", knownLine(check.s("lineId")), "$at: سطر ${check.s("lineId")} در لیریک نیست یا خالی است",
                            "$atEn: listen.lineId is an unknown or empty lyric line ${check.s("lineId")}")
                    }
                    "blank" -> {
                        val text = check.s("text")
                        rule("V6", text.split("___").size - 1 == 1 && !Regex("_{4,}").containsMatchIn(text),
                            "$at: متن جای خالی باید دقیقاً یک ___ (سه زیرخط) داشته باشد", "$atEn: blank text needs exactly one ___ (three underscores)")
                        val answers = check.strings("answers")
                        rule("V6", duplicates(answers.map(::norm)).isEmpty(), "$at: جواب‌ها تکراری‌اند", "$atEn: blank answers must be distinct")
                        if(check.has("options")) {
                            val options = check.strings("options")
                            rule("V6", duplicates(options).isEmpty(), "$at: گزینه‌ها تکراری‌اند", "$atEn: blank options must be distinct")
                            rule("V6", answers.firstOrNull() in options, "$at: گزینه‌ها باید answers[0] را داشته باشند", "$atEn: blank options must contain answers[0]")
                            rule("V6", answers.drop(1).none { it in options }, "$at: گزینه‌ها فقط یک جواب پذیرفته دارند",
                                "$atEn: blank options may contain only one accepted answer")
                        }
                    }
                    "match" -> {
                        val pairs = check.a("pairs")
                        rule("V7", sequential(pairs.map { it.s("id") }, "p"), "$at: شناسهٔ جفت‌ها باید p-1، p-2، … به ترتیب باشد", "$atEn: pair ids must be p-1, p-2, … in order")
                        rule("V7", duplicates(pairs.map { norm(it.s("left")) }).isEmpty(), "$at: سمت چپ جفت‌ها تکراری است", "$atEn: left items must be distinct")
                        rule("V7", duplicates(pairs.map { norm(it.s("right")) }).isEmpty(), "$at: سمت راست جفت‌ها تکراری است", "$atEn: right items must be distinct")
                    }
                    "order" -> {
                        val chunks = check.a("chunks")
                        rule("V8", sequential(chunks.map { it.s("id") }, "c"), "$at: شناسهٔ تکه‌ها باید c-1، c-2، … به ترتیب درست باشد",
                            "$atEn: chunk ids must be c-1, c-2, … in the correct order")
                        rule("V8", duplicates(chunks.map { norm(it.s("text")) }).isEmpty(), "$at: متن تکه‌ها تکراری است", "$atEn: chunk texts must be distinct")
                    }
                }
                // V10: inside the box voice.
                if(check.has("replayFromMs")) {
                    rule("V10", check.n("replayFromMs") < audio.n("durationMs"), "$at: replayFromMs بیرون از صدای باکس است",
                        "$atEn: replayFromMs ${check.n("replayFromMs")} is not inside the box voice (${audio.n("durationMs")} ms)")
                }
            }

            // V11
            rule("V11", box.has("audio"), "باکس $id صدا ندارد", "published box $id needs its audio")
            val match = audioPath.matchEntire(audio.s("path"))
            rule("V11", match != null && match.groupValues[1] == id, "مسیر صدای باکس $id باید voice-$id.mp3|m4a|wav باشد (${audio.s("path")})",
                "audio.path must be voice-$id.mp3|m4a|wav (is ${audio.s("path")})")
            rule("V11", mimeByExtension[match!!.groupValues[2]] == audio.s("mimeType"), "${audio.s("path")} با ${audio.s("mimeType")} نمی‌خواند",
                "${audio.s("path")} does not match ${audio.s("mimeType")}")
        }

        // V12
        val teacher = voices.obj("teacher")
        rule("V12", teacher.s("nameFa").isNotBlank() && teacher.s("gender").isNotBlank(), "نام و جنسیت مدرس تعیین نشده",
            "the published voices need the teacher name and gender")
    }
}
