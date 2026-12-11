package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*
import com.hydro.reedance.install.LessonValidation
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * Song class contract (docs/interop/SONG_CLASS_FA.md §10, §12.1–12.3): the merged schema accepts the Studio fixture
 * and rejects broken shapes; every semantic rule S1–S16 and L1–L2 rejects one broken sample with a bilingual message.
 */
class SongClassValidationTest {
    private val validator = LessonValidation(JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject)
    private fun resource(name: String) = JsonParser.parseString(javaClass.getResourceAsStream("/$name")!!.readBytes().decodeToString()).asJsonObject
    private val fixture: JsonObject get() = resource("class.lesson.json")
    private fun check(lesson: JsonObject) { validator.validate(lesson); validator.semantics(lesson) }
    private fun schemaRejects(lesson: JsonObject) {
        try { validator.validate(lesson) } catch(_: IllegalArgumentException) { return }
        fail("The schema accepted a broken class")
    }
    private fun JsonObject.cls() = getAsJsonObject("class")
    private fun JsonObject.step(id: String): JsonObject = cls().getAsJsonArray("chapters").flatMap { it.asJsonObject.getAsJsonArray("steps") }
        .map { it.asJsonObject }.first { it.s("id") == id }
    private fun JsonObject.segment(id: String): JsonObject = cls().getAsJsonArray("segments").map { it.asJsonObject }.first { it.s("id") == id }
    private fun json(text: String) = JsonParser.parseString(text)

    /** The broken sample passes the schema and is rejected by exactly the named rule, in Persian and English. */
    private fun rejects(rule: String, change: JsonObject.() -> Unit) {
        val lesson = fixture.apply(change)
        validator.validate(lesson)
        try { validator.semantics(lesson) } catch(e: IllegalArgumentException) {
            val message = e.message.orEmpty()
            assertTrue("$rule: $message", message.startsWith("[$rule] "))
            assertTrue("$rule needs a Persian message: $message", message.any { it in '\u0600'..'\u06FF' })
            assertTrue("$rule needs an English message: $message", message.contains(" / Song class: "))
            return
        }
        fail("$rule did not reject the sample")
    }

    @Test fun studioFixturePassesAndLessonsWithoutAClassAreUnchanged() {
        check(fixture)
        val model = SongClass.parse(fixture)!!
        assertEquals(5, model.chapters.size)
        assertEquals(19, model.steps.size)
        assertEquals(setOf("choice", "listen", "truefalse", "blank", "match", "order"),
            model.steps.filterIsInstance<ClassStep.Check>().map { it.check.type }.toSet())
        // Regression: the golden lesson (no class) and the 0.1.7 sample still pass, and parse to no class.
        check(resource("lesson.json"))
        check(resource("android-0.1.7-sample.lesson.json"))
        assertNull(SongClass.parse(resource("lesson.json")))
    }

    @Test fun mergedSchemaRejectsBrokenShapes() {
        // An untimed segment (draft shape) is not a published class.
        schemaRejects(fixture.apply { segment("t-001").remove("startMs") })
        // A step with both cues and a check matches no oneOf branch (or both).
        schemaRejects(fixture.apply { step("s-005").add("cues", json("""[{ "say": "t-009" }]""")) })
        // A text element with word fields.
        schemaRejects(fixture.apply { step("s-016").getAsJsonArray("board")[0].asJsonObject.addProperty("meaningFa", "معنی") })
        // Unknown root and media keys stay rejected.
        schemaRejects(fixture.apply { cls().addProperty("extra", 1) })
        schemaRejects(fixture.apply { getAsJsonObject("media").getAsJsonObject("classModel").addProperty("path", "model.mp3") })
    }

    @Test fun l1ClassAndBothAudioFilesComeTogether() {
        rejects("L1") { getAsJsonObject("media").remove("classModel") }
        rejects("L1") { getAsJsonObject("media").remove("classTeacher") }
        rejects("L1") { remove("class") }
    }

    @Test fun l2SegmentsLieInsideTheirFileInOrder() {
        rejects("L2") { segment("m-001").addProperty("endMs", 999_999) }
        rejects("L2") { segment("t-002").addProperty("startMs", 3_000) }
        rejects("L2") { segment("t-001").addProperty("endMs", 400) }
    }

    @Test fun s1IdsAreUnique() {
        rejects("S1") { step("s-004").addProperty("id", "s-003") }
        rejects("S1") { step("s-005").getAsJsonObject("check").getAsJsonArray("options")[1].asJsonObject.addProperty("id", "o-1") }
    }

    @Test fun s2PrefixMatchesTrackAndSpeakerIsModelOnly() {
        rejects("S2") { segment("t-001").addProperty("slow", true) }
        rejects("S2") { segment("t-001").addProperty("track", "model") }
    }

    @Test fun s3TeacherSpeaksPersianAndTheModelNever() {
        rejects("S3") { segment("t-001").addProperty("text", "Hello and welcome") }
        rejects("S3") { segment("m-001").addProperty("text", "quiet آروم") }
    }

    @Test fun s4EverySegmentIsUsed() {
        rejects("S4") {
            cls().getAsJsonArray("segments").add(json("""{ "id": "t-999", "track": "teacher", "text": "سلام", "startMs": 181000, "endMs": 181500 }"""))
        }
    }

    @Test fun s5BankHoldsTeacherSegmentsInOneKeyEach() {
        rejects("S5") { cls().getAsJsonObject("bank").getAsJsonArray("praise").add("m-001") }
        rejects("S5") { cls().getAsJsonObject("bank").getAsJsonArray("waiting").add("t-101") }
    }

    @Test fun s6CueHasOneValidAction() {
        rejects("S6") { step("s-003").getAsJsonArray("cues")[1].asJsonObject.addProperty("pauseMs", 500) }
        rejects("S6") { step("s-004").getAsJsonArray("cues")[3].asJsonObject.addProperty("pauseFor", "m-001") }
        rejects("S6") { step("s-003").getAsJsonArray("cues")[0].asJsonObject.addProperty("songTo", "missing-line") }
        rejects("S6") { step("s-016").getAsJsonArray("cues").add(json("{}")) }
    }

    @Test fun s7OpsAddressShownElementsOfTheStep() {
        rejects("S7") { step("s-003").getAsJsonArray("cues")[2].asJsonObject.getAsJsonArray("board")[0].asJsonObject.addProperty("text", "nowhere") }
        rejects("S7") { step("s-003").getAsJsonArray("cues")[0].asJsonObject.getAsJsonArray("board").add(json("""{ "op": "highlight", "el": "b-2", "text": "quiet" }""")) }
        rejects("S7") { step("s-006").getAsJsonArray("cues")[1].asJsonObject.getAsJsonArray("board").add(json("""{ "op": "clear", "el": "b-1" }""")) }
    }

    @Test fun s8EveryElementIsShown() {
        rejects("S8") { step("s-016").getAsJsonArray("board").add(json("""{ "id": "b-2", "type": "text", "text": "never shown", "lang": "target", "style": "note" }""")) }
    }

    @Test fun s9TeachingStepsSpeak() {
        rejects("S9") {
            step("s-016").add("cues", json("""[{ "pauseMs": 800, "board": [{ "op": "show", "el": "b-1" }] }]"""))
            step("s-005").add("feedback", json("""{ "correct": "t-024" }""")) // keeps t-024 in use (S4)
        }
    }

    @Test fun s10ReferencesExist() {
        rejects("S10") { step("s-003").getAsJsonObject("about").add("lexemeIds", json("""["en:nowhere"]""")) }
        rejects("S10") { step("s-003").getAsJsonArray("board")[1].asJsonObject.addProperty("lexemeId", "en:nowhere") }
    }

    @Test fun s11KindRequirements() {
        rejects("S11") { step("s-004").addProperty("kind", "word") }
        rejects("S11") { step("s-006").getAsJsonArray("cues")[1].asJsonObject.remove("board") }
        rejects("S11") { step("s-016").addProperty("kind", "intro") }
    }

    @Test fun s12ChapterKindsAndKeepBoard() {
        rejects("S12") { step("s-003").addProperty("keepBoard", true) }
        rejects("S12") { cls().getAsJsonArray("chapters")[2].asJsonObject.addProperty("kind", "outro") }
    }

    @Test fun s13QuestionBodies() {
        rejects("S13") { step("s-005").getAsJsonObject("check").addProperty("correctId", "o-4") }
        rejects("S13") { step("s-005").add("feedback", json("""{ "wrong": "m-001" }""")) }
        rejects("S13") { step("s-012").getAsJsonObject("check").addProperty("text", "Keep ____ clean") }
    }

    @Test fun s14ReplayPointsBackToTeaching() {
        rejects("S14") { step("s-005").add("replay", json("""[{ "step": "s-006" }]""")) }
        rejects("S14") { step("s-005").add("replay", json("""[{ "step": "s-003", "fromCue": 4, "toCue": 4 }]""")) }
        rejects("S14") {
            step("s-012").add("replay", json("""[{ "step": "s-011" }]"""))
            step("s-011").addProperty("optional", true)
        }
    }

    @Test fun s15LineRoles() {
        rejects("S15") { cls().add("lineRoles", json("""[{ "lineId": "line-1", "role": "teach" }]""")) }
        rejects("S15") { cls().getAsJsonArray("lineRoles")[1].asJsonObject.addProperty("sameAs", "line-1") }
    }

    @Test fun s16RewriteMarks() {
        rejects("S16") { step("s-006").getAsJsonArray("board")[0].asJsonObject.getAsJsonArray("to")[1].asJsonObject.remove("mark") }
        rejects("S16") { step("s-006").getAsJsonArray("board")[0].asJsonObject.getAsJsonArray("from")[0].asJsonObject.addProperty("mark", "added") }
    }
}
