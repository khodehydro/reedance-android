package com.hydro.reedance

import org.junit.Assert.*
import org.junit.Test

/** The crash report sent from the app (CrashLog): the failing line and its causes, the time in UTC, bounded size. */
class CrashLogTest {
    private fun fail(): Nothing = throw IllegalStateException("inner", IllegalArgumentException("root cause"))

    @Test fun reportKeepsTheTraceAndItsCauses() {
        val error = runCatching { fail() }.exceptionOrNull()!!
        val text = CrashLog.report("main", error, 0L, app = "0.1.11 (12) debug", device = "Test phone, Android 14 (API 34)")
        assertTrue(text, text.startsWith("Reedance crash report\nTime: 1970-01-01 00:00:00 UTC\n"))
        assertTrue(text, "App: 0.1.11 (12) debug" in text)
        assertTrue(text, "Device: Test phone, Android 14 (API 34)" in text)
        assertTrue(text, "Thread: main" in text)
        assertTrue(text, "java.lang.IllegalStateException: inner" in text)
        assertTrue(text, "Caused by: java.lang.IllegalArgumentException: root cause" in text)
        // The line that threw, so the bug can be found from the report alone.
        assertTrue(text, "CrashLogTest.fail(CrashLogTest.kt:" in text)
    }

    // printStackTrace recurses once per cause (a StackOverflowError on a long chain): the report must not crash.
    @Test fun aRunawayCauseChainIsBounded() {
        var error: Throwable = RuntimeException("deep")
        repeat(20_000) { error = RuntimeException("level $it", error) }
        val text = CrashLog.report("worker", error, 0L, app = "a", device = "d")
        assertTrue(text.length <= CrashLog.MAX_CHARS + 20)
        assertTrue(text, "java.lang.RuntimeException: level 19999" in text)
        assertTrue(text, text.endsWith("… more causes\n") || text.endsWith("… (cut)"))
    }

    @Test fun aCycleInTheCausesEnds() {
        val a = IllegalStateException("a"); val b = IllegalStateException("b", a)
        a.initCause(b)
        val text = CrashLog.report("main", b, 0L, app = "a", device = "d")
        assertEquals(1, Regex("Caused by: java.lang.IllegalStateException: a").findAll(text).count())
    }
}
