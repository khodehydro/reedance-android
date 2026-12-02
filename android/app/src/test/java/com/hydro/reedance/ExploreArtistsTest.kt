package com.hydro.reedance

import com.google.gson.JsonObject
import com.hydro.reedance.ui.exploreArtists
import com.hydro.reedance.ui.homeArtistCountBadge
import org.junit.Assert.assertEquals
import org.junit.Test

class ExploreArtistsTest {
    @Test fun groupsCatalogSongsByNormalizedArtistName() {
        val first = song("one", "Ayaz Erdoğan")
        val second = song("two", " ayaz   erdoğan ")
        val other = song("three", "Zara")
        val artists = exploreArtists(listOf(other, first, second, song("unknown", " ")))
        assertEquals(listOf("Ayaz Erdoğan", "Zara"), artists.map { it.name })
        assertEquals(listOf(first, second), artists.first().songs)
        assertEquals(listOf(other), artists.last().songs)
    }

    @Test fun registeredArtistAppearsWithoutSongsAndAdoptsMatchingSongs() {
        val selena = JsonObject().apply {
            addProperty("name", "Selena Gomez"); addProperty("nameFa", "سلنا گومز")
            addProperty("imageUrl", "https://raw.githubusercontent.com/example/selena.jpg")
        }
        val empty = exploreArtists(emptyList(), listOf(selena)).single()
        assertEquals("Selena Gomez", empty.name)
        assertEquals(emptyList<JsonObject>(), empty.songs)
        assertEquals("https://raw.githubusercontent.com/example/selena.jpg", empty.imageUrl)
        val song = song("calm-down", " selena  gomez ")
        val merged = exploreArtists(listOf(song), listOf(selena)).single()
        assertEquals("Selena Gomez", merged.name)
        assertEquals(listOf(song), merged.songs)
    }

    @Test fun capsHomeBadgeOnlyAboveThirteenAndLocalizesDigits() {
        assertEquals("2", homeArtistCountBadge(2, false))
        assertEquals("۱۳", homeArtistCountBadge(13, true))
        assertEquals("+13", homeArtistCountBadge(14, false))
        assertEquals("+۱۳", homeArtistCountBadge(30, true))
    }

    private fun song(id: String, artist: String) = JsonObject().apply {
        addProperty("id", id)
        addProperty("artist", artist)
    }
}
