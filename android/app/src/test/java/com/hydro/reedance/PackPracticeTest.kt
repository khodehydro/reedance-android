package com.hydro.reedance

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*
import com.hydro.reedance.install.LessonValidation
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * The pack architecture's practice (ANDROID_PACKS_HANDOFF_FA.md §B10): the Studio's golden `practice-v2.lesson.json`
 * (contracts/v1/fixtures) carries every listening question, gap and echo line; the app builds none of its own.
 */
class PackPracticeTest {
    private val schema = JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject
    private val validator = LessonValidation(schema)
    private fun resource(name: String): JsonObject =
        JsonParser.parseString(javaClass.getResourceAsStream("/$name")!!.readBytes().decodeToString()).asJsonObject
    private val golden: JsonObject get() = resource("practice-v2.lesson.json")
    private fun install(lesson: JsonObject) { validator.validate(lesson); validator.semantics(lesson) }
    private fun rejectedAt(path: String, change: JsonObject.() -> Unit) {
        val lesson = golden.apply(change)
        try { install(lesson) } catch(error: IllegalArgumentException) {
            assertTrue("expected $path, got ${error.message}", error.message.orEmpty().startsWith(path))
            return
        }
        fail("Expected rejection at $path")
    }
    private fun JsonObject.question(index: Int) = getAsJsonArray("questions")[index].asJsonObject
    private fun ids(vararg values: String) = JsonArray().apply { values.forEach { add(it) } }

    @Test fun goldenPackPassesTheMergedSchemaAndEveryRule() { install(golden) }

    @Test fun eachBrokenRuleIsRejectedWithItsPath() {
        rejectedAt("questions[4].listen") { question(4).obj("listen").addProperty("startMs", 100) }
        rejectedAt("questions[4].listen.lineIds") { question(4).obj("listen").add("lineIds", ids("line-1", "line-3")) }
        rejectedAt("questions[4].listen.lineIds[0]") { question(4).obj("listen").add("lineIds", ids("line-4")) } // Spanish line
        rejectedAt("questions[1].listen") { question(1).add("listen", question(4).obj("listen").deepCopy()) } // on word-match
        rejectedAt("questions[2].translationFa") { question(2).remove("translationFa") }
        rejectedAt("questions[4].extraChunks[0].text") { question(4).getAsJsonArray("extraChunks")[0].asJsonObject.addProperty("text", "One") }
        rejectedAt("gapFill.levels.easy[0].distractors") {
            obj("gapFill").obj("levels").getAsJsonArray("easy")[0].asJsonObject.getAsJsonArray("distractors").remove(0)
        }
        rejectedAt("gapFill.levels.easy[0].distractors[0]") {
            obj("gapFill").obj("levels").getAsJsonArray("easy")[0].asJsonObject.apply {
                add("tokens", JsonArray().apply { add(0) })
                getAsJsonArray("distractors").set(0, JsonPrimitive("One"))
            }
        }
        rejectedAt("echo.lineIds[1]") { obj("echo").add("lineIds", ids("line-3", "line-2")) }
        rejectedAt("questions[4].context") { question(4).addProperty("context", "One quiet step.") }
        // An empty level or echo list is named, not just a bare schema failure.
        rejectedAt("gapFill.levels.easy: an empty level") { obj("gapFill").obj("levels").add("easy", JsonArray()) }
        rejectedAt("echo.lineIds: at least one line") { obj("echo").add("lineIds", JsonArray()) }
        // A hidden punctuation token (a "!" token added to line 1).
        rejectedAt("gapFill.levels.easy[0].tokens[0]") {
            getAsJsonArray("lyrics")[0].asJsonObject.apply {
                addProperty("text", s("text") + " !")
                getAsJsonArray("tokens").add(JsonObject().apply { addProperty("surface", "!"); addProperty("translationFa", "!"); addProperty("translationEn", "!") })
            }
            obj("gapFill").obj("levels").getAsJsonArray("easy")[0].asJsonObject.add("tokens", JsonArray().apply { add(3) })
        }
    }

    @Test fun aPackWithoutAccessIsRefused() {
        try { validator.validate(golden.apply { remove("access") }); fail("Expected rejection") } catch(_: IllegalArgumentException) {}
    }

    @Test fun aSongWithoutListeningPracticeHasNoListeningQuestionsAndNoGames() {
        val sample = resource("android-0.1.7-sample.lesson.json")
        install(sample)
        assertTrue(preparePracticeQuestions(sample).none { it.listening != null })
        GapLevel.entries.forEach { assertTrue(gapLines(sample, it).isEmpty()) }
        assertTrue(echoLines(sample).isEmpty())
        assertFalse(sample.has("gapFill"))
    }

    @Test fun questionsAreThePacksOwn() {
        val questions = preparePracticeQuestions(golden)
        assertEquals(8, questions.size)
        val listening = questions.filter { it.listening != null }
        assertEquals(listOf(0L to 2000L, 4000L to 6000L, 8000L to 9500L), listening.map { it.listening!!.startMs to it.listening!!.endMs })
        val persian = questions.single { it.key.questionId == "listen-fa-line-3" }
        assertTrue(persian.listening!!.persianPieces)
        assertNull(persian.orderMeaningFa)
        // Without the song's audio the round keeps the other five.
        assertEquals(5, questions.count { it.listening == null })
    }

    @Test fun orderPiecesAreSeededAndNeverSolved() {
        val question = golden.question(4)
        val pieces = orderPieces(question)
        assertEquals(pieces, orderPieces(golden.question(4)))
        assertTrue(pieces.containsAll(listOf("extra-1", "extra-2")))
        assertNotEquals(listOf("part-1", "part-2", "part-3"), pieces.filter { it.startsWith("part-") }) // never reads solved
        assertTrue(gradeOrderWithExtras(question, listOf("part-1", "part-2", "part-3")).correct)
        assertFalse(gradeOrderWithExtras(question, listOf("part-1", "part-2", "extra-1")).correct)
        assertFalse(gradeOrderWithExtras(question, listOf("part-1", "extra-2", "part-3")).correct)
    }

    @Test fun gapLinesComeOnlyFromGapFill() {
        val lesson = golden
        val easy = gapLines(lesson, GapLevel.Easy)
        assertEquals(listOf("line-1", "line-2", "line-3", "line-5", "line-6"), easy.map { it.lineId }) // no Spanish line-4
        assertEquals(listOf("line-1", "line-2", "line-3", "line-5"), easy.filter { it.gaps.isNotEmpty() }.map { it.lineId })
        val songWords = lesson.a("lyrics").flatMap { line -> line.a("tokens").map { practiceKey(it.s("surface"), "en-GB") } }.toSet()
        easy.filter { it.gaps.isNotEmpty() }.forEach { line ->
            line.gaps.forEach { gap ->
                val wrong = gapChoices(line, gap, lesson.s("locale")).filterNot { gapAnswerMatches(gap.surface, it) }
                assertEquals(3, wrong.size)
                assertTrue(line.distractors.containsAll(wrong))
            }
        }
        assertTrue(songWords.isNotEmpty())
    }

    @Test fun echoLinesAreExactlyThePacks() {
        assertEquals(listOf("line-1", "line-2", "line-3", "line-5"), echoLines(golden).map { it.lineId })
    }
}
