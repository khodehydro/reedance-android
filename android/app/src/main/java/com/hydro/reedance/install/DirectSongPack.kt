package com.hydro.reedance.install

import com.google.gson.JsonObject

/**
 * Song packs installed straight from the catalog `packageUrl` (ANDROID_PACK_SPEC.md §5, PACK_FILE_NAMES_FA.md). Two link
 * shapes, the same rule as Studio and the site panel (desktop `src/shared/packNames.ts`):
 *
 * - **Versioned** `v<code>.rdpack` (6+ digits, canonical padding, 1..2^31-1): the code must equal the version inside
 *   the pack.
 * - **Simple** (our host layout, e.g. `songs/en/01/01/01.rdpack`, replaced in place on every release): the name means
 *   nothing; `v` + digit is reserved for versioned names.
 *
 * The only version is `release.contentVersionCode` inside the authenticated pack (no version is written in the app or
 * its catalogs); a lesson without `release` is refused. Pure rules, so they are unit-tested without Android; [PackInstaller.install] does the IO.
 */
internal object DirectSongPack {
    const val MAX_BYTES = 268_435_456L // 256 MiB, as for every song pack.
    private val versioned = Regex("^v([0-9]{6,10})\\.rdpack$")
    private val simple = Regex("^[a-z0-9][a-z0-9_-]{0,63}\\.rdpack$")
    private val versionLike = Regex("^v[0-9].*")

    /** [version] is known only for a versioned file name. */
    data class PackName(val version: Int?)

    /** A pack file name (no path); throws for anything that is neither a versioned nor a simple name. */
    fun fileName(file: String): PackName {
        val match = versioned.matchEntire(file)
        if(match == null) {
            // A name that looks versioned but is malformed is an error, never a simple name.
            require(!versionLike.matches(file) && simple.matches(file)) {
                "نام فایل بسته معتبر نیست (vNNNNNN.rdpack یا 01.rdpack) / Invalid pack file name (vNNNNNN.rdpack or a simple name such as 01.rdpack)"
            }
            return PackName(null)
        }
        val digits = match.groupValues[1]
        val version = digits.toLong()
        require(version in 1..Int.MAX_VALUE.toLong() && digits == version.toString().padStart(6, '0')) {
            "شمارهٔ نسخه در نام فایل معتبر نیست / Invalid version in the pack file name"
        }
        return PackName(version.toInt())
    }

    /** The pack name of an https `packageUrl` (a host, no credentials, query or fragment; last path segment); throws otherwise. */
    fun parse(packageUrl: String): PackName {
        val uri = try { java.net.URI(packageUrl) } catch(_: java.net.URISyntaxException) { null }
        require(uri != null && uri.scheme == "https" && !uri.host.isNullOrEmpty() && uri.rawUserInfo == null &&
            uri.rawQuery == null && uri.rawFragment == null) { "لینک بسته باید https و بدون پارامتر باشه / Package link must be plain https" }
        return fileName(uri.rawPath.orEmpty().substringAfterLast('/'))
    }

    /** The version inside the pack: `release.contentVersionCode`. A lesson without `release` is refused (no fallback). */
    fun version(lesson: JsonObject): Int {
        val release = lesson.get("release")?.takeIf { it.isJsonObject }?.asJsonObject
        val code = release?.get("contentVersionCode")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.let { runCatching { it.asBigDecimal.longValueExact() }.getOrNull() }
        require(code != null) {
            "این بسته شمارهٔ نسخه (release) نداره؛ با استودیوی جدید دوباره خروجی بگیر / This pack has no release block; re-export it with the current Studio"
        }
        require(code in 1..Int.MAX_VALUE.toLong()) { "Invalid release version" }
        return code.toInt()
    }

    /** After the download: a versioned file name (`v000003.rdpack`) must equal the version inside the pack. */
    fun check(packVersion: Int, name: PackName) {
        require(name.version == null || name.version == packVersion) {
            "نسخهٔ داخل بسته ($packVersion) با نام فایل (${name.version}) یکی نیست / The file name says v${name.version} but the pack says v$packVersion"
        }
    }

    /** A distribution entry that can be downloaded: a valid https pack link. Its version is the one inside the pack. */
    fun installable(source: JsonObject): Boolean = runCatching {
        parse(source.get("packageUrl")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty())
    }.isSuccess

    /** The button of a catalog record: no valid link is [Update.NONE]; otherwise [PackVersions.state]. */
    fun decide(source: JsonObject, installedVersion: Int?, hostChanged: Boolean?, mediaRemoved: Boolean = false): Update =
        if(!installable(source)) Update.NONE else PackVersions.state(installedVersion, hostChanged, mediaRemoved)
}
