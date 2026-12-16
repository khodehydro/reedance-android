package com.hydro.reedance.install

import com.google.gson.JsonObject

/**
 * Package versions shared by songs and ReeView (reedance-site-doc `docs/package-version-handoff.md`).
 *
 * The authoritative number is **inside** the pack (`lesson.json.release.contentVersionCode`), 1..2^31-1, and grows with every changed export of one content id. The
 * catalog may announce the reviewed pack's `packageVersion` (+ `packageSha256`); data that is missing or malformed
 * is never guessed, so it never turns into an update.
 */
internal object PackVersions {
    /** What the catalog says about the published pack; null fields are unknown. */
    data class Announced(val version: Int?, val sha256: String?)

    /** What is installed on this device; null [version] means nothing is installed. */
    data class Installed(val version: Int?, val sha256: String?)

    /** Only well-formed values count: an integer 1..Int.MAX_VALUE and a lowercase 64-hex sha256. */
    fun announced(entry: JsonObject?, versionKey: String = "packageVersion", shaKey: String = "packageSha256"): Announced {
        val version = entry?.get(versionKey)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.let { runCatching { it.asBigDecimal.longValueExact() }.getOrNull() }?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()
        val sha = entry?.get(shaKey)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            ?.takeIf { it.matches(SHA256) }
        return Announced(version, sha)
    }

    /**
     * The button a content screen shows. [Update.UNKNOWN] (no announced version, e.g. offline or an unreviewed
     * catalog entry) never offers an update; a lower announced version is never a rollback.
     */
    fun state(announced: Announced, installed: Installed, mediaRemoved: Boolean = false): Update = when {
        installed.version == null -> Update.NOT_INSTALLED
        announced.version == null -> Update.UNKNOWN
        announced.version > installed.version -> Update.AVAILABLE
        announced.version < installed.version -> Update.UP_TO_DATE
        announced.sha256 != null && installed.sha256 != null && announced.sha256 != installed.sha256 -> Update.CONFLICT
        // MEDIA_OFFLOAD_ANDROID_FA.md §7.1: the same pack again puts back only the removed media.
        mediaRemoved -> Update.RESTORE_MEDIA
        else -> Update.UP_TO_DATE
    }

    /**
     * Installing [version] (with [sha256] when known) over what is on the device. Refuses the installed version
     * again ("already installed", or a mismatch when the bytes differ), anything lower than installed, and
     * anything lower than the highest version ever seen for this id.
     */
    fun requireInstallable(version: Int, sha256: String?, installed: Installed, highestSeen: Int?) {
        val current = installed.version
        if(current != null) {
            if(version == current) {
                require(sha256 == null || installed.sha256 == null || sha256 == installed.sha256) {
                    "ناسازگاری: همین نسخه با فایل دیگه‌ای منتشر شده؛ نسخه رو در استودیو بالا ببر / Mismatch: this version was published with different bytes; raise the version in Studio"
                }
                throw IllegalArgumentException("این نسخه از قبل نصبه؛ برای به‌روزرسانی، شمارهٔ نسخه رو در استودیو بالا ببر / This version is already installed; raise the version in Studio to update")
            }
            require(version > current) { "این بسته از نسخهٔ نصب‌شده قدیمی‌تره / This pack is older than the installed version" }
        }
        if(highestSeen != null) {
            require(version >= highestSeen) { "این بسته از نسخهٔ منتشرشده قدیمی‌تره / This pack is older than a version already published" }
        }
    }

    /**
     * The sha256 of an installed song pack: kept in the provenance of unsigned installs (`DIRECT:<sha>`,
     * `BUNDLED:<sha>`) and, for every install, in the immutable generation folder `<version>-<sha>-<stage>`.
     */
    fun installedSha256(activePath: String, provenance: String): String? {
        provenance.substringAfter(':', "").takeIf { ':' in provenance && it.matches(SHA256) }?.let { return it }
        return GENERATION.matchEntire(java.io.File(activePath).name)?.groupValues?.get(1)
    }

    val SHA256 = Regex("[a-f0-9]{64}")
    private val GENERATION = Regex("[0-9]+-([a-f0-9]{64})-.+")
}

internal enum class Update { NOT_INSTALLED, UNKNOWN, UP_TO_DATE, AVAILABLE, CONFLICT, RESTORE_MEDIA }
