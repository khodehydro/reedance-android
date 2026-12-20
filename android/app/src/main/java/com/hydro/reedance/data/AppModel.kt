package com.hydro.reedance.data

import android.app.Application
import android.content.ComponentName
import androidx.work.*
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import androidx.media3.common.*
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.core.content.ContextCompat
import com.google.common.util.concurrent.ListenableFuture
import com.google.gson.*
import com.hydro.reedance.BuildConfig
import com.hydro.reedance.domain.*
import com.hydro.reedance.media.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ActivePlayback(val songId: String, val title: String, val artist: String, val coverPath: String?, val coverUrl: String = "")
data class InstallTransferProgress(val phase: String, val bytes: Long, val totalBytes: Long) {
    val fraction: Float? get() = totalBytes.takeIf { it > 0 }?.let { (bytes.toFloat() / it).coerceIn(0f, 1f) }
}

/** [gamesOnly]: the model of a full-screen game activity (GameActivity) — settings and the catalog only. */
class AppModel @JvmOverloads constructor(app: Application, private val gamesOnly: Boolean = false): AndroidViewModel(app) {
    private val database = LearningDatabase.get(app)
    val dao = database.learning()
    private val content = LocalContentRepository(app, dao)
    /** The tier recorded from each installed pack (PREMIUM_ACCESS_ANDROID_FA.md §4.3); after the install it alone decides. */
    internal val contentAccess = com.hydro.reedance.install.ContentAccessStore.get(app)
    /** Media the learner removed to free space (MEDIA_OFFLOAD_ANDROID_FA.md §4); screens follow [MediaOffloadStore.changes]. */
    internal val mediaOffload = com.hydro.reedance.install.MediaOffloadStore.get(app)
    /** The words the learner typed in themselves (no song): their text, in a small JSON file next to the other stores. */
    internal val manualWords = ManualWordsStore.get(app)
    /** ReeView films (REEVIEW_ANDROID_FA.md §7): installed packs under filesDir/reeview, never in Room (D1). */
    internal val reeView = com.hydro.reedance.install.ReeViewInstaller(app)
    private val appContext: android.content.Context = app
    /** The bundled ReeView catalog's films (all languages), for access and titles outside the ReeView screen. */
    /** An installed film: the tier recorded from its pack (A-5); otherwise the catalog's. */
    internal fun reeViewPremium(film: com.hydro.reedance.install.ReeViewFilm): Boolean =
        contentAccess.recorded(com.hydro.reedance.domain.reeViewAccessKey(film.movieId))?.let { it.tier == com.hydro.reedance.domain.AccessTier.PREMIUM } ?: film.premium
    internal fun reeViewFilm(movieId: String): com.hydro.reedance.install.ReeViewFilm? =
        com.hydro.reedance.install.ReeViewCatalogAsset.films(appContext).firstOrNull { it.movieId == movieId }
    private val libraryContent = LibraryContentLoader(dao, content) { movieId -> reeView.installed(movieId)?.film }
    internal fun cachedLibraryItem(mark: Bookmark) = libraryContent.cached(mark)
    internal suspend fun libraryItem(mark: Bookmark) = libraryContent.load(mark)

    val installedIds = dao.installedIds().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val activity = ActivityRepository(app)
    val activityDays = activity.days.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    private var activityJob: Job? = null
    fun foregroundActivity(active: Boolean) {
        val previous = activityJob
        previous?.cancel()
        if(active) activityJob = viewModelScope.launch {
            previous?.join()
            var stamp = SystemClock.elapsedRealtime()
            var wall = System.currentTimeMillis()
            suspend fun flush() {
                val end = SystemClock.elapsedRealtime()
                activity.add(wall, end - stamp)
                stamp = end
                wall = System.currentTimeMillis()
            }
            try { while(true) { delay(5_000); flush() } } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { showNotice("ذخیره فعالیت ناموفق / Activity save failed") } finally { withContext(NonCancellable) { try { flush() } catch(_: Exception) { showNotice("ذخیره فعالیت ناموفق / Activity save failed") } } }
        }
    }
    /**
     * True once the stored settings have been read. A flag of its own: waiting on [settings] for it would never end when
     * the stored settings equal the defaults (a fresh install), because a StateFlow does not emit an equal value, so the
     * splash would stay forever.
     */
    private val settingsLoaded = MutableStateFlow(false)
    private val StartupWaitMs = 4_000L
    val preferences = SettingsRepository(app)
    // A storage error must not keep the splash up either: the defaults are used and start-up goes on.
    val settings = preferences.flow.onEach { settingsLoaded.value = true }.catch { settingsLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Settings())
    val ready = MutableStateFlow(false)
    val catalog = MutableStateFlow<List<JsonObject>>(emptyList())
    val artists = MutableStateFlow<List<JsonObject>>(emptyList())
    /** Home's pull to refresh: true while [refreshContent] runs. */
    val refreshing = MutableStateFlow(false)
    /** Bumped after each refresh, so content read outside the model (Home's films) is read again. */
    val contentRevision = MutableStateFlow(0)
    /**
     * Pull to refresh on Home: asks the content server for what is new ([LocalContentRepository.syncRemote]; nothing
     * to fetch until the server is connected), then rebuilds the catalog and the artists from the device. One at a time.
     */
    fun refreshContent() {
        if(refreshing.value) return
        refreshing.value = true
        viewModelScope.launch {
            val started = android.os.SystemClock.elapsedRealtime()
            try {
                content.syncRemote()
                coroutineScope {
                    val songs = async { content.catalog() }
                    val registered = async { content.artists() }
                    catalog.value = songs.await()
                    artists.value = registered.await()
                }
                contentRevision.value++
            } catch(cancelled: CancellationException) { throw cancelled }
            catch(_: Exception) { showNotice("به‌روزرسانی ناموفق بود / Could not refresh") }
            finally {
                // Keep the spinner up briefly even when everything is local, so the gesture visibly did something.
                try { delay((MinRefreshMs - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(0)) }
                finally { refreshing.value = false }
            }
        }
    }
    private val languageSongIds = combine(catalog, settings) { songs, prefs ->
        songs.filter { it.s("language") == prefs.targetLanguage }.map { it.s("id") }.toSet()
    }
    // ReeView marks (`reeview:<movieId>`) belong to the film's language (§9.3).
    val bookmarks = combine(dao.bookmarks(), languageSongIds, settings) { rows, ids, prefs ->
        rows.filter { it.songId in ids || isReeViewSongId(it.songId) && reeViewLanguage(it.songId) == prefs.targetLanguage }
    }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    // Song cards of the current language, plus the 504 Essential Words cards while English is selected.
    val reviews = combine(dao.reviews(), languageSongIds, settings) { rows, ids, prefs ->
        rows.filter { it.songId in ids || isManualSongId(it.songId) ||
            prefs.targetLanguage == EssentialWordsLanguage && isEssentialSongId(it.songId) ||
            isReeViewSongId(it.songId) && reeViewLanguage(it.songId) == prefs.targetLanguage }
    }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** The learner's own words, oldest first (the sheet that adds and lists them). */
    val manualWordList: StateFlow<List<ManualWord>> = manualWords.words
    val resultCount = combine(dao.results(), languageSongIds) { rows, ids -> rows.count { it.songId in ids } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val lesson = MutableStateFlow<JsonObject?>(null)
    val busy = MutableStateFlow(false)
    /**
     * A short notice at the top of the screen (data/Notices.kt, ui/NoticeBanner.kt). Most of the model's messages report a
     * problem; [kind] says otherwise. A bilingual «فارسی / English» text shows the side of the app language.
     */
    fun showNotice(text: String, kind: NoticeKind = NoticeKind.ERROR) = Notices.show(text, kind)
    /** The last pack install's error (null after a success or a new start): the update card tells a stale host apart. */
    val lastInstallError = MutableStateFlow<String?>(null)
    /**
     * Song id → whether the host serves another pack than the installed one (a HEAD request, [checkSongHost]). Absent:
     * not checked yet or unknown (offline), which shows no update.
     */
    val songHostChanged = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private var songHostCheck: Job? = null
    /** Asks the host whether [songId] has a new pack (the song page does when it opens); nothing is downloaded. */
    fun checkSongHost(songId: String) {
        songHostCheck?.cancel()
        songHostCheck = viewModelScope.launch {
            val changed = try { com.hydro.reedance.install.PackInstaller(appContext).songHostChanged(songId) }
                catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
            songHostChanged.update { if(changed == null) it - songId else it + (songId to changed) }
        }
    }
    val premiumRequired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val playing = MutableStateFlow(false)
    val activePlayback = MutableStateFlow<ActivePlayback?>(null)
    /** A library voice bookmark asks the song page to open its voices tab at this box (SONG_VOICES_FA.md §6.6). */
    internal val voiceTarget = MutableStateFlow<VoiceTarget?>(null)
    /**
     * A tap on the mini player (the tab behind the navigation bar): the Player tab opens its full player once. Every
     * song of the queue plays from the player, so a tap never opens the song's lesson page.
     */
    internal val playerFullRequest = MutableStateFlow(false)
    internal fun requestPlayerFull() { playerFullRequest.value = true }
    internal fun clearPlayerFullRequest() { playerFullRequest.value = false }
    val position = MutableStateFlow(0L)
    val duration = MutableStateFlow(64000L)
    val started = MutableStateFlow(false)
    val repeat = MutableStateFlow(false)
    val muted = MutableStateFlow(false)
    /** The player's speed (1 normal); a slow line sets it for that line only and puts it back afterwards. */
    val playbackSpeed = MutableStateFlow(1f)
    /** The lyric line being practised on its own: [LinePractice.SLOW] once at [SlowLineSpeed], [LinePractice.LOOP] over and over. */
    val linePractice = MutableStateFlow<LinePractice?>(null)
    // Song content re-renders only at a lyric boundary, not at every progress tick. While playing,
    // a follower wakes exactly at the next line start (see LyricClock) instead of every 500 ms.
    private val activeLine = MutableStateFlow<String?>(null)
    val activeLineId: StateFlow<String?> = activeLine.asStateFlow()
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var speech: Speech? = null
    private val mediaMutex = Mutex()
    private val mutationMutex = Mutex()
    private var playCommand: Job? = null
    private var prepareJob: Job? = null
    private val checkpointPolicy = PlaybackCheckpoint()
    private val checkpoints = Channel<SongPlayback>(Channel.CONFLATED)

    init {
        viewModelScope.launch {
            try {
                if(gamesOnly) {
                    // The main activity has already recovered packs and loaded the rest; a game needs the
                    // catalog (which installed songs feed the word game) and the settings (theme, language).
                    catalog.value = content.catalog()
                    withTimeoutOrNull(StartupWaitMs) { settingsLoaded.first { it } }
                } else {
                    // Nothing slow may hold the splash. Pack clean-up waits for the process-wide install lock (a
                    // download still running in this process, e.g. after clearing the cache, holds it), so it runs on
                    // its own; the catalog (assets) and artists load beside it and fill in if they take longer.
                    viewModelScope.launch {
                        try { withContext(Dispatchers.IO) { com.hydro.reedance.install.PackInstaller(app).recover() } }
                        catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { }
                        // Media offload §4.3: the removed-media records agree with the film folders again.
                        try { reeView.reconcileMedia() } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { }
                        // §4.1: an installed pack with no access record (the app stopped right after activation) gets
                        // one from its own lesson.json; until then it counts as Premium.
                        try { repairContentAccess() } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { }
                    }
                    // A tier recorded or removed: the tiles and every list built from the catalog follow.
                    viewModelScope.launch {
                        merge(contentAccess.changes.drop(1).map { }, mediaOffload.changes.drop(1).map { }).collect {
                            try { catalog.value = content.catalog() } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { }
                        }
                    }
                    val catalogTask = viewModelScope.launch {
                        try { catalog.value = content.catalog() }
                        catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { showNotice("خطا در بارگذاری / Could not load local data") }
                    }
                    val artistsTask = viewModelScope.launch {
                        try { artists.value = content.artists() } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { }
                    }
                    // The theme, language and onboarding state are read before the app is shown (never more than a few
                    // seconds: then the defaults, and the real values follow).
                    withTimeoutOrNull(StartupWaitMs) { settingsLoaded.first { it } }
                    withTimeoutOrNull(StartupWaitMs) { catalogTask.join(); artistsTask.join() }
                }
            } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { showNotice("خطا در بارگذاری / Could not load local data") } finally {
                ready.value = true
                com.hydro.reedance.AppLog.i("model", "ready${if(gamesOnly) " (game)" else ""}: ${catalog.value.size} songs, ${artists.value.size} artists")
            }
        }
        // Cards saved before shared words: link the same word across songs (ReviewGrading.kt) once ready.
        if(!gamesOnly) viewModelScope.launch {
            ready.first { it }
            try { linkSharedReviewWords() } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { }
        }
        // Media3 is main-looper confined. Only sample UI progress while playing AND observed.
        viewModelScope.launch {
            combine(playing, position.subscriptionCount) { active, observers -> active && observers > 0 }
                .distinctUntilChanged().collectLatest { needsProgress ->
                    if(needsProgress) while(isActive) { updateProgress(); delay(500) }
                }
        }
        // Lyric follower. Media3 is main-looper confined and this runs on Main, so reading the
        // controller clock here is safe and cheap (no thread hop between the clock and the UI).
        viewModelScope.launch {
            combine(lesson, playing, activeLine.subscriptionCount.map { it > 0 }.distinctUntilChanged()) { data, active, observed ->
                Triple(data, active, observed)
            }.collectLatest { (data, active, observed) ->
                val lines = data?.a("lyrics").orEmpty().map { it.n("startMs") to it.s("id") }
                // A repeated or slow line keeps the highlight (and the list) on itself: the highlight runs a little
                // ahead of the sound, so near the line's end it would jump to the next line and back every round.
                fun lineAt(ms: Long) = linePractice.value?.lineId?.takeIf { id -> lines.any { it.second == id } }
                    ?: lines.lastOrNull { ms >= it.first }?.second
                if(lines.isEmpty()) { activeLine.value = null; return@collectLatest }
                when {
                    active && observed -> {
                        val boundaries = LyricClock.boundaries(lines.map { it.first })
                        while(isActive) {
                            // Another song playing (the Player tab's queue): this lesson's lines stay still.
                            if(controller?.currentMediaItem?.mediaId.let { it != null && it != data?.s("songId") }) { delay(500); continue }
                            val clock = controller?.takeIf { it.mediaItemCount > 0 }?.currentPosition?.coerceAtLeast(0) ?: position.value
                            val ahead = clock + LyricClock.LeadMs
                            activeLine.value = lineAt(ahead)
                            delay(LyricClock.waitMs(boundaries, ahead))
                        }
                    }
                    // Playing with no song screen observing: do nothing (and keep progress sampling off).
                    active -> Unit
                    // Paused: follow seeks and the final position.
                    else -> position.collect { ms -> activeLine.value = lineAt(ms) }
                }
            }
        }
        // A paid song is Premium as a whole: when the subscription ends, its playback stops and its notification goes
        // (no free part, PREMIUM_ACCESS_ANDROID_FA.md §9.2); one snackbar says so, progress is kept.
        viewModelScope.launch {
            var wasActive = PremiumEntitlement.active.value
            PremiumEntitlement.active.collect { subscribed ->
                val current = controller?.currentMediaItem?.mediaId
                if(!subscribed && current != null && contentPremium(current)) {
                    pause()
                    mediaMutex.withLock { controller?.clearMediaItems() }
                    started.value = false; playing.value = false; activePlayback.value = null
                }
                if(wasActive && !subscribed) showNotice(SubscriptionEndedMessage, NoticeKind.PREMIUM)
                wasActive = subscribed
            }
        }
        viewModelScope.launch {
            playing.collectLatest { active ->
                if(active) while(isActive) { delay(5_000); checkpoint(force = false) }
            }
        }
        // A single conflated writer prevents old playback checkpoints overtaking newer ones.
        viewModelScope.launch(Dispatchers.IO) {
            for(value in checkpoints) {
                try { dao.savePlayback(value) } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { showNotice("ذخیرهٔ موقعیت ناموفق / Could not save playback position") }
            }
        }
    }
    private fun operation(error: String, block: suspend () -> Unit): Job = viewModelScope.launch {
        try { block() } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { showNotice(error) }
    }
    private suspend fun awaitController(future: ListenableFuture<MediaController>): MediaController = suspendCancellableCoroutine { continuation ->
        future.addListener({
            if(continuation.isActive) {
                try { continuation.resume(future.get()) } // Listener runs only after completion; never blocks.
                catch(error: Exception) { continuation.resumeWithException(error) }
            }
        }, ContextCompat.getMainExecutor(getApplication<Application>()))
        // The future belongs to the ViewModel, not one request; onCleared releases even a late result.
    }
    /**
     * A Premium song: wholly Premium, nothing of it is free. Installed (a recorded tier, or the pack is open): only the
     * tier recorded from the pack (PREMIUM_ACCESS_ANDROID_FA.md A-5). Not installed: the catalog, where any value other
     * than `free` counts as Premium for the download decision (§4.5). Never `lesson.s("access")`: it is an object.
     */
    fun isPaidSong(songId: String, lessonData: JsonObject? = null): Boolean {
        val installed = contentAccess.recorded(songId) != null || lessonData != null ||
            lesson.value?.s("songId") == songId || catalog.value.any { it.s("id") == songId && it.has("installedVersion") }
        if(installed) return contentAccess.tierOf(songId) == com.hydro.reedance.domain.AccessTier.PREMIUM
        return catalog.value.firstOrNull { it.s("id") == songId }?.let { com.hydro.reedance.domain.catalogAccessOf(it) != "free" } ?: false
    }
    /** A song, a ReeView film or one of its cards (`reeview:<movieId>[#card]`): Premium as a whole? */
    internal fun contentPremium(key: String, lessonData: JsonObject? = null): Boolean =
        if(isReeViewSongId(key)) reeViewKeyPremium(reeViewMovieId(key)) else isPaidSong(key, lessonData)
    /** An installed film's tier is its pack's (P5), even after the catalog dropped the film; else the catalog's. */
    private fun reeViewKeyPremium(movieId: String): Boolean =
        contentAccess.recorded(com.hydro.reedance.domain.reeViewAccessKey(movieId))?.let { it.tier == com.hydro.reedance.domain.AccessTier.PREMIUM }
            ?: reeViewFilm(movieId)?.premium ?: true
    /** What the catalog itself says about [songId] (`catalogAccess` on an installed tile), for the install check (A-4). */
    private fun catalogAccessFor(songId: String): String? = catalog.value.firstOrNull { it.s("id") == songId }?.let { song ->
        if(song.has("catalogAccess")) song.s("catalogAccess") else com.hydro.reedance.domain.catalogAccessOf(song)
    }
    private suspend fun repairContentAccess() = withContext(Dispatchers.IO) {
        val missing = dao.installedPackages().filter { it.state in InstalledStates.USABLE &&
            contentAccess.recorded(it.songId) == null }
        if(missing.isEmpty()) return@withContext
        contentAccess.repair(missing.mapNotNull { row ->
            val data = try { content.installedLesson(row.songId) } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
            data?.let { Triple(row.songId, it, row.activeVersionCode.toLong()) }
        })
    }
    /** Premium songs are downloaded, opened and played only with a subscription; without one the Premium sheet opens. */
    fun songLocked(songId: String, lessonData: JsonObject? = null): Boolean =
        !PremiumEntitlement.active.value && isPaidSong(songId, lessonData)
    /** The app's one Media3 controller (PlaybackService), connected on first use. Callers hold [mediaMutex]. */
    private suspend fun connect(): MediaController = controller ?: run {
            val app = getApplication<Application>()
            val future = controllerFuture ?: MediaController.Builder(app,
                SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync().also { controllerFuture = it }
            awaitController(future).also { p ->
                controller = p
                if(p.mediaItemCount > 0) {
                    started.value = true; playing.value = p.isPlaying
                    repeat.value = p.repeatMode == Player.REPEAT_MODE_ONE; muted.value = p.volume == 0f
                } else {
                    p.repeatMode = if(repeat.value) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                    p.volume = if(muted.value) 0f else 1f
                }
                p.addListener(object: Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        // Play from the notification or a headset on a Premium song without a subscription: stopped.
                        val current = p.currentMediaItem?.mediaId
                        if(isPlaying && current != null && songLocked(current)) { p.pause(); premiumRequired.tryEmit(Unit); return }
                        playing.value = isPlaying; updateProgress()
                        if(!isPlaying) checkpoint(force = true)
                    }
                    override fun onPlaybackStateChanged(playbackState: Int) { updateProgress() }
                    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                        updateProgress(); checkpoint(force = true)
                    }
                    override fun onPlayerError(error: PlaybackException) { showNotice("پخش ناموفق / Playback failed") }
                    // The Player tab's queue moved on (next, previous, the end of a song, the notification).
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { onTrackChanged(mediaItem); updateProgress() }
                    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                        if(musicQueue.value.isNotEmpty()) shuffle.value = shuffleModeEnabled
                        updateNeighbours()
                    }
                    // Repeat all makes the first and last songs neighbours; a new or changed queue moves them too.
                    override fun onRepeatModeChanged(repeatMode: Int) = updateNeighbours()
                    override fun onTimelineChanged(timeline: Timeline, reason: Int) = updateNeighbours()
                })
            }
        }
    private suspend fun prepareMedia(): MediaController? = mediaMutex.withLock {
        val data = lesson.value ?: return@withLock null
        if(songLocked(data.s("songId"), data)) { premiumRequired.tryEmit(Unit); return@withLock null }
        val coverPath = content.coverPath(data.s("songId"), data)
        // The learner removed this song's audio (media offload): the song page shows «دانلود صوت» instead of the player.
        val audioUri = (content.audioFile(data.s("songId"), data) ?: run { showNotice(NoSongAudioMessage, NoticeKind.INFO); return@withLock null }).toURI().toString()
        val player = connect()
        if(player.currentMediaItem?.mediaId != data.s("songId") || player.currentMediaItem?.localConfiguration?.uri.toString() != audioUri) {
            checkpoint(force = true)
            val saved = dao.playback(data.s("songId"))?.positionMs ?: 0L
            // A song page plays its song alone: the Player tab's queue, shuffle and repeat-all end here.
            musicQueue.value = emptyList()
            musicNeighbours.value = emptyList()
            musicUpNext.value = null
            player.shuffleModeEnabled = false
            player.repeatMode = if(repeat.value) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            player.setMediaItem(MediaItem.Builder().setMediaId(data.s("songId")).setUri(audioUri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(data.s("title")).setArtist(data.s("artist")).build()).build(), saved)
            player.prepare(); updateProgress()
        }
        activePlayback.value = ActivePlayback(data.s("songId"), data.s("title"), data.s("artist"), coverPath,
            catalog.value.firstOrNull { it.s("id") == data.s("songId") }?.s("coverUrl").orEmpty())
        player
    }
    /** Mini controls operate on the current Media3 item, never the browsed lesson. */
    fun toggleActivePlayback() {
        val player = controller ?: return
        val current = player.currentMediaItem ?: return
        if(player.isPlaying) player.pause()
        else if(songLocked(current.mediaId)) premiumRequired.tryEmit(Unit)
        else { started.value = true; player.play() }
    }
    fun preparePlayback() {
        if(prepareJob?.isActive == true) return
        prepareJob = operation("پلیر در دسترس نیست / Player unavailable") { prepareMedia() }
    }
    private fun updateProgress() {
        controller?.takeIf { it.mediaItemCount > 0 }?.let {
            position.value = it.currentPosition.coerceAtLeast(0)
            duration.value = it.duration.takeIf { ms -> ms > 0 } ?: 64000L
        }
    }
    private fun checkpoint(force: Boolean) {
        val p = controller ?: return
        if(!started.value || p.mediaItemCount == 0) return
        val ms = p.currentPosition.coerceAtLeast(0)
        val id = p.currentMediaItem?.mediaId ?: return
        if(isLocalTrackId(id)) return // a phone song: no saved position in the learning database
        if(checkpointPolicy.shouldSave(ms, SystemClock.elapsedRealtime(), force)) checkpoints.trySend(SongPlayback(id, ms))
    }
    fun onBackground() {
        updateProgress()
        checkpoint(force = true)
        if(!backgroundPlaybackAllowed(PremiumEntitlement.active.value)) pause()
    }
    private var installRequest: java.util.UUID? = null
    val installTransfer = MutableStateFlow<InstallTransferProgress?>(null)
    fun cancelInstall() { installRequest?.let { WorkManager.getInstance(getApplication()).cancelWorkById(it) } }
    fun cachedLesson(id: String): JsonObject? = content.cachedLesson(id)
    suspend fun openInstalled(id: String) {
        checkpoint(force = true)
        content.cachedLesson(id)?.let { lesson.value = it }
        lesson.value = content.installedLesson(id)
    }
    suspend fun songCoverPath(id: String, data: JsonObject): String? = content.coverPath(id, data)
    // A Premium song is downloaded only with a subscription (nothing of it is free).
    // The catalog's access goes with the work: the installer refuses a pack whose access.tier differs (A-4).
    fun installBundledPackage(id: String) { if(songLocked(id)) premiumRequired.tryEmit(Unit) else enqueuePackWork(workDataOf("bundledSong" to id, "catalogAccess" to catalogAccessFor(id))) }
    fun installPackage(id: String) { if(songLocked(id)) premiumRequired.tryEmit(Unit) else enqueuePackWork(workDataOf("songId" to id, "catalogAccess" to catalogAccessFor(id))) }
    private fun enqueuePackWork(input: Data, onDone: (() -> Unit)? = null) {
        if(busy.value) return
        busy.value = true
        lastInstallError.value = null
        val manager = WorkManager.getInstance(getApplication())
        val request = OneTimeWorkRequestBuilder<com.hydro.reedance.install.PackInstallWorker>()
            .setInputData(input)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(
                if(input.getString("bundledSong") == null && input.getString("restoreBundled") != "true") NetworkType.CONNECTED else NetworkType.NOT_REQUIRED).build()).build()
        installRequest = request.id
        val enqueue = manager.enqueueUniqueWork("pack-install", ExistingWorkPolicy.KEEP, request)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { enqueue.result.get() }
                manager.getWorkInfosForUniqueWorkFlow("pack-install").first { infos ->
                    val info = infos.firstOrNull { it.id == request.id } ?: infos.firstOrNull { !it.state.isFinished } ?: return@first false
                    installRequest = info.id
                    val phase = info.progress.getString("phase") ?: info.state.name
                    val bytes = info.progress.getLong("bytes", 0)
                    val totalBytes = info.progress.getLong("totalBytes", 0)
                    installTransfer.value = InstallTransferProgress(phase, bytes, totalBytes)
                    if(info.state.isFinished) {
                        if(info.state == WorkInfo.State.SUCCEEDED) {
                            val installedSong = info.outputData.getString("songId") ?: input.getString("songId") ?: ""
                            // The host's pack is the installed one now (its stamp was recorded by the installer).
                            songHostChanged.update { it + (installedSong to false) }
                            lesson.value = content.installedLesson(installedSong)
                            catalog.value = content.catalog()
                            onDone?.invoke()
                        }
                        else if(info.state == WorkInfo.State.FAILED) {
                            val error = info.outputData.getString("error") ?: "Installation failed"
                            lastInstallError.value = error
                            showNotice(error)
                        }
                        true
                    } else false
                }
            } catch(cancelled: CancellationException) { throw cancelled } catch(error: Exception) { showNotice(error.message ?: "Installation failed") } finally { busy.value = false; installTransfer.value = null }
        }
    }
    fun togglePlay() {
        playCommand?.cancel()
        playCommand = operation("پخش ناموفق / Playback failed") {
            prepareMedia()?.let { if(it.isPlaying) it.pause() else { started.value = true; it.play() } }
        }
    }
    fun playFromLine(songId: String, startMs: Long) {
        playCommand?.cancel()
        playCommand = operation("پخش خط ناموفق / Could not play this line") {
            require(lesson.value?.s("songId") == songId)
            val player = prepareMedia() ?: return@operation
            require(player.currentMediaItem?.mediaId == songId && lesson.value?.s("songId") == songId)
            val maximum = player.duration.takeIf { it > 0 } ?: lesson.value!!.obj("media").obj("audio").n("durationMs")
            player.seekTo(startMs.coerceIn(0, maximum.coerceAtLeast(0)))
            started.value = true
            player.play()
            updateProgress(); checkpoint(force = true)
        }
    }
    /**
     * One lyric line on its own (teacher voices tab, SONG_VOICES_FA.md §6.2): plays from [startMs] and pauses at [endMs]
     * (null = on to the end). Any other play or pause command cancels the stop watch with this command.
     */
    fun playLine(songId: String, startMs: Long, endMs: Long?) {
        playCommand?.cancel()
        playCommand = operation("پخش خط ناموفق / Could not play this line") {
            require(lesson.value?.s("songId") == songId)
            val player = prepareMedia() ?: return@operation
            require(player.currentMediaItem?.mediaId == songId && lesson.value?.s("songId") == songId)
            val maximum = player.duration.takeIf { it > 0 } ?: lesson.value!!.obj("media").obj("audio").n("durationMs")
            player.seekTo(startMs.coerceIn(0, maximum.coerceAtLeast(0)))
            started.value = true
            player.play()
            updateProgress(); checkpoint(force = true)
            if(endMs == null) return@operation
            while(player.playWhenReady) {
                if(player.currentPosition >= endMs) { player.pause(); updateProgress(); checkpoint(force = true); break }
                delay(40)
            }
        }
    }
    fun pause() { playCommand?.cancel(); controller?.pause(); updateProgress(); checkpoint(force = true) }
    /**
     * "Listen and fill in" (LyricGapGame.kt): where the song stops — the end of the line whose gaps aren't filled
     * yet (null: no stop). The game moves it on as lines are completed, while the song keeps playing.
     */
    val gapStop = MutableStateFlow<Long?>(null)
    /** Plays the song for the gap game from [startMs] (null: from where it is) and pauses at [gapStop]. */
    fun playGapGame(songId: String, startMs: Long?) {
        playCommand?.cancel()
        playCommand = operation("پخش ناموفق / Playback failed") {
            require(lesson.value?.s("songId") == songId)
            val player = prepareMedia() ?: return@operation
            require(player.currentMediaItem?.mediaId == songId)
            startMs?.let { player.seekTo(it.coerceAtLeast(0)) }
            val stop = gapStop.value
            // Already at the stop (a line just completed while paused there): nothing to wait for.
            if(startMs == null && stop != null && player.currentPosition >= stop - LineStopLeadMs) return@operation
            started.value = true
            player.play()
            try {
                // The player pauses itself at the line's end (LineStop.kt), moved on whenever the game moves the stop.
                var armed: Long? = null
                var precise = false
                while(player.playWhenReady) {
                    val at = gapStop.value?.let { it - LineStopLeadMs }
                    if(at != armed) { precise = setLineStop(player, at ?: LineStop.NONE); armed = at }
                    val left = if(at == null) Long.MAX_VALUE else at - player.currentPosition
                    if(left <= -(if(precise) LineStopFallbackMs else 0L)) { player.pause(); break }
                    // Timed from what's left of the line, so a check lands on the line's end, not up to a poll later.
                    val speed = player.playbackParameters.speed.takeIf { it > 0f } ?: 1f
                    delay((left / speed).toLong().coerceIn(4, 40))
                }
            } finally { setLineStop(player, LineStop.NONE); updateProgress(); checkpoint(force = true) }
        }
    }
    /** The speed of whatever plays now (0.5–2×); media3 keeps the pitch. */
    fun setSpeed(speed: Float) {
        val value = speed.coerceIn(.5f, 2f)
        playbackSpeed.value = value
        controller?.setPlaybackSpeed(value)
    }
    /**
     * Lyric practice beside "reply" and "share" (LyricLine.kt): [slow] plays the line once at [SlowLineSpeed], otherwise
     * the line repeats from [startMs] to [endMs] until it is tapped again or anything else plays or pauses. The speed goes
     * back to normal when the practice ends, however it ends. The same command again stops it.
     */
    fun practiceLine(songId: String, lineId: String, startMs: Long, endMs: Long, slow: Boolean) {
        val mode = LinePractice(lineId, if(slow) LinePractice.SLOW else LinePractice.LOOP)
        if(linePractice.value == mode) { pause(); return }
        playCommand?.cancel()
        playCommand = operation("پخش خط ناموفق / Could not play this line") {
            require(lesson.value?.s("songId") == songId)
            val player = prepareMedia() ?: return@operation
            require(player.currentMediaItem?.mediaId == songId)
            val maximum = (player.duration.takeIf { it > 0 } ?: lesson.value!!.obj("media").obj("audio").n("durationMs")).coerceAtLeast(0)
            val start = startMs.coerceIn(0, maximum)
            val end = endMs.coerceIn(start + 300, maximum.coerceAtLeast(start + 300))
            val normal = playbackSpeed.value
            linePractice.value = mode
            activeLine.value = lineId
            try {
                player.setPlaybackSpeed(if(slow) SlowLineSpeed else normal)
                // Stopped a hair before the end, and by the player itself (LineStop.kt): the next line is never heard.
                val stopAt = (end - LineStopLeadMs).coerceAtLeast(start + 250)
                val precise = setLineStop(player, stopAt)
                while(true) {
                    player.seekTo(start)
                    started.value = true
                    player.play()
                    // Stopped by anything else (pause, the notification, a headset): the practice ends.
                    if(!playUntil(player, stopAt, precise)) break
                    // The line's end: paused right there, so the breath between two rounds is silence, not the next line.
                    if(slow) break
                    delay(LineLoopGapMs)
                }
            } finally {
                setLineStop(player, LineStop.NONE)
                player.setPlaybackSpeed(normal)
                if(linePractice.value == mode) linePractice.value = null
                updateProgress(); checkpoint(force = true)
            }
        }
    }
    /**
     * "Listen and say" (LyricEcho.kt): plays one line once, from [startMs], and the player pauses itself at [endMs]
     * (LineStop.kt) — the next line is never heard. [slow] plays it at [SlowLineSpeed]. [onEnd] runs once the line was
     * heard to its end (not when anything else stopped it first, such as the microphone being held).
     */
    fun playEchoLine(songId: String, startMs: Long, endMs: Long, slow: Boolean, onEnd: () -> Unit = {}) {
        playCommand?.cancel()
        playCommand = operation("پخش خط ناموفق / Could not play this line") {
            require(lesson.value?.s("songId") == songId)
            val player = prepareMedia() ?: return@operation
            require(player.currentMediaItem?.mediaId == songId)
            val maximum = (player.duration.takeIf { it > 0 } ?: lesson.value!!.obj("media").obj("audio").n("durationMs")).coerceAtLeast(0)
            val start = startMs.coerceIn(0, maximum)
            val stopAt = (endMs.coerceIn(start + 300, maximum.coerceAtLeast(start + 300)) - LineStopLeadMs).coerceAtLeast(start + 250)
            val normal = playbackSpeed.value
            var heard = false
            try {
                player.setPlaybackSpeed(if(slow) SlowLineSpeed else normal)
                val precise = setLineStop(player, stopAt)
                player.seekTo(start)
                started.value = true
                player.play()
                heard = playUntil(player, stopAt, precise)
            } finally {
                setLineStop(player, LineStop.NONE)
                player.setPlaybackSpeed(normal)
                updateProgress(); checkpoint(force = true)
            }
            if(heard) onEnd()
        }
    }
    /**
     * Arms (or with [LineStop.NONE] clears) the song player's own pause at [atMs] (LineStop.kt). False when the service
     * doesn't offer it (never expected): then [playUntil] pauses from here, a little less exactly.
     */
    private fun setLineStop(player: MediaController, atMs: Long): Boolean {
        if(!player.isSessionCommandAvailable(LineStop.command)) return false
        player.sendCustomCommand(LineStop.command, LineStop.args(atMs))
        return true
    }
    /**
     * Waits while [player] plays until the line's end at [stopAt]: true when it stopped there, false when something
     * else stopped it earlier (a pause, the notification, a headset). With [precise] the player pauses itself exactly
     * at [stopAt]; this only watches (and pauses anyway if it ever ran on). Without it, the wait is timed from the
     * position left, so this pause comes within a few milliseconds of [stopAt].
     */
    private suspend fun playUntil(player: MediaController, stopAt: Long, precise: Boolean): Boolean {
        while(player.playWhenReady) {
            val left = stopAt - player.currentPosition
            if(left <= -(if(precise) LineStopFallbackMs else 0L)) { player.pause(); return true }
            // Real time to go at the current speed; short sleeps near the end.
            val speed = player.playbackParameters.speed.takeIf { it > 0f } ?: 1f
            delay((left / speed).toLong().coerceIn(4, 40))
        }
        return player.currentPosition >= stopAt - LineEndToleranceMs
    }
    fun seek(ms: Long) { controller?.seekTo(ms.coerceIn(0, duration.value)); position.value = ms.coerceIn(0, duration.value); checkpoint(force = true) }
    fun toggleRepeat() { repeat.value = !repeat.value; controller?.repeatMode = if(repeat.value) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
    fun toggleMute() { muted.value = !muted.value; controller?.volume = if(muted.value) 0f else 1f }

    // ---- The Player tab (MusicPlayer.kt): downloaded Reedance songs and the phone's songs in one queue. ----
    /** The queue the Player tab started (empty once a song page plays its own song). */
    val musicQueue = MutableStateFlow<List<MusicTrack>>(emptyList())
    val shuffle = MutableStateFlow(false)
    /** 0 off, 1 the whole list, 2 this song. */
    val musicRepeat = MutableStateFlow(0)
    private fun musicRepeatMode(mode: Int) = when(mode) { 1 -> Player.REPEAT_MODE_ALL; 2 -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
    private fun onTrackChanged(item: MediaItem?) {
        updateNeighbours()
        val track = item?.mediaId?.let { id -> musicQueue.value.firstOrNull { it.id == id } } ?: return
        activePlayback.value = ActivePlayback(track.id, track.title, track.artist, track.coverPath, track.coverUrl)
        rememberRecent(track)
    }
    /** The Player tab's «اخیراً گوش دادی»: the last 8 songs played from it, newest first (kept on the phone). */
    private val musicPrefs by lazy { getApplication<Application>().getSharedPreferences("music_player", android.content.Context.MODE_PRIVATE) }
    val musicRecent = MutableStateFlow<List<MusicTrack>>(emptyList())
    private var recentLoaded = false
    fun loadMusicRecent() {
        if(recentLoaded) return
        recentLoaded = true
        // Written by hand as a JSON tree (no reflection, so a shrunk release build reads it the same).
        musicRecent.value = try {
            JsonParser.parseString(musicPrefs.getString("recent", null) ?: "[]").asJsonArray.mapNotNull { element ->
                val o = element.asJsonObject
                fun text(key: String) = o.get(key)?.takeIf { !it.isJsonNull }?.asString
                val id = text("id") ?: return@mapNotNull null
                val uri = text("uri") ?: return@mapNotNull null
                MusicTrack(id, text("title").orEmpty(), text("artist").orEmpty(), uri, o.get("durationMs")?.asLong ?: 0L, text("songId"),
                    text("coverPath"), text("coverUrl").orEmpty(), text("artworkUri"))
            }
        } catch(_: Exception) { emptyList() }
    }
    private fun rememberRecent(track: MusicTrack) {
        loadMusicRecent()
        if(musicRecent.value.firstOrNull()?.id == track.id) return
        val list = (listOf(track.copy(locked = false)) + musicRecent.value.filterNot { it.id == track.id }).take(8)
        musicRecent.value = list
        val json = JsonArray().apply {
            list.forEach { t ->
                add(JsonObject().apply {
                    addProperty("id", t.id); addProperty("title", t.title); addProperty("artist", t.artist); addProperty("uri", t.uri)
                    addProperty("durationMs", t.durationMs); addProperty("songId", t.songId); addProperty("coverPath", t.coverPath)
                    addProperty("coverUrl", t.coverUrl); addProperty("artworkUri", t.artworkUri)
                })
            }
        }
        musicPrefs.edit().putString("recent", json.toString()).apply()
    }
    /**
     * The songs «قبلی» and «بعدی» would play (the player's own order: shuffle and repeat included). The next one is
     * also prepared by the player itself (PlaybackService's preload); both are warmed here (the start of the file read
     * once, so the system already holds it) and the Player tab decodes their covers ahead.
     */
    val musicNeighbours = MutableStateFlow<List<MusicTrack>>(emptyList())
    /** The song «بعدی» plays (the full player's «بعدی» row), or null at the end of the list. */
    val musicUpNext = MutableStateFlow<MusicTrack?>(null)
    private val warmedTracks = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    private var warmJob: Job? = null
    private fun updateNeighbours() {
        val p = controller
        val queue = musicQueue.value
        if(p == null || queue.isEmpty() || p.mediaItemCount != queue.size) { musicNeighbours.value = emptyList(); musicUpNext.value = null; return }
        musicUpNext.value = p.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET && it != p.currentMediaItemIndex }
            ?.let { index -> p.getMediaItemAt(index).mediaId.let { id -> queue.firstOrNull { it.id == id } } }
        val neighbours = listOf(p.previousMediaItemIndex, p.nextMediaItemIndex).filter { it != C.INDEX_UNSET && it != p.currentMediaItemIndex }
            .mapNotNull { index -> p.getMediaItemAt(index).mediaId.let { id -> queue.firstOrNull { it.id == id } } }.distinctBy { it.id }
        if(neighbours == musicNeighbours.value) return
        musicNeighbours.value = neighbours
        warmJob?.cancel()
        warmJob = viewModelScope.launch(Dispatchers.IO) { neighbours.forEach { warmTrack(it) } }
    }
    /** Reads the first 512 KiB of a song's file once, so starting it later doesn't wait for the storage. */
    private suspend fun warmTrack(track: MusicTrack) {
        if(!warmedTracks.add(track.id)) return
        synchronized(warmedTracks) { while(warmedTracks.size > 64) warmedTracks.remove(warmedTracks.first()) }
        try {
            val uri = android.net.Uri.parse(track.uri)
            val input = if(uri.scheme == "file") File(java.net.URI(track.uri)).inputStream()
                else getApplication<Application>().contentResolver.openInputStream(uri) ?: return
            input.use { stream ->
                val buffer = ByteArray(64 * 1024)
                var left = 512 * 1024
                while(left > 0 && currentCoroutineContext().isActive) {
                    val read = stream.read(buffer, 0, minOf(buffer.size, left))
                    if(read < 0) break
                    left -= read
                }
            }
        } catch(cancelled: CancellationException) { warmedTracks.remove(track.id); throw cancelled } catch(_: Exception) { }
    }
    /**
     * The catalog entries of the downloaded songs of [targetLanguage] (Account → My learning → Songs), the last
     * downloaded first (its package folder's time), the same songs «یادگیری من» counts.
     */
    internal suspend fun downloadedSongs(targetLanguage: String): List<JsonObject> {
        val downloadedAt = withContext(Dispatchers.IO) {
            dao.installedPackages().filter { it.state in InstalledStates.USABLE }
                .associate { it.songId to (try { File(it.activePath).lastModified() } catch(_: Exception) { 0L }) }
        }
        return catalog.value.filter { it.s("language") == targetLanguage && it.s("id") in downloadedAt }
            .sortedByDescending { downloadedAt[it.s("id")] ?: 0L }
    }

    /**
     * The downloaded Reedance songs of [targetLanguage], each from its installed package, newest first: the last
     * downloaded (its package folder's time) at the top, then the newest published. A Premium song without a
     * subscription is listed locked.
     */
    internal suspend fun reedanceTracks(targetLanguage: String): List<MusicTrack> {
        val downloadedAt = withContext(Dispatchers.IO) {
            dao.installedPackages().associate { it.songId to (try { File(it.activePath).lastModified() } catch(_: Exception) { 0L }) }
        }
        val installed = installedIds.value.toSet().ifEmpty { downloadedAt.keys }
        val newest = compareByDescending<JsonObject> { downloadedAt[it.s("id")] ?: 0L }
            .thenByDescending { runCatching { java.time.Instant.parse(it.s("publishedAt")).toEpochMilli() }.getOrDefault(Long.MIN_VALUE) }
        return catalog.value.filter { it.s("language") == targetLanguage && it.s("id") in installed }.sortedWith(newest).mapNotNull { song ->
            val id = song.s("id")
            try {
                val data = content.installedLesson(id) ?: return@mapNotNull null
                val audio = content.audioFile(id, data) ?: return@mapNotNull null // audio removed: not in the music list
                MusicTrack(id = id, title = data.s("title").ifBlank { song.s("title") }, artist = data.s("artist").ifBlank { song.s("artist") },
                    uri = audio.toURI().toString(), durationMs = data.obj("media").obj("audio").n("durationMs"),
                    songId = id, coverPath = content.coverPath(id, data), coverUrl = song.s("coverUrl"), locked = songLocked(id, data))
            } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
        }
    }
    /** Plays [tracks] from [start] as one queue (locked songs left out), with the tab's shuffle and repeat. */
    fun playMusic(tracks: List<MusicTrack>, start: MusicTrack) {
        if(start.locked) { premiumRequired.tryEmit(Unit); return }
        playCommand?.cancel()
        playCommand = operation("پخش ناموفق / Playback failed") {
            mediaMutex.withLock {
                val player = connect()
                checkpoint(force = true)
                val queue = tracks.filterNot { it.locked }
                val index = queue.indexOfFirst { it.id == start.id }.coerceAtLeast(0)
                musicQueue.value = queue
                player.setMediaItems(queue.map { track ->
                    MediaItem.Builder().setMediaId(track.id).setUri(track.uri).setMediaMetadata(MediaMetadata.Builder()
                        .setTitle(track.title).setArtist(track.artist)
                        .setArtworkUri((track.artworkUri ?: track.coverPath?.let { File(it).toURI().toString() } ?: track.coverUrl.ifBlank { null })
                            ?.let { android.net.Uri.parse(it) })
                        .build()).build()
                }, index, 0L)
                player.shuffleModeEnabled = shuffle.value
                player.repeatMode = musicRepeatMode(musicRepeat.value)
                player.prepare()
                started.value = true
                player.play()
                onTrackChanged(player.currentMediaItem)
                updateNeighbours()
                updateProgress()
            }
        }
    }
    fun musicNext() { controller?.takeIf { it.hasNextMediaItem() }?.seekToNextMediaItem(); updateProgress() }
    /** Back to the start of the song, or (in its first 3 seconds) the previous one. */
    fun musicPrevious() { controller?.seekToPrevious(); updateProgress() }
    fun toggleShuffle() { shuffle.value = !shuffle.value; if(musicQueue.value.isNotEmpty()) controller?.shuffleModeEnabled = shuffle.value }
    fun cycleMusicRepeat() {
        musicRepeat.value = (musicRepeat.value + 1) % 3
        if(musicQueue.value.isNotEmpty()) controller?.repeatMode = musicRepeatMode(musicRepeat.value)
    }
    private val speakingNow = MutableStateFlow<String?>(null)
    private val speakRequests = java.util.concurrent.atomic.AtomicLong()
    /** The [speak] key being pronounced right now (buttons light up while it plays), or null. */
    val speaking: StateFlow<String?> = speakingNow.asStateFlow()
    fun speak(text: String, locale: String = "en-GB", key: String = text) {
        val request = speakRequests.incrementAndGet()
        fun stop() { if(speakRequests.get() == request) speakingNow.compareAndSet(key, null) }
        speakingNow.value = key // Lit at once: voice lookup can take a moment.
        operation("تلفظ در دسترس نیست / Pronunciation unavailable") {
            try {
                val engine = speech ?: Speech(getApplication<Application>()).also { speech = it }
                if(!engine.say(text, locale, onFinished = { stop() })) {
                    stop()
                    showNotice("صدای آفلاین نصب نیست؛ متن رو بخون / No offline voice installed; use the text", NoticeKind.INFO)
                } else {
                    // Some engines never report the end; never leave a button lit.
                    viewModelScope.launch { delay(12_000); stop() }
                }
            } catch(error: Exception) { stop(); throw error }
        }
    }
    fun lyricsOverlay(enabled: Boolean) { operation("ذخیره تنظیمات ناموفق / Settings save failed") { preferences.lyricsOverlay(enabled) } }
    fun lyricsOverlayMode(value: Int) { operation("ذخیره تنظیمات ناموفق / Settings save failed") { preferences.lyricsOverlayMode(value) } }
    fun completeOnboarding() { operation("ذخیره تنظیمات ناموفق / Settings save failed") { preferences.completeOnboarding() } }
    fun targetLanguage(value: String) { operation("ذخیره تنظیمات ناموفق / Settings save failed") { preferences.targetLanguage(value) } }
    fun language(value: String) { operation("ذخیره تنظیمات ناموفق / Settings save failed") { preferences.language(value) } }
    fun theme(value: String) { operation("ذخیره تنظیمات ناموفق / Settings save failed") { preferences.theme(value) } }
    fun textSize(value: Int) { operation("ذخیره تنظیمات ناموفق / Settings save failed") { preferences.size(value) } }
    fun motion(value: Boolean) { operation("ذخیره تنظیمات ناموفق / Settings save failed") { preferences.motion(value) } }
    fun rating(value: Int) { operation("ذخیره تنظیمات ناموفق / Settings save failed") { preferences.rating(value) } }
    private fun mutation(block: suspend () -> Unit) = operation("ذخیره پیشرفت ناموفق / Progress save failed") {
        mutationMutex.withLock { withContext(Dispatchers.IO) { database.withTransaction { block() } } }
    }
    fun toggleBookmark(type: String, id: String, songId: String? = lesson.value?.s("songId")) {
        val song = songId ?: return
        operation("ذخیره پیشرفت ناموفق / Progress save failed") {
            val saved = mutationMutex.withLock { withContext(Dispatchers.IO) { database.withTransaction { toggleBookmarkNow(type, id, song) } } }
            // «هر چیزی که مارک می‌شود»: one line at the top, in the app's language (the banner shows one side of a
            // bilingual notice). A refused mark (premium content, the free limit) has its own message already.
            when(saved) {
                true -> Notices.show("به کتابخانه اضافه شد / Saved to your library", NoticeKind.SUCCESS,
                    com.hydro.reedance.R.drawable.uicon_bookmark_filled)
                false -> Notices.show("از کتابخانه برداشته شد / Removed from your library", NoticeKind.INFO,
                    com.hydro.reedance.R.drawable.uicon_bookmark)
                null -> Unit
            }
        }
    }
    /**
     * The library mark of a card: the bookmark, and nothing else. The Leitner box is its own mark ([toggleLeitner]) —
     * a saved word is not put into the box, and a word in the box need not be saved (Studio: the two lists are apart).
     * Null when the mark was refused (premium content or the free limit).
     */
    private suspend fun toggleBookmarkNow(type: String, id: String, song: String): Boolean? {
        val old = dao.bookmark(song, type, id)
        if(old != null) {
            dao.deleteBookmark(old)
            return false
        }
        val subscribed = PremiumEntitlement.active.value
        // A ReeView film's access comes from the ReeView catalog, not the song catalog (§9.3).
        val isPremiumSong = contentPremium(song)
        val access = LessonAccess(premium = isPremiumSong, subscribed = subscribed)
        if(!access.canBookmarkContent() || !access.canAddBookmark(dao.bookmarkCount(type))) {
            premiumRequired.tryEmit(Unit)
            return null
        }
        dao.saveBookmark(Bookmark(song, type, id))
        return true
    }
    /**
     * The shared-word key of a lexeme ("en:hello", reviewWordKey): the language and lemma from its lesson ([source] when
     * it is that lesson, else the installed pack, film or word book). Empty when the lesson can't be read now.
     */
    private suspend fun reviewWordKeyFor(songId: String, lexemeId: String, source: JsonObject? = null): String {
        val lessonData = source?.takeIf { it.s("songId") == songId } ?: try { lessonForReview(songId) }
            catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null } ?: return ""
        return reviewWordKeys(songId, lessonData)[lexemeId].orEmpty()
    }
    /** Every word of a lesson with its shared-word key. */
    private fun reviewWordKeys(songId: String, lessonData: JsonObject): Map<String, String> {
        val language = lessonData.s("targetLanguage").ifBlank {
            when {
                isEssentialSongId(songId) -> EssentialWordsLanguage
                isReeViewSongId(songId) -> reeViewLanguage(songId).orEmpty()
                else -> catalog.value.firstOrNull { it.s("id") == songId }?.s("language").orEmpty()
            }
        }
        return lessonData.a("vocabulary").associate { it.s("lexemeId") to reviewWordKey(language, it.s("lemma")) }
    }
    private suspend fun reviewWordKeysFor(songId: String, source: JsonObject? = null): Map<String, String> {
        val lessonData = source?.takeIf { it.s("songId") == songId } ?: try { lessonForReview(songId) }
            catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null } ?: return emptyMap()
        return withContext(Dispatchers.Default) { reviewWordKeys(songId, lessonData) }
    }
    /** Cards saved before shared words: their keys once their lessons can be read (each start; nothing to do after). */
    private suspend fun linkSharedReviewWords() {
        val pending = withContext(Dispatchers.IO) { dao.reviewsWithoutWordKey() }
        if(pending.isEmpty()) return
        val keys = HashMap<Pair<String, String>, String>()
        pending.groupBy { it.songId }.forEach { (songId, cards) ->
            val words = reviewWordKeysFor(songId)
            cards.forEach { card -> words[card.lexemeId]?.takeIf { it.isNotEmpty() }?.let { keys[songId to card.lexemeId] = it } }
        }
        if(keys.isNotEmpty()) mutationMutex.withLock { withContext(Dispatchers.IO) { database.linkSharedWords(keys) } }
    }
    /**
     * Other songs' examples of a shared word, for Leitner ("the same word in another song"): each installed lesson or
     * film of [language] whose vocabulary has the word with an example, except [exceptSongId]. Read once per installed set.
     */
    suspend fun sharedWordExamples(wordKey: String, exceptSongId: String): List<SharedWordExample> {
        if(wordKey.isEmpty()) return emptyList()
        return sharedExampleIndex()[wordKey].orEmpty().filter { it.songId != exceptSongId }
    }
    private var sharedIndex: Pair<Set<String>, Map<String, List<SharedWordExample>>>? = null
    private val sharedIndexMutex = Mutex()
    private suspend fun sharedExampleIndex(): Map<String, List<SharedWordExample>> = sharedIndexMutex.withLock {
        val reviewSongs = withContext(Dispatchers.IO) { dao.reviewsSongIds() }
        val installedSongs = withContext(Dispatchers.IO) { dao.installedPackages().map { it.songId } }
        val sources = (installedSongs + reviewSongs).toSet()
        sharedIndex?.takeIf { it.first == sources }?.let { return@withLock it.second }
        val index = HashMap<String, MutableList<SharedWordExample>>()
        for(songId in sources) {
            val lessonData = try { lessonForReview(songId) }
                catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null } ?: continue
            val title = lessonData.s("title").ifBlank { catalog.value.firstOrNull { it.s("id") == songId }?.s("title").orEmpty() }
            val artist = lessonData.s("artist")
            withContext(Dispatchers.Default) {
                val keys = reviewWordKeys(songId, lessonData)
                for(word in lessonData.a("vocabulary")) {
                    val key = keys[word.s("lexemeId")].orEmpty()
                    val example = word.obj("example")
                    if(key.isEmpty() || example.s("text").isBlank()) continue
                    index.getOrPut(key) { mutableListOf() } += SharedWordExample(songId, word.s("lexemeId"), title, artist,
                        example.s("text"), example.s("translationFa"), example.s("translationEn"))
                }
            }
        }
        sharedIndex = sources to index
        index
    }
    /** Removal is idempotent: rapid taps cannot toggle an item back on before Room emits. */
    fun removeBookmark(mark: Bookmark) { mutation {
        dao.bookmark(mark.songId, mark.itemType, mark.itemId)?.let {
            dao.deleteBookmark(it)
            Notices.show("از کتابخانه برداشته شد / Removed from your library", NoticeKind.INFO,
                com.hydro.reedance.R.drawable.uicon_bookmark)
        }
    } }
    private fun learningMutation(block: suspend () -> Boolean) = operation("ذخیره پیشرفت ناموفق / Progress save failed") {
        val completed = mutationMutex.withLock { withContext(Dispatchers.IO) { database.withTransaction { block() } } }
        if(completed) activity.complete()
    }
    /** The next interval in days for each answer, shown on Leitner's buttons. */
    fun reviewIntervals(card: ReviewCard, now: Long = System.currentTimeMillis()): Map<ReviewGrade, Int> =
        ReviewGrade.entries.associateWith { nextIntervalDays(card.memory(), it, now) }
    fun review(card: ReviewCard, remembered: Boolean): Job = review(card, if(remembered) ReviewGrade.Know else ReviewGrade.DontKnow)
    fun review(card: ReviewCard, grade: ReviewGrade): Job = learningMutation {
        // Same rule as the home-screen widget (data/ReviewGrading.kt).
        database.gradeReview(card.lexemeId, card.songId, card.stage, card.dueAt, grade)
    }
    suspend fun dueReviewCards(): List<ReviewCard> {
        val ids = catalog.value.filter { it.s("language") == settings.value.targetLanguage }.map { it.s("id") }.toSet()
        return dao.dueReviews(System.currentTimeMillis()).filter { it.songId in ids && it.songId == lesson.value?.s("songId") }
    }
    suspend fun lessonForReview(songId: String): JsonObject? = when {
        // The learner's own words: one lesson built from the store (the deck, the card and the widget need no change).
        isManualSongId(songId) -> manualWordsLesson(manualWords.words.value, settings.value.targetLanguage)
        isEssentialSongId(songId) -> vocabLesson(songId)?.source
        // Not installed (removed film): null, the card waits and keeps its progress.
        isReeViewSongId(songId) -> reeView.installed(reeViewMovieId(songId))?.film?.let(::reeViewReviewLesson)
        else -> content.installedLesson(songId)
    }

    fun gameWordProgress(targetLanguage: String): Flow<List<GameWordProgress>> = dao.gameWords(targetLanguage)

    fun solveGameWord(
        targetLanguage: String,
        songId: String,
        lexemeId: String,
        revealDelayMs: Long = 0L,
        usedCellIndices: List<Int> = emptyList()
    ) = operation("ذخیرهٔ پیشرفت ناموفق / Could not save game progress") {
        if(revealDelayMs > 0) delay(revealDelayMs)
        withContext(Dispatchers.IO) { dao.solveGameWord(targetLanguage, songId, lexemeId, usedCellIndices.joinToString(",")) }
    }

    /** Index new installed-song vocabulary once; assigned levels and solved words survive restarts. */
    suspend fun syncGameWords(targetLanguage: String, subscribed: Boolean): List<GameWordDefinition> {
        val installedIds = withContext(Dispatchers.IO) {
            dao.installedPackages().filter { it.state in InstalledStates.USABLE }
                .map { it.songId }.toSet()
        }
        val sources = catalog.value.filter { song ->
            song.s("id") in installedIds && song.s("language") == targetLanguage &&
                (subscribed || !isPaidSong(song.s("id")))
        }.sortedBy { it.s("id") }
        val definitions = buildList {
            sources.forEach { song ->
                val lesson = try { content.installedLesson(song.s("id")) }
                    catch(cancelled: CancellationException) { throw cancelled }
                    catch(_: Exception) { null } ?: return@forEach
                lesson.teachingVocabulary().forEach { word ->
                    val lemma = word.s("lemma").trim()
                    val answer = lemma.filter { it.isLetter() }
                    val lexeme = word.s("lexemeId")
                    if(lexeme.isNotBlank() && answer.isNotBlank()) add(GameWordDefinition(
                        targetLanguage = targetLanguage,
                        songId = song.s("id"),
                        lexemeId = lexeme,
                        songTitle = song.s("title"),
                        lemma = lemma,
                        letterAnswer = answer,
                        translationFa = word.s("translationFa"),
                        translationEn = word.s("translationEn")
                    ))
                }
            }
        }
        withContext(Dispatchers.IO) {
            mutationMutex.withLock {
                database.withTransaction {
                    val addedAt = System.currentTimeMillis()
                    dao.addGameWords(definitions.map { GameWordProgress(targetLanguage, it.songId, it.lexemeId, addedAt = addedAt) })
                    val pending = dao.pendingGameWords(targetLanguage)
                    val sizes = balancedGameLevelSizes(pending.size)
                    var offset = 0
                    val firstLevel = (dao.maxGameLevel(targetLanguage) ?: -1) + 1
                    sizes.forEachIndexed { levelOffset, size ->
                        repeat(size) { position ->
                            val pendingWord = pending[offset++]
                            dao.placeGameWord(targetLanguage, pendingWord.songId, pendingWord.lexemeId, firstLevel + levelOffset, position)
                        }
                    }
                }
            }
        }
        return definitions
    }

    /**
     * The account tab's chart and lists: every downloaded song in [targetLanguage] and what its lesson teaches (words,
     * voices, grammar, notes, questions, sentences & expressions). A paid song counts as downloaded, but its items join only with
     * Premium (like its cards).
     */
    internal suspend fun learningCollection(targetLanguage: String): LearningCollection {
        val subscribed = PremiumEntitlement.active.value
        val songs = catalog.value.filter { it.s("language") == targetLanguage }.associateBy { it.s("id") }
        val rows = withContext(Dispatchers.IO) { dao.installedPackages() }
            .filter { it.songId in songs && it.state in InstalledStates.USABLE }
            .sortedBy { it.songId }
        val items = mutableListOf<CollectionItem>()
        for(row in rows) {
            val song = songs.getValue(row.songId)
            if(!subscribed && isPaidSong(row.songId)) continue
            val lesson = try { content.installedLesson(row.songId) }
                catch(cancelled: CancellationException) { throw cancelled }
                catch(_: Exception) { null } ?: continue
            items += withContext(Dispatchers.Default) { lessonCollectionItems(row.songId, song.s("title"), lesson) }
        }
        return withContext(Dispatchers.Default) { buildLearningCollection(rows.size, items, targetLanguage) }
    }

    /** SpellPad words: key words (`highlights.vocabulary`) of installed songs in [targetLanguage], open cards only. */
    internal suspend fun spellingWords(targetLanguage: String): List<SpellingWord> {
        val subscribed = PremiumEntitlement.active.value
        val paid = catalog.value.map { it.s("id") }.filter { isPaidSong(it) }.toSet()
        val words = mutableListOf<SpellingWord>()
        for(row in withContext(Dispatchers.IO) { dao.installedPackages() }.sortedBy { it.songId }) {
            val source = try { content.installedLesson(row.songId) }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(_: Exception) { null }
            if(source == null || source.s("targetLanguage") != targetLanguage || source.s("songId") != row.songId) continue
            if(row.songId in paid && !subscribed) continue // a Premium song has no free words
            words += withContext(Dispatchers.Default) {
                source.spellingWords(row.songId, LessonAccess(premium = row.songId in paid, subscribed = subscribed))
            }
        }
        // 504 Essential Words and 1100 Words (bundled, English only) come after the songs' key words.
        if(targetLanguage == EssentialWordsLanguage) VocabBook.entries.forEach { words += vocabCatalog(it).spellingWords() }
        return words.distinctWords()
    }

    /** The bundled 504 Essential Words lessons, parsed once. */
    internal suspend fun essentialWords(): EssentialWordsBook = EssentialWordsStore.book(getApplication<Application>())
    /** A word book's lesson list (504 or 1100). */
    internal suspend fun vocabCatalog(book: VocabBook): VocabCatalog = VocabStore.catalog(getApplication<Application>(), book)
    /** One lesson of either word book (1100 lessons are read from their own file). */
    internal suspend fun vocabLesson(songId: String): EssentialLesson? = VocabStore.lesson(getApplication<Application>(), songId)

    /** Keys (songId|lexemeId) of the 504 words in the Leitner box. */
    val essentialLeitner: StateFlow<Set<String>> = dao.reviews()
        .map { rows -> rows.filter { isEssentialSongId(it.songId) }.map { essentialWordKey(it.songId, it.lexemeId) }.toSet() }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Adds every given word of a 504 lesson that is not in the Leitner box yet (progress of the others is kept). */
    fun addEssentialLessonToLeitner(songId: String, lexemeIds: List<String>) {
        if(!isEssentialSongId(songId)) return
        operation("ذخیره پیشرفت ناموفق / Progress save failed") {
            val keys = reviewWordKeysFor(songId)
            val completed = mutationMutex.withLock { withContext(Dispatchers.IO) { database.withTransaction {
                var added = false
                for(id in lexemeIds.filter(String::isNotBlank)) if(dao.addReviewWord(id, songId, keys[id].orEmpty())) added = true
                added
            } } }
            if(completed) {
                Notices.show("به لایتنر اضافه شدند / Added to Leitner", NoticeKind.SUCCESS,
                    com.hydro.reedance.R.drawable.uicon_box_filled)
                activity.complete()
            }
        }
    }

    /** Adds a 504 word to the Leitner box (stage 1, due now) or takes it out again. */
    fun toggleEssentialLeitner(songId: String, lexemeId: String) {
        if(!isEssentialSongId(songId)) return
        toggleLeitner(songId, lexemeId)
    }

    /**
     * The box on a word card — a song's word, a film's word or a word book's word — separate from the library mark
     * ([toggleBookmark]): a word with no bookmark can enter the box, and taking it out keeps its bookmark. Adding puts
     * the card at stage one, due now; removing deletes the card and its schedule on purpose (it starts over).
     */
    fun toggleLeitner(songId: String, lexemeId: String) {
        if(songId.isBlank() || lexemeId.isBlank()) return
        operation("ذخیره پیشرفت ناموفق / Progress save failed") {
            val key = reviewWordKeyFor(songId, lexemeId)
            val added = mutationMutex.withLock { withContext(Dispatchers.IO) { database.withTransaction {
                if(dao.review(lexemeId, songId) != null) { dao.deleteReview(lexemeId, songId); false }
                else dao.addReviewWord(lexemeId, songId, key)
            } } }
            Notices.show(if(added) "به لایتنر اضافه شد / Added to Leitner" else "از لایتنر برداشته شد / Leitner card removed",
                if(added) NoticeKind.SUCCESS else NoticeKind.INFO,
                if(added) com.hydro.reedance.R.drawable.uicon_box_filled else com.hydro.reedance.R.drawable.uicon_box)
            if(added) activity.complete()
        }
    }

    /**
     * A word the learner types in (no song) enters the Leitner box like a marked one, with the same schedule, deck and
     * widget — but its text lives in [ManualWordsStore], because no pack holds it. The first [FreeManualWords] words are
     * free; after that the sheet asks for a subscription ([premiumRequired]), and nothing is added.
     */
    fun addManualWord(word: String, meaning: String, example: String = "") {
        val text = word.trim()
        val gloss = meaning.trim()
        if(text.isEmpty() || gloss.isEmpty()) return
        if(manualWords.words.value.any { it.word.equals(text, ignoreCase = true) }) {
            Notices.show("این واژه از قبل در لایتنر توست / Already in your Leitner box", NoticeKind.INFO,
                com.hydro.reedance.R.drawable.uicon_box_filled)
            return
        }
        if(!PremiumEntitlement.active.value && manualWords.words.value.size >= FreeManualWords) {
            premiumRequired.tryEmit(Unit)
            return
        }
        operation("ذخیره پیشرفت ناموفق / Progress save failed") {
            val entry = manualWords.add(text, gloss, example)
            val key = reviewWordKey(settings.value.targetLanguage, text)
            mutationMutex.withLock { withContext(Dispatchers.IO) { database.withTransaction {
                dao.addReviewWord(entry.lexemeId, ManualSongId, key)
            } } }
            Notices.show("به لایتنر اضافه شد / Added to Leitner", NoticeKind.SUCCESS,
                com.hydro.reedance.R.drawable.uicon_box_filled)
        }
    }

    /** Takes a typed word (and its card) out of the Leitner box; the learner's own list is the only place it lives. */
    fun removeManualWord(id: String) {
        operation("ذخیره پیشرفت ناموفق / Progress save failed") {
            val entry = manualWords.find(id) ?: return@operation
            mutationMutex.withLock { withContext(Dispatchers.IO) { database.withTransaction {
                dao.deleteReview(entry.lexemeId, ManualSongId)
            } } }
            manualWords.remove(id)
            Notices.show("واژه از لایتنر برداشته شد / Word removed from Leitner", NoticeKind.INFO,
                com.hydro.reedance.R.drawable.uicon_box)
        }
    }

    internal suspend fun gymRound(targetLanguage: String): List<GymQuestion> {
        val history = dao.questionHistory().associate { PracticeKey(it.songId, it.questionId) to it.lastAnswered }
        val candidates = mutableListOf<GymQuestion>()
        val subscribed = PremiumEntitlement.active.value
        for (row in dao.installedPackages()) {
            val source = try { content.installedLesson(row.songId) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            if (source == null || source.s("targetLanguage") != targetLanguage || source.s("songId") != row.songId) continue
            if (!subscribed && isPaidSong(row.songId, source)) continue // a Premium song has no free questions
            // The pack's questions only (ANDROID_PACKS_HANDOFF_FA.md §B7.3); a song whose audio was removed keeps its
            // other questions but not the listening ones.
            val audio = hasSongAudio(source)
            candidates += withContext(Dispatchers.Default) {
                preparePracticeQuestions(source).filter { audio || it.listening == null }
            }
        }
        return withContext(Dispatchers.Default) { selectGymRound(candidates, history) }
    }

    /** Whether the song's own audio is on the phone (the learner may remove it to free space, MEDIA_OFFLOAD §9). */
    internal fun hasSongAudio(lesson: JsonObject): Boolean = songFeatures(lesson).songAudio

    /** What still works for this installed song with the media the learner removed (§9); text always does. */
    internal fun songFeatures(lesson: JsonObject): com.hydro.reedance.domain.OfflineFeatures {
        val removed = mediaOffload.removed(lesson.s("songId"))
        if(removed.isEmpty()) return com.hydro.reedance.domain.OfflineFeatures.ALL
        return com.hydro.reedance.domain.PackMediaPlan.offlineFeatures(com.hydro.reedance.domain.PackKind.SONG, lesson, removed)
    }

    /**
     * «حذف صوت» (§7.1): this song's playback stops first (never a player on a deleted file), then the files of [groups]
     * go. Progress, Leitner cards and bookmarks stay. Always allowed, also without a subscription; never automatic.
     */
    fun removeSongMedia(songId: String, groups: Set<com.hydro.reedance.domain.MediaGroup>) {
        if(groups.isEmpty() || isEssentialSongId(songId)) return
        operation("حذف صوت ناموفق / Could not remove the audio") {
            if(controller?.currentMediaItem?.mediaId == songId) {
                pause()
                mediaMutex.withLock { controller?.clearMediaItems() }
                started.value = false; playing.value = false; activePlayback.value = null
            }
            val freed = com.hydro.reedance.install.PackInstaller(appContext).removeMedia(songId, groups)
            showNotice("صوت حذف شد؛ ${com.hydro.reedance.domain.formatBytes(freed, fa = true)} آزاد شد. / " +
                "Audio removed; ${com.hydro.reedance.domain.formatBytes(freed, fa = false)} freed.", NoticeKind.SUCCESS)
        }
    }

    /** «دانلود صوت» (§7.2): the same pack again, through the install worker (progress, network, cancel). */
    fun restoreSongMedia(songId: String) {
        if(songLocked(songId)) { showNotice(SubscriptionNeededMessage, NoticeKind.PREMIUM); premiumRequired.tryEmit(Unit); return }
        // A new pack on the host is an update instead (it brings the audio back too), never a restore from an older pack.
        if(songHostChanged.value[songId] == true) { installPackage(songId); return }
        viewModelScope.launch {
            val bundled = try { withContext(Dispatchers.IO) { dao.installed(songId)?.state } == "BUNDLED" } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { false }
            if(!bundled && !networkAvailable()) { showNotice(OfflineRestoreMessage, NoticeKind.OFFLINE); return@launch }
            enqueuePackWork(workDataOf("restoreSong" to songId, "catalogAccess" to catalogAccessFor(songId), "restoreBundled" to bundled.toString()),
                onDone = { showNotice(SongAudioBackMessage, NoticeKind.SUCCESS) })
        }
    }
    private fun networkAvailable(): Boolean {
        val manager = appContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** «حذف ویدئوها» of an installed film (§8): its cards keep their text, words and practice. */
    /** «حذف ویدئوها» (§7.1): the message says what was freed, or that it failed. Join the job to refresh after it. */
    fun removeReeViewClips(movieId: String): Job =
        operation("حذف ویدئوها ناموفق / Could not remove the videos") {
            val freed = reeView.removeClips(movieId)
            showNotice("ویدئوها حذف شد؛ ${com.hydro.reedance.domain.formatBytes(freed, fa = true)} آزاد شد. / " +
                "Videos removed; ${com.hydro.reedance.domain.formatBytes(freed, fa = false)} freed.", NoticeKind.SUCCESS)
        }

    /** Sizes of an installed film for its «حذف ویدئوها (⟨حجم⟩)» item (§8.1), like [songStorage]. */
    internal suspend fun reeViewStorage(film: com.hydro.reedance.install.InstalledReeView): com.hydro.reedance.domain.PackStorage =
        withContext(Dispatchers.IO) {
            val sizes = film.dir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }?.associate { it.name to it.length() }.orEmpty()
            com.hydro.reedance.domain.PackMediaPlan.packStorage(com.hydro.reedance.domain.PackKind.REEVIEW, film.film, sizes)
        }

    /** Sizes of an installed song for the removal sheet and the storage page (§8.2), or null when it is not installed. */
    internal suspend fun songStorage(songId: String): com.hydro.reedance.domain.PackStorage? = withContext(Dispatchers.IO) {
        val row = dao.installed(songId) ?: return@withContext null
        val data = content.installedLesson(songId) ?: return@withContext null
        val sizes = File(row.activePath).listFiles()?.filter { it.isFile && !it.name.startsWith(".") }?.associate { it.name to it.length() }.orEmpty()
        com.hydro.reedance.domain.PackMediaPlan.packStorage(com.hydro.reedance.domain.PackKind.SONG, data, sizes)
    }

    /**
     * Teacher voices (Studio 1.0.76): the song's one take `voice.<ext>` that narrates every box in order; null when the
     * learner removed the voices to free space or the file is missing.
     */
    internal suspend fun voiceTake(lesson: JsonObject): File? =
        content.voiceAudioFile(lesson.s("songId"), lesson.obj("voices").obj("audio").s("path"))
    internal suspend fun installedVersion(songId: String): Long = withContext(Dispatchers.IO) { dao.installed(songId)?.activeVersionCode?.toLong() ?: 0L }

    /**
     * Teacher voices (SONG_VOICES_FA.md §6.7): the `links.lexemeIds` of a box whose question was answered wrong or with
     * «نمی‌دونم» go to the review box exactly like a word missed in the song quiz (box one, due now); a word not in the
     * box yet is added.
     */
    fun recordVoiceMisses(songId: String, lexemeIds: Collection<String>) {
        if(lexemeIds.isEmpty()) return
        val current = lesson.value
        operation("ذخیره پیشرفت ناموفق / Progress save failed") {
            val keys = reviewWordKeysFor(songId, current)
            mutationMutex.withLock { withContext(Dispatchers.IO) { database.withTransaction {
                val now = System.currentTimeMillis()
                lexemeIds.forEach { id -> dao.missReviewWord(id, songId, keys[id].orEmpty(), now) }
            } } }
            activity.complete()
        }
    }
    internal suspend fun listeningAudio(source: JsonObject): File? = content.audioFile(source.s("songId"), source)

    internal suspend fun recordGym(entry: GymQuestion, answer: List<String>, grade: Grade) {
        val song = entry.key.songId
        val encoded = withContext(Dispatchers.Default) { Gson().toJson(answer) }
        dao.saveResult(QuizResult(song, entry.key.questionId, dao.installed(song)?.activeVersionCode ?: 1, encoded, grade.correct))
    }

    /**
     * A ReeView practice answer (§9.3): the result under the card key, and every missed word goes to the film's Leitner
     * box, like a song quiz answer.
     */
    internal suspend fun recordReeView(entry: GymQuestion, answer: List<String>, grade: Grade) {
        val cardKey = entry.key.songId
        val movieId = reeViewMovieId(cardKey)
        val version = reeView.installed(movieId)?.version?.takeIf { it > 0 } ?: 1
        val encoded = withContext(Dispatchers.Default) { Gson().toJson(answer) }
        val film = reeViewFilmId(movieId)
        val keys = if(grade.missed.isEmpty()) emptyMap() else reviewWordKeysFor(film)
        mutationMutex.withLock { withContext(Dispatchers.IO) { database.withTransaction {
            dao.saveResult(QuizResult(cardKey, entry.key.questionId, version, encoded, grade.correct))
            val now = System.currentTimeMillis()
            grade.missed.forEach { id -> dao.missReviewWord(id, film, keys[id].orEmpty(), now) }
        } } }
    }

    fun record(q: JsonObject, answer: List<String>, grade: Grade) {
        val sourceLesson = lesson.value ?: return
        val sourceSong = sourceLesson.s("songId")
        operation("ذخیره پیشرفت ناموفق / Progress save failed") {
            val encoded = withContext(Dispatchers.Default) { Gson().toJson(answer) }
            val keys = if(grade.missed.isEmpty()) emptyMap() else withContext(Dispatchers.Default) { reviewWordKeys(sourceSong, sourceLesson) }
            mutationMutex.withLock { withContext(Dispatchers.IO) { database.withTransaction {
                dao.saveResult(QuizResult(sourceSong, q.s("id"), dao.installed(sourceSong)?.activeVersionCode ?: 1, encoded, grade.correct))
                val now = System.currentTimeMillis()
                grade.missed.forEach { id -> dao.missReviewWord(id, sourceSong, keys[id].orEmpty(), now) }
            } } }
            activity.complete()
        }
    }
    override fun onCleared() {
        com.hydro.reedance.AppLog.i("model", "cleared")
        speech?.close()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        checkpoints.close()
        // Room is application-lifetime storage; do not synchronously close/join its executors on the UI thread.
        super.onCleared()
    }
}

/** Shortest time Home's refresh spinner stays up. */
private const val MinRefreshMs = 700L

/** A lyric line practised on its own (AppModel.practiceLine). */
data class LinePractice(val lineId: String, val mode: Int) {
    companion object { const val SLOW = 1; const val LOOP = 2 }
}
/** A slow line: three quarters of the normal speed, slow enough to hear each word and still sound natural. */
const val SlowLineSpeed = .75f
/** The breath between two rounds of a repeated line. */
const val LineLoopGapMs = 350L
/** A repeated or slow line pauses this long before its end, so not even the start of the next line slips out. */
const val LineStopLeadMs = 40L
/** Only if the player ever ran this far past its own stop does the app pause it itself. */
const val LineStopFallbackMs = 150L
/** A pause this close to the line's end is the line's end (the player's own stop), not the user. */
const val LineEndToleranceMs = 250L

/**
 * Where a lyric line ends: its own endMs, else the next line's start, else [fallbackLengthMs] after its start. Never
 * after the next line's start: an endMs that runs into the next line (the schema allows it) would play the next line.
 */
fun lyricLineEndMs(lines: List<com.google.gson.JsonObject>, index: Int, fallbackLengthMs: Long = 6_000L): Long {
    val line = lines[index]
    val start = line.get("startMs")?.asLong ?: 0L
    val own = line.get("endMs")?.takeIf { !it.isJsonNull }?.asLong
    val next = lines.getOrNull(index + 1)?.get("startMs")?.asLong
    val end = own?.let { if(next != null) minOf(it, next) else it } ?: next ?: (start + fallbackLengthMs)
    return end.coerceAtLeast(start + 300)
}

/** The same word in another song or film (Leitner shows it to vary the example): its sentence and source. */
data class SharedWordExample(val songId: String, val lexemeId: String, val title: String, val artist: String,
    val text: String, val translationFa: String, val translationEn: String)

/** §9.2: said once when the subscription ends while the app is open. */
internal const val NoSongAudioMessage = "صوت این آهنگ حذف شده. از منوی ⋮ دوباره دانلودش کن. / This song's audio was removed. Download it again from the ⋮ menu."
internal const val SongAudioBackMessage = "صوت برگشت. / The audio is back."
internal const val OfflineRestoreMessage = "برای دانلود صوت به اینترنت وصل شو. / Connect to the internet to download the audio."
internal const val SubscriptionNeededMessage = "برای دانلود این محتوا اشتراک لازمه. / A subscription is needed to download this."
internal const val SubscriptionEndedMessage = "اشتراکت تمام شد. محتوای پریمیوم تا تمدید قفله. پیشرفتت محفوظه. / Your subscription ended. Premium content is locked until you renew; your progress is kept."
