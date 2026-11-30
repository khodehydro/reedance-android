package com.hydro.reedance

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SongShortcutTest {
    @Test fun shortcutOpensExplicitActivityWithOnlyTheSongId() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = SongShortcut.launchIntent(context, "gulum-2")
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals("gulum-2", SongShortcut.songId(intent))
        assertNull(SongShortcut.songId(Intent(Intent.ACTION_MAIN).setData(intent.data)))
        for(path in listOf("/gulum-2/other", "/%2E%2E", "/gulum-2?autoplay=true", "/gulum-2/")) {
            assertNull(SongShortcut.songId(Intent(intent).setData(Uri.parse("reedance://song$path"))))
        }
    }
}
