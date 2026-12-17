package com.hydro.reedance

import com.hydro.reedance.data.Bookmark
import com.hydro.reedance.ui.libraryBookmarks
import org.junit.Assert.*
import org.junit.Test

class LibraryBookmarksTest {
    @Test fun fiveThousandBookmarksRemainCorrectlyFilteredAndOrdered() {
        val rows = (0 until 5000).map { index ->
            Bookmark("song-${index % 10}", if(index % 2 == 0) "grammar" else "vocabulary", "item-$index", index.toLong())
        }.reversed()
        val notes = libraryBookmarks(rows, "grammar")
        assertEquals(2500, notes.size)
        assertEquals(4998L, notes.first().createdAt)
        assertEquals(0L, notes.last().createdAt)
        assertEquals(notes.size, notes.map { it.songId to it.itemId }.distinct().size)
    }

    @Test fun eachTabShowsOnlyItsTypeNewestFirstAcrossSongs() {
        val old = Bookmark("song-a", "vocabulary", "same", 10)
        val recent = Bookmark("song-b", "vocabulary", "same", 30)
        val song = Bookmark("song-a", "song", "song-a", 40)
        val note = Bookmark("song-a", "grammar", "note", 20)
        val all = listOf(old, song, note, recent)
        assertEquals(listOf(recent, old), libraryBookmarks(all, "vocabulary"))
        assertEquals(listOf(song), libraryBookmarks(all, "song"))
        assertEquals(listOf(note), libraryBookmarks(all, "grammar"))
        assertTrue(libraryBookmarks(all, "sentences").isEmpty())
        assertEquals(listOf(old), libraryBookmarks(all - recent, "vocabulary"))
    }
    // Studio 1.0.74: grammar, notes and sentences & expressions are three tabs; a ReeView scene note sits with the notes.
    @Test fun notesAndSentencesAreTheirOwnTabsNewestFirst() {
        val songNote = Bookmark("song-a", "notes", "culture-1", 10)
        val sceneNote = Bookmark("film-a", "reeview-note", "c-1:n-1", 30)
        val idiom = Bookmark("song-a", "sentences", "one-step", 20)
        val grammar = Bookmark("song-a", "grammar", "keep-object", 40)
        val all = listOf(songNote, sceneNote, idiom, grammar)
        assertEquals(listOf(sceneNote, songNote), libraryBookmarks(all, "notes"))
        assertEquals(listOf(idiom), libraryBookmarks(all, "sentences"))
        assertEquals(listOf(grammar), libraryBookmarks(all, "grammar"))
    }
}
