package com.hydro.reedance.ui

import android.content.Context

/**
 * The story reader's last text size and paper (background), shared by every story and kept
 * across app restarts. Only these two settings are remembered.
 */
internal class StoryReaderPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("story_reader", Context.MODE_PRIVATE)

    /** 0 small, 1 medium (default), 2 large. */
    val fontIndex: Int get() = prefs.getInt(FONT, 1).coerceIn(0, 2)
    /** 0 white (default), 1 sepia, 2 dark gray. */
    val paperIndex: Int get() = prefs.getInt(PAPER, 0).coerceIn(0, 2)

    fun save(fontIndex: Int, paperIndex: Int) {
        if(fontIndex == this.fontIndex && paperIndex == this.paperIndex) return
        prefs.edit().putInt(FONT, fontIndex).putInt(PAPER, paperIndex).apply()
    }

    private companion object {
        const val FONT = "fontIndex"
        const val PAPER = "paperIndex"
    }
}
