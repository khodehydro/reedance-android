package com.hydro.reedance

import android.text.TextPaint
import com.hydro.reedance.ui.PosterTextDirection
import com.hydro.reedance.ui.posterTextLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterTextDirectionTest {
    @Test fun sourceUsesItsOwnDirectionAndPersianRemainsRightAligned() {
        val paint = TextPaint().apply { textSize = 28f }
        val latin = posterTextLayout("(2024) Take a step!", paint, 620, 2, PosterTextDirection.SOURCE)
        val persianTitle = posterTextLayout("(۱۴۰۳) یک قدم", paint, 620, 2, PosterTextDirection.SOURCE)
        val mixedMeaning = posterTextLayout("Take a step یعنی «یک قدم بردار».", paint, 620, 2, PosterTextDirection.PERSIAN)
        assertEquals(1, latin.getParagraphDirection(0))
        assertEquals(-1, persianTitle.getParagraphDirection(0))
        assertEquals(-1, mixedMeaning.getParagraphDirection(0))
        assertEquals(0f, latin.getLineLeft(0), 0.1f)
        assertTrue(mixedMeaning.getLineLeft(0) > 0f)
        assertEquals(620f, mixedMeaning.getLineRight(0), 0.1f)
    }
    @Test fun educationalLayoutDoesNotEllipsizeLongGrammar() {
        val text = "این یک توضیح گرامری طولانی است. ".repeat(24)
        val layout = posterTextLayout(text, TextPaint().apply { textSize = 28f }, 300,
            Int.MAX_VALUE, PosterTextDirection.PERSIAN)
        assertTrue(layout.lineCount > 3)
        assertEquals(text.length, layout.getLineEnd(layout.lineCount - 1))
        assertTrue((0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 })
    }
}
