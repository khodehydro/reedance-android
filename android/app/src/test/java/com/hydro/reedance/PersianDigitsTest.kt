package com.hydro.reedance

import com.hydro.reedance.domain.BidiText
import com.hydro.reedance.domain.PersianDigits
import org.junit.Assert.*
import org.junit.Test

class PersianDigitsTest {
    @Test fun persianAndNumberOnlyLinesGetPersianDigits() {
        assertEquals("۱۲ آهنگ", PersianDigits.localize("12 آهنگ"))
        assertEquals("۳:۲۰", PersianDigits.localize("3:20"))
        assertEquals("+۱۳", PersianDigits.localize("+13"))
        assertEquals("مرحلهٔ ۱ از ۳", PersianDigits.localize("مرحلهٔ 1 از 3"))
        assertEquals("۲۸۰٬۰۰۰ تومان", PersianDigits.localize("۲۸۰٬۰۰۰ تومان")) // already Persian
    }

    @Test fun englishLinesAndLatinCodesKeepTheirDigits() {
        assertEquals("7 Rings", PersianDigits.localize("7 Rings"))
        assertEquals("I was 21 years old", PersianDigits.localize("I was 21 years old"))
        assertEquals("سطح B1 · ۲۴ کارت", PersianDigits.localize("سطح B1 · 24 کارت"))
        assertEquals("کد دعوت: RD3K9X2A", PersianDigits.localize("کد دعوت: RD3K9X2A"))
        assertEquals("🇬🇧  B1  ·  3:20", PersianDigits.localize("🇬🇧  B1  ·  3:20"))
        // An English sentence with an isolated Persian name stays English.
        assertEquals("Track 2 by ${BidiText.isolate("داریوش")}", PersianDigits.localize("Track 2 by ${BidiText.isolate("داریوش")}"))
    }

    @Test fun eachLineFollowsItsOwnTextAndTheLengthNeverChanges() {
        val text = "Line 1\nخط 2\n3"
        val shown = PersianDigits.localize(text)
        assertEquals("Line 1\nخط ۲\n۳", shown)
        assertEquals(text.length, shown.length)
        assertEquals("+۰۱۲۳۴۵۶۷۸۹", PersianDigits.all("+0123456789"))
    }
}
