package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.ui.ShareCardText
import com.hydro.reedance.ui.shareCardText
import org.junit.Assert.assertEquals
import org.junit.Test

class CardSharingTest {
    @Test fun posterCopiesOnlyTheShortEducationalFields() {
        val word = JsonParser.parseString("""{"lemma":"step","translationFa":"قدم","translationEn":"a movement",
            "example":{"text":"Take a step."},"synonyms":[{"text":"stride"}]}""").asJsonObject
        assertEquals(ShareCardText("step", "قدم", "Take a step."), shareCardText(word, "vocabulary"))
        val grammar = JsonParser.parseString("""{"titleFa":"امر","takeawayFa":"فعل را اول بیاور.",
            "bodyFa":"توضیح طولانی","example":"Listen."}""").asJsonObject
        assertEquals(ShareCardText("امر", "فعل را اول بیاور.", "Listen.", persianHeading = true), shareCardText(grammar, "grammar"))
    }
}
