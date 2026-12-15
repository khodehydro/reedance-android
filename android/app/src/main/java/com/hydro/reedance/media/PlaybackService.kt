package com.hydro.reedance.media

import android.content.Context
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var lyricsOverlay: PlaybackLyricsOverlay? = null
    private var session: MediaSession? = null
    override fun onCreate() {
        super.onCreate()
        SongEqualizer.ensureLoaded(this)
        // Songs only: this player's audio sink runs the equalizer (Settings → Equalizer); every other sound in the app
        // has its own player without it.
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf<AudioProcessor>(SongEqualizerProcessor()))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
        }
        session = MediaSession.Builder(this, ExoPlayer.Builder(this, renderers).build().apply {
            setAudioAttributes(androidx.media3.common.AudioAttributes.Builder().setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            setHandleAudioBecomingNoisy(true)
            // The Player tab's queue: the next song is prepared and its first 10 s buffered while this one plays, so
            // «بعدی» (or the end of a song) starts at once. (Media3 preloads forward only; AppModel warms the previous.)
            preloadConfiguration = ExoPlayer.PreloadConfiguration(10_000_000L)
        }).build()
        session?.let { lyricsOverlay = PlaybackLyricsOverlay(this, it.player) }
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
    override fun onDestroy() {
        lyricsOverlay?.close()
        lyricsOverlay = null
        session?.let { it.player.release(); it.release() }
        session = null
        super.onDestroy()
    }
}
