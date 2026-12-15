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
        val intent = SongShortcut.launchIntent(context, "selena-gomez-come-get-it")
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals("selena-gomez-come-get-it", SongShortcut.songId(intent))
        assertNull(SongShortcut.songId(Intent(Intent.ACTION_MAIN).setData(intent.data)))
        for(path in listOf("/selena-gomez-come-get-it/other", "/%2E%2E", "/selena-gomez-come-get-it?autoplay=true", "/selena-gomez-come-get-it/")) {
            assertNull(SongShortcut.songId(Intent(intent).setData(Uri.parse("reedance://song$path"))))
        }
    }
}
