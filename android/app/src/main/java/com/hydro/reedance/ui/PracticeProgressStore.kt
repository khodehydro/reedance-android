package com.hydro.reedance.ui

import android.content.Context
import com.hydro.reedance.domain.PracticeProgress
import com.hydro.reedance.domain.practiceProgressFrom
import com.hydro.reedance.domain.toJson

/** Device-local resume point for each song's practice; writes are asynchronous (`apply`). */
internal class PracticeProgressStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("practice_progress", Context.MODE_PRIVATE)

    /** Blocks until the preferences file is loaded, so call it off the main thread. */
    fun load(key: String): PracticeProgress? = practiceProgressFrom(prefs.getString(key, null))

    fun save(key: String, progress: PracticeProgress?) {
        if(progress == null) prefs.edit().remove(key).apply()
        else prefs.edit().putString(key, progress.toJson()).apply()
    }

    companion object {
        fun songKey(songId: String, targetLanguage: String) = "song:$targetLanguage:$songId"
    }
}
