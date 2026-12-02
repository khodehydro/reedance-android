package com.hydro.reedance

import com.google.gson.JsonObject
import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test

class PracticeProgressTest {
    private fun question(id: String) = GymQuestion(JsonObject().apply { addProperty("id", id); addProperty("type", "choice") },
        JsonObject().apply { addProperty("songId", "song") })

    @Test fun progressRoundTripsThroughJson() {
        val progress = PracticeProgress(listOf("b", "a", "c"), 1, listOf(SavedGrade(listOf("o-2"), true)),
            SavedGrade(listOf("o-1"), false, setOf("x")))
        assertEquals(progress, practiceProgressFrom(progress.toJson()))
        assertNull(practiceProgressFrom("not json"))
        assertNull(practiceProgressFrom(null))
    }

    @Test fun savedOrderIsReappliedOnlyForTheSameQuestions() {
        val fresh = listOf(question("a"), question("b"), question("c"))
        val saved = PracticeProgress(listOf("c", "a", "b"), 1, listOf(SavedGrade(listOf("o"), true)))
        val (ordered, progress) = restorePracticeOrder(fresh, saved)
        assertEquals(listOf("c", "a", "b"), ordered.map { it.question.get("id").asString })
        assertEquals(saved, progress)
        // A lesson update that changed the questions discards the old session.
        assertNull(restorePracticeOrder(fresh, saved.copy(order = listOf("c", "a", "z"))).second)
        assertNull(restorePracticeOrder(fresh, saved.copy(index = 2)).second)
    }
}
