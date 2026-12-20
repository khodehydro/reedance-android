package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.*

/*
 * Teacher voices (the «ویس‌ها» tab), docs/interop/SONG_VOICES_FA.md §4 and §6 (Studio 1.0.76): a few teaching boxes per
 * song, each one point with one to three questions, and **one single take** `voice.<ext>` that narrates every box in
 * order. There are no per-box files, no timings and no cutting: the learner plays the take from the top of the tab and
 * «متوجه شدم» opens that box's questions.
 *
 * The six question types, their grading and the result card's texts are in VoiceChecks.kt.
 */

enum class VoiceFocus(val json: String, val labelFa: String, val labelEn: String) {
    Colloquial("colloquial", "زبان محاوره", "Colloquial"),
    Sound("sound", "تلفظ و شنیدن", "Sound"),
    Meaning("meaning", "معنای پشت خط", "Meaning"),
    Usage("usage", "کاربرد در مکالمه", "Usage"),
    Mistake("mistake", "اشتباه رایج", "Common mistake");

    companion object { fun of(json: String): VoiceFocus = entries.first { it.json == json } }
}

data class VoiceTeacher(val nameFa: String, val gender: String) {
    /** The avatar letter when the app has no photo for this name (§6.1). */
    val initial: String get() = nameFa.trim().firstOrNull()?.toString().orEmpty()
}

data class VoiceExample(val text: String, val meaningFa: String)

data class VoiceLinks(val lexemeIds: List<String> = emptyList(), val grammarIds: List<String> = emptyList(),
    val sentenceIds: List<String> = emptyList(), val noteIds: List<String> = emptyList()) {
    val count: Int get() = lexemeIds.size + grammarIds.size + sentenceIds.size + noteIds.size
}

data class VoiceAudio(val path: String, val mimeType: String, val durationMs: Long, val sha256: String)

/** One question of a box. [replayFromMs] is reserved: «دوباره گوش بده» then starts the box voice there. */
data class VoiceCheck(val boxId: String, val index: Int, val check: VoiceCheckType, val replayFromMs: Long?) {
    val id: String get() = "voice:$boxId:$index"
    /** The lyric line a `listen` check plays from the song. */
    val lineId: String? get() = (check as? VoiceCheckType.Listen)?.lineId
}

/** The question a box shows: [order] is the shuffled chunk order of an `order` question; [answer] and [grade] once answered. */
data class VoiceQuestion(val check: VoiceCheck, val order: List<String>, val answer: VoiceAnswer? = null, val grade: VoiceGrade? = null)

/** A published box: its text and questions; its narration lives in the song's single [SongVoices.audio]. */
data class VoiceBox(val id: String, val titleFa: String, val focus: VoiceFocus, val lineIds: List<String>, val noteFa: String,
    val examples: List<VoiceExample>, val links: VoiceLinks, val checks: List<VoiceCheck>)

/** The tab of one song: the teacher, the one take that narrates every box in order, and the boxes themselves. */
data class SongVoices(val teacher: VoiceTeacher, val audio: VoiceAudio, val boxes: List<VoiceBox>) {
    fun box(id: String): VoiceBox? = boxes.firstOrNull { it.id == id }
    fun indexOf(id: String): Int = boxes.indexOfFirst { it.id == id }

    companion object {
        /**
         * The one render flag (docs/interop/ANDROID_VOICES_FA.md §3.1, Studio 1.0.78): the lesson carries `voices`
         * **and** its single take, `voices.audio.path`. Voices are an optional part of a pack, so a lesson without
         * them has no voices tab at all — never an empty tab, a disabled player or a «ویسی موجود نیست» line.
         * Installation refuses a block without its take and a take without its block (V11, §4), so before and after
         * a download the same answer comes out.
         */
        fun hasVoice(lesson: JsonObject): Boolean = lesson.obj("voices").obj("audio").s("path").isNotBlank()

        /** Null for a lesson without voices (or with a half-written block: [hasVoice]). Call only on a lesson that
         *  passed LessonValidation. */
        fun parse(lesson: JsonObject): SongVoices? {
            if(!hasVoice(lesson)) return null
            val root = lesson.obj("voices")
            val teacher = root.obj("teacher")
            val audio = root.obj("audio")
            return SongVoices(VoiceTeacher(teacher.s("nameFa"), teacher.s("gender")),
                VoiceAudio(audio.s("path"), audio.s("mimeType"), audio.n("durationMs"), audio.s("sha256")), root.a("boxes").map(::box))
        }

        private fun box(json: JsonObject): VoiceBox {
            val id = json.s("id")
            val links = json.obj("links")
            return VoiceBox(id, json.s("titleFa"), VoiceFocus.of(json.s("focus")), json.strings("lineIds"), json.s("noteFa"),
                json.a("examples").map { VoiceExample(it.s("text"), it.s("meaningFa")) },
                VoiceLinks(links.strings("lexemeIds"), links.strings("grammarIds"), links.strings("sentenceIds"), links.strings("noteIds")),
                json.a("checks").mapIndexed { index, check -> VoiceCheck(id, index, check(check), if(check.has("replayFromMs")) check.n("replayFromMs") else null) })
        }

        private fun options(json: JsonObject) = json.a("options").map { VoiceOption(it.s("id"), it.s("text")) }

        private fun check(json: JsonObject): VoiceCheckType {
            val q = json.s("questionFa")
            val e = json.s("explainFa")
            return when(json.s("type")) {
                "choice" -> VoiceCheckType.Choice(q, e, options(json), json.s("correctId"))
                "listen" -> VoiceCheckType.Listen(q, e, json.s("lineId"), options(json), json.s("correctId"))
                "truefalse" -> VoiceCheckType.TrueFalse(q, e, json.s("statement"), json.get("answer").asBoolean)
                "blank" -> VoiceCheckType.Blank(q, e, json.s("text"), json.strings("answers"), if(json.has("options")) json.strings("options") else null)
                "match" -> VoiceCheckType.Match(q, e, json.a("pairs").map { VoiceMatchPair(it.s("id"), it.s("left"), it.s("right")) })
                "order" -> VoiceCheckType.Order(q, e, json.a("chunks").map { VoiceOrderChunk(it.s("id"), it.s("text")) })
                else -> error("Unknown voice check type ${json.s("type")}")
            }
        }
    }
}

/* ---------------------------------------------------------------- progress (§6.3, §6.4, §6.7) */

/** How one question was answered. «نمی‌دونم» counts as not correct. */
enum class VoiceResult(val json: String) { Correct("correct"), Wrong("wrong"), DontKnow("dontKnow");
    companion object { fun of(json: String): VoiceResult? = entries.firstOrNull { it.json == json } }
}

fun voiceResult(grade: VoiceGrade): VoiceResult = when {
    grade.correct -> VoiceResult.Correct
    grade.dontKnow -> VoiceResult.DontKnow
    else -> VoiceResult.Wrong
}

/**
 * One box for one song: are the questions open (nothing waits for a clock: the one take narrates every box), every
 * answer (locked as soon as it is given), and has the box been closed with «پایان باکس». A question that has a result is
 * never asked again.
 */
data class VoiceBoxProgress(val results: List<VoiceResult?>, val opened: Boolean = false, val finished: Boolean = false) {
    val checkCount: Int get() = results.size
    val correct: Int get() = results.count { it == VoiceResult.Correct }
    val allAnswered: Boolean get() = results.none { it == null }
    /** The next question to ask, or null when every question has its answer. */
    val nextQuestion: Int? get() = results.indexOfFirst { it == null }.takeIf { it >= 0 }

    /** «متوجه شدم». */
    fun reveal(): VoiceBoxProgress = if(finished) this else copy(opened = true)
    fun answer(index: Int, result: VoiceResult): VoiceBoxProgress {
        if(finished || index !in results.indices || results[index] != null) return this
        return copy(results = results.toMutableList().also { it[index] = result }, opened = true)
    }
    /** «پایان باکس»: only after the last answer. */
    fun finish(): VoiceBoxProgress = if(allAnswered) copy(finished = true, opened = true) else this

    companion object {
        fun fresh(checkCount: Int) = VoiceBoxProgress(List(checkCount) { null })
    }
}

/**
 * Progress for every box of one song, keyed by box id. [reconciled] after a pack update keeps each box whose number
 * of questions is unchanged, resets only a box whose questions changed, and forgets ids that are gone (§6.7, §13).
 * A box whose every question has an answer counts as finished (the learner left before «پایان باکس»).
 */
data class VoicesProgress(val boxes: Map<String, VoiceBoxProgress> = emptyMap()) {
    fun of(box: VoiceBox): VoiceBoxProgress = boxes[box.id]?.takeIf { it.checkCount == box.checks.size } ?: VoiceBoxProgress.fresh(box.checks.size)
    fun with(id: String, progress: VoiceBoxProgress) = copy(boxes = boxes + (id to progress))
    fun finishedCount(voices: SongVoices): Int = voices.boxes.count { of(it).finished }

    fun reconciled(voices: SongVoices): VoicesProgress = VoicesProgress(voices.boxes.associate { box ->
        val saved = of(box)
        box.id to if(saved.allAnswered && saved.checkCount > 0) saved.copy(finished = true, opened = true) else saved
    })
}

/* ---------------------------------------------------------------- access, play all, next box (§6.4, §6.5) */

object VoiceTiming {
    /** Feedback sounds stay short and under the teacher (§6.8). */
    const val FEEDBACK_VOLUME = 1f
    const val FEEDBACK_VOLUME_UNDER_VOICE = .35f
}

/** Boxes a learner may open: all, or none for a locked Premium song (LessonAccess.limit("voices") = 0, P10). */
fun openVoiceBoxes(voices: SongVoices, limit: Int): Int = voices.boxes.size.coerceAtMost(limit.coerceAtLeast(0))

sealed class NextVoiceBox {
    data class Open(val id: String): NextVoiceBox()
    /** The next box is locked: the subscription sheet. */
    data object Locked: NextVoiceBox()
    /** The last box: no next. */
    data object None: NextVoiceBox()
}

fun nextVoiceBox(voices: SongVoices, current: String, openCount: Int): NextVoiceBox {
    val next = voices.indexOf(current) + 1
    return when {
        next <= 0 || next >= voices.boxes.size -> NextVoiceBox.None
        next < openCount -> NextVoiceBox.Open(voices.boxes[next].id)
        else -> NextVoiceBox.Locked
    }
}

/** The thin progress strip above the boxes: one piece per box (§6.1). */
enum class VoiceSegmentTone { Done, Open, Rest }

fun voiceSegmentTones(voices: SongVoices, progress: VoicesProgress, expanded: String?): List<VoiceSegmentTone> = voices.boxes.map { box ->
    when {
        progress.of(box).finished -> VoiceSegmentTone.Done
        box.id == expanded -> VoiceSegmentTone.Open
        else -> VoiceSegmentTone.Rest
    }
}

/* ---------------------------------------------------------------- texts (§6.1–§6.4, §6.9); the tab is always Persian */

fun faDigits(value: String): String = value.map { if(it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")
fun faDigits(value: Int): String = faDigits(value.toString())

val VOICE_PRAISE_FA = listOf("آفرین!", "عالی بود!", "دقیقاً همین!", "درسته، آفرین!", "خیلی خوب بود!")
const val VOICE_WRONG_FA = "بیشتر دقت کن"
const val VOICE_DONT_KNOW_FA = "اشکالی نداره"
const val VOICE_GOT_IT_FA = "متوجه شدم"
const val VOICE_LISTEN_AGAIN_FA = "دوباره گوش بده"
const val VOICE_NEXT_QUESTION_FA = "سؤال بعدی"
const val VOICE_END_BOX_FA = "پایان باکس"
const val VOICE_NEXT_BOX_FA = "باکس بعدی"
const val VOICE_RESTART_FA = "شروع دوباره"

/** Digits in the app language: Persian digits in Persian, Latin in English (box numbers, counts, clocks). */
fun voiceDigits(value: Int, fa: Boolean): String = if(fa) faDigits(value) else value.toString()
private fun voiceDigits(value: Long, fa: Boolean): String = if(fa) faDigits(value.toString()) else value.toString()

val VOICE_PRAISE_EN = listOf("Well done!", "Great job!", "Exactly!", "That's right!", "Very good!")

/** The headline after an answer: one of the short praises (stable per question), or the gentle nudge; in the app language. */
fun voiceFeedbackHeadline(result: VoiceResult, check: VoiceCheck, fa: Boolean = true): String = when(result) {
    VoiceResult.Correct -> (if(fa) VOICE_PRAISE_FA else VOICE_PRAISE_EN).let { it[Math.floorMod(check.id.hashCode(), it.size)] }
    VoiceResult.Wrong -> if(fa) VOICE_WRONG_FA else "Listen more closely"
    VoiceResult.DontKnow -> if(fa) VOICE_DONT_KNOW_FA else "That's okay"
}

/** «سؤال ۱ از ۲» / "Question 1 of 2". */
fun voiceQuestionCounter(index: Int, count: Int, fa: Boolean = true): String =
    if(fa) "سؤال ${faDigits(index + 1)} از ${faDigits(count)}" else "Question ${index + 1} of $count"

/** «۲ از ۴ باکس» / "2 of 4 boxes". */
fun voiceBoxesProgressText(finished: Int, total: Int, fa: Boolean = true): String =
    if(fa) "${faDigits(finished)} از ${faDigits(total)} باکس" else "$finished of $total ${if(total == 1) "box" else "boxes"}"

/** Header of a finished box: «۲ از ۳ درست» / "2 of 3 right". */
fun voiceScoreText(progress: VoiceBoxProgress, fa: Boolean = true): String =
    if(fa) "${faDigits(progress.correct)} از ${faDigits(progress.checkCount)} درست" else "${progress.correct} of ${progress.checkCount} right"

/** The line in a collapsed finished box. */
fun voiceResultLine(progress: VoiceBoxProgress, fa: Boolean = true): String = when {
    progress.correct == progress.checkCount -> if(fa) "همه رو درست جواب دادی!" else "You got every question right!"
    fa -> "${faDigits(progress.correct)} از ${faDigits(progress.checkCount)} سؤال رو درست جواب دادی."
    else -> "You got ${progress.correct} of ${progress.checkCount} questions right."
}

/** «۲:۱۰» in Persian digits, "2:10" in English. */
fun voiceClock(ms: Long, fa: Boolean = true): String {
    val seconds = (ms.coerceAtLeast(0) + 500) / 1000
    val text = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    return if(fa) faDigits(text) else text
}

/** «۲ دقیقه و ۱۰ ثانیه» / "2 minutes 10 seconds" for TalkBack. */
fun voiceSpokenDuration(ms: Long, fa: Boolean = true): String {
    val seconds = (ms.coerceAtLeast(0) + 500) / 1000
    val minutes = seconds / 60
    val rest = seconds % 60
    if(!fa) {
        fun unit(n: Long, word: String) = "$n $word${if(n == 1L) "" else "s"}"
        return when {
            minutes == 0L -> unit(rest, "second")
            rest == 0L -> unit(minutes, "minute")
            else -> "${unit(minutes, "minute")} ${unit(rest, "second")}"
        }
    }
    return when {
        minutes == 0L -> "${voiceDigits(rest, true)} ثانیه"
        rest == 0L -> "${voiceDigits(minutes, true)} دقیقه"
        else -> "${voiceDigits(minutes, true)} دقیقه و ${voiceDigits(rest, true)} ثانیه"
    }
}

/** What the box header shows on its far side (§6.2). */
enum class VoiceHeaderState { Locked, Finished, Toggle }

fun voiceHeaderState(progress: VoiceBoxProgress, locked: Boolean): VoiceHeaderState = when {
    locked -> VoiceHeaderState.Locked
    progress.finished -> VoiceHeaderState.Finished
    else -> VoiceHeaderState.Toggle
}

/**
 * TalkBack (§6.9): «باکس ۲، عنوان، تلفظ و شنیدن، بسته»; in English "Box 2, title, Sound, Collapsed". The title stays as
 * the pack wrote it.
 */
fun voiceHeaderDescription(number: Int, box: VoiceBox, progress: VoiceBoxProgress, locked: Boolean, expanded: Boolean, fa: Boolean = true): String {
    val state = when(voiceHeaderState(progress, locked)) {
        VoiceHeaderState.Locked -> if(fa) "قفل" else "Locked"
        VoiceHeaderState.Finished -> voiceScoreText(progress, fa)
        VoiceHeaderState.Toggle -> if(expanded) (if(fa) "باز" else "Expanded") else (if(fa) "بسته" else "Collapsed")
    }
    return if(fa) "باکس ${faDigits(number)}، ${box.titleFa}، ${box.focus.labelFa}، $state"
    else "Box $number, ${box.titleFa}, ${box.focus.labelEn}, $state"
}

/** Where «دوباره گوش بده» starts the one take for this question (its `replayFromMs`, else the start). */
fun voiceReplayStart(check: VoiceCheck?, audio: VoiceAudio): Long =
    check?.replayFromMs?.takeIf { it in 0 until audio.durationMs } ?: 0L

/** A song line as a `listen` question plays it: verbatim text and its timing in the song file. */
data class VoiceLyric(val id: String, val text: String, val startMs: Long, val endMs: Long?) {
    companion object {
        /** The `lyrics` of a lesson. */
        fun of(lesson: JsonObject): List<VoiceLyric> =
            lesson.a("lyrics").map { VoiceLyric(it.s("id"), it.s("text"), it.n("startMs"), if(it.has("endMs")) it.n("endMs") else null) }
    }
}

/** A lyric line's own stretch of the song: from its start to its end, else to the next line's start (null = to the end). */
fun lyricLineRange(lines: List<VoiceLyric>, lineId: String): Pair<Long, Long?>? {
    val index = lines.indexOfFirst { it.id == lineId }
    if(index < 0) return null
    val line = lines[index]
    return line.startMs to (line.endMs ?: lines.getOrNull(index + 1)?.startMs)
}
