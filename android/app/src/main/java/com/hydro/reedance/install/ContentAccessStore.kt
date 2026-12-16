package com.hydro.reedance.install

import android.content.Context
import com.google.gson.JsonObject
import com.hydro.reedance.domain.AccessTier
import com.hydro.reedance.domain.ContentAccessRecord
import com.hydro.reedance.domain.ContentAccessRecords
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * The tier of every installed pack (PREMIUM_ACCESS_ANDROID_FA.md §4.3), in `filesDir/content_access.json` (a temp file
 * renamed over it: atomic). Written by the installers under their install lock, right after activation; after the install
 * this, never the catalog, decides whether a pack is Premium. Keys: a song's `songId`, a film's `reeview:<movieId>`.
 * Removing a pack removes its record; its Leitner rows and bookmarks stay.
 */
class ContentAccessStore private constructor(private val file: File) {
    private var records = ContentAccessRecords.parse(if(file.isFile) file.readText() else "")
    private val mutableChanges = MutableStateFlow(0L)
    /** Bumps on every change: every list that shows locks combines it with the subscription. */
    val changes: StateFlow<Long> = mutableChanges.asStateFlow()

    /** [installed]: whether the content is on the phone (installed with no record yet counts as Premium, §4.3). */
    @Synchronized fun tierOf(contentKey: String, installed: Boolean = true): AccessTier = records.tierOf(contentKey, installed)
    @Synchronized fun recorded(contentKey: String): ContentAccessRecord? = records.items[contentKey]

    @Synchronized fun put(contentKey: String, tier: AccessTier, version: Long, sha256: String) {
        val record = ContentAccessRecord(tier, version, sha256)
        if(records.items[contentKey] == record) return
        save(records.with(contentKey, record))
    }

    @Synchronized fun remove(contentKey: String) {
        if(contentKey !in records.items) return
        save(records.without(contentKey))
    }

    /** §4.1, once at start-up: a record for every installed pack that has none, from the pack's own `access`. */
    @Synchronized fun repair(installed: List<Triple<String, JsonObject, Pair<Long, String>>>) {
        val repaired = records.repaired(installed)
        if(repaired.items != records.items) save(repaired)
    }

    private fun save(next: ContentAccessRecords) {
        val temp = File(file.parentFile, ".${file.name}.${java.util.UUID.randomUUID()}.tmp")
        try {
            java.io.FileOutputStream(temp).use { out -> out.write(next.toJson().toByteArray()); out.fd.sync() }
            check(temp.renameTo(file)) { "Could not save content access" }
        } finally { temp.delete() }
        records = next
        mutableChanges.value = mutableChanges.value + 1
    }

    companion object {
        @Volatile private var instance: ContentAccessStore? = null
        fun get(context: Context): ContentAccessStore = instance ?: synchronized(this) {
            instance ?: ContentAccessStore(File(context.applicationContext.filesDir, "content_access.json")).also { instance = it }
        }
    }
}
