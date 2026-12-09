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
 * The catalog may also announce `packageVersion`/`packageSha256` (panel catalog, [PackVersions]); then the
 * downloaded bytes and the version inside must match them, which also covers a fixed name.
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
     * The pack's version. `release.contentVersionCode` when the lesson has it; it must equal a versioned file name
     * and the catalog's `packageVersion` when those exist. Without `release` (a pack from before Studio 1.0.31):
     * the versioned file name's code; with a fixed name, version 1 — but only while the catalog announces no
     * version, because every pack the panel reviews by version must carry `release`.
     */
    fun version(lesson: JsonObject, nameVersion: Int?, catalogVersion: Int? = null): Int {
        val release = lesson.get("release")?.takeIf { it.isJsonObject }?.asJsonObject
        val code = release?.get("contentVersionCode")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong
        val version = if(code != null) {
            require(code in 1..Int.MAX_VALUE.toLong()) { "Invalid release version" }
            require(nameVersion == null || code == nameVersion.toLong()) {
                "نسخهٔ داخل بسته با نام فایل یکی نیست / Pack release version does not match the file name"
            }
            code.toInt()
        } else {
            require(nameVersion != null || catalogVersion == null) {
                "این بسته شمارهٔ نسخه (release) ندارد؛ با Studio 1.0.31 یا جدیدتر دوباره خروجی بگیرید / This pack has no release version; re-export with Studio 1.0.31 or later"
            }
            nameVersion ?: 1
        }
        require(catalogVersion == null || version == catalogVersion) {
            "نسخهٔ بسته ($version) با کاتالوگ ($catalogVersion) یکی نیست؛ فایل روی هاست با فایل ثبت‌شده در پنل فرق دارد / Pack version does not match the catalog"
        }
        return version
    }

    /** What the catalog entry announces, cross-checked with a versioned file name. */
    fun announced(source: JsonObject, name: PackName): PackVersions.Announced {
        val announced = PackVersions.announced(source)
        require(name.version == null || announced.version == null || name.version == announced.version) {
            "نسخهٔ نام فایل با کاتالوگ یکی نیست / File name version does not match the catalog"
        }
        require(name.sha256 == null || announced.sha256 == null || name.sha256 == announced.sha256) {
            "هش نام فایل با کاتالوگ یکی نیست / File name hash does not match the catalog"
        }
        return PackVersions.Announced(name.version ?: announced.version, name.sha256 ?: announced.sha256)
    }

    /** See [PackVersions.requireInstallable]. */
    fun check(version: Int, installedVersion: Int?, seenVersion: Int?, sha256: String? = null, installedSha256: String? = null) =
        PackVersions.requireInstallable(version, sha256, PackVersions.Installed(installedVersion, installedSha256), seenVersion)

    /** The internal payload [PackInstaller.decrypt] and activation expect (as for bundled packs). */
    fun payload(song: String, language: String, version: Int?, sha256: String, catalogVersion: Int? = null): JsonObject = JsonObject().apply {
        addProperty("manifestVersion", 1)
        addProperty("songId", song)
        addProperty("targetLanguage", language)
        version?.let { addProperty("contentVersionCode", it) } // Fixed names: set from the lesson after validation.
        catalogVersion?.let { addProperty("catalogVersion", it) } // Internal: checked against release after validation.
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
