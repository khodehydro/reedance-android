package com.hydro.reedance.install

import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*

/**
 * Song-class semantic rules (docs/interop/SONG_CLASS_FA.md §10.2–10.3), run by [LessonValidation.semantics] after the
 * merged schema accepted the lesson: S1–S16 and L1–L2 here, L3 (pack files, mime and magic) in PackInstaller.
 * Every message names its rule and is bilingual; one violation rejects the whole pack.
 */
internal object ClassValidation {
    private fun rule(id: String, ok: Boolean, fa: String, en: String) {
        require(ok) { "[$id] کلاس آهنگ: $fa / Song class: $en" }
    }

    /** Arabic-script blocks: U+0600–06FF, U+0750–077F, U+FB50–FDFF, U+FE70–FEFF (S3). */
    private fun arabicScript(c: Char) = c in '\u0600'..'\u06FF' || c in '\u0750'..'\u077F' || c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFF'

    fun validate(lesson: JsonObject) {
        val media = lesson.obj("media")
        val hasClass = lesson.has("class")
        rule("L1", hasClass == (media.has("classTeacher") && media.has("classModel")),
            "کلاس و هر دو فایل صوتی کلاس (classTeacher و classModel) باید با هم باشند",
            "class requires both media.classTeacher and media.classModel, and they require class")
        if(!hasClass) return
        val model = SongClass.parse(lesson)!!
        check(model, lesson)
        timings(model, media)
    }

    private fun check(c: SongClass, lesson: JsonObject) {
        val lang = lesson.s("targetLanguage")
        val lyrics = lesson.a("lyrics")
        val lineIndex = lyrics.mapIndexed { index, line -> line.s("id") to index }.toMap()
        val foreign = lyrics.filter { alternateLyricLanguage(lang, it.s("language")) != null }.map { it.s("id") }.toSet()
        val segments = c.segments
        val teachSteps = c.steps.filterIsInstance<ClassStep.Teach>()

        // S1: unique ids.
        fun unique(ids: List<String>, what: String, en: String) =
            rule("S1", ids.toSet().size == ids.size, "شناسهٔ تکراری در $what: ${ids.groupBy { it }.filter { it.value.size > 1 }.keys}",
                "repeated $en id ${ids.groupBy { it }.filter { it.value.size > 1 }.keys}")
        unique(c.segmentList.map { it.id }, "تکه‌ها", "segment")
        unique(c.chapters.map { it.id }, "فصل‌ها", "chapter")
        unique(c.steps.map { it.id }, "قدم‌ها", "step")
        teachSteps.forEach { step ->
            unique(step.board.map { it.id }, "عنصرهای قدم ${step.id}", "board element (${step.id})")
            step.board.filterIsInstance<BoardElement.Rewrite>().forEach {
                unique(it.from.map { chunk -> chunk.id }, "from بازنویسی ${step.id}", "rewrite from-chunk (${step.id})")
                unique(it.to.map { chunk -> chunk.id }, "to بازنویسی ${step.id}", "rewrite to-chunk (${step.id})")
            }
        }
        c.steps.filterIsInstance<ClassStep.Check>().forEach { step ->
            when(val q = step.check) {
                is ClassCheck.Choice -> unique(q.options.map { it.id }, "گزینه‌های ${step.id}", "option (${step.id})")
                is ClassCheck.Listen -> unique(q.options.map { it.id }, "گزینه‌های ${step.id}", "option (${step.id})")
                is ClassCheck.Match -> unique(q.pairs.map { it.id }, "جفت‌های ${step.id}", "pair (${step.id})")
                is ClassCheck.Order -> unique(q.chunks.map { it.id }, "تکه‌های ${step.id}", "chunk (${step.id})")
                else -> Unit
            }
        }

        // S2, S3: tracks.
        c.segmentList.forEach { s ->
            val prefix = if(s.track == ClassTrack.Teacher) "t-" else "m-"
            rule("S2", s.id.startsWith(prefix), "پیشوند تکهٔ ${s.id} با track آن نمی‌خواند", "segment ${s.id} prefix does not match its track")
            rule("S2", s.track == ClassTrack.Model || (s.speaker == null && s.slow == null),
                "speaker و slow فقط روی تکهٔ model می‌آیند (${s.id})", "speaker/slow are model-only (${s.id})")
            if(s.track == ClassTrack.Teacher) rule("S3", s.text.any { arabicScript(it) && Character.isLetter(it) },
                "تکهٔ معلم ${s.id} حرف فارسی ندارد", "teacher segment ${s.id} has no Persian letter")
            else rule("S3", s.text.none(::arabicScript), "تکهٔ model ${s.id} حرف فارسی/عربی دارد", "model segment ${s.id} contains Arabic-script text")
        }
        fun teacher(id: String?) = id != null && segments[id]?.track == ClassTrack.Teacher
        fun modelSegment(id: String?) = id != null && segments[id]?.track == ClassTrack.Model

        // S5: bank.
        val bankIds = c.bank.values.flatten()
        rule("S5", bankIds.all(::teacher), "بانک فقط تکه‌های موجود معلم را دارد", "the bank holds only existing teacher segments")
        rule("S5", bankIds.toSet().size == bankIds.size, "یک تکه در بیش از یک کلید بانک آمده", "a segment appears in more than one bank key")

        // S4: every segment is used.
        val used = HashSet<String>(bankIds)
        teachSteps.forEach { step ->
            step.cues.forEach { cue -> listOfNotNull(cue.say, cue.pauseFor).forEach(used::add) }
            step.board.forEach { element ->
                element.tapSegment?.let(used::add)
                if(element is BoardElement.Dialogue) element.lines.mapNotNull { it.segment }.forEach(used::add)
            }
        }
        c.steps.filterIsInstance<ClassStep.Check>().forEach { step ->
            used += step.check.prompt
            (step.check as? ClassCheck.Listen)?.let { used += it.listen }
            listOfNotNull(step.feedbackCorrect, step.feedbackWrong).forEach(used::add)
        }
        c.segmentList.forEach { rule("S4", it.id in used, "تکهٔ ${it.id} هیچ‌جا استفاده نشده", "segment ${it.id} is never used") }

        // Element segments are model voice; they must exist.
        teachSteps.forEach { step ->
            step.board.forEach { element ->
                val refs = listOfNotNull(element.tapSegment) + ((element as? BoardElement.Dialogue)?.lines?.mapNotNull { it.segment } ?: emptyList())
                refs.forEach { rule("S4", it in segments, "تکهٔ $it در ${step.id} وجود ندارد", "unknown segment $it in ${step.id}") }
            }
        }

        // S6–S9, S11 per teaching step.
        val first = c.steps.firstOrNull()?.id
        val last = c.steps.lastOrNull()?.id
        teachSteps.forEach { step ->
            val elements = step.board.associateBy { it.id }
            val said = HashSet<String>()
            val shown = HashSet<String>()
            step.cues.forEachIndexed { index, cue ->
                val at = "${step.id} cue $index"
                rule("S6", cue.actions <= 1, "$at بیش از یک کار پخش دارد", "$at has more than one playback action")
                rule("S6", cue.songTo == null || cue.song != null, "$at songTo بدون song دارد", "$at has songTo without song")
                rule("S6", cue.actions == 1 || cue.board.isNotEmpty(), "$at نه کار پخش دارد نه تغییر تخته", "$at has neither an action nor board ops")
                cue.say?.let { rule("S6", it in segments, "$at به تکهٔ ناموجود $it اشاره می‌کند", "$at says unknown segment $it") }
                cue.pauseFor?.let {
                    rule("S6", modelSegment(it) && it in said, "$at: pauseFor باید تکهٔ model گفته‌شده در همین قدم باشد ($it)",
                        "$at: pauseFor must be a model segment said earlier in this step ($it)")
                }
                cue.song?.let { from ->
                    val start = lineIndex[from]
                    val end = lineIndex[cue.songTo ?: from]
                    rule("S6", start != null && end != null, "$at به خط ناموجود آهنگ اشاره می‌کند", "$at refers to an unknown lyric line")
                    rule("S6", end!! >= start!! && end - start + 1 <= 8, "$at: songTo پیش از song است یا بیش از ۸ خط است",
                        "$at: songTo is before song or spans more than 8 lines")
                }
                // S7: ops run in array order.
                cue.board.forEach { op ->
                    val needsEl = op.op != BoardOpKind.Clear && op.op != BoardOpKind.Unfocus
                    if(!needsEl) {
                        rule("S7", op.el == null && op.text == null, "$at: ${op.op.json} نه el دارد نه text", "$at: ${op.op.json} takes neither el nor text")
                        return@forEach
                    }
                    val target = op.el?.let { elements[it] }
                    rule("S7", target != null, "$at: ${op.op.json} به عنصری از همین قدم اشاره نمی‌کند (${op.el})",
                        "$at: ${op.op.json} does not refer to an element of this step (${op.el})")
                    if(op.op != BoardOpKind.Show) rule("S7", op.el in shown, "$at: ${op.op.json} روی عنصری که هنوز show نشده (${op.el})",
                        "$at: ${op.op.json} on an element not shown yet (${op.el})")
                    if(op.op == BoardOpKind.Highlight) {
                        rule("S7", target !is BoardElement.Rewrite && target !is BoardElement.Compare,
                            "$at: highlight روی rewrite و compare مجاز نیست", "$at: highlight is not allowed on rewrite/compare")
                        rule("S7", op.text != null && target!!.displayTexts.any { op.text in it },
                            "$at: متن highlight در عنصر ${op.el} نیست", "$at: highlight text is not part of ${op.el}")
                    } else rule("S7", op.text == null, "$at: فقط highlight متن دارد", "$at: only highlight takes text")
                    if(op.op == BoardOpKind.Morph) rule("S7", target is BoardElement.Rewrite, "$at: morph فقط روی rewrite", "$at: morph works on rewrite only")
                    if(op.op == BoardOpKind.Show) shown += op.el!!
                }
                cue.say?.let(said::add)
            }
            step.board.forEach { rule("S8", it.id in shown, "عنصر ${it.id} در ${step.id} هیچ‌وقت show نمی‌شود", "element ${it.id} of ${step.id} is never shown") }
            rule("S9", step.cues.any { it.audible }, "قدم ${step.id} هیچ cue گفتار یا آهنگ ندارد", "step ${step.id} has no say or song cue")

            // S10: references.
            step.board.forEach { element ->
                if(element is BoardElement.Lyric) rule("S10", element.lineId in lineIndex, "خط ${element.lineId} در lyrics نیست", "unknown lyric line ${element.lineId}")
                if(element is BoardElement.Word && element.lexemeId != null) rule("S10", lesson.a("vocabulary").any { it.s("lexemeId") == element.lexemeId },
                    "لغت ${element.lexemeId} در vocabulary نیست", "unknown lexeme ${element.lexemeId}")
                if(element is BoardElement.Table) rule("S10", element.rows.all { it.size == element.columns.size },
                    "ردیف‌های جدول ${element.id} به‌اندازهٔ ستون‌ها نیستند", "table ${element.id} rows do not match its columns")
            }

            // S11: kind requirements.
            val kinds = step.board.map { it.type }.toSet()
            val ok = when(step.kind) {
                "intro" -> step.id == first
                "outro" -> step.id == last
                "line" -> step.about.lineIds.isNotEmpty() &&
                    step.board.any { it is BoardElement.Lyric && it.lineId in step.about.lineIds } && step.cues.any { it.song != null }
                "word" -> "word" in kinds
                "phrase" -> "word" in kinds || "example" in kinds
                "grammar" -> step.board.any { (it is BoardElement.Text && it.style == "rule") || it is BoardElement.Table || it is BoardElement.Compare }
                "rewrite" -> step.board.any { element -> element is BoardElement.Rewrite &&
                    step.cues.any { cue -> cue.board.any { it.op == BoardOpKind.Morph && it.el == element.id } } }
                "pronunciation" -> "sound" in kinds || step.cues.any { modelSegment(it.pauseFor) }
                "examples" -> "example" in kinds || "dialogue" in kinds
                "practice" -> step.cues.any { it.wait }
                else -> true
            }
            rule("S11", ok, "قدم ${step.id} الزام‌های نوع ${step.kind} را ندارد", "step ${step.id} does not meet the ${step.kind} requirements")
        }

        // S10: about everywhere.
        val known = mapOf(
            "lineIds" to lineIndex.keys, "lexemeIds" to lesson.a("vocabulary").map { it.s("lexemeId") }.toSet(),
            "grammarIds" to lesson.a("grammar").map { it.s("id") }.toSet(), "idiomIds" to lesson.a("idioms").map { it.s("id") }.toSet(),
            "sentenceIds" to lesson.a("sentences").map { it.s("id") }.toSet())
        c.steps.forEach { step ->
            val about = step.about
            listOf("lineIds" to about.lineIds, "lexemeIds" to about.lexemeIds, "grammarIds" to about.grammarIds,
                "idiomIds" to about.idiomIds, "sentenceIds" to about.sentenceIds).forEach { (field, ids) ->
                val missing = ids.filter { it !in known.getValue(field) }
                rule("S10", missing.isEmpty(), "شناسه‌های ناموجود در about.$field قدم ${step.id}: $missing", "unknown about.$field in ${step.id}: $missing")
            }
        }

        // S12: chapters.
        c.chapters.forEachIndexed { index, chapter ->
            val expected = when(index) { 0 -> "intro"; c.chapters.lastIndex -> "outro"; else -> null }
            rule("S12", if(expected != null) chapter.kind == expected else chapter.kind != "intro" && chapter.kind != "outro",
                "فصل اول intro و فصل آخر outro است و این دو جای دیگری نمی‌آیند (${chapter.id})",
                "the first chapter is intro, the last outro, and nowhere else (${chapter.id})")
            val opening = chapter.steps.firstOrNull()
            rule("S12", (opening as? ClassStep.Teach)?.keepBoard != true, "keepBoard در اولین قدم فصل ${chapter.id} مجاز نیست",
                "keepBoard is not allowed on the first step of ${chapter.id}")
        }

        // S13, S14: checks.
        val order = c.steps.mapIndexed { index, step -> step.id to index }.toMap()
        c.steps.forEachIndexed { index, step ->
            if(step !is ClassStep.Check) return@forEachIndexed
            val q = step.check
            val at = step.id
            rule("S13", teacher(q.prompt), "$at: prompt باید تکهٔ معلم باشد", "$at: prompt must be a teacher segment")
            listOfNotNull(step.feedbackCorrect, step.feedbackWrong).forEach {
                rule("S13", teacher(it), "$at: feedback باید تکهٔ معلم باشد", "$at: feedback must be a teacher segment")
            }
            fun options(options: List<ClassOption>, correct: String) {
                rule("S13", options.any { it.id == correct }, "$at: correctId در گزینه‌ها نیست", "$at: correctId is not an option")
                rule("S13", options.map { it.text }.toSet().size == options.size, "$at: متن گزینه‌ها تکراری است", "$at: option texts repeat")
            }
            when(q) {
                is ClassCheck.Choice -> options(q.options, q.correctId)
                is ClassCheck.Listen -> {
                    rule("S13", modelSegment(q.listen), "$at: listen باید تکهٔ model باشد", "$at: listen must be a model segment")
                    options(q.options, q.correctId)
                }
                is ClassCheck.Blank -> {
                    rule("S13", Regex("___").findAll(q.text).count() == 1 && !q.text.contains("____"),
                        "$at: متن جای خالی باید دقیقاً یک ___ داشته باشد", "$at: blank text needs exactly one ___")
                    q.options?.let { options ->
                        rule("S13", q.answers[0] in options && q.answers.drop(1).none { it in options },
                            "$at: گزینه‌ها باید answers[0] را داشته باشند و پاسخ قابل قبول دیگری نه",
                            "$at: options must contain answers[0] and no other accepted answer")
                    }
                }
                is ClassCheck.Match -> {
                    rule("S13", q.pairs.map { it.left }.toSet().size == q.pairs.size && q.pairs.map { it.right }.toSet().size == q.pairs.size,
                        "$at: left و right جفت‌ها باید یکتا باشند", "$at: pair left and right texts must be unique")
                }
                is ClassCheck.Order -> rule("S13", q.chunks.map { it.text }.toSet().size == q.chunks.size,
                    "$at: متن تکه‌های مرتب‌سازی تکراری است", "$at: order chunk texts repeat")
                is ClassCheck.TrueFalse -> Unit
            }
            val replays = step.replay + ((q as? ClassCheck.Match)?.pairs?.flatMap { it.replay } ?: emptyList())
            replays.forEach { replay ->
                val target = c.step(replay.step) as? ClassStep.Teach
                rule("S14", target != null && order.getValue(replay.step) < index,
                    "$at: replay باید به قدم آموزشی پیش از سؤال اشاره کند (${replay.step})",
                    "$at: replay must point to a teaching step before the question (${replay.step})")
                val teach = target!!
                val to = replay.toCue ?: teach.cues.lastIndex
                rule("S14", replay.fromCue in 0..to && to < teach.cues.size, "$at: بازهٔ cue در replay نامعتبر است",
                    "$at: invalid replay cue range")
                rule("S14", teach.cues.subList(replay.fromCue, to + 1).any { it.audible }, "$at: بازهٔ replay گفتار یا آهنگ ندارد",
                    "$at: the replay range has no say or song cue")
                rule("S14", step.optional || !teach.optional, "$at: سؤال غیراختیاری به قدم اختیاری replay می‌دهد",
                    "$at: a non-optional question replays an optional step")
            }
        }

        // S15: line roles.
        val roles = c.lineRoles.groupBy { it.lineId }
        rule("S15", c.lineRoles.all { it.lineId in lineIndex } && lineIndex.keys.all { roles[it]?.size == 1 },
            "نقش هر خط lyrics باید دقیقاً یک بار بیاید", "every lyric line needs exactly one role")
        val taughtLines = teachSteps.flatMap { it.about.lineIds }.toSet()
        c.lineRoles.forEach { role ->
            role.sameAs?.let { same ->
                val target = roles[same]?.singleOrNull()
                rule("S15", role.role == LineRoleKind.Recall && target != null && lineIndex.getValue(same) < lineIndex.getValue(role.lineId) &&
                    (target.role == LineRoleKind.Teach || target.role == LineRoleKind.Quick),
                    "sameAs خط ${role.lineId} فقط برای recall و به خط قبلی teach یا quick است",
                    "sameAs of ${role.lineId} is only for recall and must point to an earlier teach/quick line")
            }
            if(role.lineId in foreign) rule("S15", role.role == LineRoleKind.Skip || role.role == LineRoleKind.Quick,
                "خط غیر زبان مقصد ${role.lineId} فقط skip یا quick می‌گیرد", "non-target line ${role.lineId} may only be skip or quick")
            if(role.role == LineRoleKind.Teach || role.role == LineRoleKind.Quick) rule("S15", role.lineId in taughtLines,
                "خط ${role.lineId} در about.lineIds هیچ قدم آموزشی نیست", "line ${role.lineId} is in no teaching step's about.lineIds")
        }

        // S16: rewrite marks.
        teachSteps.forEach { step ->
            step.board.filterIsInstance<BoardElement.Rewrite>().forEach { rewrite ->
                val from = rewrite.from.associateBy { it.id }
                rewrite.to.forEach { chunk ->
                    val before = from[chunk.id]
                    if(before != null && before.text != chunk.text) rule("S16", chunk.mark == "changed" || before.mark == "changed",
                        "تکهٔ ${chunk.id} در ${step.id} متنش عوض شده و باید changed باشد", "chunk ${chunk.id} in ${step.id} changes text and must be marked changed")
                    rule("S16", chunk.mark != "removed", "removed فقط در from می‌آید (${step.id})", "removed is only allowed in from (${step.id})")
                }
                rewrite.from.forEach { rule("S16", it.mark != "added", "added فقط در to می‌آید (${step.id})", "added is only allowed in to (${step.id})") }
            }
        }
    }

    /** L2: every segment lies inside its own file, and each track is cut in array order without overlaps. */
    private fun timings(c: SongClass, media: JsonObject) {
        for(track in ClassTrack.entries) {
            val duration = media.obj(if(track == ClassTrack.Teacher) "classTeacher" else "classModel").n("durationMs")
            var previous: ClassSegment? = null
            c.segmentList.filter { it.track == track }.forEach { s ->
                rule("L2", s.startMs >= 0 && s.startMs < s.endMs && s.endMs <= duration,
                    "زمان تکهٔ ${s.id} بیرون از فایل خودش است", "segment ${s.id} timing lies outside its file")
                previous?.let { p ->
                    rule("L2", s.startMs > p.startMs && p.endMs <= s.startMs, "تکه‌های ${p.id} و ${s.id} به ترتیب نیستند یا هم‌پوشانی دارند",
                        "segments ${p.id} and ${s.id} are out of order or overlap")
                }
                previous = s
            }
        }
    }
}
