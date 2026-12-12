package com.hydro.reedance

import com.hydro.reedance.data.*
import org.junit.Assert.*
import org.junit.Test

class ReeViewProgressTest {
    private class Memory : ReeViewKeyValue {
        val sets = HashMap<String, Set<String>>(); val strings = HashMap<String, String>()
        override fun stringSet(key: String) = sets[key] ?: emptySet()
        override fun string(key: String) = strings[key]
        override fun putStringSet(key: String, value: Set<String>) { sets[key] = value }
        override fun putString(key: String, value: String) { strings[key] = value }
        override fun remove(keys: Collection<String>) { keys.forEach { sets.remove(it); strings.remove(it) } }
        override fun keys(): Set<String> = sets.keys + strings.keys
    }

    @Test fun practicedNeedsTheCurrentQuestionCount() {
        val memory = Memory(); val progress = ReeViewProgress(memory)
        assertFalse(progress.isPracticed("en-a", "c-1", 3))
        progress.practiced("en-a", "c-1", 2, 3, 3)
        assertEquals("2/3/3", memory.strings["en-a.practiced.c-1"])
        assertEquals(ReeViewPractice(2, 3, 3), progress.practice("en-a", "c-1"))
        assertTrue(progress.isPracticed("en-a", "c-1", 3))
        // An update changed the number of questions: practice again.
        assertFalse(progress.isPracticed("en-a", "c-1", 4))
        assertFalse(progress.isPracticed("en-a", "c-2", 3))
        assertNull(ReeViewPractice.decode("2/3"))
        assertNull(ReeViewPractice.decode("a/b/c"))
    }

    @Test fun watchedLastAndRestart() {
        val memory = Memory(); val progress = ReeViewProgress(memory)
        progress.markWatched("en-a", "c-1"); progress.markWatched("en-a", "c-1"); progress.markWatched("en-a", "c-3")
        progress.opened("en-a", "c-3")
        progress.practiced("en-a", "c-1", 1, 1, 1)
        progress.markWatched("en-b", "c-1"); progress.opened("en-b", "c-1"); progress.practiced("en-b", "c-1", 1, 1, 1)
        assertEquals(setOf("c-1", "c-3"), progress.watched("en-a"))
        assertEquals("c-3", progress.last("en-a"))
        progress.restart("en-a")
        assertEquals(emptySet<String>(), progress.watched("en-a"))
        assertNull(progress.last("en-a"))
        assertNull(progress.practice("en-a", "c-1"))
        // Other films are untouched.
        assertEquals(setOf("c-1"), progress.watched("en-b"))
        assertEquals("c-1", progress.last("en-b"))
        assertNotNull(progress.practice("en-b", "c-1"))
    }
}
