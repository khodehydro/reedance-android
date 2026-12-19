package com.hydro.reedance.data

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.domain.VoiceBoxProgress
import com.hydro.reedance.domain.VoiceResult
import com.hydro.reedance.domain.VoicesProgress

/** Open the voices tab of [songId] at [boxId]; [play] also starts the song's one take from its beginning. */
internal data class VoiceTarget(val songId: String, val boxId: String, val play: Boolean)

/**
 * Teacher voices progress (SONG_VOICES_FA.md §6.7), stored locally per `songId` and box id: questions opened (by
 * «متوجه شدم»; nothing waits for a clock since the boxes share one take), each answer (correct, wrong or «نمی‌دونم») and
 * finished. VoicesProgress.reconciled fits it to an updated pack.
 */
internal class VoicesProgressStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("song_voices_progress", Context.MODE_PRIVATE)

    fun load(songId: String): VoicesProgress {
        val text = prefs.getString(songId, null) ?: return VoicesProgress()
        return try {
            VoicesProgress(JsonParser.parseString(text).asJsonObject.entrySet().associate { (id, value) ->
                val box = value.asJsonObject
                id to VoiceBoxProgress(box.getAsJsonArray("results").map { if(it.isJsonNull) null else VoiceResult.of(it.asString) },
                    box.get("opened")?.asBoolean == true, box.get("finished")?.asBoolean == true)
            })
        } catch(_: RuntimeException) { VoicesProgress() }
    }

    fun save(songId: String, progress: VoicesProgress) {
        val json = JsonObject()
        progress.boxes.forEach { (id, box) ->
            json.add(id, JsonObject().apply {
                add("results", JsonArray().apply { box.results.forEach { result -> if(result == null) add(JsonNull.INSTANCE) else add(result.json) } })
                addProperty("opened", box.opened)
                addProperty("finished", box.finished)
            })
        }
        prefs.edit().putString(songId, json.toString()).apply()
    }

    /** «شروع دوباره»: the only way questions are asked again. */
    fun clear(songId: String) { prefs.edit().remove(songId).apply() }
}
