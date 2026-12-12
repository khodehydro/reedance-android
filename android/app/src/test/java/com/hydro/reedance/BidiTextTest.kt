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

    /** The app-wide line rule: Persian hosts English phrases; English stays LTR; neutral text follows the interface. */
    @Test fun lineDirectionForMixedText() {
        // The voices box titles from the screenshot start with English but are Persian sentences.
        assertEquals(true, BidiText.lineRtl("Can't help it — «کمک» اینجا معنی نمی‌دهد"))
        assertEquals(true, BidiText.lineRtl("no matter what — بدونِ that و بدون جابه‌جایی"))
        assertEquals(true, BidiText.lineRtl("like + اسم یا like + جمله — دو تشبیه، دو ساختار"))
        assertEquals(true, BidiText.lineRtl("gonna و حذف g — چیزی که در آهنگ می‌شنوی"))
        assertEquals(false, BidiText.lineRtl("What does it mean?"))
        assertEquals(false, BidiText.lineRtl("2 of 4 boxes"))
        assertNull(BidiText.lineRtl("۲:۱۰ · 3/5"))
        assertNull(BidiText.lineRtl(""))
    }

    @Test fun isolatedValuesDoNotDecideTheSentence() {
        val name = BidiText.isolate("سارا")
        assertEquals("${BidiText.RLI}سارا${BidiText.PDI}", name)
        assertEquals(false, BidiText.lineRtl("$name · 2 of 4 boxes"))
        assertEquals(false, BidiText.lineRtl("Replying to $name"))
        val song = BidiText.isolate("A Year Without Rain")
        assertEquals("${BidiText.LRI}A Year Without Rain${BidiText.PDI}", song)
        assertEquals(true, BidiText.lineRtl("از آهنگ «$song»"))
        assertNull(BidiText.lineRtl(name))
        assertEquals("", BidiText.isolate(""))
    }

    @Test fun displayAnchorsEnglishInsidePersianLinesOnly() {
        assertEquals("What does it mean?", BidiText.display("What does it mean?"))
        assertEquals("سلام", BidiText.display("سلام"))
        assertEquals("save me?${BidiText.LRM} یعنی نجاتم بده", BidiText.display("save me? یعنی نجاتم بده"))
        assertEquals("Who are you?\nتو کی هستی؟", BidiText.display("Who are you?\nتو کی هستی؟"))
    }
}
