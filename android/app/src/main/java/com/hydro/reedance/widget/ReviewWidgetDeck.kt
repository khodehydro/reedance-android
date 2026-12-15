package com.hydro.reedance.widget

import com.hydro.reedance.data.ReviewCard
import com.hydro.reedance.data.reviewKey
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What the widget shows for one saved word (meanings are always Persian, like the Review screen). */
internal data class WidgetWord(val lemma: String, val reading: String, val meaning: String)

/** An installed song as the widget needs it: its language and its reviewable (teaching) words. */
internal data class WidgetSong(val language: String, val words: Map<String, WidgetWord>)

internal data class WidgetCard(val songId: String, val lexemeId: String, val stage: Int, val dueAt: Long, val word: WidgetWord) {
    /** Changes whenever the card is answered, so a revealed meaning never carries over to the next card. */
    val key: String get() = "$songId|$lexemeId|$stage|$dueAt"
}

internal data class ReviewWidgetDeck(
    /** Languages that have at least one reviewable card, in the app's language order (the flag sidebar). */
    val languages: List<String>,
    /** The language shown; one of [languages], or the app's song language when there are no cards yet. */
    val language: String,
    /** Cards per Leitner box 1..5 for [language]. */
    val boxes: List<Int>,
    val dueCount: Int,
    /** The next card to review: the most overdue one, exactly as the Review screen orders them. */
    val current: WidgetCard?,
    /** When the next card of [language] falls due, if nothing is due now. */
    val nextDueAt: Long?,
    /** The earliest future due time in any language: the widget refreshes itself then. */
    val wakeAt: Long?,
) {
    val total: Int get() = boxes.sum()
}

/**
 * Builds the widget's state from the Room cards. Cards whose song is not installed, or whose word is no longer a
 * teaching word, are skipped, the same as on the Review screen.
 */
internal fun buildReviewWidgetDeck(cards: List<ReviewCard>, songs: Map<String, WidgetSong>, preferred: String?,
    appLanguage: String, now: Long, languageOrder: List<String>): ReviewWidgetDeck {
    // A word shared by several songs (same wordKey) is one card, as in the app's Leitner (its cards share one memory).
    val usable = cards.mapNotNull { card ->
        val song = songs[card.songId] ?: return@mapNotNull null
        val word = song.words[card.lexemeId] ?: return@mapNotNull null
        Triple(song.language, WidgetCard(card.songId, card.lexemeId, card.stage.coerceIn(1, 5), card.dueAt, word), card.reviewKey)
    }.distinctBy { it.third }.map { it.first to it.second }
    val languages = usable.map { it.first }.distinct()
        .sortedBy { code -> languageOrder.indexOf(code).let { if(it < 0) Int.MAX_VALUE else it } }
    val language = when {
        preferred != null && preferred in languages -> preferred
        appLanguage in languages -> appLanguage
        else -> languages.firstOrNull() ?: appLanguage
    }
    val deck = usable.filter { it.first == language }.map { it.second }
    val due = deck.filter { it.dueAt <= now }.sortedWith(compareBy({ it.dueAt }, { it.songId }, { it.lexemeId }))
    val boxes = (1..5).map { box -> deck.count { it.stage == box } }
    return ReviewWidgetDeck(languages, language, boxes, due.size, due.firstOrNull(),
        deck.filter { it.dueAt > now }.minOfOrNull { it.dueAt }.takeIf { due.isEmpty() },
        usable.map { it.second.dueAt }.filter { it > now }.minOrNull())
}

/** "today 18:30" / "tomorrow 09:05" / "in 4 days", for the all-caught-up message. */
internal fun nextReviewLabel(at: Long, now: Long, fa: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
    val time = Instant.ofEpochMilli(at).atZone(zone)
    val clock = "%02d:%02d".format(time.hour, time.minute)
    val days = ChronoUnit.DAYS.between(Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), time.toLocalDate())
    return when {
        days <= 0L -> if(fa) "امروز $clock" else "today $clock"
        days == 1L -> if(fa) "فردا $clock" else "tomorrow $clock"
        else -> if(fa) "$days روز دیگه" else "in $days days"
    }
}
