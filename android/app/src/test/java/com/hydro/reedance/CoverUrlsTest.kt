package com.hydro.reedance

import com.hydro.reedance.ui.CoverImageExtensions
import com.hydro.reedance.ui.allowedCoverUrl
import com.hydro.reedance.ui.coverUrlCandidates
import org.junit.Assert.*
import org.junit.Test

class CoverUrlsTest {
    private val base = "https://dl.reedance.ir/songs/en/01/05/05"

    @Test fun anyImageExtensionIsAcceptedInAnyCase() {
        for(ext in CoverImageExtensions + listOf("PNG", "Jpg", "WEBP")) {
            assertNotNull(ext, allowedCoverUrl("$base.$ext"))
            assertNotNull(ext, allowedCoverUrl("https://dl.reedance.ir/songs/en/01/01.$ext"))
            assertNotNull(ext, allowedCoverUrl("https://dl.reedance.ir/reetalk/en/01/0101.$ext"))
        }
        assertNull(allowedCoverUrl("$base.rdpack"))
        assertNull(allowedCoverUrl("$base.svg"))
        assertNull(allowedCoverUrl("http://dl.reedance.ir/songs/en/01/05/05.png"))
        assertNull(allowedCoverUrl("$base.png?x=1"))
    }

    @Test fun cdnCoversFallBackToTheOtherExtensions() {
        assertEquals(listOf("$base.png", "$base.jpg", "$base.webp", "$base.jpeg"), coverUrlCandidates("$base.png"))
        assertEquals(listOf("$base.jpg", "$base.png", "$base.webp", "$base.jpeg"), coverUrlCandidates("$base.jpg"))
        assertEquals(listOf("$base.AVIF", "$base.jpg", "$base.png", "$base.webp", "$base.jpeg"), coverUrlCandidates("$base.AVIF"))
        val github = "https://raw.githubusercontent.com/a/b/main/cover.png"
        assertEquals(listOf(github), coverUrlCandidates(github))
        assertTrue(coverUrlCandidates("https://example.com/05.png").isEmpty())
    }
}
