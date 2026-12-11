package com.hydro.reedance

import com.hydro.reedance.domain.BidiText
import com.hydro.reedance.domain.BidiText.LRM
import org.junit.Assert.*
import org.junit.Test

class BidiTextTest {
    @Test fun autoDirectionFollowsTheFirstStrongLetterLikeDirAuto() {
        // The contract fixture's truefalse statement: Persian with a quoted English sentence -> RTL.
        assertTrue(BidiText.autoRtl("در «One quiet step.» فعل جمله حذف شده است."))
        assertFalse(BidiText.autoRtl("«One quiet step» جمله‌ای کامل است.")) // «» are neutral: the first letter is English
        assertFalse(BidiText.autoRtl("Keep means نگه داشتن."))
        assertTrue(BidiText.autoRtl("۲۰۲۴ — سال خوب"))  // digits and dashes are neutral
        assertFalse(BidiText.autoRtl("I ___ it."))
        assertFalse(BidiText.autoRtl("123 ?!"))           // no strong letter -> LTR
        assertFalse(BidiText.autoRtl(""))
    }

    @Test fun englishOnlyAndPersianOnlyLinesAreUnchanged() {
        assertEquals("What does Can’t help it mean here?", BidiText.anchorLatin("What does Can’t help it mean here?"))
        assertEquals("make this desert ___", BidiText.anchorLatin("make this desert ___"))
        assertEquals("معنی این واژه چیست؟", BidiText.anchorLatin("معنی این واژه چیست؟"))
    }

    @Test fun englishQuestionMarkStaysWithItsPhraseWhenPersianFollows() {
        assertEquals("Won’t you save me?$LRM بیشتر چه کاری می‌کند؟", BidiText.anchorLatin("Won’t you save me? بیشتر چه کاری می‌کند؟"))
        assertEquals("I'm so glad you found me.$LRM یعنی خوشحالم", BidiText.anchorLatin("I'm so glad you found me. یعنی خوشحالم"))
    }

    @Test fun persianSentenceEndAndPersianPunctuationAreLeftAlone() {
        // The final period ends the Persian sentence; the colon separates Persian from English.
        assertEquals("find بی‌قاعده است: find–found–found.", BidiText.anchorLatin("find بی‌قاعده است: find–found–found."))
        assertEquals("You ___ me: گذشتهٔ find کدام است؟".replace("___", "${LRM}___${LRM}"), BidiText.anchorLatin("You ___ me: گذشتهٔ find کدام است؟"))
    }

    @Test fun blanksNextToEnglishBelongToTheEnglishSentence() {
        assertEquals("کامل کن: make this desert ${LRM}___${LRM}", BidiText.anchorLatin("کامل کن: make this desert ___"))
        assertEquals("جای خالی: ${LRM}___${LRM} empty place", BidiText.anchorLatin("جای خالی: ___ empty place"))
        assertEquals("جای ___ خالی", BidiText.anchorLatin("جای ___ خالی"))
    }

    @Test fun directionComesFromLetters() {
        assertTrue(BidiText.hasRtl("kalp یعنی قلب"))
        assertFalse(BidiText.hasRtl("Choose: The stars ___ burning."))
    }
}
