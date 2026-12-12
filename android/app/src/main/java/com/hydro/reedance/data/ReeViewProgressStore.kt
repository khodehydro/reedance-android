package com.hydro.reedance.data

import android.content.Context
import android.content.SharedPreferences

/** One card's practice result (REEVIEW_ANDROID_FA.md §11): `"correct/total/questionCount"`. */
internal data class ReeViewPractice(val correct: Int, val total: Int, val questionCount: Int) {
    fun encode() = "$correct/$total/$questionCount"
    companion object {
        fun decode(text: String?): ReeViewPractice? {
            val parts = text?.split('/')?.map { it.toIntOrNull() } ?: return null
            if(parts.size != 3 || parts.any { it == null || it < 0 }) return null
            return ReeViewPractice(parts[0]!!, parts[1]!!, parts[2]!!)
        }
    }
}

/** The tiny storage [ReeViewProgress] needs, so the rules run in plain JVM tests. */
internal interface ReeViewKeyValue {
    fun stringSet(key: String): Set<String>
    fun string(key: String): String?
    fun putStringSet(key: String, value: Set<String>)
    fun putString(key: String, value: String)
    fun remove(keys: Collection<String>)
    fun keys(): Set<String>
}

/**
 * Watched cards, practice results and the last opened card of each film (§11). Card ids `c-N` are stable across
 * updates, so `watched` survives one; a card is practiced (★) only while its saved question count equals the card's
 * current number of questions.
 */
internal class ReeViewProgress(private val store: ReeViewKeyValue) {
    fun watched(movieId: String): Set<String> = store.stringSet("$movieId.watched")
    fun markWatched(movieId: String, cardId: String) {
        val current = watched(movieId)
        if(cardId !in current) store.putStringSet("$movieId.watched", current + cardId)
    }
    fun practice(movieId: String, cardId: String): ReeViewPractice? = ReeViewPractice.decode(store.string("$movieId.practiced.$cardId"))
    fun practiced(movieId: String, cardId: String, correct: Int, total: Int, questionCount: Int) =
        store.putString("$movieId.practiced.$cardId", ReeViewPractice(correct, total, questionCount).encode())
    fun isPracticed(movieId: String, cardId: String, questionCount: Int): Boolean =
        practice(movieId, cardId)?.questionCount == questionCount && questionCount > 0
    fun last(movieId: String): String? = store.string("$movieId.last")
    fun opened(movieId: String, cardId: String) = store.putString("$movieId.last", cardId)

    /** «شروع دوباره»: watched, practice results and the last card (Leitner and bookmarks are kept). */
    fun restart(movieId: String) {
        store.remove(store.keys().filter { it == "$movieId.watched" || it == "$movieId.last" || it.startsWith("$movieId.practiced.") })
    }
}

internal class ReeViewProgressStore(context: Context) : ReeViewKeyValue {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("reeview_progress", Context.MODE_PRIVATE)
    val progress = ReeViewProgress(this)
    override fun stringSet(key: String): Set<String> = prefs.getStringSet(key, null)?.toSet() ?: emptySet()
    override fun string(key: String): String? = prefs.getString(key, null)
    override fun putStringSet(key: String, value: Set<String>) { prefs.edit().putStringSet(key, HashSet(value)).apply() }
    override fun putString(key: String, value: String) { prefs.edit().putString(key, value).apply() }
    override fun remove(keys: Collection<String>) { prefs.edit().apply { keys.forEach(::remove) }.apply() }
    override fun keys(): Set<String> = prefs.all.keys
}
