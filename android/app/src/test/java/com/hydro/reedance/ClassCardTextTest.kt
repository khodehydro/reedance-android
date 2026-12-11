package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * The six question types of the song class with a correct answer, a wrong one and «نمی‌دونم» (§5.4, §12.11):
 * grading plus what the result card shows. The card itself is covered by androidTest/ClassQuestionCardTest.
 */
class ClassCardTextTest {
    private val lesson = JsonParser.parseString(javaClass.getResourceAsStream("/class.lesson.json")!!.readBytes().decodeToString()).asJsonObject
    private val songClass = SongClass.parse(lesson)!!
    private fun check(id: String) = (songClass.step(id) as ClassStep.Check).check

    private fun assertCase(check: ClassCheck, right: ClassAnswer, wrong: ClassAnswer) {
        val ok = gradeClassCheck(check, right, "en")
        assertTrue("${check.type}: right answer", ok.correct)
        assertEquals(classCorrectAnswerText(check), classGivenAnswerText(check, right))
        val bad = gradeClassCheck(check, wrong, "en")
        assertFalse("${check.type}: wrong answer", bad.correct)
        assertFalse(bad.dontKnow)
        assertNotEquals(classCorrectAnswerText(check), classGivenAnswerText(check, wrong))
        val unknown = gradeClassCheck(check, ClassAnswer.DontKnow, "en")
        assertFalse(unknown.correct)
        assertTrue("${check.type}: don't know", unknown.dontKnow)
        assertEquals(CLASS_DONT_KNOW_FA, classGivenAnswerText(check, ClassAnswer.DontKnow))
    }

    @Test fun allSixTypesWithRightWrongAndDontKnow() {
        val types = songClass.steps.filterIsInstance<ClassStep.Check>().map { it.check.type }.toSet()
        assertEquals(setOf("choice", "listen", "truefalse", "blank", "match", "order"), types)

        val choice = check("s-005") as ClassCheck.Choice
        assertCase(choice, ClassAnswer.Option(choice.correctId), ClassAnswer.Option(choice.options.first { it.id != choice.correctId }.id))

        val listen = check("s-009") as ClassCheck.Listen
        assertCase(listen, ClassAnswer.Option(listen.correctId), ClassAnswer.Option(listen.options.first { it.id != listen.correctId }.id))

        val trueFalse = check("s-007") as ClassCheck.TrueFalse
        assertCase(trueFalse, ClassAnswer.TrueFalse(trueFalse.answer), ClassAnswer.TrueFalse(!trueFalse.answer))
        assertEquals(if(trueFalse.answer) CLASS_TRUE_FA else CLASS_FALSE_FA, classCorrectAnswerText(trueFalse))

        val blank = check("s-012") as ClassCheck.Blank
        val wrongWord = blank.options?.firstOrNull { it !in blank.answers } ?: "zzz"
        assertCase(blank, ClassAnswer.Text(blank.answers.first()), ClassAnswer.Text(wrongWord))
        assertFalse(classCorrectAnswerText(blank).contains(CLASS_BLANK))
        assertTrue(classCorrectAnswerText(blank).contains(blank.answers.first()))

        val match = check("s-018") as ClassCheck.Match
        val ids = match.pairs.map { it.id }
        val swapped = ids.zip(ids.drop(1) + ids.first()).toMap()
        assertCase(match, ClassAnswer.Pairs(ids.associateWith { it }), ClassAnswer.Pairs(swapped))
        assertEquals(match.pairs.size, classCorrectAnswerText(match).lines().size)

        val order = check("s-013") as ClassCheck.Order
        val right = order.chunks.map { it.id }
        assertCase(order, ClassAnswer.Sequence(right), ClassAnswer.Sequence(right.reversed()))
    }

    @Test fun aTypedBlankIsShownAsTheUserTypedIt() {
        val blank = check("s-012") as ClassCheck.Blank
        val typed = classGivenAnswerText(blank, ClassAnswer.Text("  Something  "))
        assertTrue(typed.contains("Something"))
        assertFalse(typed.contains(CLASS_BLANK))
    }

    @Test fun matchRightColumnIsShuffledAndComplete() {
        val match = check("s-018") as ClassCheck.Match
        repeat(30) {
            val order = classMatchRightOrder(match.pairs, Random(it))
            assertEquals(match.pairs.map { p -> p.id }.toSet(), order.toSet())
            assertNotEquals(match.pairs.map { p -> p.id }, order)
        }
    }
}
