package com.hydro.reedance.install

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.data.*
import java.io.File

/**
 * Direct-link profile for a ReeView film pack (REEVIEW_ANDROID_FA.md §7): the trusted catalog's movie id, language,
 * size, hash and version, checked against the pack's own `reeview.json`.
 */
/**
 * What the catalog says about a film's pack. [sha256] and [version] are null for a fixed file name (`01.rdpack`, replaced
 * in place on every release, like song packs): the version is then the pack's own `contentVersionCode`, read from the
 * authenticated pack after the download. [bytes] is approximate, 0 when unknown.
 */
/** [catalogAccess]: the catalog record's raw `access`; the pack's `access.tier` must match it (PREMIUM_ACCESS §4.2). */
internal data class ReeViewPackSpec(val movieId: String, val language: String, val url: String, val bytes: Long,
    val sha256: String?, val version: Int?, val catalogAccess: String? = null)

/**
 * Schema and published-pack rules of `reeview.json` (REEVIEW_ANDROID_FA.md §5). Exactly the rules Studio applies when it
 * builds a pack (D4), nothing more, so a pack Studio publishes always installs. Card/line counts and quality warnings
 * are Studio's business; the schema keeps the hard limits (1..35 cards, 1..16 lines).
 */
internal object ReeViewValidation {
    val LANGUAGES = setOf("en", "es", "ko", "tr", "de", "fr", "ru")
    val MOVIE_ID = Regex("(?:en|es|ko|tr|de|fr|ru)-[a-z0-9]+(?:-[a-z0-9]+)*")
    const val MAX_JSON = 4 * 1024 * 1024

    fun validMovieId(id: String) = id.length in 4..80 && MOVIE_ID.matches(id)

    /** `assets/reeview.schema.json` (a copy of Studio's contracts/reeview.android.schema.json), run by [LessonValidation]. */
    fun validator(schema: String) = LessonValidation(JsonParser.parseString(schema).asJsonObject)

    fun schema(validator: LessonValidation, film: JsonObject) {
        try { validator.validate(film) } catch(e: IllegalArgumentException) {
            throw IllegalArgumentException("ساختار reeview.json معتبر نیست / reeview.json does not match the schema", e)
        }
    }

    /** RV1..RV11 (§5.3); RV12 needs the folder and is checked by [mediaFiles]. First failure wins. */
    fun semantics(film: JsonObject, spec: ReeViewPackSpec) {
        val lang = film.s("targetLanguage")
        // RV1 only when the catalog pins a version; a fixed-name pack brings its own (it must still be 1 or more).
        val version = film.n("contentVersionCode")
        require(version in 1..Int.MAX_VALUE.toLong() && (spec.version == null || version == spec.version.toLong())) { RV1 }
        require(film.s("movieId") == spec.movieId && lang == spec.language && film.s("movieId").startsWith("$lang-")) { RV2 }
        val speakers = film.a("speakers").map { it.s("id") }
        require(speakers.toSet().size == speakers.size) { RV3 }
        var lastSource = Long.MIN_VALUE
        val clipPaths = HashSet<String>()
        film.a("cards").forEachIndexed { index, card ->
            val id = card.s("id")
            val clip = card.obj("clip")
            require(id == "c-${index + 1}" && clip.s("path") == "clip-$id.mp4") { RV4 }
            require(clipPaths.add(clip.s("path"))) { RV12 }
            val source = clip.n("sourceStartMs")
            require(source >= lastSource) { RV11 }
            lastSource = source
            val duration = clip.n("durationMs")
            var lastStart = Long.MIN_VALUE
            val lines = card.a("lines")
            lines.forEachIndexed { j, line ->
                require(line.s("speakerId") in speakers) { RV3 }
                val start = line.n("startMs", -1); val end = line.n("endMs", -1)
                require(line.s("id") == "$id-l-${j + 1}" && start >= lastStart) { RV5 }
                lastStart = start
                require(start in 0 until end && end <= duration + 50) { RV6 }
                line.a("tokens").forEach { token -> token.lexeme()?.let { require(it.startsWith("$lang:")) { RV8 } } }
            }
            val lineIds = lines.map { it.s("id") }.toSet()
            fun linked(item: JsonObject, vararg keys: String) = keys.forEach { key ->
                val value = item.get(key) ?: return@forEach
                val ids = if(value.isJsonArray) value.asJsonArray.map { it.asString } else listOf(value.asString)
                require(ids.all { it in lineIds }) { RV7 }
            }
            card.a("grammar").forEach { linked(it, "lineIds") }
            card.a("idioms").forEach { linked(it, "lineId") }
            card.a("notes").forEach { linked(it, "lineIds") }
            card.a("questions").forEach { linked(it, "lineId") }
            card.a("vocabulary").forEach { word -> require(word.s("lexemeId").startsWith("$lang:")) { RV8 } }
            val itemIds = listOf("grammar", "idioms", "notes", "questions").flatMap { section -> card.a(section).map { it.s("id") } }
            require(itemIds.toSet().size == itemIds.size) { RV9 }
            card.a("questions").filter { it.s("type") == "choice" }.forEach { question ->
                require(question.s("correctId") in question.a("options").map { it.s("id") }) { RV10 }
            }
            // A film's speaking question (PRACTICE_GAMES_FA.md §2): something to say, no repeated alternatives.
            card.a("questions").filter { it.s("type") == "speak" }.forEach { question ->
                val texts = (listOf(question.s("text")) + question.strings("accepted")).map { com.hydro.reedance.domain.speechWords(it, film.s("locale")).joinToString(" ") }
                require(texts.none { it.isBlank() } && texts.toSet().size == texts.size) { RV10 }
            }
        }
    }

    private fun JsonObject.lexeme(): String? = get("lexemeId")?.takeUnless { it.isJsonNull }?.asString

    /**
     * The files a ReeView folder must hold, exactly (§6.1): reeview.json and one `clip-c-N.mp4` per card. An extra
     * clip (no card declares it) or a missing one is rejected (RV12). Returns card id -> clip file, in card order.
     */
    fun mediaFiles(dir: File, film: JsonObject, clipsRemoved: Boolean = false): Map<String, File> {
        val clips = LinkedHashMap<String, File>()
        for(card in film.a("cards")) {
            val name = card.obj("clip").s("path")
            require(name == "clip-${card.s("id")}.mp4") { RV4 }
            clips[card.s("id")] = File(dir, name)
        }
        require(clips.values.map { it.name }.toSet().size == clips.size) { RV12 }
        val expected = setOf("reeview.json") + clips.values.map { it.name }
        // MEDIA_OFFLOAD_ANDROID_FA.md §5: the learner removed the clips, so a missing clip is expected (never an extra file).
        if(clipsRemoved) {
            require(dir.list()?.toSet().orEmpty().let { "reeview.json" in it && expected.containsAll(it) }) { RV12 }
            return clips.filterValues { it.isFile && it.length() >= 1024 }
        }
        require(dir.list()?.toSet() == expected) { RV12 }
        clips.values.forEach { require(it.parentFile == dir && it.isFile && it.length() >= 1024) { RV12 } }
        return clips
    }

    /**
     * The cheap per-clip checks that need no Android media stack (§6.2 steps 1–3): mime, `ftyp` magic and sha256.
     * The installer then reads the tracks, size and duration with MediaMetadataRetriever.
     */
    fun checkClipFile(cardId: String, clip: JsonObject, file: File, sha256: String) {
        PackMedia.checkTypeAndMagic("clip", file, clip.s("mimeType"))
        require(sha256 == clip.s("sha256")) { damaged(cardId) }
    }

    /** §6.2 step 4: the decoder's view of a clip must match its record (tolerance 1 s on the duration, like song audio). */
    fun checkClipMetadata(cardId: String, clip: JsonObject, hasVideo: String?, hasAudio: String?, width: String?, height: String?, duration: String?) {
        val ms = duration?.toLongOrNull()
        require(hasVideo == "yes" && hasAudio == "yes" && width?.toLongOrNull() == clip.n("width") && height?.toLongOrNull() == clip.n("height")
            && ms != null && ms > 0 && kotlin.math.abs(ms - clip.n("durationMs")) <= 1000) { damaged(cardId) }
    }

    fun damaged(cardId: String) = "کلیپ کارت $cardId سالم نیست / Clip of $cardId is damaged"

    const val RV1 = "نسخهٔ داخل بسته با نام فایل یا کاتالوگ یکی نیست / Pack version does not match the file name or catalog"
    const val RV2 = "این بسته مال یه فیلم دیگه‌ست / This pack belongs to another film"
    const val RV3 = "گوینده‌ها در بسته ناسازگارند / Unknown or duplicate speaker"
    const val RV4 = "شمارهٔ کارت یا نام کلیپ درست نیست / Card id or clip name is wrong"
    const val RV5 = "شمارهٔ جمله یا ترتیب جمله‌ها درست نیست / Line id or line order is wrong"
    const val RV6 = "زمان یه جمله بیرون از کلیپه / A line is outside its clip"
    const val RV7 = "پیوند به جملهٔ ناموجود / Link to an unknown line"
    const val RV8 = "شناسهٔ واژه با زبان فیلم نمی‌خونه / Word id does not match the film language"
    const val RV9 = "شناسهٔ تکراری در کارت / Duplicate id in a card"
    const val RV10 = "جواب درست سؤال در گزینه‌ها نیست / The correct answer is not an option"
    const val RV11 = "ترتیب کارت‌ها درست نیست / Cards are out of film order"
    const val RV12 = "فایل‌های کلیپ با کارت‌ها نمی‌خوانند / Clip files do not match the cards"
}
