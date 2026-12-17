package com.hydro.reedance.data

import com.google.gson.JsonObject
import com.hydro.reedance.domain.foreignLyricIds
import com.hydro.reedance.domain.isReeViewSongId
import com.hydro.reedance.domain.reeViewBookmarkItem
import com.hydro.reedance.domain.reeViewMovieId
import com.hydro.reedance.domain.reeViewReviewLesson
import com.hydro.reedance.domain.teachingVocabulary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * [titleEn] and [detailFa]/[detailEn] are set for ReeView marks only: the film's English title and the card the item
 * comes from (REEVIEW_ANDROID_FA.md §9.3).
 */
internal data class LibraryItemContent(val title: String, val item: JsonObject?, val lesson: JsonObject? = null,
    val titleEn: String? = null, val detailFa: String? = null, val detailEn: String? = null)

/** Bounded per-package index. Concurrent visible cards share a single read/index build. */
internal class LibraryContentLoader(private val dao: LearningDao, private val content: LocalContentRepository,
    /** The installed film of a movie id (ReeViewInstaller), or null. */
    private val reeViewFilm: suspend (String) -> JsonObject? = { null }) {
    private data class Indexed(val revision: String, val title: String, val lesson: JsonObject, val items: Map<Pair<String, String>, JsonObject>,
        val titleEn: String? = null, val cards: Map<Pair<String, String>, JsonObject> = emptyMap())
    private val lock = Mutex()
    private val cache = object : LinkedHashMap<String, Indexed>(4, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Indexed>?) = size > 4
    }
    private fun Indexed.resolve(mark: Bookmark): LibraryItemContent {
        val card = cards[mark.itemType to mark.itemId]
        return LibraryItemContent(title, items[mark.itemType to mark.itemId], lesson, titleEn, card?.s("titleFa"),
            card?.s("titleEn")?.ifBlank { card.s("titleFa") })
    }
    fun cached(mark: Bookmark): LibraryItemContent? = synchronized(cache) { cache[mark.songId]?.resolve(mark) }

    suspend fun load(mark: Bookmark): LibraryItemContent? = lock.withLock {
        if(isReeViewSongId(mark.songId)) return@withLock loadReeView(mark)
        val row = dao.installed(mark.songId)
        if(row == null || row.state !in InstalledStates.USABLE) {
            synchronized(cache) { cache.remove(mark.songId) }
            return@withLock null
        }
        val revision = "${row.activeVersionCode}:${row.activePath}"
        val cached = synchronized(cache) { cache[mark.songId] }
        if(cached?.revision == revision) return@withLock cached.resolve(mark)
        val lesson = content.installedLesson(mark.songId) ?: return@withLock null
        val indexed = withContext(Dispatchers.Default) {
            val items = buildMap<Pair<String, String>, JsonObject> {
                val foreign = lesson.foreignLyricIds()
                // Studio 1.0.74: "sentences" holds every sentence and expression (`kind`), "notes" the song's notes.
                for(type in listOf("vocabulary", "grammar", "sentences", "notes")) {
                    val cards = when(type) {
                        "vocabulary" -> lesson.teachingVocabulary()
                        "sentences" -> lesson.a(type).filterNot { it.s("lineId") in foreign }
                        else -> lesson.a(type)
                    }
                    cards.forEach { item -> put(type to item.s(if(type == "vocabulary") "lexemeId" else "id"), item) }
                }
                // Teacher voices (SONG_VOICES_FA.md §6.6): a bookmarked box, Bookmark(songId, "voice", box.id).
                lesson.obj("voices").a("boxes").forEach { box -> put("voice" to box.s("id"), box) }
            }
            Indexed(revision, lesson.s("title"), lesson, items)
        }
        synchronized(cache) { cache[mark.songId] = indexed }
        indexed.resolve(mark)
    }

    /**
     * ReeView marks come from the installed film, not the dao (§9.3): words by lexemeId (first card wins), grammar,
     * sentences (and expressions) and notes by `card:item`, each with its card.
     */
    private suspend fun loadReeView(mark: Bookmark): LibraryItemContent? {
        val film = reeViewFilm(reeViewMovieId(mark.songId))
        if(film == null) { synchronized(cache) { cache.remove(mark.songId) }; return null }
        val revision = "${film.get("contentVersionCode")}:${film.s("movieId")}"
        val cached = synchronized(cache) { cache[mark.songId] }
        if(cached?.revision == revision) return cached.resolve(mark)
        val indexed = withContext(Dispatchers.Default) {
            val items = HashMap<Pair<String, String>, JsonObject>()
            val cards = HashMap<Pair<String, String>, JsonObject>()
            for(card in film.a("cards")) {
                for(word in card.a("vocabulary")) {
                    val key = "vocabulary" to word.s("lexemeId")
                    if(key !in items) { items[key] = word; cards[key] = card }
                }
                for((section, type) in listOf("grammar" to "grammar", "sentences" to "sentences", "notes" to "reeview-note")) {
                    card.a(section).forEach { item ->
                        val key = type to reeViewBookmarkItem(card.s("id"), item.s("id"))
                        items[key] = item; cards[key] = card
                    }
                }
            }
            val title = film.obj("title")
            Indexed(revision, title.s("fa"), reeViewReviewLesson(film), items, title.s("en").ifBlank { title.s("fa") }, cards)
        }
        synchronized(cache) { cache[mark.songId] = indexed }
        return indexed.resolve(mark)
    }
}
