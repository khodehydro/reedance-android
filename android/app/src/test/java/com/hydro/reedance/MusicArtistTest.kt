package com.hydro.reedance

import com.hydro.reedance.ui.artistNames
import org.junit.Assert.assertEquals
import org.junit.Test

/** The full player's «بیشتر از …» matches a singer inside duets and features. */
class MusicArtistTest {
    @Test fun splitsDuetsAndFeatures() {
        assertEquals(setOf("selena gomez"), artistNames("Selena Gomez"))
        assertEquals(setOf("kygo", "selena gomez"), artistNames("Kygo, Selena Gomez"))
        assertEquals(setOf("kygo", "selena gomez"), artistNames("Kygo (with Selena Gomez)"))
        assertEquals(setOf("ed sheeran", "selena gomez"), artistNames("Ed Sheeran feat. Selena Gomez"))
        assertEquals(setOf("david guetta", "bebe rexha"), artistNames("David Guetta x Bebe Rexha"))
        assertEquals(setOf("calvin harris", "dua lipa"), artistNames("Calvin Harris and Dua Lipa"))
    }

    @Test fun keepsPersianNamesWhole() {
        assertEquals(setOf("داوود", "مریم"), artistNames("داوود و مریم"))
        assertEquals(setOf("داوود"), artistNames("داوود"))
        assertEquals(emptySet<String>(), artistNames(""))
    }
}
