package com.hydro.reedance.data

import androidx.room.withTransaction
import com.hydro.reedance.domain.ReviewGrade
import com.hydro.reedance.domain.lapse
import com.hydro.reedance.domain.schedule

/**
 * One Leitner answer, shared by the Review screen and the home-screen widget (which can run while the
 * app is closed). Optimistic: nothing changes unless the card is still at [expectedStage]/[expectedDueAt],
 * so a double tap, or the app and the widget answering the same card, moves it only once.
 * The adaptive schedule (domain/Leitner.kt) moves the card by its own interval and ease; "Don't know" sends it back
 * to box one. Every card of the same word in other songs (its wordKey) gets the same memory.
 */
internal suspend fun LearningDatabase.gradeReview(lexemeId: String, songId: String, expectedStage: Int,
    expectedDueAt: Long, grade: ReviewGrade, now: Long = System.currentTimeMillis()): Boolean = withTransaction {
    val dao = learning()
    val current = dao.review(lexemeId, songId) ?: return@withTransaction false
    if(current.stage != expectedStage || current.dueAt != expectedDueAt) return@withTransaction false
    val next = current.withSchedule(schedule(current.memory(), grade, now))
    dao.saveReview(next)
    dao.shareMemory(next)
    true
}

/** The other cards of [card]'s word (same wordKey, other songs/films/books) take its memory. */
internal suspend fun LearningDao.shareMemory(card: ReviewCard) {
    if(card.wordKey.isEmpty()) return
    reviewsOfWord(card.wordKey).filter { it.songId != card.songId || it.lexemeId != card.lexemeId }
        .forEach { saveReview(it.withMemoryOf(card)) }
}

/**
 * Saves a word to the box (bookmark, 504 Words, a whole lesson). A word already known from another song ([wordKey])
 * starts with that memory instead of from box one, so "hello" is not drilled again because a new song has it.
 * Returns false when this card was already there.
 */
internal suspend fun LearningDao.addReviewWord(lexemeId: String, songId: String, wordKey: String,
    now: Long = System.currentTimeMillis()): Boolean {
    if(review(lexemeId, songId) != null) return false
    val fresh = ReviewCard(lexemeId, dueAt = now, savedAt = now, songId = songId, wordKey = wordKey)
    val sibling = if(wordKey.isEmpty()) null else reviewsOfWord(wordKey).firstOrNull()
    saveReview(sibling?.let { fresh.withMemoryOf(it) } ?: fresh)
    return true
}

/**
 * A word missed in a quiz, class, voice box or film practice: its card — or its word's card from another song — goes
 * back to box one, due now, a little harder (lapse); a word not in the box yet is added. Its siblings follow.
 */
internal suspend fun LearningDao.missReviewWord(lexemeId: String, songId: String, wordKey: String,
    now: Long = System.currentTimeMillis()) {
    val own = review(lexemeId, songId)
    val base = own ?: (if(wordKey.isEmpty()) null else reviewsOfWord(wordKey).firstOrNull())
    val card = (own ?: ReviewCard(lexemeId, dueAt = now, savedAt = now, songId = songId, wordKey = wordKey).let { fresh ->
        base?.let { fresh.withMemoryOf(it) } ?: fresh
    }).let { if(it.wordKey.isEmpty() && wordKey.isNotEmpty()) it.copy(wordKey = wordKey) else it }
    val next = card.withSchedule(lapse(card.memory(), now))
    saveReview(next)
    shareMemory(next)
}

/**
 * Cards saved before shared words get their wordKey once their lesson can be read; then the cards of one word share
 * one memory — the one due soonest (the safer one: nothing is pushed further away).
 */
internal suspend fun LearningDatabase.linkSharedWords(keys: Map<Pair<String, String>, String>) = withTransaction {
    val dao = learning()
    val touched = mutableSetOf<String>()
    keys.forEach { (card, key) ->
        if(key.isNotEmpty()) { dao.setReviewWordKey(card.second, card.first, key); touched += key }
    }
    touched.forEach { key ->
        val cards = dao.reviewsOfWord(key)
        if(cards.size > 1) cards.minByOrNull { it.dueAt }?.let { dao.shareMemory(it) }
    }
}
