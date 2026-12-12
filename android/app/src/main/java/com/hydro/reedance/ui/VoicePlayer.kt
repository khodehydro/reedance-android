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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * The teacher voices player (SONG_VOICES_FA.md §6.8): one ExoPlayer for the box files, main thread only.
 *
 * It asks for audio focus like the song player does, so starting a box voice pauses the song and starting the song
 * pauses the box voice; a focus loss and unplugged headphones pause it (ExoPlayer's own handling). The screen pauses it
 * when the app goes to the background.
 */
internal class VoicePlayer(context: Context) {
    data class State(val boxId: String? = null, val playWhenReady: Boolean = false, val playing: Boolean = false, val ended: Boolean = false,
        val positionMs: Long = 0, val durationMs: Long = 0, val failed: Boolean = false)

    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    /** A box voice reached its end (not a pause, not another box). */
    var onEnded: (String) -> Unit = {}
    private var file: File? = null
    private var ticker: Job? = null

    private val player = ExoPlayer.Builder(app).build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        setHandleAudioBecomingNoisy(true)
        addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { publish() }
            override fun onPlaybackStateChanged(state: Int) {
                if(state == Player.STATE_ENDED) _state.value.boxId?.let { id -> publish(); onEnded(id) }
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

    /** Plays [boxId] from [fromMs] (null: where it stood, or from the start when it had ended or is another box). */
    fun play(boxId: String, source: File, durationMs: Long, fromMs: Long? = null) {
        if(_state.value.boxId != boxId || file != source || player.playbackState == Player.STATE_IDLE) {
            file = source
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(source)))
            player.prepare()
            _state.value = State(boxId = boxId, durationMs = durationMs)
            player.seekTo(fromMs ?: 0)
        } else if(fromMs != null) player.seekTo(fromMs)
        else if(player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.play()
        _state.value = _state.value.copy(boxId = boxId, playWhenReady = true, ended = false, failed = false)
    }

    fun toggle(boxId: String, source: File, durationMs: Long) {
        if(_state.value.boxId == boxId && _state.value.playWhenReady) pause() else play(boxId, source, durationMs)
    }

    fun pause() { player.pause(); publish() }

    fun seek(boxId: String, source: File, durationMs: Long, ms: Long) {
        if(_state.value.boxId != boxId) { play(boxId, source, durationMs, ms); pause(); return }
        player.seekTo(ms.coerceIn(0, durationMs)); publish()
    }

    /** «پخش همه»: plays one box; true when it reached its end, false when it was paused, failed or replaced. */
    suspend fun playToEnd(boxId: String, source: File, durationMs: Long): Boolean {
        play(boxId, source, durationMs, 0)
        val last = state.first { it.boxId != boxId || it.ended || !it.playWhenReady || it.failed }
        return last.boxId == boxId && last.ended
    }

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
