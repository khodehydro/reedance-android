package com.hydro.reedance.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import com.hydro.reedance.domain.ClassAudio
import com.hydro.reedance.domain.ClassSegment
import com.hydro.reedance.domain.ClassTiming
import com.hydro.reedance.domain.ClassTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Song class audio (SONG_CLASS_FA.md §5.2, §5.8, §12.6): three players — teacher, model and the song. Every call
 * runs on the main thread (the engine coroutine is launched from Compose).
 *
 * - Segments are clipped from their own file with exact seeking (MP3 index seeking, [SeekParameters.EXACT]),
 *   which keeps them within the ±30 ms the contract asks for; the next `say` is prepared ahead ([prepare]).
 * - The user speed applies to `say` only, with pitch kept (ExoPlayer's Sonic time stretch), and at once — also to the
 *   segment that is playing; the song plays at 1× with a 150 ms fade-in and a 300 ms fade-out.
 * - Board taps have their own player, so a tap works while the class is held in the middle of a segment (that
 *   segment's player keeps its place); the screen cancels a tap before starting the next one.
 * - [paused] is the whole-class pause: playing clips stop where they are and pause countdowns stop counting.
 * - Audio focus loss and unplugged headphones call [onInterrupted] (the screen pauses the class).
 */
internal class ExoClassAudio(context: Context, teacherFile: File, modelFile: File, private val songFile: File) : ClassAudio {
    private val app = context.applicationContext
    val paused = MutableStateFlow(false)
    val speed = MutableStateFlow(1f)
    var onInterrupted: () -> Unit = {}

    private data class Clip(val file: File, val startMs: Long, val endMs: Long?)

    private val files = mapOf(ClassTrack.Teacher to teacherFile, ClassTrack.Model to modelFile)
    private val speech = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build()
    private val music = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
    private val players = mapOf(ClassTrack.Teacher to player(speech), ClassTrack.Model to player(speech))
    private val songPlayer = player(music)
    private val tapPlayer = player(speech)
    private val loaded = HashMap<ExoPlayer, Clip>()
    private val busy = HashSet<ExoPlayer>()

    // Media3 marks the extractor flags, constant-bitrate seeking and exact seek parameters as unstable API.
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun player(attributes: AudioAttributes): ExoPlayer {
        val extractors = DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
            .setConstantBitrateSeekingEnabled(true)
        return ExoPlayer.Builder(app).setMediaSourceFactory(DefaultMediaSourceFactory(app, extractors)).build().apply {
            // Focus is requested once for the whole class below; three players asking separately would steal it from each other.
            setAudioAttributes(attributes, false)
            setSeekParameters(SeekParameters.EXACT)
        }
    }

    private val audioManager = app.getSystemService(AudioManager::class.java)
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { change -> if(change < 0) onInterrupted() }
        .build()
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if(intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) onInterrupted()
        }
    }
    private var started = false

    fun start() {
        if(started) return
        started = true
        audioManager?.requestAudioFocus(focusRequest)
        ContextCompat.registerReceiver(app, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun release() {
        if(started) {
            audioManager?.abandonAudioFocusRequest(focusRequest)
            runCatching { app.unregisterReceiver(noisy) }
            started = false
        }
        (players.values + songPlayer + tapPlayer).forEach { it.release() }
        loaded.clear(); busy.clear()
    }

    private fun load(player: ExoPlayer, clip: Clip) {
        if(loaded[player] == clip && player.playbackState != Player.STATE_IDLE) { player.seekTo(0); return }
        val config = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(clip.startMs)
            .setEndPositionMs(clip.endMs ?: C.TIME_END_OF_SOURCE).build()
        player.setMediaItem(MediaItem.Builder().setUri(Uri.fromFile(clip.file)).setClippingConfiguration(config).build())
        player.prepare()
        loaded[player] = clip
    }

    /**
     * Plays [clip] to its end; follows [paused] and [rate] (null = 1×) while it plays; a broken clip is skipped rather
     * than stopping the class.
     */
    private suspend fun play(player: ExoPlayer, clip: Clip, rate: StateFlow<Float>?, fade: Boolean, followPause: Boolean = true) {
        busy += player
        val ended = CompletableDeferred<Unit>()
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if(state == Player.STATE_ENDED) ended.complete(Unit) }
            override fun onPlayerError(error: PlaybackException) { ended.complete(Unit) }
        }
        try {
            load(player, clip)
            player.playbackParameters = PlaybackParameters(rate?.value ?: 1f)
            player.volume = if(fade) 0f else 1f
            player.addListener(listener)
            coroutineScope {
                val gate = launch {
                    if(followPause) paused.collect { hold -> if(hold) player.pause() else player.play() } else player.play()
                }
                val rateFollower = rate?.let { flow -> launch { flow.collect { player.playbackParameters = PlaybackParameters(it) } } }
                val fader = if(fade) launch {
                    while(true) {
                        val position = player.currentPosition
                        val length = clip.endMs?.let { it - clip.startMs } ?: player.duration.takeIf { it != C.TIME_UNSET }
                        val fadeIn = (position.toFloat() / ClassTiming.SONG_FADE_IN_MS).coerceIn(0f, 1f)
                        val fadeOut = length?.let { ((it - position).toFloat() / ClassTiming.SONG_FADE_OUT_MS).coerceIn(0f, 1f) } ?: 1f
                        player.volume = minOf(fadeIn, fadeOut)
                        delay(16)
                    }
                } else null
                ended.await()
                gate.cancel(); rateFollower?.cancel(); fader?.cancel()
            }
        } finally {
            withContext(NonCancellable) {
                player.removeListener(listener)
                player.pause()
                busy -= player
            }
        }
    }

    override suspend fun say(segment: ClassSegment) {
        val player = players.getValue(segment.track)
        play(player, Clip(files.getValue(segment.track), segment.startMs, segment.endMs), speed, fade = false)
    }

    override suspend fun song(fromMs: Long, toMs: Long?) = play(songPlayer, Clip(songFile, fromMs, toMs), null, fade = true)

    override suspend fun sleep(ms: Long, progress: (Float) -> Unit) {
        var elapsed = 0L
        var last = SystemClock.uptimeMillis()
        progress(0f)
        while(elapsed < ms) {
            if(paused.value) { paused.first { !it }; last = SystemClock.uptimeMillis() }
            delay(minOf(32L, ms - elapsed))
            val now = SystemClock.uptimeMillis()
            if(!paused.value) elapsed += now - last
            last = now
            progress((elapsed.toFloat() / ms).coerceAtMost(1f))
        }
    }

    override fun prepare(segment: ClassSegment) {
        val player = players.getValue(segment.track)
        if(player in busy) return
        val clip = Clip(files.getValue(segment.track), segment.startMs, segment.endMs)
        if(loaded[player] != clip) load(player, clip)
    }

    /**
     * A tap on a board element while the class stands still (§5.8): plays even when the class is paused, also in the
     * middle of a segment of the same voice (the tap player is separate). One tap at a time: the caller cancels and
     * joins the previous tap first.
     */
    suspend fun tapSegment(segment: ClassSegment) {
        tapPlayer.setAudioAttributes(speech, false)
        play(tapPlayer, Clip(files.getValue(segment.track), segment.startMs, segment.endMs), speed, fade = false, followPause = false)
    }

    suspend fun tapSong(fromMs: Long, toMs: Long?) {
        tapPlayer.setAudioAttributes(music, false)
        play(tapPlayer, Clip(songFile, fromMs, toMs), null, fade = true, followPause = false)
    }
}
