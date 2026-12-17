package com.hydro.reedance.install

import com.google.gson.JsonObject

/**
 * Package versions shared by songs, ReeTalk and ReeView (Studio 1.0.72, `docs/interop/PACK_FILE_NAMES_FA.md`; desktop
 * `src/main/packCheck.ts`).
 *
 * Packs are deterministic: the same content and version always give the same bytes, so **the version alone identifies a
 * pack** — there is no hash in file names, in the catalog or on the device. The number that counts is inside the pack
 * (song `lesson.json` `release.contentVersionCode`, ReeTalk `dialogue.json` / ReeView `reeview.json`
 * `contentVersionCode`), 1..2^31-1. The server catalog announces it as `packageVersion` (required); a record without a
 * well-formed one is never guessed, so it is never a download or an update.
 */
internal object PackVersions {
    /** Shown when the host still serves an older pack than the catalog announces (CDN cache, upload not finished). */
    const val STALE_HOST_FA = "نسخهٔ تازه هنوز روی سرور آماده نیست"

    /** A well-formed version at [key] (an integer 1..Int.MAX_VALUE), else null. */
    fun version(entry: JsonObject?, key: String = "packageVersion"): Int? =
        entry?.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.let { runCatching { it.asBigDecimal.intValueExact() }.getOrNull() }?.takeIf { it >= 1 }

    /**
     * The button of a content screen (desktop `decideUpdate`): nothing installed → download; a higher catalog version →
     * update; the same → up to date (restore the media when the learner removed it); a lower one or no catalog version →
     * nothing (no rollback, never a guess).
     */
    fun state(catalogVersion: Int?, installedVersion: Int?, mediaRemoved: Boolean = false): Update = when {
        catalogVersion == null -> Update.NONE
        installedVersion == null -> Update.NOT_INSTALLED
        catalogVersion > installedVersion -> Update.AVAILABLE
        catalogVersion < installedVersion -> Update.NONE
        // MEDIA_OFFLOAD_ANDROID_FA.md §7.1: the same version again puts back only the removed media.
        mediaRemoved -> Update.RESTORE_MEDIA
        else -> Update.UP_TO_DATE
    }

    /**
     * Installing [version] over what is on the device: refuses the installed version again, anything lower than installed,
     * and anything lower than the highest version ever installed for this id (kept after removal).
     */
    fun requireInstallable(version: Int, installed: Int?, highestSeen: Int?) {
        if(installed != null) {
            require(version != installed) {
                "این نسخه از قبل نصبه؛ برای به‌روزرسانی، شمارهٔ نسخه رو در استودیو بالا ببر / This version is already installed; raise the version in Studio to update"
            }
            require(version > installed) { "این بسته از نسخهٔ نصب‌شده قدیمی‌تره / This pack is older than the installed version" }
        }
        if(highestSeen != null) {
            require(version >= highestSeen) { "این بسته از نسخهٔ نصب‌شدهٔ قبلی قدیمی‌تره / This pack is older than a version installed before" }
        }
    }

    /**
     * After the download: the version inside the pack against the catalog's `packageVersion`. Equal installs; lower means the
     * host still serves the previous file ([StaleHostException], the installed pack is kept); higher is refused.
     */
    fun requireCatalogVersion(packVersion: Int, catalogVersion: Int) {
        if(packVersion < catalogVersion) throw StaleHostException(packVersion, catalogVersion)
        require(packVersion == catalogVersion) {
            "نسخهٔ بسته ($packVersion) از نسخهٔ کاتالوگ ($catalogVersion) بالاتره؛ نصب نشد / The pack version ($packVersion) is higher than the catalog's ($catalogVersion)"
        }
    }
}

/** The host still serves v[packVersion] while the catalog already announces v[catalogVersion]: keep the install, retry later. */
internal class StaleHostException(val packVersion: Int, val catalogVersion: Int) : IllegalStateException(
    "${PackVersions.STALE_HOST_FA} / The new version is not on the server yet (the host still serves v$packVersion, the catalog expects v$catalogVersion)")

/** What a content screen offers (desktop `decideUpdate`): [NONE] is no button (no or a lower catalog version). */
internal enum class Update { NOT_INSTALLED, NONE, UP_TO_DATE, AVAILABLE, RESTORE_MEDIA }
