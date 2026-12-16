package com.hydro.reedance.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import com.google.gson.JsonObject
import com.hydro.reedance.comments.CommentServices
import com.hydro.reedance.data.s
import com.hydro.reedance.domain.BidiText
import com.hydro.reedance.domain.latestSongs
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.Image
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
 * The Player tab (in the bar where Explore was; Explore opens from Home's «همه ›»): a music player for just listening,
 * laid out like a music app's home. A greeting; «اخیراً گوش دادی» (the last songs played here, two per row);
 * «تازه‌های ری‌دنس» (the newest songs of the song language as big covers: a downloaded one plays here, another opens its
 * download page); and the songs — two colour tabs, «ری‌دنس» (the downloaded Reedance songs) and «گوشی» (the phone's own
 * songs, after the audio permission), a search, and one card per song; the playing one opens up with its progress.
 * When the playing song isn't on screen a player card rises above the bar; it and the songs open the full player.
 * Both lists play through the app's one Media3 player (PlaybackService: notification, headset, the song equalizer, and
 * floating lyrics for Reedance songs).
 */
internal const val PlayerRoute = "player"

// One colour for the whole Player tab (the user's call: «یک‌دست», not colourful): the app's blue, so «ری‌دنس» and
// «گوشی», their lists, the section headers and the Premium marks all match. Only the covers bring their own colours.
private val PlayerTint = UiTint.Blue
private val PlayerTintDeep = Color(0xFF0066CC)
private val ReedanceTabTint = PlayerTint
private val PhoneTabTint = PlayerTint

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
    LaunchedEffect(Unit) { model.loadMusicRecent() }
    val storedRecent by model.musicRecent.collectAsStateWithLifecycle()
    // A Reedance song still downloaded (fresh: its lock follows the subscription), a phone song while the access lasts.
    val recent = remember(storedRecent, reedance, granted) {
        storedRecent.mapNotNull { track ->
            if(track.songId != null) reedance?.firstOrNull { it.id == track.id } else track.takeIf { granted }
        }.filterNot { it.locked }.take(4)
    }
    val newest = remember(catalog, targetLanguage) { latestSongs(catalog.filter { it.s("language") == targetLanguage }).take(10) }
    val active by model.activePlayback.collectAsStateWithLifecycle()
    val started by model.started.collectAsStateWithLifecycle()
    val playing by model.playing.collectAsStateWithLifecycle()
    val queue by model.musicQueue.collectAsStateWithLifecycle()
    var fullPlayer by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(tab) { mutableStateOf("") }
    val tint = if(tab == 0) ReedanceTabTint else PhoneTabTint
    val tracks = if(tab == 0) reedance else phone
    val shown = remember(tracks, query) {
        val words = query.trim()
        if(words.isEmpty()) tracks else tracks?.filter { it.title.contains(words, true) || it.artist.contains(words, true) }
    }
    val current = active?.takeIf { started }
    val currentTrack = current?.let { song -> queue.firstOrNull { it.id == song.songId } }
    val currentTint = if(current != null && isLocalTrackId(current.songId)) PhoneTabTint else ReedanceTabTint
    val coverColor = current?.let { rememberArtColor(it.songId, currentTrack?.songId ?: it.songId.takeUnless(::isLocalTrackId), it.coverPath,
        it.coverUrl, currentTrack?.uri, currentTrack?.artworkUri, currentTint) } ?: currentTint
    val headerInset = LocalOverlayTopInset.current
    val bottomInset = LocalOverlayBottomInset.current
    val listState = rememberLazyListState()
    // The player card above the bar shows while the playing song's own card isn't on screen (never both at once).
    val currentId = current?.songId
    val currentOnScreen by remember(currentId) { derivedStateOf { listState.layoutInfo.visibleItemsInfo.any { it.key == currentId } } }
    val requestPhone = {
        val activity = context as? android.app.Activity
        val blocked = refusedOnce && activity != null && !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(activity, audioReadPermission())
        // Refused for good: only the app's system settings can allow it now.
        if(blocked) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        else permission.launch(audioReadPermission())
    }
    val playable = tracks.orEmpty().filterNot { it.locked }
    val shuffleAll = { playable.randomOrNull()?.let { if(!model.shuffle.value) model.toggleShuffle(); model.playMusic(tracks.orEmpty(), it) }; Unit }
    val playAll = { playable.firstOrNull()?.let { if(model.shuffle.value) model.toggleShuffle(); model.playMusic(tracks.orEmpty(), it) }; Unit }
    // A song that is already playing opens the full player; another starts with its list after it.
    fun play(list: List<MusicTrack>, track: MusicTrack) {
        when {
            track.locked -> openPremium()
            current?.songId == track.id && queue.any { it.id == track.id } -> fullPlayer = true
            else -> model.playMusic(list, track)
        }
    }
    Box(Modifier.fillMaxSize()) {
        TabTinted(tint) {
            LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = headerInset + 12.dp,
                bottom = bottomInset + (if(current != null) MusicBarHeight + 16.dp else 0.dp) + 24.dp)) {
                item(key = "player:greeting") { Greeting(tint, playable.isNotEmpty(), shuffleAll) }
                if(recent.isNotEmpty()) item(key = "player:recent") {
                    Column(Modifier.padding(top = 26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        HomeSectionHeader(tr("اخیراً گوش دادی", "Recently played"), null, UiIcons.RotateLeft, PlayerTint)
                        recent.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { track ->
                                    RecentCard(track, current?.songId == track.id, playing, Modifier.weight(1f).fillMaxHeight()) { play(recent, track) }
                                }
                                if(pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                if(newest.isNotEmpty()) item(key = "player:newest") {
                    Column(Modifier.padding(top = 26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        HomeSectionHeader(tr("تازه‌های ری‌دنس", "New on Reedance"), tr("دانلودشده‌ها همین‌جا پخش می‌شن", "Downloaded ones play right here"),
                            UiIcons.SparklesFilled, PlayerTint, tr("همه", "All"), openExplore)
                        LazyRow(Modifier.fillMaxWidth().padding(horizontal = 0.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(newest, key = { it.s("id") }) { song ->
                                val id = song.s("id")
                                val track = reedance?.firstOrNull { it.id == id }
                                NewSongCard(song, track, current?.songId == id && playing, subscribed, ReedanceTabTint) {
                                    if(track != null) play(reedance.orEmpty(), track) else openSong(id)
                                }
                            }
                        }
                    }
                }
                item(key = "player:songs") {
                    Column(Modifier.padding(top = 26.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        HomeSectionHeader(tr("آهنگ‌هات", "Your songs"), tr("آهنگ‌های دانلودی و آهنگ‌های گوشیت", "Your downloads and your phone's songs"),
                            UiIcons.HeadphonesFilled, tint)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ColorChip(PillOption(tr("ری‌دنس", "Reedance"), UiIcons.MusicNote, filledIcon = UiIcons.MusicNoteFilled),
                                ReedanceTabTint, tab == 0, { tab = 0 }, count = reedance?.size?.let { appNumber(it) })
                            ColorChip(PillOption(tr("گوشی", "Phone"), UiIcons.Phone, filledIcon = UiIcons.PhoneFilled),
                                PhoneTabTint, tab == 1, { tab = 1 }, count = phone?.takeIf { granted }?.size?.let { appNumber(it) })
                        }
                    }
                }
                when {
                    tab == 1 && !granted -> item(key = "player:permission") {
                        PlayerNote(UiIcons.PhoneFilled, PhoneTabTint, tr("آهنگ‌های گوشیت رو اینجا گوش بده", "Listen to your phone's songs here"),
                            tr("برای اینکه آهنگ‌های گوشیت اینجا بیان، ری‌دنس باید به فایل‌های صوتی گوشی دسترسی داشته باشه. فقط می‌خونه‌شون، چیزی رو عوض نمی‌کنه.",
                                "To list your phone's songs here, Reedance needs access to your audio files. It only reads them and never changes anything."),
                            tr("اجازه بده", "Allow access"), requestPhone)
                    }
                    tracks == null || shown == null -> item(key = "player:loading") {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = tint) }
                    }
                    tracks.isEmpty() && tab == 0 -> item(key = "player:empty-reedance") {
                        PlayerNote(UiIcons.ListMusic, ReedanceTabTint, tr("هنوز آهنگی دانلود نکردی", "No downloaded songs yet"),
                            tr("آهنگ‌هایی که از ری‌دنس می‌گیری اینجا جمع می‌شن تا هر وقت خواستی فقط گوششون بدی.",
                                "The songs you get from Reedance gather here, ready whenever you just want to listen."),
                            tr("رفتن به کشف", "Go to Explore"), openExplore)
                    }
                    tracks.isEmpty() -> item(key = "player:empty-phone") {
                        PlayerNote(UiIcons.ListMusic, PhoneTabTint, tr("آهنگی توی گوشیت پیدا نشد", "No songs found on your phone"),
                            tr("فایل‌های موسیقی‌ای که روی گوشیت باشن خودکار اینجا میان.", "Music files on your phone show up here by themselves."))
                    }
                    else -> {
                        if(tracks.size > 8) item(key = "player:search") {
                            Box(Modifier.padding(bottom = 12.dp)) {
                                CatalogSearchField(query, { query = it }, tr("جست‌وجوی آهنگ یا خواننده", "Search songs or artists"))
                            }
                        }
                        item(key = "player:actions") { ListHeader(shown, tint, playable.isNotEmpty(), playAll, shuffleAll) }
                        if(shown.isEmpty()) item(key = "player:no-match") {
                            Text(tr("آهنگی با این اسم پیدا نشد.", "No song by that name."), Modifier.fillMaxWidth().padding(32.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        }
                        items(shown, key = { it.id }) { track ->
                            val isCurrent = current?.songId == track.id
                            TrackCard(model, track, isCurrent, isCurrent && playing, tint) { play(tracks, track) }
                        }
                    }
                }
            }
        }
        if(current != null) PrefetchNeighbourArt(model)
        AnimatedVisibility(current != null && !currentOnScreen, Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset + 8.dp),
            enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            val song = current ?: return@AnimatedVisibility
            // The bar in the tab keeps the tab's one colour; only the full player takes on the cover's.
            MusicBar(model, song, currentTrack, playing, PlayerTint) { fullPlayer = true }
        }
    }
    // The full player's «بیشتر از …»: the playing singer's other songs.
    LaunchedEffect(currentId) { if(currentId != null && isLocalTrackId(currentId)) phoneOpened = true }
    val picks = remember(currentId, current?.artist, catalog, reedance, phone, targetLanguage) {
        val song = current ?: return@remember emptyList()
        val names = artistNames(song.artist)
        if(names.isEmpty()) return@remember emptyList()
        fun same(artist: String) = artistNames(artist).any { it in names }
        if(isLocalTrackId(song.songId)) phone.orEmpty().filter { it.id != song.songId && same(it.artist) }.take(15)
            .map { ArtistPick(it.id, it.title, it, "", false) }
        else catalog.filter { it.s("language") == targetLanguage && it.s("id") != song.songId && same(it.s("artist")) }.take(15).map { item ->
            val id = item.s("id")
            ArtistPick(id, item.s("title"), reedance?.firstOrNull { it.id == id }, item.s("coverUrl"), item.s("access") == "paid")
        }
    }
    if(fullPlayer && current != null) FullPlayerSheet(model, current, currentTrack, coverColor, { fullPlayer = false }, openSong, picks,
        // A song already in the queue plays from there; another starts the singer's songs as the queue.
        { next -> play(if(queue.any { it.id == next.id }) queue else picks.mapNotNull { it.track }, next) }, subscribed)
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


/** The top of the tab: a round avatar, «سلام …!» with the user's display name, and a shuffle shortcut. */
@Composable private fun Greeting(tint: Color, canPlay: Boolean, shuffleAll: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val profile = remember(context) { CommentServices.profile(context) }
    val name by profile.name.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(Brush.linearGradient(listOf(PlayerTint, PlayerTintDeep))),
            contentAlignment = Alignment.Center) {
            val initial = name?.trim()?.firstOrNull()?.uppercase()
            if(initial != null) Text(initial, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = Color.White)
            else AppIcon(UiIcons.UserFilled, null, Modifier.size(22.dp), tint = Color.White)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(name?.trim()?.takeIf { it.isNotEmpty() }?.let { tr("سلام ${BidiText.isolate(it)}!", "Hi, $it!") } ?: tr("سلام!", "Hi there!"),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tr("امروز چی گوش بدیم؟", "What shall we play today?"), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        PressIconButton(shuffleAll, Modifier.size(44.dp).clip(CircleShape).background(colors.surface), enabled = canPlay) {
            AppIcon(UiIcons.Shuffle, tr("پخش تصادفی", "Shuffle play"), Modifier.size(18.dp), tint = if(canPlay) tint else colors.onSurfaceVariant)
        }
    }
}

/** «اخیراً گوش دادی»: a small card — cover, singer over the name (bold); the playing one in its colour with the moving bars. */
@Composable private fun RecentCard(track: MusicTrack, current: Boolean, playing: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint = if(track.songId == null) PhoneTabTint else ReedanceTabTint
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier.clip(RoundedCornerShape(18.dp)).background(colors.surface).clickable(onClick = onClick).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box {
                TrackArt(track.id, track.title, track.songId, track.coverPath, track.coverUrl, track.uri, track.artworkUri, tint, Modifier.size(44.dp), 12.dp)
                if(current) Box(Modifier.matchParentSize().clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .35f)),
                    contentAlignment = Alignment.Center) { EqualizerBars(playing, Color.White, Modifier.size(16.dp)) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(track.artist.ifBlank { tr("خوانندهٔ ناشناس", "Unknown artist") }, style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = if(current) tint else colors.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * «تازه‌های ری‌دنس»: a tall cover with a frosted round button in the middle — play for a downloaded song (the moving
 * bars while it plays), download for the others — a crown on a Premium song without a subscription, the name and singer.
 */
@Composable private fun NewSongCard(song: JsonObject, track: MusicTrack?, playing: Boolean, subscribed: Boolean, tint: Color, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val id = song.s("id")
    val premium = song.s("access") == "paid" && !subscribed
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.width(140.dp).clip(RoundedCornerShape(22.dp)).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().height(170.dp).shadow(10.dp, RoundedCornerShape(22.dp), ambientColor = tint.copy(alpha = .5f), spotColor = tint.copy(alpha = .5f))) {
                CoverImage(id, song.s("title"), Modifier.fillMaxSize(), coverUrl = song.s("coverUrl"), cornerRadius = 22.dp)
                Box(Modifier.matchParentSize().clip(RoundedCornerShape(22.dp))
                    .background(Brush.verticalGradient(.55f to Color.Transparent, 1f to Color.Black.copy(alpha = .28f))))
                Box(Modifier.align(Alignment.Center).size(46.dp).clip(CircleShape).background(Color.White.copy(alpha = .78f))
                    .border(1.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                    when {
                        playing -> EqualizerBars(true, tint, Modifier.size(18.dp))
                        track != null -> AppIcon(UiIcons.PlayFilled, tr("پخش", "Play"), Modifier.size(18.dp), tint = tint)
                        else -> AppIcon(UiIcons.CloudDownloadFilled, tr("دریافت", "Get"), Modifier.size(20.dp), tint = tint)
                    }
                }
                if(premium) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(CircleShape).background(PlayerTint),
                    contentAlignment = Alignment.Center) { AppIcon(UiIcons.CrownFilled, tr("با اشتراک", "Premium"), Modifier.size(14.dp), tint = Color.White) }
                if(track != null && !playing) Box(Modifier.align(Alignment.BottomStart).padding(8.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = .45f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text(tr("دانلودشده", "Downloaded"), style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(song.s("title"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.s("artist"), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Over the songs: how many and how long, «تصادفی» and a big round «پخش همه». */
@Composable private fun ListHeader(tracks: List<MusicTrack>, tint: Color, canPlay: Boolean, playAll: () -> Unit, shuffleAll: () -> Unit) {
    val minutes = (tracks.sumOf { it.durationMs } / 60_000).toInt()
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(tr("${appNumber(tracks.size)} آهنگ", "${appNumber(tracks.size)} songs"), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
            if(minutes > 0) Text(tr("${appNumber(minutes)} دقیقه موسیقی", "${appNumber(minutes)} min of music"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        PressIconButton(shuffleAll, Modifier.size(48.dp).background(tint.copy(alpha = .14f), CircleShape), enabled = canPlay) {
            AppIcon(UiIcons.Shuffle, tr("پخش تصادفی", "Shuffle play"), Modifier.size(19.dp), tint = tint)
        }
        PressIconButton(playAll, Modifier.size(56.dp).shadow(8.dp, CircleShape, ambientColor = tint, spotColor = tint).background(tint, CircleShape),
            enabled = canPlay) {
            AppIcon(UiIcons.PlayFilled, tr("پخش همه", "Play all"), Modifier.size(20.dp), tint = Color.White)
        }
    }
}

/**
 * One song as its own card: cover, singer over the name (left-aligned like every song list), and its length in a soft
 * pill (or «اشتراک» on a locked song). The playing song's card opens up: its name in colour, a round pause / play
 * button, and the progress with both times under it.
 */
@Composable private fun TrackCard(model: AppModel, track: MusicTrack, current: Boolean, playing: Boolean, tint: Color, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(20.dp))
            .background(if(current) lerp(colors.surface, tint, .07f) else colors.surface).clickable(onClick = onClick)
            .padding(10.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box {
                    TrackArt(track.id, track.title, track.songId, track.coverPath, track.coverUrl, track.uri, track.artworkUri, tint,
                        Modifier.size(52.dp).then(if(current) Modifier.shadow(8.dp, RoundedCornerShape(14.dp), ambientColor = tint, spotColor = tint) else Modifier), 14.dp)
                    if(track.locked) Box(Modifier.matchParentSize().clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = .38f)),
                        contentAlignment = Alignment.Center) { AppIcon(UiIcons.Lock, null, Modifier.size(18.dp), tint = Color.White) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(track.artist.ifBlank { tr("خوانندهٔ ناشناس", "Unknown artist") }, style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold,
                        color = if(current) tint else colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                when {
                    current -> PressIconButton(model::toggleActivePlayback, Modifier.size(42.dp).background(tint.copy(alpha = .14f), CircleShape)) {
                        AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, if(playing) tr("مکث", "Pause") else tr("پخش", "Play"),
                            Modifier.size(16.dp), tint = tint)
                    }
                    track.locked -> Box(Modifier.background(PlayerTint.copy(alpha = .12f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text(tr("اشتراک", "Premium"), style = MaterialTheme.typography.labelSmall, color = PlayerTint, fontWeight = FontWeight.Bold)
                    }
                    track.durationMs > 0 -> Box(Modifier.background(tint.copy(alpha = .1f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text(clock(track.durationMs), style = MaterialTheme.typography.labelSmall, color = tint, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if(current) {
                val position by model.position.collectAsStateWithLifecycle()
                val duration by model.duration.collectAsStateWithLifecycle()
                val fraction = if(duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(clock(position), fontSize = 11.sp, color = tint, fontWeight = FontWeight.Bold)
                    Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(tint.copy(alpha = .16f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(tint, CircleShape))
                    }
                    Text(clock(duration), fontSize = 11.sp, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

/** Three bars that dance while the song plays (still when paused, with reduced motion, or under a sheet). */
@Composable private fun EqualizerBars(playing: Boolean, color: Color, modifier: Modifier = Modifier) {
    val moving = playing && !LocalReducedMotion.current && !LocalBackgroundMotion.current.paused
    val still = floatArrayOf(.45f, .85f, .6f)
    val heights = if(moving) {
        val transition = rememberInfiniteTransition(label = "equalizer-bars")
        List(3) { bar ->
            transition.animateFloat(.25f, 1f, infiniteRepeatable(tween(380 + bar * 140, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "bar-$bar").value
        }
    } else still.toList()
    Canvas(modifier) {
        val gap = size.width * .16f
        val bar = (size.width - gap * 2) / 3
        heights.forEachIndexed { index, height ->
            val h = size.height * height
            drawRoundRect(color, Offset(index * (bar + gap), size.height - h), Size(bar, h), CornerRadius(bar / 2))
        }
    }
}

/** The colour of a song's cover (a vivid, mid-dark tone white text reads on), cached; [fallback] until known or without art. */
private val artColors = java.util.concurrent.ConcurrentHashMap<String, Int>()
private val noArtColor = java.util.Collections.synchronizedSet(HashSet<String>())

@Composable private fun rememberArtColor(id: String, songId: String?, coverPath: String?, coverUrl: String, uri: String?, artworkUri: String?,
    fallback: Color): Color {
    val context = LocalContext.current
    var found by remember(id) { mutableStateOf(artColors[id]?.let { Color(it) }) }
    LaunchedEffect(id) {
        if(found != null || id in noArtColor) return@LaunchedEffect
        val bitmap: android.graphics.Bitmap? = try {
            if(songId == null && uri != null) loadPhoneArt(context, id, uri, artworkUri, SmallArt)?.asAndroidBitmap()
            else coverUrl.takeIf { it.isNotBlank() }?.let { cachedRemoteCover(it) ?: remoteCover(context, it) }
                ?: coverPath?.let { path -> withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 8 }) } }
        } catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch(_: Exception) { null }
        val color = bitmap?.let { withContext(Dispatchers.Default) { coverTone(it) } }
        if(color == null) noArtColor += id else { artColors[id] = color; found = Color(color) }
    }
    return animateColorAsState(found ?: fallback, tween(500), label = "cover-colour").value
}

/** The cover's leading colour, weighted toward saturated pixels, kept mid-dark (white text) and not grey. */
internal fun coverTone(source: android.graphics.Bitmap): Int? = try {
    val soft = if(Build.VERSION.SDK_INT >= 26 && source.config == android.graphics.Bitmap.Config.HARDWARE)
        source.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else source
    val small = android.graphics.Bitmap.createScaledBitmap(soft, 24, 24, true)
    var r = 0.0; var g = 0.0; var b = 0.0; var weight = 0.0
    val hsv = FloatArray(3)
    for(y in 0 until small.height) for(x in 0 until small.width) {
        val pixel = small.getPixel(x, y)
        android.graphics.Color.colorToHSV(pixel, hsv)
        val w = .04 + hsv[1] * hsv[2] * hsv[2]
        r += android.graphics.Color.red(pixel) * w; g += android.graphics.Color.green(pixel) * w; b += android.graphics.Color.blue(pixel) * w; weight += w
    }
    android.graphics.Color.colorToHSV(android.graphics.Color.rgb((r / weight).toInt(), (g / weight).toInt(), (b / weight).toInt()), hsv)
    if(hsv[1] > .12f) hsv[1] = hsv[1].coerceIn(.42f, .82f)
    hsv[2] = hsv[2].coerceIn(.34f, .6f)
    android.graphics.Color.HSVToColor(hsv)
} catch(_: Exception) { null }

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

internal const val SmallArt = 256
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
@Composable internal fun phoneArtwork(id: String, uri: String, artworkUri: String?, px: Int): ImageBitmap? {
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

/**
 * The player card above the bar (once the top card has scrolled away): the progress fills it softly in the cover's
 * colour; cover, name, previous / play / next. Tap: the full player.
 */
@Composable private fun MusicBar(model: AppModel, song: ActivePlayback, track: MusicTrack?, playing: Boolean, color: Color, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val position by model.position.collectAsStateWithLifecycle()
    val duration by model.duration.collectAsStateWithLifecycle()
    val fraction = if(duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Box(Modifier.fillMaxWidth().padding(horizontal = navigationMenuHorizontalInset), contentAlignment = Alignment.Center) {
        Surface(Modifier.navigationBarWidth { navigationMenuWidth(false) }.height(MusicBarHeight), shape = RoundedCornerShape(24.dp),
            color = colors.surface, contentColor = colors.onSurface, shadowElevation = 8.dp, tonalElevation = 0.dp) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(Modifier.fillMaxSize().clickable(onClick = open)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(color.copy(alpha = .12f)))
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(fraction).height(3.dp).background(color))
                    Row(Modifier.fillMaxSize().padding(start = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TrackArt(song.songId, song.title, track?.songId ?: song.songId.takeUnless { isLocalTrackId(it) }, song.coverPath, song.coverUrl,
                            track?.uri, track?.artworkUri, color, Modifier.size(50.dp), 14.dp)
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            // A long name scrolls sideways on its own.
                            MarqueeText(song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            MarqueeText(song.artist.ifBlank { tr("خوانندهٔ ناشناس", "Unknown artist") }, style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant)
                        }
                        PressIconButton(model::musicPrevious, Modifier.size(40.dp)) {
                            AppIcon(UiIcons.PreviousFilled, tr("آهنگ قبلی", "Previous song"), Modifier.size(16.dp), tint = colors.onSurface)
                        }
                        PressIconButton(model::toggleActivePlayback, Modifier.size(46.dp).background(color, CircleShape)) {
                            AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, if(playing) tr("مکث", "Pause") else tr("پخش", "Play"),
                                Modifier.size(18.dp), tint = Color.White)
                        }
                        PressIconButton(model::musicNext, Modifier.size(40.dp)) {
                            AppIcon(UiIcons.NextFilled, tr("آهنگ بعدی", "Next song"), Modifier.size(16.dp), tint = colors.onSurface)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The full player: a wash of the cover's colour from the top, the big cover, name, seek bar and times, shuffle /
 * previous / play / next / repeat in that colour, what plays next, and the song's lesson for a Reedance song.
 */
@Composable private fun FullPlayerSheet(model: AppModel, song: ActivePlayback, track: MusicTrack?, color: Color, dismiss: () -> Unit,
    openSong: (String) -> Unit, picks: List<ArtistPick>, playPick: (MusicTrack) -> Unit, subscribed: Boolean) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    // The cover's colour from the very top of the screen (behind the status bar) fading into the sheet.
    val base = sheetContainerColor(colors)
    val wash = lerp(base, color, if(dark) .5f else .32f)
    // On a dark sheet the controls take a lighter tone of the cover's colour.
    val accent = if(dark) lerp(color, Color.White, .35f) else color
    val position by model.position.collectAsStateWithLifecycle()
    val duration by model.duration.collectAsStateWithLifecycle()
    val playing by model.playing.collectAsStateWithLifecycle()
    val shuffle by model.shuffle.collectAsStateWithLifecycle()
    val repeat by model.musicRepeat.collectAsStateWithLifecycle()
    val upNext by model.musicUpNext.collectAsStateWithLifecycle()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val songId = track?.songId ?: song.songId.takeUnless { isLocalTrackId(it) }
    // A full-screen sheet, edge to edge: the colour runs behind the status bar, the content keeps clear of both bars.
    ReedanceBottomSheet(onDismissRequest = dismiss, fullScreen = true) {
        val dismissSheet = LocalSheetDismiss.current
        Box(Modifier.fillMaxSize().background(base)) {
          Box(Modifier.fillMaxWidth().height(560.dp).background(Brush.verticalGradient(listOf(wash, wash.copy(alpha = 0f)))))
          // Scrolls: the player, then the singer's other songs under it.
          Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding()) {
            // The top: a handle to drag it down, «بستن» and where the song plays from.
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(colors.onSurface.copy(alpha = .3f)))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                PressIconButton({ dismissSheet {} }, Modifier.size(48.dp)) {
                    AppIcon(UiIcons.ChevronDown, tr("بستن", "Close"), Modifier.size(22.dp), tint = colors.onSurface)
                }
                Text(if(isLocalTrackId(song.songId)) tr("در حال پخش از گوشی", "Playing from your phone") else tr("در حال پخش از ری‌دنس", "Playing from Reedance"),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = colors.onSurface.copy(alpha = .75f),
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.size(48.dp))
            }
          Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 4.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                TrackArt(song.songId, song.title, songId, song.coverPath, song.coverUrl, track?.uri, track?.artworkUri, color,
                    Modifier.padding(top = 4.dp).fillMaxWidth(.8f).aspectRatio(1f).shadow(24.dp, RoundedCornerShape(28.dp), ambientColor = color, spotColor = color), 28.dp)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(song.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(song.artist.ifBlank { tr("خوانندهٔ ناشناس", "Unknown artist") }, style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(Modifier.fillMaxWidth()) {
                        WaveSeekBar(value = dragging ?: position.toFloat(), duration = duration.toFloat(), playing = playing, ink = accent, capsule = true,
                            interpolate = dragging == null, onValueChange = { dragging = it },
                            onValueChangeFinished = { dragging?.let { model.seek(it.toLong()) }; dragging = null })
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(clock(dragging?.toLong() ?: position), fontSize = 11.sp, color = colors.onSurfaceVariant)
                            Text(clock(duration), fontSize = 11.sp, color = colors.onSurfaceVariant)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        PressIconButton(model::toggleShuffle, Modifier.size(48.dp).background(if(shuffle) accent.copy(alpha = .16f) else Color.Transparent, CircleShape)) {
                            AppIcon(UiIcons.Shuffle, if(shuffle) tr("پخش تصادفی روشنه", "Shuffle on") else tr("پخش تصادفی", "Shuffle"),
                                Modifier.size(19.dp), tint = if(shuffle) accent else colors.onSurfaceVariant)
                        }
                        PressIconButton(model::musicPrevious, Modifier.size(56.dp)) {
                            AppIcon(UiIcons.PreviousFilled, tr("آهنگ قبلی", "Previous song"), Modifier.size(24.dp), tint = colors.onSurface)
                        }
                        PressIconButton(model::toggleActivePlayback, Modifier.size(76.dp).shadow(12.dp, CircleShape, ambientColor = color, spotColor = color)
                            .background(color, CircleShape)) {
                            AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, if(playing) tr("مکث", "Pause") else tr("پخش", "Play"),
                                Modifier.size(28.dp), tint = Color.White)
                        }
                        PressIconButton(model::musicNext, Modifier.size(56.dp)) {
                            AppIcon(UiIcons.NextFilled, tr("آهنگ بعدی", "Next song"), Modifier.size(24.dp), tint = colors.onSurface)
                        }
                        PressIconButton(model::cycleMusicRepeat, Modifier.size(48.dp).background(if(repeat != 0) accent.copy(alpha = .16f) else Color.Transparent, CircleShape)) {
                            AppIcon(if(repeat == 2) UiIcons.RepeatOne else UiIcons.Repeat,
                                when(repeat) { 1 -> tr("تکرار همه", "Repeat all"); 2 -> tr("تکرار همین آهنگ", "Repeat this song"); else -> tr("تکرار", "Repeat") },
                                Modifier.size(19.dp), tint = if(repeat != 0) accent else colors.onSurfaceVariant)
                        }
                    }
                }
                upNext?.let { next ->
                    Row(Modifier.fillMaxWidth().clip(InsetControlShape).background(colors.surface).clickable(onClick = model::musicNext)
                        .padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TrackArt(next.id, next.title, next.songId, next.coverPath, next.coverUrl, next.uri, next.artworkUri, color, Modifier.size(44.dp), 12.dp)
                        Column(Modifier.weight(1f)) {
                            Text(tr("بعدی", "Up next"), style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.Bold)
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text("${next.title} · ${next.artist.ifBlank { tr("خوانندهٔ ناشناس", "Unknown artist") }}", Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        AppIcon(UiIcons.NextFilled, null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                    }
                }
                if(songId != null) PressTextButton({ dismissSheet { openSong(songId) } }) {
                    AppIcon(UiIcons.BookOpen, null, Modifier.size(16.dp), tint = accent)
                    Spacer(Modifier.width(6.dp))
                    Text(tr("رفتن به درس این آهنگ", "Open this song's lesson"), color = accent, fontWeight = FontWeight.Bold)
                }
            }
          }
          if(picks.isNotEmpty()) MoreFromArtist(song.artist, picks, accent, subscribed, Modifier.padding(top = 4.dp, bottom = 24.dp)) { pick ->
              val next = pick.track
              if(next == null) dismissSheet { openSong(pick.id) } else playPick(next)
          }
          }
        }
    }
}

/** A song by the same singer: a downloaded or phone song plays (its [track]); a Reedance song not downloaded yet opens its page. */
private data class ArtistPick(val id: String, val title: String, val track: MusicTrack?, val coverUrl: String, val premium: Boolean)

/** The singer names in an artist line ("Kygo, Selena Gomez", "A feat. B", "A & B", "A x B"), lower-cased. */
internal fun artistNames(artist: String): Set<String> =
    artist.lowercase().split(Regex("\\s*(,|&|/|;|\\bfeat\\.?|\\bft\\.?|\\bwith\\b|\\sx\\s|\\sand\\s|،|\\sو\\s)\\s*"))
        .map { it.trim(' ', '(', ')', '[', ']', '.') }.filter { it.length > 1 }.toSet()

/**
 * The full player's last part: «بیشتر از …» — the playing singer's other songs (a phone song: the phone's songs by them;
 * a Reedance song: the catalog's, downloaded or not) as small covers in a row.
 */
@Composable private fun MoreFromArtist(artist: String, picks: List<ArtistPick>, tint: Color, subscribed: Boolean, modifier: Modifier,
    onPick: (ArtistPick) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(tint.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
                AppIcon(UiIcons.UserFilled, null, Modifier.size(17.dp), tint = tint)
            }
            Column(Modifier.weight(1f)) {
                Text(tr("بیشتر از ${BidiText.isolate(artist)}", "More from $artist"), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tr("${appNumber(picks.size)} آهنگ دیگه از همین خواننده", "${appNumber(picks.size)} more by this singer"),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(picks, key = { it.id }) { pick ->
                    val track = pick.track
                    Column(Modifier.width(118.dp).clip(RoundedCornerShape(18.dp)).clickable { onPick(pick) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(118.dp)) {
                            if(track != null) TrackArt(track.id, track.title, track.songId, track.coverPath, track.coverUrl, track.uri, track.artworkUri, tint,
                                Modifier.fillMaxSize(), 18.dp)
                            else CoverImage(pick.id, pick.title, Modifier.fillMaxSize(), coverUrl = pick.coverUrl, cornerRadius = 18.dp)
                            Box(Modifier.align(Alignment.BottomEnd).padding(7.dp).size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = .82f)),
                                contentAlignment = Alignment.Center) {
                                if(track != null) AppIcon(UiIcons.PlayFilled, tr("پخش", "Play"), Modifier.size(13.dp), tint = tint)
                                else AppIcon(UiIcons.CloudDownloadFilled, tr("دریافت", "Get"), Modifier.size(15.dp), tint = tint)
                            }
                            if(pick.premium && !subscribed) Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(24.dp).clip(CircleShape).background(PlayerTint),
                                contentAlignment = Alignment.Center) { AppIcon(UiIcons.CrownFilled, tr("با اشتراک", "Premium"), Modifier.size(12.dp), tint = Color.White) }
                        }
                        Text(pick.title, Modifier.padding(horizontal = 2.dp), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
