package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.s
import kotlin.math.abs

private val CefrOrder = listOf("A1", "A2", "B1", "B2", "C1", "C2")

private fun cefrIndex(level: String): Int = CefrOrder.indexOf(level.trim().uppercase().take(2))

/**
 * "Similar content" on a song's download page: other songs in the same language, the same artist first, then the
 * same or a neighbouring CEFR level, then the same access (free / premium). Catalog order breaks ties.
 */
fun similarSongs(catalog: List<JsonObject>, song: JsonObject, limit: Int = 10): List<JsonObject> {
    val id = song.s("id")
    val language = song.s("language")
    val artist = song.s("artist").trim().lowercase()
    val level = cefrIndex(song.s("level"))
    return catalog.withIndex()
        .filter { (_, other) ->
            other.s("id").isNotBlank() && other.s("id") != id && other.s("title").isNotBlank() &&
                (language.isBlank() || other.s("language") == language)
        }
        .map { (index, other) ->
            var score = 0
            if(artist.isNotEmpty() && other.s("artist").trim().lowercase() == artist) score += 4
            val otherLevel = cefrIndex(other.s("level"))
            if(level >= 0 && otherLevel >= 0) score += when(abs(level - otherLevel)) { 0 -> 3; 1 -> 1; else -> 0 }
            if(other.s("access") == song.s("access")) score += 1
            Triple(score, index, other)
        }
        .sortedWith(compareByDescending<Triple<Int, Int, JsonObject>> { it.first }.thenBy { it.second })
        .take(limit)
        .map { it.third }
}
