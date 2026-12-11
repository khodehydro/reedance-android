package com.hydro.reedance.data

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.domain.CheckResult
import com.hydro.reedance.domain.ClassProgress

/**
 * Song class progress (SONG_CLASS_FA.md §5.7), stored locally per `songId`: content version, mode, current step and
 * chapter, finished steps, each question's result, the time the class was last played and the time spent in it.
 */
internal class ClassProgressStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("song_class_progress", Context.MODE_PRIVATE)

    fun load(songId: String): ClassProgress? {
        val text = prefs.getString(songId, null) ?: return null
        return try {
            val json = JsonParser.parseString(text).asJsonObject
            ClassProgress(json.n("contentVersionCode"), json.get("quick")?.asBoolean == true, json.s("stepId").ifEmpty { null },
                json.s("chapterId").ifEmpty { null }, json.strings("done").toSet(),
                json.obj("results").entrySet().mapNotNull { (id, value) ->
                    CheckResult.entries.firstOrNull { it.json == value.asString }?.let { id to it }
                }.toMap(), json.n("lastPlayedAt"), json.n("elapsedMs"), json.get("finished")?.asBoolean == true)
        } catch(_: RuntimeException) { null }
    }

    fun save(songId: String, progress: ClassProgress) {
        val json = JsonObject().apply {
            addProperty("contentVersionCode", progress.contentVersionCode)
            addProperty("quick", progress.quick)
            progress.stepId?.let { addProperty("stepId", it) }
            progress.chapterId?.let { addProperty("chapterId", it) }
            add("done", JsonArray().apply { progress.done.sorted().forEach(::add) })
            add("results", JsonObject().apply { progress.results.forEach { (id, result) -> addProperty(id, result.json) } })
            addProperty("lastPlayedAt", progress.lastPlayedAt)
            addProperty("elapsedMs", progress.elapsedMs)
            addProperty("finished", progress.finished)
        }
        prefs.edit().putString(songId, json.toString()).apply()
    }

    fun clear(songId: String) { prefs.edit().remove(songId).apply() }
}
