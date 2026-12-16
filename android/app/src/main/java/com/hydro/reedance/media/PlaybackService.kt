package com.hydro.reedance.media

import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var lyricsOverlay: PlaybackLyricsOverlay? = null
    private var session: MediaSession? = null
    private var lineStop: LineStopper? = null
    private val scope = kotlinx.coroutines.MainScope()
    override fun onCreate() {
        super.onCreate()
        com.hydro.reedance.AppLog.i("player", "service created")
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
        // An MP3 is seeked by an index built as it is read, so a seek lands on the exact millisecond: a repeated line starts
        // where it starts and the position (lyrics, the line's stop) matches what is heard. A VBR file's header table
        // alone can be off by part of a second.
        val extractors = DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
            .setConstantBitrateSeekingEnabled(true)
        val exo = ExoPlayer.Builder(this, renderers).setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors)).build().apply {
            setAudioAttributes(androidx.media3.common.AudioAttributes.Builder().setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            setHandleAudioBecomingNoisy(true)
            // The Player tab's queue: the next song is prepared and its first 10 s buffered while this one plays, so
            // «بعدی» (or the end of a song) starts at once. (Media3 preloads forward only; AppModel warms the previous.)
            preloadConfiguration = ExoPlayer.PreloadConfiguration(10_000_000L)
        }
        val stopper = LineStopper(exo).also { lineStop = it }
        // Another song: the line stop belonged to the previous one.
        exo.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { stopper.clear() }
        })
        session = MediaSession.Builder(this, exo).setCallback(object : MediaSession.Callback {
            // Only the app itself may arm a line stop (LineStop.kt); the notification and others get the usual commands.
            override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                if(controller.packageName != packageName) return super.onConnect(session, controller)
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(LineStop.command).build())
                    .build()
            }
            override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand,
                args: Bundle): ListenableFuture<SessionResult> {
                if(customCommand.customAction != LineStop.ACTION) return super.onCustomCommand(session, controller, customCommand, args)
                stopper.set(args.getLong(LineStop.KEY_AT, LineStop.NONE))
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }).build()
        session?.let { lyricsOverlay = PlaybackLyricsOverlay(this, it.player) }
        // Premium content never plays without the subscription, even with no screen open (the notification, a headset):
        // at the end it stops and its notification goes (PREMIUM_ACCESS_ANDROID_FA.md §9.2). Only packs with a recorded
        // Premium tier count: the phone's own songs are never touched.
        val access = com.hydro.reedance.install.ContentAccessStore.get(this)
        fun lockedNow(): Boolean {
            val id = exo.currentMediaItem?.mediaId ?: return false
            val key = if(com.hydro.reedance.domain.isReeViewSongId(id))
                com.hydro.reedance.domain.reeViewAccessKey(com.hydro.reedance.domain.reeViewMovieId(id)) else id
            return !com.hydro.reedance.domain.PremiumEntitlement.active.value &&
                access.recorded(key)?.tier == com.hydro.reedance.domain.AccessTier.PREMIUM
        }
        fun stopLocked() { if(lockedNow()) { exo.pause(); exo.clearMediaItems() } }
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { if(isPlaying) stopLocked() }
        })
        scope.launch { com.hydro.reedance.domain.PremiumEntitlement.active.collect { stopLocked() } }
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
    override fun onDestroy() {
        com.hydro.reedance.AppLog.i("player", "service destroyed")
        scope.cancel()
        lyricsOverlay?.close()
        lyricsOverlay = null
        lineStop?.clear()
        lineStop = null
        session?.let { it.player.release(); it.release() }
        session = null
        super.onDestroy()
    }
}
