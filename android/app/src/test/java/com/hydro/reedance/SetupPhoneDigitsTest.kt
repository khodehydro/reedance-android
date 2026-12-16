package com.hydro.reedance

import com.hydro.reedance.account.groupPhoneDigits
import com.hydro.reedance.account.phoneFieldDigits
import com.hydro.reedance.comments.JalaliText
import org.junit.Assert.assertEquals
import org.junit.Test

/** Setup's phone field shows Persian digits while it keeps the 10 ASCII digits (ui/Account.kt PhoneStep). */
class SetupPhoneDigitsTest {
    @Test fun persianTypingIsKeptAsAsciiDigits() {
        assertEquals("9123456789", phoneFieldDigits("۰۹۱۲۳۴۵۶۷۸۹"))
        assertEquals("9123456789", phoneFieldDigits("+۹۸۹۱۲۳۴۵۶۷۸۹"))
        // What the field shows after a key: its own Persian text plus the new ASCII digit from the keyboard.
        assertEquals("9125", phoneFieldDigits("۹۱۲" + "5"))
    }

    @Test fun shownTextIsPersianAndRoundTrips() {
        val kept = "9123456789"
        val shown = JalaliText.digits(kept, true)
        assertEquals("۹۱۲۳۴۵۶۷۸۹", shown)
        assertEquals(kept, phoneFieldDigits(shown))
        // Same length either way, so the grouping and its cursor mapping do not change.
        assertEquals("۹۱۲ ۳۴۵ ۶۷۸۹", groupPhoneDigits(shown))
        assertEquals(groupPhoneDigits(kept).length, groupPhoneDigits(shown).length)
    }
}
