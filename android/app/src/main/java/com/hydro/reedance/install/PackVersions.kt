package com.hydro.reedance.install

import com.google.gson.JsonObject

/**
 * Package versions shared by songs and ReeView.
 *
 * The only version is the one inside the authenticated pack (song `lesson.json` `release.contentVersionCode`, ReeView
 * `reeview.json` `contentVersionCode`), 1..2^31-1. Nothing in the app or its bundled catalogs pins a version: a pack
 * uploaded under the same link with a higher version installs as it is, and whether the host has a new pack is told by
 * its headers ([RemoteStamps]). Packs only grow: never the installed version again as an update, never a lower one.
 */
internal object PackVersions {
    /** A well-formed version at [key] (an integer 1..Int.MAX_VALUE), else null. */
    fun version(entry: JsonObject?, key: String): Int? =
        entry?.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.let { runCatching { it.asBigDecimal.intValueExact() }.getOrNull() }?.takeIf { it >= 1 }

    /**
     * The button of a content screen: nothing installed → download; the host serves another file than the installed one
     * ([hostChanged] true) → update, which also brings removed media back; removed media → restore it; otherwise up to
     * date. [hostChanged] null (not checked yet, offline) counts as unchanged.
     */
    fun state(installedVersion: Int?, hostChanged: Boolean?, mediaRemoved: Boolean = false): Update = when {
        installedVersion == null -> Update.NOT_INSTALLED
        hostChanged == true -> Update.AVAILABLE
        // MEDIA_OFFLOAD_ANDROID_FA.md §7.1: the same pack again puts back only the removed media.
        mediaRemoved -> Update.RESTORE_MEDIA
        else -> Update.UP_TO_DATE
    }

    /**
     * Installing [version] over what is on the device: anything lower than installed, and anything lower than the
     * highest version ever installed for this id (kept after removal), is refused. The installed version itself is not
     * reinstalled (the installers treat it as «already up to date» before calling this).
     */
    fun requireInstallable(version: Int, installed: Int?, highestSeen: Int?) {
        if(installed != null) {
            require(version != installed) {
                "این نسخه از قبل نصبه؛ برای به‌روزرسانی، شمارهٔ نسخه رو در استودیو بالا ببر / This version is already installed; raise the version in Studio to update"
            }
            require(version > installed) {
                "بستهٔ روی سرور ($version) از نسخهٔ نصب‌شده ($installed) قدیمی‌تره / The pack on the server ($version) is older than the installed version ($installed)"
            }
        }
        if(highestSeen != null) {
            require(version >= highestSeen) { "این بسته از نسخهٔ نصب‌شدهٔ قبلی قدیمی‌تره / This pack is older than a version installed before" }
        }
    }
}

/** What a content screen offers: [NONE] is no button (no valid link). */
internal enum class Update { NOT_INSTALLED, NONE, UP_TO_DATE, AVAILABLE, RESTORE_MEDIA }
