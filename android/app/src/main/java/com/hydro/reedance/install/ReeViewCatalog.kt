package com.hydro.reedance.install

import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import java.io.File

/**
 * One film of `assets/reeview_catalog.json` (REEVIEW_ANDROID_FA.md §8.1). [pack] is null when the record has no valid
 * link or `packageVersion` (then no download button is shown). [cardCount] and [durationMs] are for display before the
 * download only; after it the real numbers come from `reeview.json`.
 */
internal data class ReeViewFilm(val movieId: String, val language: String, val titleFa: String, val titleEn: String,
    val level: String, val kind: String, val year: Int?, val summaryFa: String, val summaryEn: String, val coverUrl: String,
    val premium: Boolean, val cardCount: Int, val durationMs: Long, val pack: ReeViewPackSpec?)

internal object ReeViewCatalog {
    const val MAX_BYTES = 268435456L

    /** The films of [language] (§8.2 step 1: a record whose movie id or language does not fit is skipped). */
    fun films(catalog: JsonObject, language: String): List<ReeViewFilm> =
        catalog.a("films").mapNotNull { film(it) }.filter { it.language == language }

    fun film(record: JsonObject): ReeViewFilm? {
        val movieId = record.s("movieId")
        val language = record.s("language")
        if(!ReeViewValidation.validMovieId(movieId) || language != movieId.substringBefore('-')) return null
        val titleFa = record.s("titleFa")
        return ReeViewFilm(movieId, language, titleFa, record.s("titleEn").ifBlank { titleFa }, record.s("level"),
            record.s("kind"), record.get("year")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt,
            record.s("summaryFa"), record.s("summaryEn"), record.s("coverUrl"),
            // An unknown access value counts as paid.
            record.s("access") != "free", record.n("cardCount").toInt(), record.n("durationMs"), spec(record))
    }

    /**
     * §8.2 step 2–3 (desktop `decideUpdate`): an https link (a host, no credentials, query or fragment) whose last segment
     * is a versioned (`v000003.rdpack`) or simple (`01.rdpack`) pack name, and a required `packageVersion` (an integer
     * 1..2^31-1) that a versioned name must repeat. Without a well-formed version nothing is downloaded (null). The old
     * names (`downloadUrl`, `downloadBytes`…) are not accepted.
     *
     * `packageSizeBytes` is optional and may be approximate: it only shows the size and sizes the free-space check; the
     * download is capped at 256 MiB. Missing or out of range means unknown (0).
     */
    fun spec(record: JsonObject): ReeViewPackSpec? {
        val movieId = record.s("movieId")
        val language = record.s("language")
        if(!ReeViewValidation.validMovieId(movieId) || language != movieId.substringBefore('-')) return null
        val url = record.get("packageUrl")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()
        if(url.isBlank()) return null
        val name = try { DirectSongPack.parse(url) } catch(_: IllegalArgumentException) { return null }
        val version = PackVersions.version(record) ?: return null
        if(name.version != null && name.version != version) return null
        val bytes = record.get("packageSizeBytes")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.let { runCatching { it.asBigDecimal.toLong() }.getOrNull() }?.takeIf { it in 1..MAX_BYTES } ?: 0L
        return ReeViewPackSpec(movieId, language, url, bytes, version, com.hydro.reedance.domain.catalogAccessOf(record))
    }
}

/** The download button of a catalog record (§8.2 table): `download`, `update` or none. */
internal enum class ReeViewButton { DOWNLOAD, UPDATE, NONE }

internal fun reeViewButton(update: Update?): ReeViewButton = when(update) {
    Update.NOT_INSTALLED -> ReeViewButton.DOWNLOAD
    Update.AVAILABLE -> ReeViewButton.UPDATE
    else -> ReeViewButton.NONE
}

/** One installed film (REEVIEW_ANDROID_FA.md §7). [clips]: card id -> clip file, in card order; the version is `reeview.json` `contentVersionCode`. */
internal data class InstalledReeView(val film: JsonObject, val dir: File, val clips: Map<String, File>) {
    val version: Int get() = film.get("contentVersionCode")?.asInt ?: 0
    val movieId: String get() = film.s("movieId")
}

/** Update state of [spec] (the catalog's pack) against what is installed (§8.2); [mediaRemoved]: its clips were removed. */
internal fun reeViewUpdate(spec: ReeViewPackSpec, installed: InstalledReeView?, mediaRemoved: Boolean = false): Update =
    PackVersions.state(spec.version, installed?.version?.takeIf { it > 0 }, mediaRemoved)
