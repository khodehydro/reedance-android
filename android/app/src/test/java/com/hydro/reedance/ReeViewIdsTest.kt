package com.hydro.reedance

import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test

class ReeViewIdsTest {
    @Test fun idsRoundTrip() {
        val film = reeViewFilmId("en-the-lighthouse-keeper")
        val card = reeViewCardKey("en-the-lighthouse-keeper", "c-3")
        assertEquals("reeview:en-the-lighthouse-keeper", film)
        assertEquals("reeview:en-the-lighthouse-keeper#c-3", card)
        for(id in listOf(film, card)) {
            assertTrue(isReeViewSongId(id))
            assertEquals("en-the-lighthouse-keeper", reeViewMovieId(id))
            assertEquals("en", reeViewLanguage(id))
        }
        assertEquals("ko", reeViewLanguage(reeViewCardKey("ko-a-b-c", "c-35")))
    }

    @Test fun songAndBookIdsAreNotReeView() {
        for(id in listOf("quiet-step", "en-quiet-step", "essential:en:504:1", "reeviews", "ReeView:x", ""))
            assertFalse(id, isReeViewSongId(id))
    }
}
