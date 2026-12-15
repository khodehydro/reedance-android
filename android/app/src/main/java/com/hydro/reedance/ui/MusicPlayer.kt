package com.hydro.reedance.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.data.ActivePlayback
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.MusicTrack
import com.hydro.reedance.data.audioReadPermission
import com.hydro.reedance.data.canReadPhoneMusic
import com.hydro.reedance.data.isLocalTrackId
import com.hydro.reedance.data.phoneTracks
import com.hydro.reedance.domain.PremiumEntitlement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Player tab (in the bar where Explore was; Explore opens from Home's «همه ›»): a music player for just listening.
 * Two colour tabs — «ری‌دنس» (the downloaded Reedance songs of the song language) and «گوشی» (the phone's own songs,
 * after the audio permission) — a list, and a player card at the bottom (cover, name, progress, previous / play / next)
 * that opens the full player (big cover, seek bar, shuffle and repeat, and «رفتن به درس» for a Reedance song).
 * Both lists play through the app's one Media3 player (PlaybackService: notification, headset, the song equalizer, and
 * floating lyrics for Reedance songs).
 */
internal const val PlayerRoute = "player"

private val ReedanceTabTint = UiTint.Orange
private val PhoneTabTint = UiTint.Teal

@Composable internal fun MusicPlayerScreen(model: AppModel, targetLanguage: String, openSong: (String) -> Unit,
    openPremium: () -> Unit, openExplore: () -> Unit) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val installedIds by model.installedIds.collectAsStateWithLifecycle()
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val reedance by produceState<List<MusicTrack>?>(null, installedIds, catalog, targetLanguage, subscribed) {
        value = model.reedanceTracks(targetLanguage)
    }
    // The permission can change in the system settings while the app is away: checked again on every return.
    var granted by remember { mutableStateOf(canReadPhoneMusic(context)) }
    var refusedOnce by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if(event == Lifecycle.Event.ON_RESUME) granted = canReadPhoneMusic(context) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if(!ok) refusedOnce = true
    }
    // The phone's songs are read the first time «گوشی» opens (not on every visit to the tab).
    var phoneOpened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(tab) { if(tab == 1) phoneOpened = true }
    val phone by produceState<List<MusicTrack>?>(null, granted, phoneOpened) {
        if(phoneOpened) value = if(granted) phoneTracks(context) else emptyList()
    }
    val active by model.activePlayback.collectAsStateWithLifecycle()
    val started by model.started.collectAsStateWithLifecycle()
    val playing by model.playing.collectAsStateWithLifecycle()
    val queue by model.musicQueue.collectAsStateWithLifecycle()
    var fullPlayer by rememberSaveable { mutableStateOf(false) }
    val tint = if(tab == 0) ReedanceTabTint else PhoneTabTint
    val tracks = if(tab == 0) reedance else phone
    val current = active?.takeIf { started }
    val headerInset = LocalOverlayTopInset.current
    val bottomInset = LocalOverlayBottomInset.current
    val requestPhone = {
        val activity = context as? android.app.Activity
        val blocked = refusedOnce && activity != null && !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(activity, audioReadPermission())
        // Refused for good: only the app's system settings can allow it now.
        if(blocked) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        else permission.launch(audioReadPermission())
    }
    Box(Modifier.fillMaxSize()) {
        TabTinted(tint) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = headerInset + 8.dp,
                bottom = bottomInset + (if(current != null) MusicBarHeight + 16.dp else 0.dp) + 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item(key = "tabs") {
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ColorChip(PillOption(tr("ری‌دنس", "Reedance"), UiIcons.MusicNote, filledIcon = UiIcons.MusicNoteFilled),
                            ReedanceTabTint, tab == 0, { tab = 0 }, count = reedance?.size?.let { appNumber(it) })
                        ColorChip(PillOption(tr("گوشی", "Phone"), UiIcons.Phone, filledIcon = UiIcons.PhoneFilled),
                            PhoneTabTint, tab == 1, { tab = 1 }, count = phone?.takeIf { granted }?.size?.let { appNumber(it) })
                    }
                }
                when {
                    tab == 1 && !granted -> item(key = "permission") {
                        PlayerNote(UiIcons.PhoneFilled, PhoneTabTint, tr("آهنگ‌های گوشیت رو اینجا گوش بده", "Listen to your phone's songs here"),
                            tr("برای اینکه آهنگ‌های گوشیت اینجا بیان، ری‌دنس باید به فایل‌های صوتی گوشی دسترسی داشته باشه. فقط می‌خونه‌شون، چیزی رو عوض نمی‌کنه.",
                                "To list your phone's songs here, Reedance needs access to your audio files. It only reads them and never changes anything."),
                            tr("اجازه بده", "Allow access"), requestPhone)
                    }
                    tracks == null -> item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = tint) }
                    }
                    tracks.isEmpty() && tab == 0 -> item(key = "empty-reedance") {
                        PlayerNote(UiIcons.ListMusic, ReedanceTabTint, tr("هنوز آهنگی دانلود نکردی", "No downloaded songs yet"),
                            tr("آهنگ‌هایی که از ری‌دنس می‌گیری اینجا جمع می‌شن تا هر وقت خواستی فقط گوششون بدی.",
                                "The songs you get from Reedance gather here, ready whenever you just want to listen."),
                            tr("رفتن به کشف", "Go to Explore"), openExplore)
                    }
                    tracks.isEmpty() -> item(key = "empty-phone") {
                        PlayerNote(UiIcons.ListMusic, PhoneTabTint, tr("آهنگی توی گوشیت پیدا نشد", "No songs found on your phone"),
                            tr("فایل‌های موسیقی‌ای که روی گوشیت باشن خودکار اینجا میان.", "Music files on your phone show up here by themselves."))
                    }
                    else -> {
                        item(key = "actions") {
                            PlayAllRow(tracks.count { !it.locked }, tint,
                                playAll = { tracks.firstOrNull { !it.locked }?.let { if(model.shuffle.value) model.toggleShuffle(); model.playMusic(tracks, it) } },
                                shuffleAll = { tracks.filterNot { it.locked }.randomOrNull()?.let { if(!model.shuffle.value) model.toggleShuffle(); model.playMusic(tracks, it) } })
                        }
                        items(tracks, key = { it.id }) { track ->
                            val isCurrent = current?.songId == track.id
                            TrackRow(track, isCurrent, isCurrent && playing, tint) {
                                when {
                                    track.locked -> openPremium()
                                    isCurrent && queue.any { it.id == track.id } -> fullPlayer = true
                                    else -> model.playMusic(tracks, track)
                                }
                            }
                        }
                    }
                }
            }
        }
        if(current != null) PrefetchNeighbourArt(model)
        if(current != null) MusicBar(model, current, queue.firstOrNull { it.id == current.songId }, playing,
            if(isLocalTrackId(current.songId)) PhoneTabTint else ReedanceTabTint,
            { fullPlayer = true }, Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset + 8.dp))
    }
    if(fullPlayer && current != null) FullPlayerSheet(model, current, queue.firstOrNull { it.id == current.songId },
        if(isLocalTrackId(current.songId)) PhoneTabTint else ReedanceTabTint, { fullPlayer = false }, openSong)
}

private val MusicBarHeight = 72.dp

/** A short card: an icon in its colour, a title, a line and an optional button (permission, empty lists). */
@Composable private fun PlayerNote(icon: Int, tint: Color, title: String, body: String, action: String? = null, onAction: () -> Unit = {}) {
    GroupedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(56.dp).background(tint.copy(alpha = .14f), CircleShape), contentAlignment = Alignment.Center) {
                AppIcon(icon, null, Modifier.size(26.dp), tint = tint)
            }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if(action != null) PressButton(onAction, Modifier.padding(top = 4.dp), colors = ButtonDefaults.buttonColors(containerColor = tint, contentColor = Color.White)) {
                Text(action, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable private fun PlayAllRow(count: Int, tint: Color, playAll: () -> Unit, shuffleAll: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("${appNumber(count)} آهنگ", "${appNumber(count)} songs"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        PressButton(shuffleAll, enabled = count > 0, colors = ButtonDefaults.buttonColors(containerColor = tint.copy(alpha = .14f), contentColor = tint)) {
            AppIcon(UiIcons.Shuffle, null, Modifier.size(16.dp), tint = tint)
            Spacer(Modifier.width(6.dp))
            Text(tr("تصادفی", "Shuffle"), fontWeight = FontWeight.Bold)
        }
        PressButton(playAll, enabled = count > 0, colors = ButtonDefaults.buttonColors(containerColor = tint, contentColor = Color.White)) {
            AppIcon(UiIcons.PlayFilled, null, Modifier.size(14.dp), tint = Color.White)
            Spacer(Modifier.width(6.dp))
            Text(tr("پخش همه", "Play all"), fontWeight = FontWeight.Bold)
        }
    }
}

/** One song: cover, name and singer (left-aligned like every song list), and its length, a lock or the playing mark. */
@Composable private fun TrackRow(track: MusicTrack, current: Boolean, playing: Boolean, tint: Color, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if(current) tint.copy(alpha = .1f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TrackArt(track.id, track.title, track.songId, track.coverPath, track.coverUrl, track.uri, track.artworkUri, tint, Modifier.size(50.dp), 12.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(track.title, style = MaterialTheme.typography.bodyLarge, fontWeight = if(current) FontWeight.Bold else FontWeight.Medium,
                    color = if(current) tint else colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist.ifBlank { tr("خوانندهٔ ناشناس", "Unknown artist") }, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            when {
                track.locked -> AppIcon(UiIcons.Lock, tr("با اشتراک", "With a subscription"), Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                current -> AppIcon(if(playing) UiIcons.WaveformFilled else UiIcons.PauseFilled,
                    if(playing) tr("در حال پخش", "Playing") else tr("مکث", "Paused"), Modifier.size(18.dp), tint = tint)
                track.durationMs > 0 -> Text(clock(track.durationMs), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, fontSize = 11.sp)
            }
        }
    }
}

/** A Reedance song's cover (package or catalog), or a phone song's album art; a note on a soft wash when it has none. */
@Composable private fun TrackArt(id: String, title: String, songId: String?, coverPath: String?, coverUrl: String, uri: String?,
    artworkUri: String?, tint: Color, modifier: Modifier, radius: Dp) {
    val shape = RoundedCornerShape(radius)
    if(songId != null) {
        SongArtwork(songId, title, coverPath, modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh), coverUrl = coverUrl, cornerRadius = radius)
        return
    }
    val art = if(uri != null) phoneArtwork(id, uri, artworkUri, if(radius >= 20.dp) LargeArt else SmallArt) else null
    Box(modifier.clip(shape).background(tint.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
        if(art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else AppIcon(UiIcons.MusicNoteFilled, null, Modifier.fillMaxSize(.42f), tint = tint)
    }
}

private const val SmallArt = 256
private const val LargeArt = 720
private val phoneArtCache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}
private val phoneArtMissing = java.util.Collections.synchronizedSet(HashSet<String>())
private fun phoneArtKey(id: String, px: Int) = "$id@$px"

/** Decodes (once) a phone song's embedded or album art at about [px] pixels into the cache; null when it has none. */
private suspend fun loadPhoneArt(context: android.content.Context, id: String, uri: String, artworkUri: String?, px: Int): ImageBitmap? {
    val key = phoneArtKey(id, px)
    phoneArtCache.get(key)?.let { return it }
    if(id in phoneArtMissing) return null
    val image = withContext(Dispatchers.IO) {
        try {
            val bitmap = if(Build.VERSION.SDK_INT >= 29)
                context.contentResolver.loadThumbnail(Uri.parse(uri), android.util.Size(px, px), null)
            else artworkUri?.let { art ->
                context.contentResolver.openInputStream(Uri.parse(art))?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = if(px <= SmallArt) 2 else 1 })
                }
            }
            bitmap?.asImageBitmap()?.also { phoneArtCache.put(key, it) }
        } catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch(_: Exception) { null }
    }
    if(image == null) phoneArtMissing += id
    return image
}

/**
 * A phone song's art, cached. Keyed by the song: when the song changes (next, previous, the end of a song) the old
 * cover never stays on screen. A large cover starts from the small one while it decodes.
 */
@Composable private fun phoneArtwork(id: String, uri: String, artworkUri: String?, px: Int): ImageBitmap? {
    val context = LocalContext.current
    val key = phoneArtKey(id, px)
    var art by remember(key) { mutableStateOf(phoneArtCache.get(key) ?: phoneArtCache.get(phoneArtKey(id, SmallArt))) }
    LaunchedEffect(key) {
        if(phoneArtCache.get(key) == null) loadPhoneArt(context, id, uri, artworkUri, px)?.let { art = it }
    }
    return art
}

/**
 * The songs before and after the current one (in the queue's shuffle order): their covers are decoded ahead (the phone's
 * art at both sizes, a Reedance cover from the internet), so «قبلی» and «بعدی» show their cover at once.
 */
@Composable private fun PrefetchNeighbourArt(model: AppModel) {
    val context = LocalContext.current
    val neighbours by model.musicNeighbours.collectAsStateWithLifecycle()
    LaunchedEffect(neighbours) {
        neighbours.forEach { track ->
            if(track.songId == null) {
                loadPhoneArt(context, track.id, track.uri, track.artworkUri, SmallArt)
                loadPhoneArt(context, track.id, track.uri, track.artworkUri, LargeArt)
            } else if(track.coverUrl.isNotBlank() && cachedRemoteCover(track.coverUrl) == null) {
                try { remoteCover(context, track.coverUrl) } catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch(_: Exception) { }
            }
        }
    }
}

/** The player card above the bar: cover, name, previous / play / next, and a thin progress line. Tap: the full player. */
@Composable private fun MusicBar(model: AppModel, song: ActivePlayback, track: MusicTrack?, playing: Boolean, tint: Color, open: () -> Unit,
    modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val position by model.position.collectAsStateWithLifecycle()
    val duration by model.duration.collectAsStateWithLifecycle()
    Box(modifier.fillMaxWidth().padding(horizontal = navigationMenuHorizontalInset), contentAlignment = Alignment.Center) {
        Surface(Modifier.navigationBarWidth { navigationMenuWidth(false) }.height(MusicBarHeight), shape = RoundedCornerShape(24.dp),
            color = colors.surface, contentColor = colors.onSurface, shadowElevation = 6.dp, tonalElevation = 0.dp) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(Modifier.fillMaxSize().clickable(onClick = open)) {
                    Row(Modifier.weight(1f).fillMaxWidth().padding(start = 10.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TrackArt(song.songId, song.title, track?.songId ?: song.songId.takeUnless { isLocalTrackId(it) }, song.coverPath, song.coverUrl,
                            track?.uri, track?.artworkUri, tint, Modifier.size(44.dp), 12.dp)
                        Column(Modifier.weight(1f)) {
                            Text(song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist.ifBlank { tr("خوانندهٔ ناشناس", "Unknown artist") }, style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        PressIconButton(model::musicPrevious, Modifier.size(40.dp)) {
                            AppIcon(UiIcons.PreviousFilled, tr("آهنگ قبلی", "Previous song"), Modifier.size(16.dp), tint = colors.onSurface)
                        }
                        PressIconButton(model::toggleActivePlayback, Modifier.size(44.dp).background(tint, CircleShape)) {
                            AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, if(playing) tr("مکث", "Pause") else tr("پخش", "Play"),
                                Modifier.size(17.dp), tint = Color.White)
                        }
                        PressIconButton(model::musicNext, Modifier.size(40.dp)) {
                            AppIcon(UiIcons.NextFilled, tr("آهنگ بعدی", "Next song"), Modifier.size(16.dp), tint = colors.onSurface)
                        }
                    }
                    val fraction = if(duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp).height(3.dp).clip(CircleShape).background(tint.copy(alpha = .18f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(tint))
                    }
                }
            }
        }
    }
}

/** The full player: big cover, name, seek bar and times, shuffle / previous / play / next / repeat, and the song's lesson. */
@Composable private fun FullPlayerSheet(model: AppModel, song: ActivePlayback, track: MusicTrack?, tint: Color, dismiss: () -> Unit,
    openSong: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val position by model.position.collectAsStateWithLifecycle()
    val duration by model.duration.collectAsStateWithLifecycle()
    val playing by model.playing.collectAsStateWithLifecycle()
    val shuffle by model.shuffle.collectAsStateWithLifecycle()
    val repeat by model.musicRepeat.collectAsStateWithLifecycle()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val songId = track?.songId ?: song.songId.takeUnless { isLocalTrackId(it) }
    ReedanceBottomSheet(onDismissRequest = dismiss) {
        val dismissSheet = LocalSheetDismiss.current
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            TrackArt(song.songId, song.title, songId, song.coverPath, song.coverUrl, track?.uri, track?.artworkUri, tint,
                Modifier.fillMaxWidth(.78f).aspectRatio(1f).shadow(14.dp, RoundedCornerShape(28.dp)), 28.dp)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(song.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(song.artist.ifBlank { tr("خوانندهٔ ناشناس", "Unknown artist") }, style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(Modifier.fillMaxWidth()) {
                    WaveSeekBar(value = dragging ?: position.toFloat(), duration = duration.toFloat(), playing = playing, ink = tint, capsule = true,
                        interpolate = dragging == null, onValueChange = { dragging = it },
                        onValueChangeFinished = { dragging?.let { model.seek(it.toLong()) }; dragging = null })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(clock(dragging?.toLong() ?: position), fontSize = 11.sp, color = colors.onSurfaceVariant)
                        Text(clock(duration), fontSize = 11.sp, color = colors.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    PressIconButton(model::toggleShuffle, Modifier.size(48.dp).background(if(shuffle) tint.copy(alpha = .16f) else Color.Transparent, CircleShape)) {
                        AppIcon(UiIcons.Shuffle, if(shuffle) tr("پخش تصادفی روشنه", "Shuffle on") else tr("پخش تصادفی", "Shuffle"),
                            Modifier.size(19.dp), tint = if(shuffle) tint else colors.onSurfaceVariant)
                    }
                    PressIconButton(model::musicPrevious, Modifier.size(52.dp)) {
                        AppIcon(UiIcons.PreviousFilled, tr("آهنگ قبلی", "Previous song"), Modifier.size(22.dp), tint = colors.onSurface)
                    }
                    PressIconButton(model::toggleActivePlayback, Modifier.size(68.dp).shadow(8.dp, CircleShape, ambientColor = tint, spotColor = tint)
                        .background(tint, CircleShape)) {
                        AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, if(playing) tr("مکث", "Pause") else tr("پخش", "Play"),
                            Modifier.size(26.dp), tint = Color.White)
                    }
                    PressIconButton(model::musicNext, Modifier.size(52.dp)) {
                        AppIcon(UiIcons.NextFilled, tr("آهنگ بعدی", "Next song"), Modifier.size(22.dp), tint = colors.onSurface)
                    }
                    PressIconButton(model::cycleMusicRepeat, Modifier.size(48.dp).background(if(repeat != 0) tint.copy(alpha = .16f) else Color.Transparent, CircleShape)) {
                        AppIcon(if(repeat == 2) UiIcons.RepeatOne else UiIcons.Repeat,
                            when(repeat) { 1 -> tr("تکرار همه", "Repeat all"); 2 -> tr("تکرار همین آهنگ", "Repeat this song"); else -> tr("تکرار", "Repeat") },
                            Modifier.size(19.dp), tint = if(repeat != 0) tint else colors.onSurfaceVariant)
                    }
                }
            }
            if(songId != null) PressTextButton({ dismissSheet { openSong(songId) } }) {
                AppIcon(UiIcons.BookOpen, null, Modifier.size(16.dp), tint = tint)
                Spacer(Modifier.width(6.dp))
                Text(tr("رفتن به درس این آهنگ", "Open this song's lesson"), color = tint, fontWeight = FontWeight.Bold)
            }
        }
    }
}
