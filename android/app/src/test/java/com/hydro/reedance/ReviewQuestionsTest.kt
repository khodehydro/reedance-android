package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test

class ReviewQuestionsTest {
    private fun obj(text: String) = JsonParser.parseString(text).asJsonObject
    @Test fun invalidAuthoredQuestionsAreRejectedWithoutChangingTheirAnswers() {
        assertFalse(usablePracticeQuestion(obj("""{"id":"q","promptFa":"واژه جاافتاده","type":"typing","context":"A complete sentence.","accepted":["word"]}""")))
        assertFalse(usablePracticeQuestion(obj("""{"id":"q","promptFa":"سؤال","type":"choice","correctId":"a","options":[{"id":"a","fa":"قلب"},{"id":"b","fa":"قلب"}]}""")))
        assertFalse(usablePracticeQuestion(obj("""{"id":"q","promptFa":"سؤال","type":"match","pairs":[{"id":"a","text":"one","fa":"یک"},{"id":"a","text":"two","fa":"دو"}]}""")))
        assertFalse(usablePracticeQuestion(obj("""{"id":"q","promptFa":"سؤال","type":"order","chunks":[{"id":"a","text":"one"},{"id":"b","text":"two"}],"presentationOrder":["a","missing"]}""")))
    }
    @Test fun wrongPiecesNeedTheirOwnIdsAndNoPresentationOrder() {
        val base = """{"id":"q","promptFa":"سؤال","type":"order","chunks":[{"id":"a","text":"one"},{"id":"b","text":"two"}]"""
        assertTrue(usablePracticeQuestion(obj(base + ""","extraChunks":[{"id":"x","text":"three"}]}""")))
        assertFalse(usablePracticeQuestion(obj(base + ""","extraChunks":[{"id":"a","text":"three"}]}""")))
        assertFalse(usablePracticeQuestion(obj(base + ""","extraChunks":[{"id":"x","text":"three"}],"presentationOrder":["b","a"]}""")))
    }
}
