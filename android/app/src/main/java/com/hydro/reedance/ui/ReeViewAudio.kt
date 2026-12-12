package com.hydro.reedance.ui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

/**
 * A sentence being heard: its card clip, its time range in the clip and the speed (1 or 0.75). [play] differs per tap,
 * so «تکرار» restarts the same sentence.
 */
internal data class ReeViewSentence(val lineId: String, val clip: File, val startMs: Long, val endMs: Long, val speed: Float = 1f, val play: Int = 0)

/**
 * One sentence of a card, heard alone (REEVIEW_ANDROID_FA.md §10.6): a copy of [ClippedPlayback] with the video track
 * disabled (the film's own audio only, D7) and a speed. [ClipPlaybackOwner] keeps one sentence, one song card clip or
 * one ReeTalk turn playing at a time; [beforePlay] pauses the song and the card's video.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable internal fun ReeViewSentenceAudio(sentence: ReeViewSentence, beforePlay: () -> Unit, onEnd: () -> Unit, onError: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val pause = rememberUpdatedState(beforePlay)
    val ended = rememberUpdatedState(onEnd)
    val failed = rememberUpdatedState(onError)
    DisposableEffect(context, lifecycle, sentence) {
        var player: ExoPlayer? = null
        val release = { player?.release(); player = null }
        val stop: () -> Unit = { release(); ended.value() }
        val observer = LifecycleEventObserver { _, event ->
            if(event == Lifecycle.Event.ON_PAUSE) {
                ClipPlaybackOwner.release(stop)
                stop()
            }
        }
        lifecycle.addObserver(observer)
        if(!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) ended.value()
        else try {
            ClipPlaybackOwner.claim(stop)
            pause.value()
            val preview = ExoPlayer.Builder(context).build().also { player = it }
            // Sentence = the film's own audio only: no video decoder, no surface (REEVIEW_ANDROID_FA.md D7).
            preview.trackSelectionParameters = preview.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
            preview.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            preview.setPlaybackSpeed(sentence.speed)
            preview.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) { if(state == Player.STATE_ENDED) ended.value() }
                override fun onPlayerError(error: PlaybackException) { failed.value() }
            })
            preview.setMediaItem(dialogueMediaItem(sentence.clip, sentence.startMs, sentence.endMs))
            preview.prepare()
            preview.play()
        } catch(_: Exception) {
            ClipPlaybackOwner.release(stop)
            release()
            failed.value()
        }
        onDispose {
            lifecycle.removeObserver(observer)
            ClipPlaybackOwner.release(stop)
            release()
        }
    }
}
