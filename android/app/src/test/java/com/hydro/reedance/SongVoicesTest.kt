package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test

/** Teacher voices model and tab rules (docs/interop/SONG_VOICES_FA.md §4, §6): parser, grading, progress, access and texts. */
class SongVoicesTest {
    private val lesson = JsonParser.parseString(javaClass.getResourceAsStream("/voices.lesson.json")!!.readBytes().decodeToString()).asJsonObject
    private val voices = SongVoices.parse(lesson)!!

    @Test fun parsesEveryFieldOfTheFixture() {
        assertEquals(VoiceTeacher("سارا", "woman"), voices.teacher)
        assertEquals("س", voices.teacher.initial)
        assertEquals(listOf("v-1", "v-2", "v-3"), voices.boxes.map { it.id })
        val first = voices.boxes[0]
        assertEquals(VoiceFocus.Usage, first.focus)
        assertEquals(listOf("line-2"), first.lineIds)
        assertEquals(2, first.examples.size)
        assertEquals(VoiceExample("Keep the door open.", "در را باز نگه دار."), first.examples[0])
        assertEquals(listOf("en:keep", "en:hope"), first.links.lexemeIds)
        assertEquals(listOf("keep-object"), first.links.grammarIds)
        assertEquals(VoiceAudio("voice-v-1.mp3", "audio/mpeg", 96_000, "3".repeat(64)), first.audio)
        assertEquals(listOf("choice", "order"), first.checks.map { it.check.type })
        val second = voices.boxes[1]
        assertEquals(listOf("listen", "truefalse", "blank"), second.checks.map { it.check.type })
        assertEquals("line-1", second.checks[0].lineId)
        assertEquals(2000L, second.checks[0].replayFromMs)
        assertNull(second.checks[1].replayFromMs)
        assertEquals(listOf("quiet", "quite"), (second.checks[2].check as ClassCheck.Blank).options)
        assertEquals(listOf("match"), voices.boxes[2].checks.map { it.check.type })
        // A voice check never points at class segments.
        assertTrue(voices.boxes.flatMap { it.checks }.all { it.check.prompt.isEmpty() })
        assertEquals("voice:v-2:1", second.checks[1].id)
        assertEquals("voice:v-2:1", second.checks[1].step.id)
        assertNull(SongVoices.parse(JsonParser.parseString("{\"songId\":\"x\"}").asJsonObject))
    }

    @Test fun everyTypeIsGradedLikeTheClass() {
        val (v1, v2, v3) = voices.boxes
        val choice = v1.checks[0].check
        assertTrue(gradeClassCheck(choice, ClassAnswer.Option("o-1"), "en-GB").correct)
        assertFalse(gradeClassCheck(choice, ClassAnswer.Option("o-2"), "en-GB").correct)
        val order = v1.checks[1].check
        assertTrue(gradeClassCheck(order, ClassAnswer.Sequence(listOf("c-1", "c-2", "c-3")), "en-GB").correct)
        assertFalse(gradeClassCheck(order, ClassAnswer.Sequence(listOf("c-2", "c-1", "c-3")), "en-GB").correct)
        val listen = v2.checks[0].check
        assertTrue(gradeClassCheck(listen, ClassAnswer.Option("o-1"), "en-GB").correct)
        val trueFalse = v2.checks[1].check
        assertTrue(gradeClassCheck(trueFalse, ClassAnswer.TrueFalse(false), "en-GB").correct)
        assertFalse(gradeClassCheck(trueFalse, ClassAnswer.TrueFalse(true), "en-GB").correct)
        val blank = v2.checks[2].check
        assertTrue(gradeClassCheck(blank, ClassAnswer.Text("Quiet."), "en-GB").correct)
        assertFalse(gradeClassCheck(blank, ClassAnswer.Text("quite"), "en-GB").correct)
        val match = v3.checks[0].check
        assertTrue(gradeClassCheck(match, ClassAnswer.Pairs(mapOf("p-1" to "p-1", "p-2" to "p-2", "p-3" to "p-3")), "en-GB").correct)
        assertFalse(gradeClassCheck(match, ClassAnswer.Pairs(mapOf("p-1" to "p-2", "p-2" to "p-1", "p-3" to "p-3")), "en-GB").correct)
        // «نمی‌دونم» is never correct.
        val dontKnow = gradeClassCheck(choice, ClassAnswer.DontKnow, "en-GB")
        assertEquals(VoiceResult.DontKnow, voiceResult(dontKnow))
        assertEquals(VoiceResult.Correct, voiceResult(ClassGrade(true)))
        assertEquals(VoiceResult.Wrong, voiceResult(ClassGrade(false)))
    }

    @Test fun questionsOpenAfterTheVoiceOrGotItAndAreAskedOnce() {
        var box = VoiceBoxProgress.fresh(2)
        assertEquals(0, box.nextQuestion)
        assertFalse(box.opened)
        // Played to the end on its own: the first question opens.
        assertTrue(box.heardToEnd(openQuestions = true).opened)
        // Inside «پخش همه»: nothing opens; the box waits.
        val waiting = box.heardToEnd(openQuestions = false)
        assertFalse(waiting.opened)
        assertTrue(waiting.waiting)
        assertEquals(VoiceHeaderState.Waiting, voiceHeaderState(waiting, locked = false))
        assertFalse(waiting.reveal().waiting)
        // «متوجه شدم» opens the questions before the voice ends.
        box = box.reveal()
        assertTrue(box.opened)
        assertFalse(box.heard)
        // An answer is locked at once and never asked again.
        box = box.answer(0, VoiceResult.Wrong)
        assertEquals(1, box.nextQuestion)
        assertEquals(box, box.answer(0, VoiceResult.Correct))
        // The box ends only after its last answer.
        assertEquals(box, box.finish())
        box = box.answer(1, VoiceResult.Correct)
        assertNull(box.nextQuestion)
        assertFalse(box.finished)
        box = box.finish()
        assertTrue(box.finished)
        assertEquals(1, box.correct)
        assertEquals(VoiceHeaderState.Finished, voiceHeaderState(box, locked = false))
        // Replaying a finished box (play all) leaves its result alone.
        assertEquals(box.results, box.heardToEnd(openQuestions = false).results)
        assertFalse(box.heardToEnd(openQuestions = false).waiting)
        assertEquals(VoiceHeaderState.Locked, voiceHeaderState(box, locked = true))
    }

    @Test fun anUpdateResetsOnlyTheBoxWhoseQuestionsChanged() {
        val saved = VoicesProgress(mapOf(
            "v-1" to VoiceBoxProgress(listOf(VoiceResult.Correct, null), heard = true, opened = true),
            "v-2" to VoiceBoxProgress(listOf(VoiceResult.Correct, VoiceResult.Wrong), heard = true, opened = true),
            "v-3" to VoiceBoxProgress(listOf(VoiceResult.Correct), heard = true, opened = true),
            "v-6" to VoiceBoxProgress(listOf(VoiceResult.Correct), finished = true)))
        val now = saved.reconciled(voices)
        // v-1 has two questions: kept as it was.
        assertEquals(saved.boxes["v-1"], now.of(voices.boxes[0]))
        // v-2 now has three questions: only this box starts again.
        assertEquals(VoiceBoxProgress.fresh(3), now.of(voices.boxes[1]))
        // v-3 was fully answered before «پایان باکس»: it counts as finished.
        assertTrue(now.of(voices.boxes[2]).finished)
        // Ids that are gone are forgotten.
        assertFalse("v-6" in now.boxes)
        assertEquals(1, now.finishedCount(voices))
    }

    // P10 (PREMIUM_ACCESS_ANDROID_FA.md, SONG_VOICES_FA.md §9): a Premium song without a subscription has no free box.
    @Test fun everyBoxIsLockedOnAPremiumSongWithoutASubscription() {
        val locked = LessonAccess(premium = true)
        val open = openVoiceBoxes(voices, locked.limit("voices"))
        assertEquals(0, open)
        assertEquals(emptyList<String>(), playAllQueue(voices, open))
        assertEquals(NextVoiceBox.Locked, nextVoiceBox(voices, "v-1", open))
        val paid = openVoiceBoxes(voices, LessonAccess(premium = true, subscribed = true).limit("voices"))
        assertEquals(3, paid)
        assertEquals(3, openVoiceBoxes(voices, LessonAccess(premium = false).limit("voices")))
        assertEquals(listOf("v-1", "v-2", "v-3"), playAllQueue(voices, paid))
        assertEquals(NextVoiceBox.Open("v-2"), nextVoiceBox(voices, "v-1", paid))
        assertEquals(NextVoiceBox.None, nextVoiceBox(voices, "v-3", paid))
        assertEquals(600L, VoiceTiming.PLAY_ALL_GAP_MS)
    }

    @Test fun theProgressStripMarksDoneOpenAndRest() {
        val progress = VoicesProgress(mapOf("v-1" to VoiceBoxProgress(listOf(VoiceResult.Correct, VoiceResult.Correct), finished = true)))
        assertEquals(listOf(VoiceSegmentTone.Done, VoiceSegmentTone.Open, VoiceSegmentTone.Rest), voiceSegmentTones(voices, progress, "v-2"))
        assertEquals("۱ از ۳ باکس", voiceBoxesProgressText(progress.finishedCount(voices), voices.boxes.size))
    }

    @Test fun textsOfTheTab() {
        val done = VoiceBoxProgress(listOf(VoiceResult.Correct, VoiceResult.Wrong, VoiceResult.Correct), finished = true)
        assertEquals("۲ از ۳ درست", voiceScoreText(done))
        assertEquals("۲ از ۳ سؤال رو درست جواب دادی.", voiceResultLine(done))
        assertEquals("همه رو درست جواب دادی!", voiceResultLine(VoiceBoxProgress(listOf(VoiceResult.Correct), finished = true)))
        assertEquals("سؤال ۱ از ۲", voiceQuestionCounter(0, 2))
        assertEquals("۱:۳۶", voiceClock(96_000))
        assertEquals("۰:۰۵", voiceClock(4_600))
        assertEquals("۲ دقیقه و ۱۰ ثانیه", voiceSpokenDuration(130_000))
        assertEquals("۲ دقیقه", voiceSpokenDuration(120_000))
        assertEquals("۴۵ ثانیه", voiceSpokenDuration(45_000))
        val check = voices.boxes[1].checks[0]
        assertTrue(voiceFeedbackHeadline(VoiceResult.Correct, check) in VOICE_PRAISE_FA)
        assertEquals(voiceFeedbackHeadline(VoiceResult.Correct, check), voiceFeedbackHeadline(VoiceResult.Correct, check))
        assertEquals("بیشتر دقت کن", voiceFeedbackHeadline(VoiceResult.Wrong, check))
        assertEquals("اشکالی نداره", voiceFeedbackHeadline(VoiceResult.DontKnow, check))
        val waiting = VoiceBoxProgress.fresh(3).heardToEnd(openQuestions = false)
        assertEquals("باکس ۲، quiet و quite را قاطی نکن، اشتباه رایج، ۱ دقیقه و ۱۵ ثانیه، سؤال‌ها منتظر تو هستن",
            voiceHeaderDescription(2, voices.boxes[1], waiting, locked = false, expanded = false))
        assertTrue(voiceHeaderDescription(2, voices.boxes[1], waiting, locked = true, expanded = false).endsWith("، قفل"))
    }

    @Test fun listenAgainAndSongLines() {
        val box = voices.boxes[1]
        assertEquals(2000L, voiceReplayStart(box.checks[0], box))
        assertEquals(0L, voiceReplayStart(box.checks[1], box))
        assertEquals(0L, voiceReplayStart(null, box))
        assertEquals(0L, voiceReplayStart(box.checks[0].copy(replayFromMs = box.audio.durationMs), box))
        val lines = listOf(ClassLyric("line-1", "One quiet step.", 0, null), ClassLyric("line-2", "I keep hope alive.", 2000, null))
        assertEquals(0L to 2000L, lyricLineRange(lines, "line-1"))
        assertEquals(2000L to null, lyricLineRange(lines, "line-2"))
        assertEquals(500L to 1500L, lyricLineRange(listOf(ClassLyric("a", "x", 500, 1500), ClassLyric("b", "y", 2000, null)), "a"))
        assertNull(lyricLineRange(lines, "line-9"))
    }

    /** The tab follows the app language like the other tabs: English labels and Latin digits; pack titles stay as written. */
    @Test fun textsFollowTheAppLanguage() {
        val done = VoiceBoxProgress(listOf(VoiceResult.Correct, VoiceResult.Wrong, VoiceResult.Correct), heard = true, opened = true, finished = true)
        assertEquals("1 of 3 boxes", voiceBoxesProgressText(1, 3, fa = false))
        assertEquals("1 of 1 box", voiceBoxesProgressText(1, 1, fa = false))
        assertEquals("2 of 3 right", voiceScoreText(done, fa = false))
        assertEquals("You got 2 of 3 questions right.", voiceResultLine(done, fa = false))
        assertEquals("You got every question right!", voiceResultLine(VoiceBoxProgress(listOf(VoiceResult.Correct), finished = true), fa = false))
        assertEquals("Question 1 of 2", voiceQuestionCounter(0, 2, fa = false))
        assertEquals("1:36", voiceClock(96_000, fa = false))
        assertEquals("2 minutes 10 seconds", voiceSpokenDuration(130_000, fa = false))
        assertEquals("1 minute", voiceSpokenDuration(60_000, fa = false))
        assertEquals("45 seconds", voiceSpokenDuration(45_000, fa = false))
        assertEquals("3", voiceDigits(3, fa = false))
        assertEquals("۳", voiceDigits(3, fa = true))
        val check = voices.boxes[0].checks[0]
        assertTrue(voiceFeedbackHeadline(VoiceResult.Correct, check, fa = false) in VOICE_PRAISE_EN)
        assertEquals("Listen more closely", voiceFeedbackHeadline(VoiceResult.Wrong, check, fa = false))
        assertEquals("That's okay", voiceFeedbackHeadline(VoiceResult.DontKnow, check, fa = false))
        val box = voices.boxes[1]
        val waiting = VoiceBoxProgress.fresh(box.checks.size).heardToEnd(openQuestions = false)
        assertEquals("Box 2, ${box.titleFa}, ${box.focus.labelEn}, ${voiceSpokenDuration(box.audio.durationMs, false)}, Questions are waiting for you",
            voiceHeaderDescription(2, box, waiting, locked = false, expanded = false, fa = false))
        assertTrue(voiceHeaderDescription(2, box, waiting, locked = true, expanded = false, fa = false).endsWith(", Locked"))
    }
}
