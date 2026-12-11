package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.domain.*
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Song class engine, docs/interop/SONG_CLASS_FA.md §5 and the §12.5 list. */
class ClassEngineTest {
    private val lesson = JsonParser.parseString(javaClass.getResourceAsStream("/class.lesson.json")!!.readBytes().decodeToString()).asJsonObject
    private val songClass = SongClass.parse(lesson)!!

    /** Records what plays; time passes instantly unless [blockSleeps]. */
    private class FakeAudio(var blockSleeps: Boolean = false, val blockOnly: Long? = null) : ClassAudio {
        val log = mutableListOf<String>()
        var onSay: (ClassSegment) -> Unit = {}
        override suspend fun say(segment: ClassSegment) { log += "say:${segment.id}"; onSay(segment) }
        override suspend fun song(fromMs: Long, toMs: Long?) { log += "song:$fromMs-$toMs" }
        override suspend fun sleep(ms: Long, progress: (Float) -> Unit) { log += "sleep:$ms"; if(blockSleeps || ms == blockOnly) awaitCancellation() }
    }

    private fun engine(audio: FakeAudio, quick: Boolean = false, seed: Int = 1, results: MutableList<Pair<String, CheckResult>> = mutableListOf()) =
        ClassEngine(ClassPlan(songClass, quick), audio, "en-GB", Random(seed), onResult = { step, result, _ -> results += step.id to result })

    private fun check(id: String) = songClass.step(id) as ClassStep.Check
    private fun teach(id: String) = songClass.step(id) as ClassStep.Teach

    @Test fun pauseForFormula() {
        assertEquals(2_000L, ClassTiming.pauseForMs(0))
        assertEquals(2_000L, ClassTiming.pauseForMs(600))     // 1900 → clamped up
        assertEquals(2_001L, ClassTiming.pauseForMs(667))     // round(2000.5)
        assertEquals(2_500L, ClassTiming.pauseForMs(1_000))
        assertEquals(4_000L, ClassTiming.pauseForMs(2_000))
        assertEquals(12_000L, ClassTiming.pauseForMs(20_000)) // clamped down
        // m-001 is 400..1000 ms in the fixture: 1.5 × 600 + 1000 = 1900 → 2000.
        assertEquals(2_000L, ClassTiming.pauseForMs(songClass.segments.getValue("m-001").durationMs))
    }

    @Test fun silenceOf250MsOnlyBetweenTwoAudibleCues() = runBlocking {
        val step = ClassStep.Teach("s-900", "examples", ClassAbout(), false, false, emptyList(), listOf(
            ClassCue(say = "t-001"), ClassCue(say = "m-001"), ClassCue(pauseFor = "m-001"), ClassCue(say = "t-002"),
            ClassCue(song = "line-1"), ClassCue(board = listOf(BoardOp(BoardOpKind.Clear, null, null))), ClassCue(song = "line-2"),
            ClassCue(pauseMs = 700), ClassCue(say = "t-003")))
        val audio = FakeAudio()
        engine(audio).teach(step)
        val line1 = songClass.songRange("line-1")!!
        val line2 = songClass.songRange("line-2")!!
        assertEquals(listOf("say:t-001", "sleep:250", "say:m-001", "sleep:2000", "say:t-002", "sleep:250",
            "song:${line1.first}-${line1.second}", "sleep:250", "song:${line2.first}-${line2.second}", "sleep:700", "say:t-003"), audio.log)
    }

    @Test fun songRangeEndsAtEndMsElseNextStartElseFileEnd() {
        val lyrics = listOf(ClassLyric("a", "A", 1_000, 2_000), ClassLyric("b", "B", 2_500, null), ClassLyric("c", "C", 4_000, null))
        val c = songClass.copy(lyrics = lyrics)
        assertEquals(1_000L to 2_000L, c.songRange("a"))
        assertEquals(1_000L to 4_000L, c.songRange("a", "b"))
        assertEquals(2_500L to null, c.songRange("b", "c"))
        assertNull(c.songRange("c", "a"))
    }

    @Test fun boardIsErasedAtEveryStepUnlessKeepBoard() {
        val first = teach("s-003")
        val elements = first.board.associateBy { it.id }
        var board = BoardState().startStep(false)
        first.cues.flatMap { it.board }.forEach { board = board.apply(it, elements) }
        assertEquals(3, board.items.size)
        val erased = board.startStep(keepBoard = false)
        assertTrue(erased.items.isEmpty())
        assertEquals(board.erasures + 1, erased.erasures)
        val kept = board.startStep(keepBoard = true)
        assertEquals(3, kept.items.size)
        assertTrue(kept.items.all { it.stale })
        // Kept elements are not addressable: a new step's b-1 is a new item, the old one is untouched.
        val next = teach("s-004")
        val shown = kept.apply(BoardOp(BoardOpKind.Show, "b-1", null), next.board.associateBy { it.id })
            .apply(BoardOp(BoardOpKind.Highlight, "b-1", "Please"), next.board.associateBy { it.id })
        assertEquals(4, shown.items.size)
        assertEquals(listOf("quiet", "step"), shown.items.first().highlights) // the kept s-003 line is untouched
        assertEquals(listOf("Please"), shown.items.last().highlights)
        assertFalse(shown.items.last().stale)
    }

    @Test fun replayRebuildsTheBoardSilentlyAndWithoutAnimation() = runBlocking {
        val step = teach("s-003")
        val rebuilt = BoardState.rebuilt(step, fromCue = 7)
        // Cues 0..6 showed b-1 and b-2 and highlighted "quiet" on b-1.
        assertEquals(listOf("b-1", "b-2"), rebuilt.items.map { it.elementId })
        assertTrue(rebuilt.items.none { it.animate })
        assertEquals(listOf("quiet"), rebuilt.items.first().highlights)
        // Replaying cues 7..9 only plays those cues: nothing from 0..6 is heard again.
        val audio = FakeAudio()
        engine(audio).teach(step, 7, 9, replay = true)
        assertEquals(listOf("say:t-007", "sleep:250", "say:m-002", "sleep:2000"), audio.log)
    }

    @Test fun waitIsSkippedInReplayButNotInTheLesson() = runBlocking {
        val practice = teach("s-011")
        assertTrue(practice.cues.any { it.wait })
        val audio = FakeAudio()
        val e = engine(audio)
        e.teach(practice, replay = true) // returns: a waiting cue would block forever
        assertTrue(audio.log.isNotEmpty())
        val job = launch { e.teach(practice) }
        repeat(20) { yield() }
        assertTrue(e.state.value.waitingTap)
        e.tap()
        job.join()
        assertFalse(e.state.value.waitingTap)
    }

    @Test fun matchReplaysOnlyTheWrongPairs() {
        val step = check("s-018")
        val match = step.check as ClassCheck.Match
        val wrong = gradeClassCheck(match, ClassAnswer.Pairs(mapOf("p-1" to "p-1", "p-2" to "p-3", "p-3" to "p-2")), "en-GB")
        assertFalse(wrong.correct)
        assertEquals(listOf("p-2", "p-3"), wrong.wrongPairs)
        assertEquals(listOf(ClassReplay("s-003", 7, 9), ClassReplay("s-008", 2, 4)), replayPlan(step, wrong))
        // No wrong pair with its own replay, and «نمی‌دونم»: the question's replay.
        val plain = step.copy(check = match.copy(pairs = match.pairs.map { it.copy(replay = emptyList()) }))
        assertEquals(listOf(ClassReplay("s-017")), replayPlan(plain, wrong))
        assertEquals(listOf(ClassReplay("s-017")), replayPlan(step, gradeClassCheck(match, ClassAnswer.DontKnow, "en-GB")))
        // Duplicated pair replays play once.
        val twice = step.copy(check = match.copy(pairs = match.pairs.map { it.copy(replay = listOf(ClassReplay("s-003"))) }))
        assertEquals(listOf(ClassReplay("s-003")), replayPlan(twice, wrong))
    }

    @Test fun thirdCorrectAnswerInARowPlaysStreak() = runBlocking {
        val audio = FakeAudio()
        val e = engine(audio)
        val choice = check("s-005")
        audio.onSay = { if(it.id == choice.check.prompt) e.submit(ClassAnswer.Option("o-1")) }
        repeat(4) { e.answered.clear(); e.check(choice) }
        val phrases = audio.log.filter { it.startsWith("say:t-1") }.map { it.removePrefix("say:") }
        val bank = songClass.bank
        assertEquals(4, phrases.size)
        assertTrue(phrases[0] in bank.getValue(BankKey.Praise))
        assertTrue(phrases[1] in bank.getValue(BankKey.Praise))
        assertTrue(phrases[2] in bank.getValue(BankKey.Streak))
        assertTrue(phrases[3] in bank.getValue(BankKey.Praise)) // the counter restarted
    }

    @Test fun wrongAnswerShowsResultPlaysBankReplaysAndMovesOnWithoutAskingAgain() = runBlocking {
        val audio = FakeAudio()
        val results = mutableListOf<Pair<String, CheckResult>>()
        val e = engine(audio, results = results)
        val choice = check("s-005")
        audio.onSay = { if(it.id == choice.check.prompt) e.submit(ClassAnswer.Option("o-2")) }
        e.check(choice)
        val bank = songClass.bank
        val said = audio.log.filter { it.startsWith("say:") }.map { it.removePrefix("say:") }
        assertEquals(choice.check.prompt, said[0])
        assertTrue(said[1] in bank.getValue(BankKey.Wrong))
        assertTrue(said[2] in bank.getValue(BankKey.ListenAgain))
        // s-003 cues 2..6: t-006, m-001, (pauseFor), m-001, (pauseFor)
        assertEquals(listOf("t-006", "m-001", "m-001"), said.subList(3, 6))
        assertTrue(said.last() in bank.getValue(BankKey.Next))
        assertEquals(1, said.count { it == choice.check.prompt })
        assertEquals(listOf("s-005" to CheckResult.Wrong), results)
        // «نمی‌دونم» takes the dontKnow phrases.
        val audio2 = FakeAudio()
        val e2 = engine(audio2)
        audio2.onSay = { if(it.id == choice.check.prompt) e2.submit(ClassAnswer.DontKnow) }
        e2.check(choice)
        assertTrue(audio2.log.filter { it.startsWith("say:") }[1].removePrefix("say:") in bank.getValue(BankKey.DontKnow))
    }

    @Test fun bankRotatesWithoutRepetition() {
        val rotation = BankRotation(songClass.bank, Random(7))
        val praise = songClass.bank.getValue(BankKey.Praise)
        val picks = (0 until praise.size * 5).map { rotation.next(BankKey.Praise)!! }
        picks.chunked(praise.size).forEach { round -> assertEquals(praise.toSet(), round.toSet()) }
        picks.zipWithNext().forEach { (a, b) -> assertNotEquals(a, b) }
        val single = BankRotation(mapOf(BankKey.Waiting to listOf("t-117")))
        assertEquals("t-117", single.next(BankKey.Waiting)); assertEquals("t-117", single.next(BankKey.Waiting))
        assertNull(single.next(BankKey.Praise))
    }

    @Test fun quickModeDropsOptionalSteps() {
        val full = ClassPlan(songClass, quick = false)
        val quick = ClassPlan(songClass, quick = true)
        assertEquals(19, full.steps.size)
        assertEquals(full.steps.filter { !it.optional }, quick.steps)
        assertFalse(quick.steps.any { it.id == "s-013" || it.id == "s-016" })
        assertTrue(ClassTiming.estimateMs(songClass, quick = true) < ClassTiming.estimateMs(songClass, quick = false))
        // Quick-mode skipped questions are not in the report.
        val progress = ClassProgress(1, results = mapOf("s-013" to CheckResult.Wrong, "s-005" to CheckResult.Correct))
        assertEquals(1, classReport(quick, progress).asked)
        assertEquals(2, classReport(full, progress).asked)
        assertEquals(listOf("keep-object"), classReport(full, progress).grammarIds)
    }

    @Test fun reportCountsOnlyAnsweredQuestionsAndSkippedApart() {
        val full = ClassPlan(songClass, quick = false)
        val progress = ClassProgress(1, results = mapOf("s-005" to CheckResult.Correct, "s-007" to CheckResult.Wrong,
            "s-009" to CheckResult.Skipped, "s-012" to CheckResult.Skipped, "s-018" to CheckResult.Correct))
        val report = classReport(full, progress)
        assertEquals(2, report.correct)
        assertEquals(3, report.asked) // «۲ از ۳», not «۲ از ۵»
        assertEquals(2, report.skipped)
        // A skipped question sends nothing to the review list.
        val onlySkipped = classReport(full, ClassProgress(1, results = mapOf("s-009" to CheckResult.Skipped)))
        assertEquals(0, onlySkipped.asked); assertEquals(1, onlySkipped.skipped); assertTrue(onlySkipped.lexemeIds.isEmpty())
    }

    @Test fun waitingPlaysOnceTwentySecondsAfterThePrompt() = runBlocking {
        val audio = FakeAudio()
        val e = engine(audio)
        val choice = check("s-005")
        val waiting = songClass.bank.getValue(BankKey.Waiting)
        audio.onSay = { if(it.id in waiting) e.submit(ClassAnswer.Option("o-1")) }
        e.check(choice)
        val prompt = audio.log.indexOf("say:${choice.check.prompt}")
        assertEquals("sleep:20000", audio.log[prompt + 1])
        assertEquals(1, audio.log.count { it.removePrefix("say:") in waiting })
        // Answered in time: no waiting phrase.
        val audio2 = FakeAudio()
        val e2 = engine(audio2)
        audio2.onSay = { if(it.id == choice.check.prompt) e2.submit(ClassAnswer.Option("o-1")) }
        e2.check(choice)
        assertEquals(0, audio2.log.count { it.removePrefix("say:") in waiting })
        assertFalse(audio2.log.contains("sleep:20000"))
    }

    @Test fun nextOnAnUnansweredQuestionIsSkippedWithoutReplay() = runBlocking {
        val audio = FakeAudio(blockSleeps = true)
        val results = mutableListOf<Pair<String, CheckResult>>()
        val e = engine(audio, results = results)
        val job = launch { e.check(check("s-005")) }
        repeat(20) { yield() }
        assertEquals(check("s-005"), e.unansweredCheck())
        e.skipUnanswered()
        job.cancel(); job.join()
        assertEquals(listOf("s-005" to CheckResult.Skipped), results)
        assertEquals(listOf("say:t-009", "sleep:20000"), audio.log) // no bank phrase, no replay
        assertFalse(e.submit(ClassAnswer.Option("o-1")))
    }

    @Test fun resumeAfterAPackUpdate() {
        val plan = ClassPlan(songClass, quick = false)
        assertEquals(plan.indexOf("s-008"), plan.resumeIndex("s-008", "ch-2"))
        // The saved step was removed: the start of its chapter; the chapter too: the start of the class.
        assertEquals(plan.indexOf("s-003"), plan.resumeIndex("s-099", "ch-2"))
        assertEquals(0, plan.resumeIndex("s-099", "ch-9"))
        assertEquals(0, plan.resumeIndex(null, null))
        // Quick mode resumes at the next step that plays.
        val quick = ClassPlan(songClass, quick = true)
        assertEquals(quick.indexOf("s-017"), quick.resumeIndex("s-016", "ch-3"))
        // Results of questions that still exist are kept.
        val saved = ClassProgress(3, stepId = "s-099", done = setOf("s-001", "s-099"), results = mapOf("s-005" to CheckResult.Correct, "s-098" to CheckResult.Wrong))
        val reconciled = saved.reconciled(songClass, 4)
        assertEquals(4L, reconciled.contentVersionCode)
        assertEquals(setOf("s-001"), reconciled.done)
        assertEquals(mapOf("s-005" to CheckResult.Correct), reconciled.results)
    }

    @Test fun resumedClassPlaysAResumePhraseFirstAndChapterCards() = runBlocking {
        val audio = FakeAudio()
        val e = engine(audio)
        val plan = e.plan
        val job = launch { e.run(plan.indexOf("s-017"), resumed = true) }
        repeat(200) { yield(); if(e.state.value.question != null) e.submit(ClassAnswer.DontKnow) }
        job.join()
        assertTrue(audio.log.first().removePrefix("say:") in songClass.bank.getValue(BankKey.Resume))
        // s-017 is the start of ch-4: the chapter card (1.2 s) comes before its first cue; ch-5 gets one too.
        assertEquals("sleep:1200", audio.log[1])
        assertEquals(2, audio.log.count { it == "sleep:1200" })
        assertTrue(e.state.value.finished)
    }

    @Test fun typedBlankAnswersAreNormalized() {
        val blank = ClassCheck.Blank("q", "t-001", "e", "I ___ it", listOf("don't know"), null)
        assertTrue(gradeClassCheck(blank, ClassAnswer.Text("  Don\u2019t   KNOW!  "), "en-GB").correct)
        assertFalse(gradeClassCheck(blank, ClassAnswer.Text("dont know"), "en-GB").correct)
        val order = (check("s-013").check as ClassCheck.Order).chunks
        repeat(50) { assertNotEquals(order.map { it.id }, shuffledOrder(order, Random(it))) }
    }

    @Test fun previewPlaysOnlyTheFirstChapter() = runBlocking {
        val audio = FakeAudio()
        val e = ClassEngine(ClassPlan(songClass, false), audio, "en-GB", Random(1), previewChapters = 1)
        e.run(0)
        assertTrue(e.state.value.previewEnded)
        assertFalse(e.state.value.finished)
        val firstChapter = songClass.chapters[0].steps.map { it.id }
        assertEquals(firstChapter.toSet(), songClass.steps.filter { s -> s is ClassStep.Teach && s.cues.any { c -> c.say != null && "say:${c.say}" in audio.log } }.map { it.id }.toSet())
    }

    @Test fun aQuestionAnsweredInAnEarlierSessionIsNotAskedAgain() = runBlocking {
        val audio = FakeAudio(blockSleeps = true)
        val results = mutableListOf<Pair<String, CheckResult>>()
        val e = ClassEngine(ClassPlan(songClass, false), audio, "en-GB", Random(1), onResult = { step, result, _ -> results += step.id to result },
            pastResults = mapOf("s-005" to CheckResult.Wrong, "s-012" to CheckResult.Skipped))
        val job = launch { e.check(check("s-005")) }
        repeat(20) { yield() }
        val card = e.state.value.question!!
        assertTrue(card.resultOnly)
        assertNull(card.answer)
        assertFalse(card.grade!!.correct)
        assertTrue(e.state.value.waitingTap)
        assertNull(e.unansweredCheck())
        e.tap(); job.join()
        assertTrue(audio.log.isEmpty()) // no prompt, no bank phrase, no replay
        assertTrue(results.isEmpty())
        // A skipped question was never answered, so it is asked.
        val skipped = launch { e.check(check("s-012")) }
        repeat(20) { yield() }
        assertEquals(check("s-012"), e.unansweredCheck())
        skipped.cancel(); skipped.join()
    }

    @Test fun listenPlaysItsModelSegmentOnceAfterThePromptThenWaits() = runBlocking {
        val audio = FakeAudio(blockOnly = ClassTiming.WAITING_AFTER_MS)
        val e = engine(audio)
        val job = launch { e.check(check("s-009")) }
        repeat(30) { yield() }
        assertEquals(listOf("say:t-015", "sleep:250", "say:m-007", "sleep:20000"), audio.log)
        job.cancel(); job.join()
        // Answerable from the first word of the prompt: an early answer stops the prompt and the listen segment.
        // (The fake's `say` returns at once, so the prompt is held in the gap after it, as a real clip would hold it.)
        val early = FakeAudio(blockOnly = ClassTiming.CUE_GAP_MS)
        val e2 = engine(early)
        early.onSay = { if(it.id == "t-015") e2.submit(ClassAnswer.Option("o-1")) }
        val second = launch { e2.check(check("s-009")) }
        repeat(30) { yield() }
        second.cancel(); second.join()
        assertTrue(e2.answered.containsKey("s-009"))
        assertFalse("say:m-007" in early.log)
    }

    @Test fun boardAnimationNumbersFollowTheGuide() {
        assertEquals(35 * 12, ClassMotion.writeMs(12))
        assertEquals(900, ClassMotion.writeMs(26))   // 910 → capped
        assertEquals(900, ClassMotion.writeMs(160))
        assertEquals(listOf(220, 200, 350, 300, 750, 250, 400), listOf(ClassMotion.SHOW_CARD_MS, ClassMotion.HIDE_MS, ClassMotion.ERASE_MS,
            ClassMotion.HIGHLIGHT_MS, ClassMotion.MORPH_MS, ClassMotion.FOCUS_MS, ClassMotion.RESULT_MS))
        assertEquals(1_200L, ClassTiming.CHAPTER_CARD_MS)
        for(ms in listOf(220, 350, 750, 900)) assertEquals(150, ClassMotion.duration(ms, reduced = true))
        assertEquals(750, ClassMotion.duration(750, reduced = false))
    }
}
