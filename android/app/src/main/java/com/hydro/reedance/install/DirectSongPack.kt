package com.hydro.reedance.install

import com.google.gson.JsonObject

/**
 * Song packs without `latest.json` (Reedance Studio 1.0.28+, always since 1.0.31): the release is the `.rdpack`
 * alone, named `v<code, 6+ digits>-<sha256 of the whole file>.rdpack`, installed straight from the catalog
 * `packageUrl`. The bytes are protected by the hash in the name, AES-GCM (`enc-main`), schema + semantic
 * validation, the catalog's songId/language, and a version that only grows (ANDROID_PACK_SPEC.md §5–6).
 * Pure rules, so they are unit-tested without Android; [PackInstaller.install] does the IO.
 */
internal object DirectSongPack {
    const val MAX_BYTES = 268_435_456L // 256 MiB, as for every song pack.
    private val name = Regex("^v([0-9]{6,10})-([a-f0-9]{64})\\.rdpack$")

    data class PackName(val version: Int, val sha256: String)

    /** The pack name of an https `packageUrl` (last path segment); throws for anything else. */
    fun parse(packageUrl: String): PackName {
        val uri = try { java.net.URI(packageUrl) } catch(_: java.net.URISyntaxException) { null }
        require(uri != null && uri.scheme == "https" && !uri.host.isNullOrEmpty() && uri.rawUserInfo == null &&
            uri.rawQuery == null && uri.rawFragment == null) { "لینک بسته باید https باشد / Package link must be https" }
        val file = uri.rawPath.orEmpty().substringAfterLast('/')
        val match = name.matchEntire(file) ?: throw IllegalArgumentException(
            "نام فایل بسته معتبر نیست (vNNNNNN-sha256.rdpack) / Invalid pack file name (expected vNNNNNN-<sha256>.rdpack)")
        val digits = match.groupValues[1]
        val version = digits.toLong()
        require(version in 1..Int.MAX_VALUE.toLong() && digits == version.toString().padStart(6, '0')) {
            "شمارهٔ نسخه در نام فایل معتبر نیست / Invalid version in the pack file name"
        }
        return PackName(version.toInt(), match.groupValues[2])
    }

    /**
     * Anti-rollback before anything is downloaded. Higher than both the installed version and the highest one
     * ever seen → install. The installed version again → "already installed". Lower → refused. The highest seen
     * version may be installed again only with the very same bytes (the song was removed, or its install failed
     * after a signed manifest was seen).
     */
    fun check(pack: PackName, installedVersion: Int?, seenVersion: Int?, seenSha256: String?) {
        if(installedVersion != null) {
            require(pack.version != installedVersion) { "این نسخه از قبل نصب است / This version is already installed" }
            require(pack.version > installedVersion) { "این بسته از نسخهٔ نصب‌شده قدیمی‌تر است / This pack is older than the installed version" }
        }
        if(seenVersion != null) {
            require(pack.version >= seenVersion) { "این بسته از نسخهٔ منتشرشده قدیمی‌تر است / This pack is older than a version already published" }
            require(pack.version > seenVersion || pack.sha256 == seenSha256) {
                "بستهٔ دیگری با همین نسخه منتشر شده است / A different pack was already published with this version"
            }
        }
    }

    /** The internal payload [PackInstaller.decrypt] and activation expect (as for bundled packs). */
    fun payload(song: String, language: String, pack: PackName): JsonObject = JsonObject().apply {
        addProperty("manifestVersion", 1)
        addProperty("songId", song)
        addProperty("targetLanguage", language)
        addProperty("contentVersionCode", pack.version)
        add("package", JsonObject().apply {
            addProperty("sha256", pack.sha256)
            addProperty("encryptionKeyId", "enc-main")
        })
    }

    /** A distribution entry that installs this way: a `packageUrl` and no signed manifest (that one wins). */
    fun isDirect(source: JsonObject): Boolean =
        !source.has("manifestUrl") && source.get("manifestAsset")?.takeIf { it.isJsonPrimitive }?.asString.isNullOrEmpty() &&
            source.get("packageUrl")?.takeIf { it.isJsonPrimitive }?.asString?.let { url -> runCatching { parse(url) }.isSuccess } == true
}
