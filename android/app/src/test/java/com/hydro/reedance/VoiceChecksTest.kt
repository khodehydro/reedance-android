package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * The six question types of a teacher-voice box (SONG_VOICES_FA.md §4.4, §6.4; Studio src/shared/voiceAnswer.ts):
 * a right answer, a wrong one and «نمی‌دونم» for each, what the result card shows, the typed-answer normalisation and
 * the shuffles that never keep the original order. Moved here from the song class tests (handoff §D-5).
 */
class VoiceChecksTest {
    private val lesson = JsonParser.parseString(javaClass.getResourceAsStream("/voices.lesson.json")!!.readBytes().decodeToString()).asJsonObject
    private val checks = SongVoices.parse(lesson)!!.boxes.flatMap { it.checks }.map { it.check }
    private inline fun <reified T: VoiceCheckType> check(): T = checks.filterIsInstance<T>().first()

    private fun assertCase(check: VoiceCheckType, right: VoiceAnswer, wrong: VoiceAnswer) {
        val ok = gradeVoiceCheck(check, right, "en-GB")
        assertTrue("${check.type}: right answer", ok.correct)
        assertFalse(ok.dontKnow)
        val bad = gradeVoiceCheck(check, wrong, "en-GB")
        assertFalse("${check.type}: wrong answer", bad.correct)
        assertFalse(bad.dontKnow)
        val unknown = gradeVoiceCheck(check, VoiceAnswer.DontKnow, "en-GB")
        assertFalse(unknown.correct)
        assertTrue("${check.type}: don't know", unknown.dontKnow)
        assertEquals(VoiceResult.Correct, voiceResult(ok))
        assertEquals(VoiceResult.Wrong, voiceResult(bad))
        assertEquals(VoiceResult.DontKnow, voiceResult(unknown))
    }

    @Test fun allSixTypesWithRightWrongAndDontKnow() {
        assertEquals(setOf("choice", "listen", "truefalse", "blank", "match", "order"), checks.map { it.type }.toSet())

        val choice = check<VoiceCheckType.Choice>()
        assertCase(choice, VoiceAnswer.Option(choice.correctId), VoiceAnswer.Option(choice.options.first { it.id != choice.correctId }.id))
        // An answer of another shape is never right.
        assertFalse(gradeVoiceCheck(choice, VoiceAnswer.TrueFalse(true), "en-GB").correct)

        val listen = check<VoiceCheckType.Listen>()
        assertCase(listen, VoiceAnswer.Option(listen.correctId), VoiceAnswer.Option(listen.options.first { it.id != listen.correctId }.id))

        val trueFalse = check<VoiceCheckType.TrueFalse>()
        assertCase(trueFalse, VoiceAnswer.TrueFalse(trueFalse.answer), VoiceAnswer.TrueFalse(!trueFalse.answer))

        val blank = check<VoiceCheckType.Blank>()
        val wrongWord = blank.options?.firstOrNull { it !in blank.answers } ?: "zzz"
        assertCase(blank, VoiceAnswer.Text(blank.answers.first()), VoiceAnswer.Text(wrongWord))

        val match = check<VoiceCheckType.Match>()
        val ids = match.pairs.map { it.id }
        val swapped = ids.zip(ids.drop(1) + ids.first()).toMap()
        assertCase(match, VoiceAnswer.Pairs(ids.associateWith { it }), VoiceAnswer.Pairs(swapped))
        // Every wrongly joined pair is named; «نمی‌دونم» answers none of them.
        assertEquals(ids, gradeVoiceCheck(match, VoiceAnswer.Pairs(swapped), "en-GB").wrongPairs)
        assertEquals(ids, gradeVoiceCheck(match, VoiceAnswer.DontKnow, "en-GB").wrongPairs)

        val order = check<VoiceCheckType.Order>()
        val right = order.chunks.map { it.id }
        assertCase(order, VoiceAnswer.Sequence(right), VoiceAnswer.Sequence(right.reversed()))
    }

    @Test fun theResultCardShowsTheRightAnswer() {
        val choice = check<VoiceCheckType.Choice>()
        assertEquals(choice.options.first { it.id == choice.correctId }.text, voiceCorrectAnswerText(choice))
        val trueFalse = check<VoiceCheckType.TrueFalse>()
        assertEquals(if(trueFalse.answer) VOICE_TRUE_FA else VOICE_FALSE_FA, voiceCorrectAnswerText(trueFalse))
        val blank = check<VoiceCheckType.Blank>()
        assertTrue(blank.text.contains(VOICE_BLANK))
        assertFalse(voiceCorrectAnswerText(blank).contains(VOICE_BLANK))
        assertEquals(voiceFillBlank(blank.text, blank.answers.first()), voiceCorrectAnswerText(blank))
        val match = check<VoiceCheckType.Match>()
        assertEquals(match.pairs.map { "${it.left} = ${it.right}" }, voiceCorrectAnswerText(match).lines())
        val order = check<VoiceCheckType.Order>()
        assertEquals(order.chunks.joinToString(" ") { it.text }, voiceCorrectAnswerText(order))
    }

    @Test fun typedBlankAnswersAreNormalized() {
        assertEquals("don't know", normalizeVoiceAnswer("  Don\u2019t   KNOW!  ", "en-GB"))
        assertEquals("'it's", normalizeVoiceAnswer("\u2018It\u2019s…", "en-GB"))
        val blank = VoiceCheckType.Blank("q", "e", "I ___ it", listOf("don't know"), null)
        assertTrue(gradeVoiceCheck(blank, VoiceAnswer.Text("  Don\u2019t   KNOW!  "), "en-GB").correct)
        assertFalse(gradeVoiceCheck(blank, VoiceAnswer.Text("dont know"), "en-GB").correct)
        assertFalse(gradeVoiceCheck(blank, VoiceAnswer.Text(""), "en-GB").correct)
    }

    @Test fun shufflesNeverKeepTheOriginalOrder() {
        val order = check<VoiceCheckType.Order>()
        val match = check<VoiceCheckType.Match>()
        repeat(50) { seed ->
            val chunks = voiceShuffledOrder(order.chunks, Random(seed))
            assertEquals(order.chunks.map { it.id }.toSet(), chunks.toSet())
            assertNotEquals(order.chunks.map { it.id }, chunks)
            val right = voiceMatchRightOrder(match.pairs, Random(seed))
            assertEquals(match.pairs.map { it.id }.toSet(), right.toSet())
            assertNotEquals(match.pairs.map { it.id }, right)
        }
        assertEquals(listOf("a"), shuffleNotIdentity(listOf("a")))
    }
}
