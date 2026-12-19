package com.hydro.reedance.ui

import android.content.Context
import android.media.SoundPool
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.hydro.reedance.R
import com.hydro.reedance.domain.VoiceTiming
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * The teacher voices player (SONG_VOICES_FA.md §6, Studio 1.0.76): one ExoPlayer for the song's **one take**
 * `voice.<ext>`, which narrates every box in order; main thread only. There are no per-box files and no cutting: the
 * tab plays the take from wherever the learner puts it, and «دوباره گوش بده» seeks to the box's `replayFromMs`.
 *
 * It asks for audio focus like the song player does, so starting the take pauses the song and starting the song pauses
 * the take; a focus loss and unplugged headphones pause it (ExoPlayer's own handling). The screen pauses it when the app
 * goes to the background.
 */
internal class VoicePlayer(context: Context) {
    data class State(val playWhenReady: Boolean = false, val playing: Boolean = false, val ended: Boolean = false,
        val positionMs: Long = 0, val durationMs: Long = 0, val failed: Boolean = false)

    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    /** The take reached its end (not a pause). */
    var onEnded: () -> Unit = {}
    private var file: File? = null
    private var declaredMs = 0L
    private var ticker: Job? = null

    private val player = ExoPlayer.Builder(app).build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        setHandleAudioBecomingNoisy(true)
        addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { publish() }
            override fun onPlaybackStateChanged(state: Int) {
                if(state == Player.STATE_ENDED) { publish(); onEnded() }
            }
            override fun onPlayerError(error: PlaybackException) { _state.value = _state.value.copy(playWhenReady = false, playing = false, failed = true) }
        })
    }

    private fun publish() {
        val ended = player.playbackState == Player.STATE_ENDED
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: _state.value.durationMs
        _state.value = _state.value.copy(playWhenReady = player.playWhenReady && !ended, playing = player.isPlaying, ended = ended,
            positionMs = if(ended) duration else player.currentPosition.coerceAtLeast(0), durationMs = duration)
        if(player.isPlaying && ticker?.isActive != true) ticker = scope.launch {
            while(isActive && player.isPlaying) { _state.value = _state.value.copy(positionMs = player.currentPosition.coerceAtLeast(0)); delay(200) }
        }
    }

    /** Hands the take file to the player (once per installed pack): [durationMs] is the length the lesson declares. */
    fun load(source: File, durationMs: Long) {
        if(file == source && player.playbackState != Player.STATE_IDLE) { declaredMs = durationMs; return }
        file = source
        declaredMs = durationMs
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(source)))
        player.prepare()
        _state.value = State(durationMs = durationMs)
    }

    /** Plays the take from [fromMs], or from where it stood (the start when it had ended). */
    fun play(fromMs: Long? = null) {
        if(file == null) return
        if(fromMs != null) player.seekTo(fromMs.coerceIn(0, player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
        else if(player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.play()
        _state.value = _state.value.copy(playWhenReady = true, ended = false, failed = false)
    }

    fun toggle(fromMs: Long? = null) { if(_state.value.playWhenReady) pause() else play(fromMs) }

    fun pause() { player.pause(); publish() }

    fun seek(ms: Long) { player.seekTo(ms.coerceIn(0, _state.value.durationMs.coerceAtLeast(1))); publish() }

    /** The length to show: the player's own when it knows it, else the lesson's. */
    fun declaredDuration(actual: Long): Long = if(actual > 0) actual else declaredMs

    fun release() { scope.cancel(); player.release() }
}

/** Two short feedback sounds (§6.8): a soft chime for a right answer and a low tone for a miss; quieter under the teacher. */
internal class VoiceFeedbackSounds(context: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(android.media.AudioAttributes.Builder()
        .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val right = pool.load(context.applicationContext, R.raw.voice_correct, 1)
    private val miss = pool.load(context.applicationContext, R.raw.voice_wrong, 1)

    fun play(correct: Boolean, underVoice: Boolean) {
        val volume = if(underVoice) VoiceTiming.FEEDBACK_VOLUME_UNDER_VOICE else VoiceTiming.FEEDBACK_VOLUME
        pool.play(if(correct) right else miss, volume, volume, 1, 0, 1f)
    }

    fun release() = pool.release()
}
