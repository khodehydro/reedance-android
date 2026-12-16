package com.hydro.reedance.install

import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import java.io.File

/**
 * One film of `assets/reeview_catalog.json` (REEVIEW_ANDROID_FA.md §8.1). [pack] is null when the record does not pin
 * a verifiable download (then no download button is shown). [cardCount] and [durationMs] are for display before the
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
     * §8.2 step 2–3: an https link. A **versioned** file name (`v000002-<sha>.rdpack`) needs `packageVersion` and
     * `packageSha256`, and must repeat them. A **fixed** name (`01.rdpack`, our host layout, replaced in place on every
     * Studio build) works like a song pack: nothing has to be pinned — every build has a new version and, with AES-GCM's
     * random nonce, a new hash, so a pinned hash would go stale. AES-GCM (`enc-main`), the schema, RV1..RV12, every clip
     * hash and the no-rollback rule on the pack's own `contentVersionCode` protect it. A version or hash the catalog
     * does announce is still checked. The old names (`downloadUrl`, `downloadBytes`…) are not accepted.
     *
     * `packageSizeBytes` is optional and may be approximate (the owner's decision, 0.1.10): it only shows the size and
     * sizes the free-space check. The SHA-256 pins the file; the download is capped at 256 MiB. Missing or out of range
     * means unknown (0).
     */
    fun spec(record: JsonObject): ReeViewPackSpec? {
        val movieId = record.s("movieId")
        val language = record.s("language")
        if(!ReeViewValidation.validMovieId(movieId) || language != movieId.substringBefore('-')) return null
        val url = record.get("packageUrl")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()
        if(url.isBlank()) return null
        val name = try { DirectSongPack.parse(url) } catch(_: IllegalArgumentException) { return null }
        val announced = PackVersions.announced(record)
        // A value that is there but malformed is an error, never "not pinned".
        if(record.has("packageVersion") && !record.get("packageVersion").isJsonNull && announced.version == null) return null
        if(record.has("packageSha256") && !record.get("packageSha256").isJsonNull && announced.sha256 == null) return null
        if(name.version != null && (announced.version == null || announced.sha256 == null)) return null
        val version = announced.version
        val sha = announced.sha256
        val bytes = record.get("packageSizeBytes")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.let { runCatching { it.asBigDecimal.toLong() }.getOrNull() }?.takeIf { it in 1..MAX_BYTES } ?: 0L
        if(name.version != null && (name.version != version || name.sha256 != sha)) return null
        return ReeViewPackSpec(movieId, language, url, bytes, sha, version, com.hydro.reedance.domain.catalogAccessOf(record))
    }
}

/** The download button of a catalog record (§8.2 table): `download`, `update` or none. */
internal enum class ReeViewButton { DOWNLOAD, UPDATE, NONE }

internal fun reeViewButton(update: Update?): ReeViewButton = when(update) {
    Update.NOT_INSTALLED -> ReeViewButton.DOWNLOAD
    Update.AVAILABLE -> ReeViewButton.UPDATE
    else -> ReeViewButton.NONE
}

/**
 * One installed film (REEVIEW_ANDROID_FA.md §7). [clips]: card id -> clip file, in card order. [sha256] is the installed
 * pack's hash (the version is `reeview.json` `contentVersionCode`).
 */
internal data class InstalledReeView(val film: JsonObject, val dir: File, val clips: Map<String, File>, val sha256: String? = null) {
    val version: Int get() = film.get("contentVersionCode")?.asInt ?: 0
    val movieId: String get() = film.s("movieId")
}

/** Update state of [spec] (the catalog's pack) against what is installed (§8.2). */
internal fun reeViewUpdate(spec: ReeViewPackSpec, installed: InstalledReeView?): Update =
    PackVersions.state(PackVersions.Announced(spec.version, spec.sha256),
        PackVersions.Installed(installed?.version?.takeIf { it > 0 }, installed?.sha256))
