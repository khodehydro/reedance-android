package com.hydro.reedance.domain

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlin.math.roundToLong
import kotlin.random.Random

/*
 * Song class engine: docs/interop/SONG_CLASS_FA.md §5, exactly. Pure Kotlin: audio and (pause-aware) time come from
 * [ClassAudio], so the unit tests drive it with a recording fake and the screen with three media players.
 */

object ClassTiming {
    /** Silence between two audible cues (`say`/`song`) in a row; none around pauses or `wait` (§5.2.3). */
    const val CUE_GAP_MS = 250L
    /** One `waiting` phrase, once, this long after the question prompt ended without an answer (§5.4). */
    const val WAITING_AFTER_MS = 20_000L
    const val CHAPTER_CARD_MS = 1_200L
    /** The third correct answer in a row plays `streak` instead of `praise` and resets the counter. */
    const val STREAK = 3
    const val SONG_FADE_IN_MS = 150L
    const val SONG_FADE_OUT_MS = 300L
    val SPEEDS = listOf(.75f, 1f, 1.25f)

    /** `pauseFor`: clamp(round(1.5 × d + 1000), 2000, 12000) ms with d = endMs − startMs; independent of speed. */
    fun pauseForMs(segmentDurationMs: Long): Long = (1.5 * segmentDurationMs + 1000).roundToLong().coerceIn(2_000L, 12_000L)

    /** §7.5 with the real segment durations: what the class screen shows for the full and quick modes. */
    fun estimateMs(c: SongClass, quick: Boolean): Long {
        var total = 0L
        for(step in c.steps) {
            if(quick && step.optional) continue
            when(step) {
                is ClassStep.Teach -> {
                    var previousAudible = false
                    for(cue in step.cues) {
                        if(cue.actions == 0) continue
                        if(cue.audible && previousAudible) total += CUE_GAP_MS
                        total += when {
                            cue.say != null -> c.segments[cue.say]?.durationMs ?: 0
                            cue.song != null -> c.songRange(cue.song, cue.songTo)?.let { (from, to) -> (to ?: from + 4_000) - from } ?: 0
                            cue.pauseMs != null -> cue.pauseMs
                            cue.pauseFor != null -> pauseForMs(c.segments[cue.pauseFor]?.durationMs ?: 0)
                            else -> 0
                        }
                        previousAudible = cue.audible
                    }
                }
                is ClassStep.Check -> total += (c.segments[step.check.prompt]?.durationMs ?: 0) + 8_000 + 3_000
            }
        }
        return total
    }
}

/** Board animation durations in ms (SONG_CLASS_FA.md §6.3); with system «remove animations» everything is a 150 ms fade. */
object ClassMotion {
    const val WRITE_MAX_MS = 900
    const val WRITE_PER_CHAR_MS = 35
    const val SHOW_CARD_MS = 220
    const val HIDE_MS = 200
    const val ERASE_MS = 350
    const val HIGHLIGHT_MS = 300
    const val MORPH_MS = 750
    const val FOCUS_MS = 250
    const val RESULT_MS = 400
    const val REDUCED_FADE_MS = 150
    /** Dimmed elements under `focus`. */
    const val FOCUS_DIM_ALPHA = .35f
    const val CARD_START_SCALE = .9f

    /** «Written with a marker» reveal of text, lyric and example: min(900, 35 ms × characters). */
    fun writeMs(characters: Int): Int = minOf(WRITE_MAX_MS, WRITE_PER_CHAR_MS * characters)
    fun duration(ms: Int, reduced: Boolean): Int = if(reduced) REDUCED_FADE_MS else ms
}

/* ---------------------------------------------------------------- board (§5.3, §4.10) */

/** One element on the board. [key] is unique across steps and repeats; [stale] items (kept by keepBoard) are not addressable. */
data class BoardItem(val key: String, val elementId: String, val element: BoardElement, val stale: Boolean = false,
    val visible: Boolean = true, val highlights: List<String> = emptyList(), val morphed: Boolean = false, val animate: Boolean = true)

data class BoardState(val items: List<BoardItem> = emptyList(), val focus: String? = null, val generation: Int = 0,
    /** Bumped by every erase (step start or `clear`), so the screen can run the eraser animation. */
    val erasures: Int = 0) {
    private fun live(el: String) = items.indexOfLast { !it.stale && it.elementId == el && it.key.startsWith("$generation:") }

    /** A new step: the board is erased unless keepBoard, which keeps what is visible as non-addressable. */
    fun startStep(keepBoard: Boolean): BoardState = if(keepBoard)
        copy(items = items.filter { it.visible }.map { it.copy(stale = true, animate = false) }, focus = null, generation = generation + 1)
    else BoardState(generation = generation + 1, erasures = erasures + 1)

    fun apply(op: BoardOp, elements: Map<String, BoardElement>, animate: Boolean = true): BoardState {
        val index = op.el?.let(::live) ?: -1
        fun edit(change: (BoardItem) -> BoardItem) = if(index < 0) this else copy(items = items.toMutableList().also { it[index] = change(it[index]) })
        return when(op.op) {
            BoardOpKind.Show -> {
                val element = elements[op.el] ?: return this
                if(index >= 0) edit { it.copy(visible = true, animate = animate) }
                else copy(items = items + BoardItem("$generation:${op.el}", op.el!!, element, animate = animate))
            }
            BoardOpKind.Hide -> edit { it.copy(visible = false, animate = animate) }
            BoardOpKind.Clear -> copy(items = emptyList(), focus = null, erasures = erasures + 1)
            BoardOpKind.Highlight -> edit { it.copy(highlights = it.highlights + listOfNotNull(op.text), animate = animate) }
            BoardOpKind.Morph -> edit { it.copy(morphed = true, animate = animate) }
            BoardOpKind.Focus -> if(index < 0) this else copy(focus = items[index].key)
            BoardOpKind.Unfocus -> copy(focus = null)
        }
    }

    companion object {
        /** §5.5.2: the board of [step] as it is when cue [fromCue] starts, rebuilt silently and without animation. */
        fun rebuilt(step: ClassStep.Teach, fromCue: Int, previous: BoardState = BoardState()): BoardState {
            val elements = step.board.associateBy { it.id }
            var board = previous.startStep(keepBoard = false)
            step.cues.take(fromCue).forEach { cue -> cue.board.forEach { board = board.apply(it, elements, animate = false) } }
            return board
        }
    }
}

/* ---------------------------------------------------------------- bank rotation (§5.4) */

/** Random without repetition until every phrase of a key was played once, and never the same phrase twice in a row. */
class BankRotation(private val bank: Map<BankKey, List<String>>, private val random: Random = Random.Default) {
    private val remaining = HashMap<BankKey, MutableList<String>>()
    private val last = HashMap<BankKey, String>()
    fun next(key: BankKey): String? {
        val all = bank[key].orEmpty()
        if(all.isEmpty()) return null
        val pool = remaining.getOrPut(key) { mutableListOf() }
        if(pool.isEmpty()) pool += all
        val candidates = pool.filter { it != last[key] }.ifEmpty { pool }
        val pick = candidates[random.nextInt(candidates.size)]
        pool.remove(pick)
        last[key] = pick
        return pick
    }
}

/* ---------------------------------------------------------------- answers (§5.4, §5.6) */

sealed class ClassAnswer {
    data object DontKnow: ClassAnswer()
    /** choice / listen option id. */
    data class Option(val id: String): ClassAnswer()
    data class TrueFalse(val value: Boolean): ClassAnswer()
    /** blank: the picked option or the typed text. */
    data class Text(val value: String): ClassAnswer()
    /** match: left pair id → the pair id whose right side was chosen. */
    data class Pairs(val chosen: Map<String, String>): ClassAnswer()
    /** order: chunk ids in the learner's order. */
    data class Sequence(val ids: List<String>): ClassAnswer()
}

enum class CheckResult(val json: String) { Correct("correct"), Wrong("wrong"), Skipped("skipped") }

data class ClassGrade(val correct: Boolean, val dontKnow: Boolean = false, val wrongPairs: List<String> = emptyList())

/** §5.6: `normalizeAnswer` of the typed quiz, plus curly apostrophes as `'` and runs of spaces as one. */
fun normalizeClassAnswer(value: String, locale: String): String =
    normalizeAnswer(value.replace('\u2019', '\'').replace('\u2018', '\'').replace(Regex("\\s+"), " "), locale)

fun gradeClassCheck(check: ClassCheck, answer: ClassAnswer, locale: String): ClassGrade {
    if(answer is ClassAnswer.DontKnow) return ClassGrade(false, dontKnow = true,
        wrongPairs = (check as? ClassCheck.Match)?.pairs?.map { it.id }.orEmpty())
    return when(check) {
        is ClassCheck.Choice -> ClassGrade((answer as? ClassAnswer.Option)?.id == check.correctId)
        is ClassCheck.Listen -> ClassGrade((answer as? ClassAnswer.Option)?.id == check.correctId)
        is ClassCheck.TrueFalse -> ClassGrade((answer as? ClassAnswer.TrueFalse)?.value == check.answer)
        is ClassCheck.Blank -> {
            val given = (answer as? ClassAnswer.Text)?.value
            ClassGrade(given != null && check.answers.any { normalizeClassAnswer(it, locale) == normalizeClassAnswer(given, locale) })
        }
        is ClassCheck.Match -> {
            val chosen = (answer as? ClassAnswer.Pairs)?.chosen.orEmpty()
            val wrong = check.pairs.filter { chosen[it.id] != it.id }.map { it.id }
            ClassGrade(wrong.isEmpty(), wrongPairs = wrong)
        }
        is ClassCheck.Order -> ClassGrade((answer as? ClassAnswer.Sequence)?.ids == check.chunks.map { it.id })
    }
}

/**
 * §5.5: for `match`, the replays of the wrong pairs that have one, in pair order and without duplicates; when no
 * wrong pair has one (and for every other type), the question's own `replay`. «نمی‌دونم» answers no pair, so it
 * takes the question's own `replay`.
 */
fun replayPlan(step: ClassStep.Check, grade: ClassGrade): List<ClassReplay> {
    val check = step.check
    if(check is ClassCheck.Match && !grade.dontKnow) {
        val pairs = check.pairs.filter { it.id in grade.wrongPairs }.flatMap { it.replay }.distinct()
        if(pairs.isNotEmpty()) return pairs
    }
    return step.replay
}

/** §4.11 order: a presentation shuffle that is never the correct order. */
fun shuffledOrder(chunks: List<OrderChunk>, random: Random = Random.Default): List<String> {
    val ids = chunks.map { it.id }
    if(ids.size < 2) return ids
    var shuffled = ids.shuffled(random)
    while(shuffled == ids) shuffled = ids.shuffled(random)
    return shuffled
}

/* ---------------------------------------------------------------- plan, progress and report (§5.1, §5.7) */

/** The steps that play: all of them, or without `optional` ones in quick mode. */
class ClassPlan(val songClass: SongClass, val quick: Boolean) {
    val steps: List<ClassStep> = songClass.steps.filter { !quick || !it.optional }
    fun indexOf(stepId: String): Int = steps.indexOfFirst { it.id == stepId }
    fun chapterOf(index: Int): Int = songClass.chapterOf(steps[index].id) ?: 0
    /** First playing step of [chapter] or of a later chapter (null past the end). */
    fun chapterStart(chapter: Int): Int? = steps.indices.firstOrNull { chapterOf(it) >= chapter }
    fun isChapterStart(index: Int): Boolean = index == 0 || chapterOf(index - 1) != chapterOf(index)

    /**
     * Where a saved class continues (§5.7): the start of the saved step (or the next playing one after it, when the
     * mode skips it); if a pack update removed it, the start of the chapter that had it; if that is gone too, step 0.
     */
    fun resumeIndex(stepId: String?, chapterId: String?): Int {
        if(stepId == null) return 0
        val all = songClass.steps
        val position = all.indexOfFirst { it.id == stepId }
        if(position >= 0) return steps.indexOfFirst { all.indexOf(it) >= position }.takeIf { it >= 0 } ?: 0
        val chapter = songClass.chapters.indexOfFirst { it.id == chapterId }
        if(chapter >= 0) return chapterStart(chapter) ?: 0
        return 0
    }
}

data class ClassProgress(val contentVersionCode: Long, val quick: Boolean = false, val stepId: String? = null, val chapterId: String? = null,
    val done: Set<String> = emptySet(), val results: Map<String, CheckResult> = emptyMap(), val lastPlayedAt: Long = 0,
    val elapsedMs: Long = 0, val finished: Boolean = false) {
    /** After a pack update only the results of questions that still exist are kept. */
    fun reconciled(songClass: SongClass, versionCode: Long): ClassProgress {
        val ids = songClass.steps.map { it.id }.toSet()
        return copy(contentVersionCode = versionCode, done = done.filter { it in ids }.toSet(), results = results.filterKeys { it in ids })
    }
}

/** [asked] counts answered questions only (right, wrong or «نمی‌دونم»); questions passed with «بعد» are [skipped]. */
data class ClassReport(val correct: Int, val asked: Int, val durationMs: Long, val lexemeIds: List<String>, val grammarIds: List<String>,
    val idiomIds: List<String>, val skipped: Int = 0)

/**
 * §5.7: «N از M» is right answers out of the questions actually answered; a question passed with «بعد» (`skipped`) was
 * never answered, so it is reported apart and not in M. Questions dropped by quick mode are not counted at all. The
 * review list comes from wrong / «نمی‌دونم» answers.
 */
fun classReport(plan: ClassPlan, progress: ClassProgress): ClassReport {
    val checks = plan.steps.filterIsInstance<ClassStep.Check>().filter { it.id in progress.results }
    val result = { step: ClassStep.Check -> progress.results.getValue(step.id) }
    val answered = checks.filter { result(it) != CheckResult.Skipped }
    val wrong = answered.filter { result(it) == CheckResult.Wrong }
    return ClassReport(answered.count { result(it) == CheckResult.Correct }, answered.size, progress.elapsedMs,
        wrong.flatMap { it.about.lexemeIds }.distinct(), wrong.flatMap { it.about.grammarIds }.distinct(), wrong.flatMap { it.about.idiomIds }.distinct(),
        skipped = checks.size - answered.size)
}

/* ---------------------------------------------------------------- engine (§5.2–5.5) */

/** Audio and time. Implementations stop counting while the class is paused (§5.8). */
interface ClassAudio {
    /** Plays the segment from its own file, at the user's speed (pitch kept). */
    suspend fun say(segment: ClassSegment)
    /** Plays the song from [fromMs] to [toMs] (null = file end) at 1×, with the 150 / 300 ms fades. */
    suspend fun song(fromMs: Long, toMs: Long?)
    /** Waits [ms] of running (not paused) time, reporting 0..1 progress. */
    suspend fun sleep(ms: Long, progress: (Float) -> Unit = {})
    /** Optional: get the next segment ready while the current cue plays. */
    fun prepare(segment: ClassSegment) {}
}

enum class ClassPauseKind { Think, Turn }
data class ClassPause(val kind: ClassPauseKind, val durationMs: Long, val progress: Float = 0f)

data class ClassQuestion(val step: ClassStep.Check, val order: List<String>, val answer: ClassAnswer? = null,
    val grade: ClassGrade? = null, val resultOnly: Boolean = false)

data class ClassUiState(val stepIndex: Int = 0, val chapter: Int = 0, val board: BoardState = BoardState(), val caption: String? = null,
    val playingLine: String? = null, val pause: ClassPause? = null, val waitingTap: Boolean = false, val chapterCard: Int? = null,
    val replaying: Boolean = false, val question: ClassQuestion? = null, val finished: Boolean = false, val previewEnded: Boolean = false)

/**
 * Runs a [ClassPlan] from a step index. Navigation (previous / next / repeat / chapter) is done by the caller:
 * cancel the running coroutine and call [run] again. [onStep], [onDone] and [onResult] persist progress.
 */
class ClassEngine(val plan: ClassPlan, private val audio: ClassAudio, private val locale: String,
    private val random: Random = Random.Default, private val previewChapters: Int? = null,
    private val onStep: (ClassStep) -> Unit = {}, private val onDone: (ClassStep) -> Unit = {},
    private val onResult: (ClassStep.Check, CheckResult, ClassGrade?) -> Unit = { _, _, _ -> },
    /** Saved results (§5.7): a question answered in an earlier session is not asked again either, only its result shown. */
    private val pastResults: Map<String, CheckResult> = emptyMap()) {
    private val c = plan.songClass
    private val bank = BankRotation(c.bank, random)
    private var streak = 0
    private var lastAudible = false
    private val answers = Channel<ClassAnswer>(Channel.CONFLATED)
    private val taps = Channel<Unit>(Channel.CONFLATED)
    private val _state = MutableStateFlow(ClassUiState())
    val state: StateFlow<ClassUiState> = _state.asStateFlow()
    /** Results of this run, so a question already answered is never asked again (§5.8 repeat). */
    val answered = HashMap<String, Pair<ClassAnswer, ClassGrade>>()

    /** The card accepts one answer, from the moment the prompt starts. */
    fun submit(answer: ClassAnswer): Boolean {
        val question = _state.value.question ?: return false
        if(question.answer != null || question.resultOnly) return false
        _state.update { it.copy(question = question.copy(answer = answer)) }
        answers.trySend(answer)
        return true
    }
    fun tap() { if(_state.value.waitingTap) taps.trySend(Unit) }
    /** «ادامه» during a turn-to-speak or think pause ends it early. */
    var skipPause: (() -> Unit)? = null; private set

    /** The current check is open without an answer: «بعد» records it as skipped, without replay. */
    fun unansweredCheck(): ClassStep.Check? = _state.value.question?.takeIf { it.answer == null && !it.resultOnly }?.step

    suspend fun run(from: Int, resumed: Boolean = false) {
        lastAudible = false
        _state.value = ClassUiState(stepIndex = from.coerceAtMost(plan.steps.size), board = _state.value.board)
        if(resumed) bank.next(BankKey.Resume)?.let { say(it) }
        var index = from
        while(index < plan.steps.size) {
            val step = plan.steps[index]
            val chapter = plan.chapterOf(index)
            if(previewChapters != null && chapter >= previewChapters) {
                _state.update { it.copy(previewEnded = true, caption = null) }
                return
            }
            _state.update { it.copy(stepIndex = index, chapter = chapter, replaying = false, question = null, waitingTap = false, pause = null) }
            if(plan.isChapterStart(index)) chapterCard(chapter)
            onStep(step)
            when(step) {
                is ClassStep.Teach -> teach(step)
                is ClassStep.Check -> check(step)
            }
            onDone(step)
            index++
        }
        _state.update { it.copy(finished = true, caption = null, question = null, stepIndex = plan.steps.size) }
    }

    private suspend fun chapterCard(chapter: Int) {
        _state.update { it.copy(board = it.board.startStep(keepBoard = false), chapterCard = chapter, caption = null) }
        audio.sleep(ClassTiming.CHAPTER_CARD_MS)
        _state.update { it.copy(chapterCard = null) }
    }

    private suspend fun say(id: String) {
        val segment = c.segments[id] ?: return
        if(lastAudible) audio.sleep(ClassTiming.CUE_GAP_MS)
        _state.update { it.copy(caption = segment.text) }
        audio.say(segment)
        lastAudible = true
    }

    private suspend fun pause(kind: ClassPauseKind, ms: Long) {
        lastAudible = false
        _state.update { it.copy(pause = ClassPause(kind, ms)) }
        coroutineScope {
            val job = launch { audio.sleep(ms) { p -> _state.update { s -> s.copy(pause = s.pause?.copy(progress = p)) } } }
            skipPause = { job.cancel() }
            job.join()
        }
        skipPause = null
        _state.update { it.copy(pause = null) }
    }

    /** §5.2: runs cues [from]..[to] of a teaching step; [replay] skips `wait` (§5.5) and starts from the rebuilt board. */
    suspend fun teach(step: ClassStep.Teach, from: Int = 0, to: Int = step.cues.lastIndex, replay: Boolean = false) {
        val elements = step.board.associateBy { it.id }
        _state.update { it.copy(board = if(replay) BoardState.rebuilt(step, from, it.board) else it.board.startStep(step.keepBoard)) }
        for(index in from..to) {
            val cue = step.cues[index]
            // Board ops run at the start of the cue, together with its audio (a skipped `wait` keeps its ops).
            if(cue.board.isNotEmpty()) _state.update { s -> s.copy(board = cue.board.fold(s.board) { b, op -> b.apply(op, elements) }) }
            step.cues.drop(index + 1).firstOrNull { it.say != null }?.say?.let { c.segments[it] }?.let(audio::prepare)
            when {
                cue.say != null -> say(cue.say)
                cue.song != null -> {
                    val range = c.songRange(cue.song, cue.songTo) ?: continue
                    if(lastAudible) audio.sleep(ClassTiming.CUE_GAP_MS)
                    val lyric = step.board.firstOrNull { it is BoardElement.Lyric && it.lineId == cue.song }?.id
                    _state.update { it.copy(playingLine = lyric, caption = null) }
                    audio.song(range.first, range.second)
                    _state.update { it.copy(playingLine = null) }
                    lastAudible = true
                }
                cue.pauseMs != null -> pause(ClassPauseKind.Think, cue.pauseMs)
                cue.pauseFor != null -> pause(ClassPauseKind.Turn, ClassTiming.pauseForMs(c.segments[cue.pauseFor]?.durationMs ?: 0))
                cue.wait -> if(!replay) {
                    lastAudible = false
                    _state.update { it.copy(waitingTap = true) }
                    taps.tryReceive()
                    taps.receive()
                    _state.update { it.copy(waitingTap = false) }
                }
            }
        }
    }

    /** §5.4: asked once; a wrong answer or «نمی‌دونم» replays (§5.5) and the class moves on. */
    suspend fun check(step: ClassStep.Check) {
        val earlier = answered[step.id]
            ?: pastResults[step.id]?.takeIf { it != CheckResult.Skipped }?.let { null to ClassGrade(it == CheckResult.Correct) }
        if(earlier != null) {
            // Already answered: only the result card again, until «ادامه» (an earlier session's answer itself is not kept).
            _state.update { it.copy(board = it.board.startStep(false), waitingTap = true,
                question = ClassQuestion(step, emptyList(), earlier.first, earlier.second, resultOnly = true)) }
            taps.tryReceive(); taps.receive()
            _state.update { it.copy(question = null, waitingTap = false) }
            return
        }
        val order = (step.check as? ClassCheck.Order)?.let { shuffledOrder(it.chunks, random) }.orEmpty()
        answers.tryReceive()
        _state.update { it.copy(board = it.board.startStep(false), question = ClassQuestion(step, order)) }
        val answer = coroutineScope {
            // `listen` (§4.11, §7.4): its model segment is a sentence the class has not played yet, so the card plays it
            // once after the prompt; «دوباره بشنو» repeats it. The 20 s wait starts after both.
            val prompt = launch {
                say(step.check.prompt)
                (step.check as? ClassCheck.Listen)?.let { say(it.listen) }
            }
            var early: ClassAnswer? = select {
                answers.onReceive { it }
                prompt.onJoin { null }
            }
            if(early != null) prompt.cancel()
            if(early == null) {
                val timer = launch { audio.sleep(ClassTiming.WAITING_AFTER_MS) }
                early = select {
                    answers.onReceive { it }
                    timer.onJoin { null }
                }
                timer.cancel()
                if(early == null) {
                    // Once, then the class only waits.
                    val waiting = launch { bank.next(BankKey.Waiting)?.let { say(it) } }
                    early = select {
                        answers.onReceive { it }
                        waiting.onJoin { null }
                    }
                    if(early != null) waiting.cancel() else early = answers.receive()
                }
            }
            early!!
        }
        val grade = gradeClassCheck(step.check, answer, locale)
        answered[step.id] = answer to grade
        _state.update { it.copy(question = it.question?.copy(answer = answer, grade = grade), caption = null) }
        onResult(step, if(grade.correct) CheckResult.Correct else CheckResult.Wrong, grade)
        if(grade.correct) {
            streak++
            val key = if(streak == ClassTiming.STREAK) { streak = 0; BankKey.Streak } else BankKey.Praise
            bank.next(key)?.let { say(it) }
            step.feedbackCorrect?.let { say(it) }
            _state.update { it.copy(question = null) }
        } else {
            streak = 0
            bank.next(if(grade.dontKnow) BankKey.DontKnow else BankKey.Wrong)?.let { say(it) }
            step.feedbackWrong?.let { say(it) }
            bank.next(BankKey.ListenAgain)?.let { say(it) }
            _state.update { it.copy(question = null, replaying = true) }
            for(replay in replayPlan(step, grade)) {
                val target = c.step(replay.step) as? ClassStep.Teach ?: continue
                teach(target, replay.fromCue, replay.toCue ?: target.cues.lastIndex, replay = true)
            }
            _state.update { it.copy(replaying = false, board = it.board.startStep(false)) }
            bank.next(BankKey.Next)?.let { say(it) }
        }
    }

    /** Records an unanswered question as skipped (§5.8 «بعد»): no replay, no bank phrase. */
    fun skipUnanswered() {
        val step = unansweredCheck() ?: return
        onResult(step, CheckResult.Skipped, null)
        _state.update { it.copy(question = null) }
    }
}
