package com.hydro.reedance

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import com.google.gson.JsonParser
import com.hydro.reedance.data.Settings
import com.hydro.reedance.domain.*
import com.hydro.reedance.ui.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Song class UI (SONG_CLASS_FA.md §12.5): every check type answered right, wrong and «نمی‌دونم»; an answered check
 * shows only its result card; the intro (full / quick, resume, preview) and the report card. The texts of the result
 * card are unit-tested in ClassCardTextTest; quick mode, resume and the engine timings in ClassEngineTest.
 */
class ClassQuestionCardTest {
    @get:Rule val compose = createComposeRule()

    private val right = "نتیجه: درسته"
    private val wrong = "نتیجه: غلطه"
    private val dontKnow = "نتیجه: نمی‌دونم"

    private fun check(id: String, check: ClassCheck) = ClassStep.Check(id, ClassAbout(lexemeIds = listOf("lx-keep")), false, check,
        emptyList(), null, null)

    private val choice = check("s-005", ClassCheck.Choice("معنی keep چیه؟", "t-009", "keep یعنی نگه داشتن.",
        listOf(ClassOption("o-1", "نگه داشتن"), ClassOption("o-2", "از دست دادن")), "o-1"))
    private val listen = check("s-009", ClassCheck.Listen("کدوم رو شنیدی؟", "t-015", "گفت keep it.", "m-007",
        listOf(ClassOption("o-1", "keep it"), ClassOption("o-2", "leave it")), "o-1"))
    private val trueFalse = check("s-007", ClassCheck.TrueFalse("درسته یا غلط؟", "t-012", "keep یعنی نگه داشتن.",
        "Keep means to lose.", answer = false))
    private val blank = check("s-012", ClassCheck.Blank("جای خالی رو پر کن.", "t-020", "فعل keep بعد از I میاد.", "I ___ it.",
        listOf("keep"), null))
    private val match = check("s-018", ClassCheck.Match("هر کلمه رو به معنیش وصل کن.", "t-026", "سه فعل این آهنگ.", listOf(
        MatchPair("p-1", "keep", "نگه داشتن", emptyList()), MatchPair("p-2", "lose", "از دست دادن", emptyList()),
        MatchPair("p-3", "find", "پیدا کردن", emptyList()))))
    private val order = check("s-013", ClassCheck.Order("جمله رو بچین.", "t-021", "I keep it.",
        listOf(OrderChunk("c-1", "I"), OrderChunk("c-2", "keep"), OrderChunk("c-3", "it"))))

    private fun show(step: ClassStep.Check, resultOnly: ClassAnswer? = null, onListen: (String) -> Unit = {}, onProceed: () -> Unit = {}) {
        val shuffled = (step.check as? ClassCheck.Order)?.let { listOf("c-3", "c-1", "c-2") } ?: emptyList()
        compose.setContent {
            CompositionLocalProvider(LocalFa provides true, LocalReducedMotion provides true, LocalLayoutDirection provides LayoutDirection.Rtl) {
                ReedanceTheme(Settings(language = "fa")) {
                    var question by remember {
                        mutableStateOf(resultOnly?.let { ClassQuestion(step, shuffled, it, gradeClassCheck(step.check, it, "en"), resultOnly = true) }
                            ?: ClassQuestion(step, shuffled))
                    }
                    val env = BoardEnv(boardColors(), boardTargetFamily("en"), reduced = true, playingLine = null, tapEnabled = false, onTap = {})
                    ClassQuestionCard(question, env, waitingTap = resultOnly != null,
                        submit = { answer -> question = question.copy(answer = answer, grade = gradeClassCheck(step.check, answer, "en")) },
                        listenAgain = onListen, proceed = onProceed)
                }
            }
        }
    }

    private fun result(description: String) = compose.onNodeWithContentDescription(description).assertExists()
    private fun yourAnswerShown(shown: Boolean) =
        if(shown) compose.onNodeWithText("✗ جواب تو").assertExists() else compose.onNodeWithText("✗ جواب تو").assertDoesNotExist()
    private fun dontKnowTap() = compose.onNodeWithText(CLASS_DONT_KNOW_FA).performClick()
    private fun submitTap() = compose.onNodeWithText("ثبت").performClick()

    // choice
    @Test fun choiceRight() { show(choice); compose.onNodeWithText("نگه داشتن").performClick(); result(right); yourAnswerShown(false) }
    @Test fun choiceWrongShowsBothAnswers() {
        show(choice); compose.onNodeWithText("از دست دادن").performClick(); result(wrong); yourAnswerShown(true)
        compose.onNodeWithText("✓ جواب درست").assertExists()
        compose.onNodeWithText(CLASS_DONT_KNOW_FA).assertDoesNotExist() // asked once: the inputs are gone
    }
    @Test fun choiceDontKnow() { show(choice); dontKnowTap(); result(dontKnow); yourAnswerShown(false); compose.onNodeWithText("✓ جواب درست").assertExists() }

    // listen
    @Test fun listenReplaysItsSegmentThenGrades() {
        val heard = mutableListOf<String>()
        show(listen, onListen = { heard += it })
        compose.onNodeWithText("دوباره بشنو").performClick()
        compose.runOnIdle { assertEquals(listOf("m-007"), heard) }
        compose.onNodeWithText("keep it").performClick(); result(right)
    }
    @Test fun listenWrong() { show(listen); compose.onNodeWithText("leave it").performClick(); result(wrong); yourAnswerShown(true) }
    @Test fun listenDontKnow() { show(listen); dontKnowTap(); result(dontKnow) }

    // truefalse
    @Test fun trueFalseRight() { show(trueFalse); compose.onNodeWithText(CLASS_FALSE_FA).performClick(); result(right) }
    @Test fun trueFalseWrong() { show(trueFalse); compose.onNodeWithText(CLASS_TRUE_FA).performClick(); result(wrong); yourAnswerShown(true) }
    @Test fun trueFalseDontKnow() { show(trueFalse); dontKnowTap(); result(dontKnow) }
    // The contract fixture's statement is Persian with a quoted English sentence: shown right to left (dir="auto").
    @Test fun trueFalsePersianStatement() {
        val persian = check("s-007", ClassCheck.TrueFalse("درسته یا غلط؟", "t-012", "جمله فعل دارد: step.",
            "در «One quiet step.» فعل جمله حذف شده است.", answer = true))
        show(persian)
        compose.onNodeWithText("فعل جمله حذف شده است", substring = true).assertExists()
        compose.onNodeWithText(CLASS_TRUE_FA).performClick(); result(right)
    }

    // blank (typed)
    @Test fun blankTypedRight() {
        show(blank)
        compose.onNodeWithText("ثبت").assertIsNotEnabled() // nothing typed yet
        compose.onNode(hasSetTextAction()).performTextInput("Keep")
        submitTap(); result(right)
    }
    @Test fun blankTypedWrong() {
        show(blank); compose.onNode(hasSetTextAction()).performTextInput("lose"); submitTap(); result(wrong)
        compose.onNodeWithText("I lose it.").assertExists()
        compose.onNodeWithText("I keep it.").assertExists()
    }
    @Test fun blankDontKnow() { show(blank); dontKnowTap(); result(dontKnow); yourAnswerShown(false) }

    // match
    private fun join(left: String, right: String) {
        compose.onNodeWithText(left).performClick(); compose.onNodeWithText(right).performClick()
    }
    @Test fun matchRight() {
        show(match)
        join("keep", "نگه داشتن"); join("lose", "از دست دادن")
        compose.onNodeWithText("ثبت").assertIsNotEnabled() // every pair must be joined
        join("find", "پیدا کردن"); submitTap(); result(right)
    }
    @Test fun matchWrong() {
        show(match)
        join("keep", "از دست دادن"); join("lose", "نگه داشتن"); join("find", "پیدا کردن"); submitTap(); result(wrong); yourAnswerShown(true)
    }
    @Test fun matchTapOnAJoinedItemUndoesIt() {
        show(match)
        join("keep", "از دست دادن")
        compose.onNodeWithText("keep").performClick() // undo and reselect
        compose.onNodeWithText("نگه داشتن").performClick()
        join("lose", "از دست دادن"); join("find", "پیدا کردن"); submitTap(); result(right)
    }
    @Test fun matchDontKnow() { show(match); dontKnowTap(); result(dontKnow) }

    // order
    @Test fun orderRight() {
        show(order)
        listOf("I", "keep").forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithText("ثبت").assertIsNotEnabled()
        compose.onNodeWithText("it").performClick(); submitTap(); result(right)
    }
    @Test fun orderWrong() {
        show(order); listOf("it", "keep", "I").forEach { compose.onNodeWithText(it).performClick() }; submitTap(); result(wrong)
        compose.onNodeWithText("it keep I").assertExists()
        compose.onNodeWithText("I keep it").assertExists()
    }
    @Test fun orderDontKnow() { show(order); dontKnowTap(); result(dontKnow) }

    // An answered check reached again (next / previous) shows only its result card, never the inputs (§5.4).
    @Test fun answeredCheckShowsOnlyItsResultAndContinues() {
        var proceeded = 0
        show(choice, resultOnly = ClassAnswer.Option("o-2"), onProceed = { proceeded++ })
        result(wrong)
        compose.onNodeWithText(CLASS_DONT_KNOW_FA).assertDoesNotExist()
        compose.onNodeWithText("ادامه").performClick()
        compose.runOnIdle { assertEquals(1, proceeded) }
    }

    // Intro: full / quick, resume after the app was closed, preview.
    private val songClass = run {
        fun teach(id: String, optional: Boolean) = ClassStep.Teach(id, "explain", ClassAbout(), optional, false, emptyList(),
            listOf(ClassCue(say = "t-$id")))
        val steps1 = listOf(teach("s-1", false), teach("s-2", true))
        val steps2 = listOf(teach("s-3", false), choice)
        SongClass("کلاس keep", "یک کلاس کوتاه.", listOf("فعل keep"), "teacher", "model",
            listOf("s-1", "s-2", "s-3").mapIndexed { i, id -> ClassSegment("t-$id", ClassTrack.Teacher, "x", null, null, i * 90_000L, (i + 1) * 90_000L) },
            emptyMap(), emptyList(), listOf(ClassChapter("ch-1", "intro", "آشنایی", steps1), ClassChapter("ch-2", "words", "کلمه‌ها", steps2)))
    }

    private fun intro(progress: ClassProgress, preview: Boolean = false, start: (Boolean) -> Unit = {}, quickChanged: (Boolean) -> Unit = {}) {
        compose.setContent {
            CompositionLocalProvider(LocalFa provides true, LocalReducedMotion provides true, LocalLayoutDirection provides LayoutDirection.Rtl) {
                ReedanceTheme(Settings(language = "fa")) {
                    var quick by remember { mutableStateOf(progress.quick) }
                    ClassIntro(songClass, progress, preview, quick, { quick = it; quickChanged(it) }, back = {}, start = start)
                }
            }
        }
    }

    @Test fun introOffersFullAndQuickAndStartsFresh() {
        val starts = mutableListOf<Boolean>(); val quick = mutableListOf<Boolean>()
        intro(ClassProgress(9), start = { starts += it }, quickChanged = { quick += it })
        compose.onNodeWithText("کامل", substring = true).assertExists()
        compose.onNodeWithText("سریع", substring = true).performClick()
        compose.onNodeWithText("از اول").assertDoesNotExist()
        compose.onNodeWithText("شروع").performClick()
        compose.runOnIdle { assertEquals(listOf(true), quick); assertEquals(listOf(true), starts) }
    }

    @Test fun introResumesAfterTheAppWasClosed() {
        val starts = mutableListOf<Boolean>()
        intro(ClassProgress(9, stepId = "s-3", chapterId = "ch-2", done = setOf("s-1", "s-2")), start = { starts += it })
        compose.onNodeWithText("ادامه").performClick()
        compose.onNodeWithText("از اول").performClick()
        compose.runOnIdle { assertEquals(listOf(false, true), starts) }
    }

    @Test fun previewSaysOnlyTheFirstChapterPlays() {
        intro(ClassProgress(9), preview = true)
        compose.onNodeWithText("در پیش‌نمایش", substring = true).assertExists()
    }

    // Report card (§5.7).
    private val lesson = JsonParser.parseString("""{"vocabulary":[{"lexemeId":"lx-keep","lemma":"keep","translationFa":"نگه داشتن"}],
        "grammar":[],"idioms":[]}""").asJsonObject

    private fun report(report: ClassReport, review: () -> Unit = {}, again: () -> Unit = {}, toSong: () -> Unit = {}) = compose.setContent {
        CompositionLocalProvider(LocalFa provides true, LocalReducedMotion provides true, LocalLayoutDirection provides LayoutDirection.Rtl) {
            ReedanceTheme(Settings(language = "fa")) { ClassReportCard(lesson, report, review, again, toSong) }
        }
    }

    @Test fun reportListsMissesAndOpensTheReviewBox() {
        var reviews = 0; var again = 0
        report(ClassReport(2, 3, 240_000, listOf("lx-keep"), emptyList(), emptyList()), review = { reviews++ }, again = { again++ })
        compose.onNodeWithText("۲ از ۳").assertExists()
        compose.onNodeWithText("۴ دقیقه").assertExists()
        compose.onNodeWithText("keep").assertExists()
        compose.onNodeWithText("مرور این‌ها").performClick()
        compose.onNodeWithText("کلاس دوباره").performClick()
        compose.runOnIdle { assertEquals(1, reviews); assertEquals(1, again) }
    }

    @Test fun reportCountsOnlyAnsweredQuestionsAndNamesTheSkippedOnes() {
        report(ClassReport(2, 3, 240_000, emptyList(), emptyList(), emptyList(), skipped = 2))
        compose.onNodeWithText("۲ از ۳").assertExists()
        compose.onNodeWithText("۲ سؤال بدون جواب رد شد.").assertExists()
    }

    @Test fun reportWithoutMissesHasNoReviewButton() {
        var toSong = 0
        report(ClassReport(3, 3, 60_000, emptyList(), emptyList(), emptyList()), toSong = { toSong++ })
        compose.onNodeWithText("مرور این‌ها").assertDoesNotExist()
        compose.onNodeWithText("همهٔ سؤال‌ها را درست", substring = true).assertExists()
        compose.onAllNodesWithText("برو به آهنگ").onFirst().performClick()
        compose.runOnIdle { assertTrue(toSong >= 1) }
    }
}
