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
import androidx.compose.foundation.lazy.itemsIndexed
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
 * The Player tab (in the bar where Explore was; Explore opens from Home's «همه ›»): a music player for just listening.
 * A "now playing" card at the top (in the colour of the song's cover), two colour tabs — «ری‌دنس» (the downloaded
 * Reedance songs of the song language) and «گوشی» (the phone's own songs, after the audio permission) — a search, and
 * the list as one rounded card. Once the top card scrolls away a player card rises above the bar; either opens the full
 * player (big cover, seek bar, shuffle and repeat, what plays next, and «رفتن به درس» for a Reedance song).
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
    // The player card above the bar shows once the top card has scrolled away (never both at once).
    val heroGone by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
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
    Box(Modifier.fillMaxSize()) {
        TabTinted(tint) {
            LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = headerInset + 8.dp,
                bottom = bottomInset + (if(current != null) MusicBarHeight + 16.dp else 0.dp) + 24.dp)) {
                item(key = "hero") {
                    if(current != null) NowPlayingCard(model, current, currentTrack, playing, coverColor) { fullPlayer = true }
                    else StartListeningCard(tint, playable.isNotEmpty(), shuffleAll)
                }
                item(key = "tabs") {
                    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    tracks == null || shown == null -> item(key = "loading") {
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
                        if(tracks.size > 8) item(key = "search") {
                            Box(Modifier.padding(bottom = 12.dp)) {
                                CatalogSearchField(query, { query = it }, tr("جست‌وجوی آهنگ یا خواننده", "Search songs or artists"))
                            }
                        }
                        item(key = "actions") { ListHeader(shown, tint, playable.isNotEmpty(), playAll, shuffleAll) }
                        if(shown.isEmpty()) item(key = "no-match") {
                            Text(tr("آهنگی با این اسم پیدا نشد.", "No song by that name."), Modifier.fillMaxWidth().padding(32.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        }
                        itemsIndexed(shown, key = { _, track -> track.id }) { index, track ->
                            val isCurrent = current?.songId == track.id
                            TrackRow(track, index, index == 0, index == shown.lastIndex, isCurrent, isCurrent && playing, tint) {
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
        AnimatedVisibility(current != null && heroGone, Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset + 8.dp),
            enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            val song = current ?: return@AnimatedVisibility
            MusicBar(model, song, currentTrack, playing, coverColor) { fullPlayer = true }
        }
    }
    if(fullPlayer && current != null) FullPlayerSheet(model, current, currentTrack, coverColor, { fullPlayer = false }, openSong)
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


/** The top card before anything plays: the tab's colour, a big note and «تصادفی» to start right away. */
@Composable private fun StartListeningCard(tint: Color, canPlay: Boolean, shuffleAll: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
        .background(Brush.linearGradient(listOf(tint, lerp(tint, Color.Black, .28f))))) {
        // Two soft rings and notes in the corner, like the Home subscription card's floating icons.
        Box(Modifier.align(Alignment.TopEnd).offset(x = 40.dp, y = (-40).dp).size(170.dp).border(26.dp, Color.White.copy(alpha = .08f), CircleShape))
        AppIcon(UiIcons.MusicNoteFilled, null, Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 26.dp).size(34.dp).rotate(12f),
            tint = Color.White.copy(alpha = .34f))
        AppIcon(UiIcons.MusicNoteFilled, null, Modifier.align(Alignment.TopEnd).padding(top = 72.dp, end = 78.dp).size(18.dp).rotate(-14f),
            tint = Color.White.copy(alpha = .22f))
        Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(52.dp).background(Color.White.copy(alpha = .18f), CircleShape), contentAlignment = Alignment.Center) {
                AppIcon(UiIcons.WaveformFilled, null, Modifier.size(24.dp), tint = Color.White)
            }
            Spacer(Modifier.height(2.dp))
            Text(tr("امروز چی گوش بدیم؟", "What shall we play?"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                color = Color.White)
            Text(tr("یه آهنگ از لیست انتخاب کن، یا بذار شانسی پخش کنیم.", "Pick a song from the list, or let us shuffle."),
                style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .82f))
            if(canPlay) PressButton(shuffleAll, Modifier.padding(top = 6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = tint)) {
                AppIcon(UiIcons.Shuffle, null, Modifier.size(16.dp), tint = tint)
                Spacer(Modifier.width(8.dp))
                Text(tr("پخش تصادفی", "Shuffle play"), fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * The top card while a song plays: painted in its cover's colour, with the cover, name and singer, a moving
 * "playing" mark, previous / play / next and the progress. Tap: the full player.
 */
@Composable private fun NowPlayingCard(model: AppModel, song: ActivePlayback, track: MusicTrack?, playing: Boolean, color: Color, open: () -> Unit) {
    val position by model.position.collectAsStateWithLifecycle()
    val duration by model.duration.collectAsStateWithLifecycle()
    val fraction = if(duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Box(Modifier.fillMaxWidth().shadow(14.dp, RoundedCornerShape(28.dp), ambientColor = color, spotColor = color)
        .clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(lerp(color, Color.White, .08f), lerp(color, Color.Black, .38f))))
        .clickable(onClick = open)) {
        Box(Modifier.align(Alignment.TopEnd).offset(x = 50.dp, y = (-50).dp).size(190.dp).border(30.dp, Color.White.copy(alpha = .07f), CircleShape))
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EqualizerBars(playing, Color.White, Modifier.size(14.dp))
                Text(if(playing) tr("در حال پخش", "Now playing") else tr("مکث شده", "Paused"), style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = .9f), fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Box(Modifier.background(Color.White.copy(alpha = .16f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(if(isLocalTrackId(song.songId)) tr("گوشی", "Phone") else tr("ری‌دنس", "Reedance"),
                        style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TrackArt(song.songId, song.title, track?.songId ?: song.songId.takeUnless { isLocalTrackId(it) }, song.coverPath, song.coverUrl,
                        track?.uri, track?.artworkUri, Color.White, Modifier.size(96.dp).shadow(10.dp, RoundedCornerShape(20.dp)), 20.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(song.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(song.artist.ifBlank { tr("خوانندهٔ ناشناس", "Unknown artist") }, style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = .78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(clock(position), fontSize = 11.sp, color = Color.White.copy(alpha = .78f))
                    Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = .24f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Color.White, CircleShape))
                    }
                    Text(clock(duration), fontSize = 11.sp, color = Color.White.copy(alpha = .78f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    PressIconButton(model::musicPrevious, Modifier.size(52.dp)) {
                        AppIcon(UiIcons.PreviousFilled, tr("آهنگ قبلی", "Previous song"), Modifier.size(20.dp), tint = Color.White)
                    }
                    Spacer(Modifier.width(18.dp))
                    PressIconButton(model::toggleActivePlayback, Modifier.size(60.dp).background(Color.White, CircleShape)) {
                        AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, if(playing) tr("مکث", "Pause") else tr("پخش", "Play"),
                            Modifier.size(22.dp), tint = lerp(color, Color.Black, .2f))
                    }
                    Spacer(Modifier.width(18.dp))
                    PressIconButton(model::musicNext, Modifier.size(52.dp)) {
                        AppIcon(UiIcons.NextFilled, tr("آهنگ بعدی", "Next song"), Modifier.size(20.dp), tint = Color.White)
                    }
                }
            }
        }
    }
}

/** Over the list: how many songs and how long, «تصادفی» and a big round «پخش همه». */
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
 * One song of the list, which reads as one rounded card ([first] / [last] round its ends): its number (or the moving
 * "playing" mark), cover, name and singer (left-aligned like every song list), and its length or a lock.
 */
@Composable private fun TrackRow(track: MusicTrack, index: Int, first: Boolean, last: Boolean, current: Boolean, playing: Boolean, tint: Color,
    onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val radius = GroupedCardRadius
    val shape = RoundedCornerShape(if(first) radius else 0.dp, if(first) radius else 0.dp, if(last) radius else 0.dp, if(last) radius else 0.dp)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth().clip(shape).background(colors.surface)) {
            Row(Modifier.fillMaxWidth().background(if(current) tint.copy(alpha = .1f) else Color.Transparent).clickable(onClick = onClick)
                .padding(start = 8.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                    if(current) EqualizerBars(playing, tint, Modifier.size(16.dp))
                    else Text(appNumber(index + 1), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1)
                }
                Box {
                    TrackArt(track.id, track.title, track.songId, track.coverPath, track.coverUrl, track.uri, track.artworkUri, tint, Modifier.size(50.dp), 14.dp)
                    if(track.locked) Box(Modifier.matchParentSize().clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = .38f)),
                        contentAlignment = Alignment.Center) { AppIcon(UiIcons.Lock, null, Modifier.size(18.dp), tint = Color.White) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(track.title, style = MaterialTheme.typography.bodyLarge, fontWeight = if(current) FontWeight.Bold else FontWeight.Medium,
                        color = if(current) tint else colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist.ifBlank { tr("خوانندهٔ ناشناس", "Unknown artist") }, style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                when {
                    track.locked -> Box(Modifier.background(UiTint.Purple.copy(alpha = .12f), CircleShape).padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text(tr("اشتراک", "Premium"), style = MaterialTheme.typography.labelSmall, color = UiTint.Purple, fontWeight = FontWeight.Bold)
                    }
                    track.durationMs > 0 -> Text(clock(track.durationMs), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, fontSize = 11.sp)
                }
            }
            if(!last) HorizontalDivider(Modifier.padding(start = 106.dp), color = colors.outlineVariant.copy(alpha = .45f))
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
                            Text(song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist.ifBlank { tr("خوانندهٔ ناشناس", "Unknown artist") }, style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    openSong: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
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
    ReedanceBottomSheet(onDismissRequest = dismiss) {
        val dismissSheet = LocalSheetDismiss.current
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to color.copy(alpha = if(dark) .5f else .32f), .55f to Color.Transparent)))
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 4.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(if(isLocalTrackId(song.songId)) tr("در حال پخش از گوشی", "Playing from your phone") else tr("در حال پخش از ری‌دنس", "Playing from Reedance"),
                    style = MaterialTheme.typography.labelLarge, color = colors.onSurface.copy(alpha = .7f), fontWeight = FontWeight.Bold)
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
    }
}
