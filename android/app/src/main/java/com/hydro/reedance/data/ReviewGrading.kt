package com.hydro.reedance.data

import androidx.room.withTransaction
import com.hydro.reedance.domain.ReviewGrade
import com.hydro.reedance.domain.schedule

/**
 * One Leitner answer, shared by the Review screen and the home-screen widget (which can run while the
 * app is closed). Optimistic: nothing changes unless the card is still at [expectedStage]/[expectedDueAt],
 * so a double tap, or the app and the widget answering the same card, moves it only once.
 * "Know" moves the card one box up; "Don't know" sends it back to box one.
 */
internal suspend fun LearningDatabase.gradeReview(lexemeId: String, songId: String, expectedStage: Int,
    expectedDueAt: Long, grade: ReviewGrade, now: Long = System.currentTimeMillis()): Boolean = withTransaction {
    val dao = learning()
    val current = dao.review(lexemeId, songId) ?: return@withTransaction false
    if(current.stage != expectedStage || current.dueAt != expectedDueAt) return@withTransaction false
    val next = schedule(current.stage, grade, now)
    dao.saveReview(current.copy(stage = next.stage, dueAt = next.dueAt))
    true
}
