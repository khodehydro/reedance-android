package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.*

/*
 * Song class (Studio 1.0.46, docs/interop/SONG_CLASS_FA.md §4): the root `class` key of lesson.json, voiced by the
 * two pack files `class-teacher.*` (Persian teacher) and `class-model.*` (target-language model voice).
 * [SongClass.parse] only runs on a lesson that already passed the merged schema; the semantic rules (S1–S16,
 * L1–L3) live in install/ClassValidation.kt and run on this model while the pack is installed.
 */

enum class ClassTrack(val json: String) { Teacher("teacher"), Model("model") }

/** One recorded utterance; `startMs`/`endMs` are relative to its own track file (published lessons only). */
data class ClassSegment(val id: String, val track: ClassTrack, val text: String, val speaker: String?, val slow: Boolean?,
    val startMs: Long, val endMs: Long) {
    val durationMs: Long get() = endMs - startMs
}

/** The general teacher phrases (§4.3); `continue` is a Kotlin keyword, hence [Next]. */
enum class BankKey(val json: String) {
    Praise("praise"), Streak("streak"), Wrong("wrong"), DontKnow("dontKnow"), ListenAgain("listenAgain"),
    Next("continue"), Waiting("waiting"), Resume("resume")
}

enum class LineRoleKind(val json: String) { Teach("teach"), Quick("quick"), Recall("recall"), Skip("skip") }
data class ClassLineRole(val lineId: String, val role: LineRoleKind, val sameAs: String?)

data class ClassAbout(val lineIds: List<String> = emptyList(), val lexemeIds: List<String> = emptyList(),
    val grammarIds: List<String> = emptyList(), val idiomIds: List<String> = emptyList(), val sentenceIds: List<String> = emptyList())

enum class BoardOpKind(val json: String) {
    Show("show"), Hide("hide"), Clear("clear"), Highlight("highlight"), Morph("morph"), Focus("focus"), Unfocus("unfocus")
}
data class BoardOp(val op: BoardOpKind, val el: String?, val text: String?)

/** At most one playback action (S6); a cue without one only changes the board. */
data class ClassCue(val say: String? = null, val song: String? = null, val songTo: String? = null, val pauseMs: Long? = null,
    val pauseFor: String? = null, val wait: Boolean = false, val board: List<BoardOp> = emptyList()) {
    val actions: Int get() = listOfNotNull(say, song, pauseMs, pauseFor).size + if(wait) 1 else 0
    /** `say` and `song` are the audible cues: 250 ms of silence separates two of them in a row (§5.2). */
    val audible: Boolean get() = say != null || song != null
}

data class RewriteChunk(val id: String, val text: String, val mark: String?)
data class CompareItem(val text: String, val correct: Boolean, val noteFa: String?)
data class DialogueLine(val speaker: String, val text: String, val meaningFa: String, val segment: String?)

/** Board elements carry no coordinates or colours: the app lays them out top to bottom (§6.2). */
sealed class BoardElement {
    abstract val id: String
    abstract val type: String
    data class Lyric(override val id: String, val lineId: String, val text: String, val tapSong: Boolean): BoardElement() { override val type get() = "lyric" }
    data class Text(override val id: String, val text: String, val lang: String, val style: String): BoardElement() { override val type get() = "text" }
    data class Word(override val id: String, val text: String, val meaningFa: String, val lexemeId: String?, val ipa: String?,
        val partFa: String?, val noteFa: String?, val segment: String?): BoardElement() { override val type get() = "word" }
    data class Example(override val id: String, val text: String, val meaningFa: String, val segment: String?): BoardElement() { override val type get() = "example" }
    data class Rewrite(override val id: String, val from: List<RewriteChunk>, val to: List<RewriteChunk>, val noteFa: String?): BoardElement() { override val type get() = "rewrite" }
    data class Table(override val id: String, val titleFa: String?, val columns: List<String>, val rows: List<List<String>>): BoardElement() { override val type get() = "table" }
    data class Compare(override val id: String, val items: List<CompareItem>): BoardElement() { override val type get() = "compare" }
    data class Dialogue(override val id: String, val lines: List<DialogueLine>): BoardElement() { override val type get() = "dialogue" }
    data class Sound(override val id: String, val written: String, val spoken: String, val ipa: String?, val noteFa: String?): BoardElement() { override val type get() = "sound" }

    /** The texts a `highlight` may mark (§4.10); `rewrite` and `compare` have none. */
    val displayTexts: List<String> get() = when(this) {
        is Lyric -> listOf(text)
        is Text -> listOf(text)
        is Word -> listOf(text)
        is Example -> listOf(text)
        is Sound -> listOf(written, spoken)
        is Dialogue -> lines.map { it.text }
        is Table -> columns + rows.flatten()
        is Rewrite, is Compare -> emptyList()
    }

    /** The model segment a tap plays (word, example); dialogue lines carry their own. */
    val tapSegment: String? get() = when(this) { is Word -> segment; is Example -> segment; else -> null }
}

data class ClassOption(val id: String, val text: String)
data class MatchPair(val id: String, val left: String, val right: String, val replay: List<ClassReplay>)
data class OrderChunk(val id: String, val text: String)

sealed class ClassCheck {
    abstract val type: String
    abstract val questionFa: String
    abstract val prompt: String
    abstract val explainFa: String
    data class Choice(override val questionFa: String, override val prompt: String, override val explainFa: String,
        val options: List<ClassOption>, val correctId: String): ClassCheck() { override val type get() = "choice" }
    data class Listen(override val questionFa: String, override val prompt: String, override val explainFa: String,
        val listen: String, val options: List<ClassOption>, val correctId: String): ClassCheck() { override val type get() = "listen" }
    data class TrueFalse(override val questionFa: String, override val prompt: String, override val explainFa: String,
        val statement: String, val answer: Boolean): ClassCheck() { override val type get() = "truefalse" }
    data class Blank(override val questionFa: String, override val prompt: String, override val explainFa: String,
        val text: String, val answers: List<String>, val options: List<String>?): ClassCheck() { override val type get() = "blank" }
    data class Match(override val questionFa: String, override val prompt: String, override val explainFa: String,
        val pairs: List<MatchPair>): ClassCheck() { override val type get() = "match" }
    data class Order(override val questionFa: String, override val prompt: String, override val explainFa: String,
        val chunks: List<OrderChunk>): ClassCheck() { override val type get() = "order" }
}

/** A cue range of an earlier teaching step; `toCue == null` means up to its last cue (inclusive). */
data class ClassReplay(val step: String, val fromCue: Int = 0, val toCue: Int? = null)

sealed class ClassStep {
    abstract val id: String
    abstract val kind: String
    abstract val about: ClassAbout
    abstract val optional: Boolean
    data class Teach(override val id: String, override val kind: String, override val about: ClassAbout, override val optional: Boolean,
        val keepBoard: Boolean, val board: List<BoardElement>, val cues: List<ClassCue>): ClassStep()
    data class Check(override val id: String, override val about: ClassAbout, override val optional: Boolean,
        val check: ClassCheck, val replay: List<ClassReplay>, val feedbackCorrect: String?, val feedbackWrong: String?): ClassStep() {
        override val kind get() = "check"
    }
}

data class ClassChapter(val id: String, val kind: String, val titleFa: String, val steps: List<ClassStep>)

/** A song line as the class needs it: verbatim text and its timing in the song file. */
data class ClassLyric(val id: String, val text: String, val startMs: Long, val endMs: Long?)

data class SongClass(val titleFa: String, val summaryFa: String, val goalsFa: List<String>, val teacherVoice: String, val modelVoice: String,
    val segmentList: List<ClassSegment>, val bank: Map<BankKey, List<String>>, val lineRoles: List<ClassLineRole>, val chapters: List<ClassChapter>,
    val lyrics: List<ClassLyric> = emptyList()) {
    val segments: Map<String, ClassSegment> = segmentList.associateBy { it.id }
    /** Every step in class order. */
    val steps: List<ClassStep> = chapters.flatMap { it.steps }
    private val chapterOfStep: Map<String, Int> = chapters.flatMapIndexed { index, chapter -> chapter.steps.map { it.id to index } }.toMap()
    fun chapterOf(stepId: String): Int? = chapterOfStep[stepId]
    fun step(stepId: String): ClassStep? = steps.firstOrNull { it.id == stepId }

    /**
     * §5.2 `song`: from the start of `from` to the end of `to ?: from`: its `endMs`, else the next line's `startMs`,
     * else the end of the song file (`null`).
     */
    fun songRange(from: String, to: String? = null): Pair<Long, Long?>? {
        val start = lyrics.indexOfFirst { it.id == from }.takeIf { it >= 0 } ?: return null
        val end = lyrics.indexOfFirst { it.id == (to ?: from) }.takeIf { it >= start } ?: return null
        val last = lyrics[end]
        return lyrics[start].startMs to (last.endMs ?: lyrics.getOrNull(end + 1)?.startMs)
    }

    companion object {
        fun parse(lesson: JsonObject): SongClass? {
            if(!lesson.has("class")) return null
            val root = lesson.obj("class")
            val lyricText = lesson.a("lyrics").associate { it.s("id") to it.s("text") }
            val voices = root.obj("voices")
            val bank = root.obj("bank").let { json -> BankKey.entries.associateWith { json.strings(it.json) } }
            return SongClass(root.s("titleFa"), root.s("summaryFa"), root.strings("goalsFa"), voices.s("teacher"), voices.s("model"),
                root.a("segments").map(::segment), bank,
                root.a("lineRoles").map { ClassLineRole(it.s("lineId"), LineRoleKind.entries.first { kind -> kind.json == it.s("role") }, it.opt("sameAs")) },
                root.a("chapters").map { chapter ->
                    ClassChapter(chapter.s("id"), chapter.s("kind"), chapter.s("titleFa"), chapter.a("steps").map { step(it, lyricText) })
                },
                lesson.a("lyrics").map { ClassLyric(it.s("id"), it.s("text"), it.n("startMs"), if(it.has("endMs")) it.n("endMs") else null) })
        }

        private fun JsonObject.opt(key: String): String? = if(has(key) && !get(key).isJsonNull) s(key) else null
        private fun JsonObject.optBool(key: String): Boolean? = if(has(key) && !get(key).isJsonNull) get(key).asBoolean else null

        private fun segment(json: JsonObject) = ClassSegment(json.s("id"), if(json.s("track") == "model") ClassTrack.Model else ClassTrack.Teacher,
            json.s("text"), json.opt("speaker"), json.optBool("slow"), json.n("startMs"), json.n("endMs"))

        private fun about(json: JsonObject) = ClassAbout(json.strings("lineIds"), json.strings("lexemeIds"), json.strings("grammarIds"),
            json.strings("idiomIds"), json.strings("sentenceIds"))

        private fun replay(json: JsonObject) = ClassReplay(json.s("step"), json.n("fromCue", 0).toInt(),
            if(json.has("toCue")) json.n("toCue").toInt() else null)

        private fun cue(json: JsonObject) = ClassCue(json.opt("say"), json.opt("song"), json.opt("songTo"),
            if(json.has("pauseMs")) json.n("pauseMs") else null, json.opt("pauseFor"), json.s("wait") == "tap",
            json.a("board").map { op -> BoardOp(BoardOpKind.entries.first { it.json == op.s("op") }, op.opt("el"), op.opt("text")) })

        private fun chunks(json: JsonObject, key: String) = json.a(key).map { RewriteChunk(it.s("id"), it.s("text"), it.opt("mark")) }

        private fun element(json: JsonObject, lyricText: Map<String, String>): BoardElement {
            val id = json.s("id")
            return when(json.s("type")) {
                "lyric" -> BoardElement.Lyric(id, json.s("lineId"), lyricText[json.s("lineId")].orEmpty(), json.s("tap") == "song")
                "text" -> BoardElement.Text(id, json.s("text"), json.s("lang"), json.s("style"))
                "word" -> BoardElement.Word(id, json.s("text"), json.s("meaningFa"), json.opt("lexemeId"), json.opt("ipa"),
                    json.opt("partFa"), json.opt("noteFa"), json.opt("segment"))
                "example" -> BoardElement.Example(id, json.s("text"), json.s("meaningFa"), json.opt("segment"))
                "rewrite" -> BoardElement.Rewrite(id, chunks(json, "from"), chunks(json, "to"), json.opt("noteFa"))
                "table" -> BoardElement.Table(id, json.opt("titleFa"), json.strings("columns"),
                    json.getAsJsonArray("rows").map { row -> row.asJsonArray.map { it.asString } })
                "compare" -> BoardElement.Compare(id, json.a("items").map { CompareItem(it.s("text"), it.get("correct").asBoolean, it.opt("noteFa")) })
                "dialogue" -> BoardElement.Dialogue(id, json.a("lines").map { DialogueLine(it.s("speaker"), it.s("text"), it.s("meaningFa"), it.opt("segment")) })
                else -> BoardElement.Sound(id, json.s("written"), json.s("spoken"), json.opt("ipa"), json.opt("noteFa"))
            }
        }

        private fun options(json: JsonObject) = json.a("options").map { ClassOption(it.s("id"), it.s("text")) }

        private fun check(json: JsonObject): ClassCheck {
            val q = json.s("questionFa"); val p = json.s("prompt"); val e = json.s("explainFa")
            return when(json.s("type")) {
                "choice" -> ClassCheck.Choice(q, p, e, options(json), json.s("correctId"))
                "listen" -> ClassCheck.Listen(q, p, e, json.s("listen"), options(json), json.s("correctId"))
                "truefalse" -> ClassCheck.TrueFalse(q, p, e, json.s("statement"), json.get("answer").asBoolean)
                "blank" -> ClassCheck.Blank(q, p, e, json.s("text"), json.strings("answers"), if(json.has("options")) json.strings("options") else null)
                "match" -> ClassCheck.Match(q, p, e, json.a("pairs").map { MatchPair(it.s("id"), it.s("left"), it.s("right"), it.a("replay").map(::replay)) })
                else -> ClassCheck.Order(q, p, e, json.a("chunks").map { OrderChunk(it.s("id"), it.s("text")) })
            }
        }

        private fun step(json: JsonObject, lyricText: Map<String, String>): ClassStep {
            val about = about(json.obj("about"))
            val optional = json.optBool("optional") == true
            return if(json.s("kind") == "check") {
                val feedback = json.obj("feedback")
                ClassStep.Check(json.s("id"), about, optional, check(json.obj("check")), json.a("replay").map(::replay),
                    feedback.opt("correct"), feedback.opt("wrong"))
            } else ClassStep.Teach(json.s("id"), json.s("kind"), about, optional, json.optBool("keepBoard") == true,
                json.a("board").map { element(it, lyricText) }, json.a("cues").map(::cue))
        }
    }
}
