package com.hydro.reedance

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.data.*
import com.hydro.reedance.install.LessonValidation
import com.hydro.reedance.install.VoiceValidation
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * Teacher voices contract (docs/interop/SONG_VOICES_FA.md §7, §10, Studio 1.0.76): the merged schema accepts the Studio
 * fixture and rejects broken shapes; each semantic rule V1–V12 rejects one broken sample with a bilingual message;
 * lessons without voices are unchanged, and the one-take shape is the only one accepted (`boxes[].audio`, `durations`
 * and `voice-v-*` are gone).
 */
class SongVoicesValidationTest {
    private val validator = LessonValidation(JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject)
    private fun resource(name: String) = JsonParser.parseString(javaClass.getResourceAsStream("/$name")!!.readBytes().decodeToString()).asJsonObject
    private val fixture: JsonObject get() = resource("voices.lesson.json")
    private fun JsonObject.voices() = getAsJsonObject("voices")
    private fun JsonObject.box(index: Int): JsonObject = voices().getAsJsonArray("boxes")[index].asJsonObject
    private fun JsonObject.check(box: Int, index: Int): JsonObject = box(box).getAsJsonArray("checks")[index].asJsonObject
    private fun json(text: String) = JsonParser.parseString(text)

    private fun schemaRejects(change: JsonObject.() -> Unit) {
        val lesson = fixture.apply(change)
        try { validator.validate(lesson) } catch(_: IllegalArgumentException) { return }
        fail("The schema accepted broken voices")
    }

    /** The broken sample passes the schema and is rejected by exactly the named rule, in Persian and English. */
    private fun rejects(rule: String, change: JsonObject.() -> Unit) {
        val lesson = fixture.apply(change)
        validator.validate(lesson)
        try { validator.semantics(lesson) } catch(e: IllegalArgumentException) {
            val message = e.message.orEmpty()
            assertTrue("$rule: $message", message.startsWith("[$rule] "))
            assertTrue("$rule needs a Persian message: $message", message.any { it in '\u0600'..'\u06FF' })
            assertTrue("$rule needs an English message: $message", message.contains(" / Voices: "))
            return
        }
        fail("$rule accepted a broken sample")
    }

    @Test fun theStudioFixturePassesSchemaAndRules() {
        val lesson = fixture
        validator.validate(lesson)
        validator.semantics(lesson)
    }

    @Test fun lessonsWithoutVoicesAreUnchanged() {
        val plain = resource("lesson.json")
        validator.validate(plain); validator.semantics(plain)
    }

    @Test fun theSchemaRejectsBrokenShapes() {
        // The teacher text is draft-only.
        schemaRejects { box(0).addProperty("scriptFa", "متن معلم") }
        // The tab needs its one take; a box that brings its own audio is an unknown key now.
        schemaRejects { voices().remove("audio") }
        schemaRejects { box(1).add("audio", fixture.box(0).deepCopy()) }
        schemaRejects { box(1).add("durations", json("[1000]")) }
        schemaRejects { voices().getAsJsonObject("audio").addProperty("path", "voice-v-1.mp3") }
        // The teacher needs a gender (and a name).
        schemaRejects { voices().getAsJsonObject("teacher").remove("gender") }
        schemaRejects { voices().getAsJsonObject("teacher").remove("nameFa") }
        // Ids, focus, counts and the audio name pattern.
        schemaRejects { box(0).addProperty("id", "v-7") }
        schemaRejects { box(0).addProperty("focus", "grammar") }
        schemaRejects { box(0).add("checks", JsonArray()) }
        schemaRejects { voices().getAsJsonObject("audio").addProperty("path", "voice.ogg") }
        schemaRejects { voices().getAsJsonObject("audio").addProperty("durationMs", 1_800_001) }
        schemaRejects { voices().addProperty("version", 2) }
        schemaRejects { voices().add("boxes", JsonArray().apply { repeat(7) { add(fixture.box(0)) } }) }
        schemaRejects { check(0, 0).addProperty("type", "typing") }
        schemaRejects { check(1, 0).remove("lineId") }
    }

    @Test fun v1BoxIdsAreUnique() = rejects("V1") { box(1).addProperty("id", "v-1") }

    @Test fun v2LinesExistAndHaveText() {
        rejects("V2") { box(0).add("lineIds", json("[\"line-9\"]")) }
        rejects("V2") { check(1, 0).addProperty("lineId", "line-9") }
    }

    @Test fun v3LinksPointIntoTheLesson() {
        rejects("V3") { box(0).getAsJsonObject("links").add("lexemeIds", json("[\"en:nothing\"]")) }
        rejects("V3") { box(0).getAsJsonObject("links").add("grammarIds", json("[\"no-grammar\"]")) }
        rejects("V3") { box(2).getAsJsonObject("links").add("sentenceIds", json("[\"no-sentence\"]")) }
        // Studio 1.0.74: `noteIds` point at the lesson's notes.
        rejects("V3") { box(2).getAsJsonObject("links").add("noteIds", json("[\"no-note\"]")) }
        rejects("V3") { box(2).getAsJsonObject("links").add("noteIds", json("[\"hope-sentence\"]")) } // a sentence is not a note
    }

    @Test fun noteLinksAreAcceptedAndTheOldIdiomLinksAreAnUnknownKey() {
        val lesson = fixture.apply { box(2).getAsJsonObject("links").add("noteIds", json("[\"note-keep-alive\"]")) }
        validator.validate(lesson); validator.semantics(lesson)
        schemaRejects { box(2).getAsJsonObject("links").add("idiomIds", json("[\"one-step\"]")) }
        schemaRejects { box(2).getAsJsonObject("links").add("noteIds", json("[\"a\",\"b\",\"c\",\"d\",\"e\"]")) }
    }

    @Test fun v4EveryBoxIsTiedToTheSong() = rejects("V4") { box(1).remove("lineIds"); box(1).remove("links") }

    @Test fun v5ChoiceAndListenOptions() {
        rejects("V5") { check(0, 0).getAsJsonArray("options")[2].asJsonObject.addProperty("id", "o-4") }
        rejects("V5") { check(0, 0).addProperty("correctId", "o-4") }
        // Distinct after normalisation (case, trailing punctuation).
        rejects("V5") { check(1, 0).getAsJsonArray("options")[1].asJsonObject.addProperty("text", "Quiet.") }
    }

    @Test fun v6Blank() {
        rejects("V6") { check(1, 2).addProperty("text", "Be ___ in the ___.") }
        rejects("V6") { check(1, 2).addProperty("text", "Please be ____ in the library.") }
        rejects("V6") { check(1, 2).add("answers", json("[\"quiet\", \"Quiet\"]")) }
        rejects("V6") { check(1, 2).add("options", json("[\"calm\", \"quite\"]")) }
        rejects("V6") { check(1, 2).add("answers", json("[\"quiet\", \"silent\"]")); check(1, 2).add("options", json("[\"quiet\", \"silent\"]")) }
    }

    @Test fun v7Match() {
        rejects("V7") { check(2, 0).getAsJsonArray("pairs")[0].asJsonObject.addProperty("id", "p-4") }
        rejects("V7") { check(2, 0).getAsJsonArray("pairs")[1].asJsonObject.addProperty("left", "Step") }
        rejects("V7") { check(2, 0).getAsJsonArray("pairs")[1].asJsonObject.addProperty("right", "قدم") }
    }

    @Test fun v8Order() {
        rejects("V8") { check(0, 1).getAsJsonArray("chunks")[0].asJsonObject.addProperty("id", "c-4") }
        rejects("V8") { check(0, 1).getAsJsonArray("chunks")[2].asJsonObject.addProperty("text", "keep") }
    }

    @Test fun v9PersianAndSongLanguageTexts() {
        rejects("V9") { box(0).addProperty("titleFa", "keep alive") }
        rejects("V9") { box(0).addProperty("noteFa", "keep + object + adjective") }
        rejects("V9") { box(0).getAsJsonArray("examples")[0].asJsonObject.addProperty("text", "Keep the door باز.") }
        rejects("V9") { box(0).getAsJsonArray("examples")[0].asJsonObject.addProperty("meaningFa", "Keep it open.") }
        rejects("V9") { check(0, 0).addProperty("questionFa", "What does it mean?") }
        rejects("V9") { check(0, 0).addProperty("explainFa", "keep + object + adjective") }
    }

    @Test fun v10ReplayStartsInsideTheOneTake() {
        rejects("V10") { check(1, 0).addProperty("replayFromMs", 231_700) }
        val inside = fixture.apply { check(1, 0).addProperty("replayFromMs", 231_699) }
        validator.validate(inside); validator.semantics(inside)
    }

    @Test fun v11OneTakeNameAndType() {
        // The schema's own pattern refuses a voice-v-N name before V11 can; the rule still guards a lesson that reaches it.
        val wrongName = fixture.apply { voices().getAsJsonObject("audio").addProperty("path", "voice-v-1.mp3") }
        val nameError = assertThrows(IllegalArgumentException::class.java) { VoiceValidation.validate(wrongName) }
        assertTrue(nameError.message.orEmpty(), nameError.message.orEmpty().startsWith("[V11] "))
        rejects("V11") { voices().getAsJsonObject("audio").addProperty("mimeType", "audio/mp4") }
        // Another extension with its own type is fine.
        val m4a = fixture.apply { voices().getAsJsonObject("audio").apply { addProperty("path", "voice.m4a"); addProperty("mimeType", "audio/mp4") } }
        validator.validate(m4a); validator.semantics(m4a)
        // A box's own audio (the old shape) never reaches V11: the schema refuses the key first.
        schemaRejects { box(0).add("audio", JsonObject().apply { addProperty("path", "voice-v-1.mp3") }) }
    }

    @Test fun v11ABlockWithoutItsTakeSaysWhichSideIsWrong() {
        // ANDROID_VOICES_FA.md §4 (Studio 1.0.78): voices are optional, but a block without `audio` is a broken pack.
        // The schema refuses it first, so the rule's own message (which names the wrong side, in both languages) is
        // checked directly.
        val lesson = fixture.apply { voices().remove("audio") }
        val error = assertThrows(IllegalArgumentException::class.java) { VoiceValidation.validate(lesson) }
        val message = error.message.orEmpty()
        assertTrue(message, message.startsWith("[V11] "))
        assertTrue(message, message.contains("بلوک ویس بدون صوت"))
        assertTrue(message, message.contains("a voices block without its take"))
    }

    @Test fun v12TheTeacherIsNamed() {
        // The schema already needs both fields; the rule still guards a lesson that reaches it without them.
        val lesson = fixture.apply { voices().getAsJsonObject("teacher").remove("gender") }
        val error = assertThrows(IllegalArgumentException::class.java) { VoiceValidation.validate(lesson) }
        assertTrue(error.message.orEmpty(), error.message.orEmpty().startsWith("[V12] "))
    }
}
