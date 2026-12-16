package com.hydro.reedance.install

import android.content.Context
import com.hydro.reedance.domain.MediaGroup
import com.hydro.reedance.domain.OffloadRecord
import com.hydro.reedance.domain.OffloadRecords
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Removed media of every installed pack (MEDIA_OFFLOAD_ANDROID_FA.md §4), in `filesDir/media_offload.json` (a temp file
 * renamed over it: atomic). A key with no record is a complete pack. Keys as in [ContentAccessStore]: a song's `songId`,
 * a film's `reeview:<movieId>`. Written only by the installers under their install lock: on removal the record goes
 * first and the files after; on restore the files go back first and the record is cleared after (§4.2), so a crash
 * anywhere leaves a state [reconcile] understands. Nothing about learning progress lives here.
 */
class MediaOffloadStore private constructor(private val file: File) {
    private val mutableChanges = MutableStateFlow(OffloadRecords.parse(if(file.isFile) file.readText() else ""))
    /** Every record; the screens (features, badges, the storage page) follow it. */
    val changes: StateFlow<OffloadRecords> = mutableChanges.asStateFlow()

    @Synchronized fun record(key: String): OffloadRecord? = mutableChanges.value.items[key]
    fun removed(key: String): List<MediaGroup> = record(key)?.removed.orEmpty()

    @Synchronized fun put(key: String, record: OffloadRecord) {
        if(mutableChanges.value.items[key] == record) return
        save(mutableChanges.value.with(key, record))
    }

    @Synchronized fun clear(key: String) {
        if(key !in mutableChanges.value.items) return
        save(mutableChanges.value.without(key))
    }

    private fun save(next: OffloadRecords) {
        val temp = File(file.parentFile, ".${file.name}.${java.util.UUID.randomUUID()}.tmp")
        try {
            java.io.FileOutputStream(temp).use { out -> out.write(next.toJson().toByteArray()); out.fd.sync() }
            check(temp.renameTo(file)) { "Could not save the media state" }
        } finally { temp.delete() }
        mutableChanges.value = next
    }

    companion object {
        @Volatile private var instance: MediaOffloadStore? = null
        fun get(context: Context): MediaOffloadStore = instance ?: synchronized(this) {
            instance ?: MediaOffloadStore(File(context.applicationContext.filesDir, "media_offload.json")).also { instance = it }
        }
    }
}

/** Why a restore did not happen (§7.4): the screens turn these into one short line. */
class MediaRestoreException(val reason: Reason, val neededBytes: Long = 0) : Exception(reason.name) {
    enum class Reason { MISMATCH, NO_SPACE }
}
