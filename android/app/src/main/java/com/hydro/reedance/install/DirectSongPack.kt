package com.hydro.reedance.install

import com.google.gson.JsonObject

/**
 * Song packs without `latest.json` (Reedance Studio 1.0.28+, always since 1.0.31): the release is the `.rdpack`
 * alone, installed straight from the catalog `packageUrl` (ANDROID_PACK_SPEC.md §5–6). Two link shapes:
 *
 * - **Versioned** (the Studio's own name): `v<code, 6+ digits>-<sha256 of the whole file>.rdpack`. Version and
 *   hash are checked before/after the download.
 * - **Fixed** (our host layout, e.g. `songs/en/01/01/01.rdpack`, replaced in place on every release): nothing is
 *   known before the download, so the version comes from `release.contentVersionCode` inside the authenticated
 *   pack (a pack from before Studio 1.0.28 without `release` counts as version 1).
 *
 * Either way the bytes are protected by AES-GCM (`enc-main`), schema + semantic validation, the catalog's
 * songId/language, and a version that never goes below one already installed or seen.
 * Pure rules, so they are unit-tested without Android; [PackInstaller.install] does the IO.
 */
internal object DirectSongPack {
    const val MAX_BYTES = 268_435_456L // 256 MiB, as for every song pack.
    private val versioned = Regex("^v([0-9]{6,10})-([a-f0-9]{64})\\.rdpack$")
    private val fixed = Regex("^[a-z0-9][a-z0-9_-]{0,63}\\.rdpack$")
    private val versionLike = Regex("^v[0-9].*")

    /** [version] and [sha256] are known only for a versioned file name. */
    data class PackName(val version: Int?, val sha256: String?)

    /** The pack name of an https `packageUrl` (last path segment); throws for anything else. */
    fun parse(packageUrl: String): PackName {
        val uri = try { java.net.URI(packageUrl) } catch(_: java.net.URISyntaxException) { null }
        require(uri != null && uri.scheme == "https" && !uri.host.isNullOrEmpty() && uri.rawUserInfo == null &&
            uri.rawQuery == null && uri.rawFragment == null) { "لینک بسته باید https باشد / Package link must be https" }
        val file = uri.rawPath.orEmpty().substringAfterLast('/')
        val match = versioned.matchEntire(file)
        if(match == null) {
            // A name that looks versioned but is malformed is an error, never a fixed name.
            require(!versionLike.matches(file) && fixed.matches(file)) {
                "نام فایل بسته معتبر نیست (vNNNNNN-sha256.rdpack یا NN.rdpack) / Invalid pack file name (vNNNNNN-<sha256>.rdpack or NN.rdpack)"
            }
            return PackName(null, null)
        }
        val digits = match.groupValues[1]
        val version = digits.toLong()
        require(version in 1..Int.MAX_VALUE.toLong() && digits == version.toString().padStart(6, '0')) {
            "شمارهٔ نسخه در نام فایل معتبر نیست / Invalid version in the pack file name"
        }
        return PackName(version.toInt(), match.groupValues[2])
    }

    /**
     * The pack's version: `release.contentVersionCode` when the lesson has it (it must then equal a versioned file
     * name), else the file-name code, else 1 (a pre-1.0.28 pack).
     */
    fun version(lesson: JsonObject, nameVersion: Int?): Int {
        val release = lesson.get("release")?.takeIf { it.isJsonObject }?.asJsonObject
        val code = release?.get("contentVersionCode")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong
        if(code != null) {
            require(code in 1..Int.MAX_VALUE.toLong()) { "Invalid release version" }
            require(nameVersion == null || code == nameVersion.toLong()) {
                "نسخهٔ داخل بسته با نام فایل یکی نیست / Pack release version does not match the file name"
            }
            return code.toInt()
        }
        return nameVersion ?: 1
    }

    /**
     * Anti-rollback: higher than the installed version → install; the installed version again → "already
     * installed"; lower than the installed version or than the highest version ever seen → refused.
     * Checked before the download when the name carries the version, and always again (under the install lock)
     * with the version inside the pack.
     */
    fun check(version: Int, installedVersion: Int?, seenVersion: Int?) {
        if(installedVersion != null) {
            require(version != installedVersion) {
                "این نسخه از قبل نصب است؛ برای به‌روزرسانی، شمارهٔ نسخه را در استودیو بالا ببرید / This version is already installed; raise the version in Studio to update"
            }
            require(version > installedVersion) { "این بسته از نسخهٔ نصب‌شده قدیمی‌تر است / This pack is older than the installed version" }
        }
        if(seenVersion != null) {
            require(version >= seenVersion) { "این بسته از نسخهٔ منتشرشده قدیمی‌تر است / This pack is older than a version already published" }
        }
    }

    /** The internal payload [PackInstaller.decrypt] and activation expect (as for bundled packs). */
    fun payload(song: String, language: String, version: Int?, sha256: String): JsonObject = JsonObject().apply {
        addProperty("manifestVersion", 1)
        addProperty("songId", song)
        addProperty("targetLanguage", language)
        version?.let { addProperty("contentVersionCode", it) } // Fixed names: set from the lesson after validation.
        add("package", JsonObject().apply {
            addProperty("sha256", sha256)
            addProperty("encryptionKeyId", "enc-main")
        })
    }

    /** A distribution entry that installs this way: a `packageUrl` and no signed manifest (that one wins). */
    fun isDirect(source: JsonObject): Boolean =
        !source.has("manifestUrl") && source.get("manifestAsset")?.takeIf { it.isJsonPrimitive }?.asString.isNullOrEmpty() &&
            source.get("packageUrl")?.takeIf { it.isJsonPrimitive }?.asString?.let { url -> runCatching { parse(url) }.isSuccess } == true
}
