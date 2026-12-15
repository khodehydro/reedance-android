package com.hydro.reedance.media

import android.os.Bundle
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.session.SessionCommand

/**
 * "Pause exactly at the end of this line" (repeat line, slow line, «گوش بده و کامل کن»). The app's MediaController only
 * sees an estimated position over IPC and sends its pause a little late, so the next line could slip out. Instead it
 * sends this command once and the song's ExoPlayer pauses itself: a [PlayerMessage] at that position, delivered by the
 * playback loop as the sound reaches it. It stays armed (not deleted after delivery), so a repeated line that seeks
 * back and plays again stops at the same place every round, until the app clears it.
 */
object LineStop {
    const val ACTION = "com.hydro.reedance.LINE_STOP"
    /** Where to pause in the current song, in ms; [NONE] clears the stop. */
    const val KEY_AT = "stopAtMs"
    const val NONE = -1L
    val command = SessionCommand(ACTION, Bundle.EMPTY)
    fun args(atMs: Long) = Bundle().apply { putLong(KEY_AT, atMs) }
}

/** The armed stop of [PlaybackService]'s player (on its application thread). */
@androidx.annotation.OptIn(UnstableApi::class)
internal class LineStopper(private val player: ExoPlayer) {
    private var message: PlayerMessage? = null

    fun set(atMs: Long) {
        clear()
        if(atMs < 0 || player.currentMediaItemIndex < 0) return
        message = player.createMessage { _, _ -> player.pause() }
            .setLooper(player.applicationLooper)
            .setPosition(player.currentMediaItemIndex, atMs)
            .setDeleteAfterDelivery(false)
            .send()
    }

    fun clear() {
        message?.cancel()
        message = null
    }
}
