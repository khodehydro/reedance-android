package com.hydro.reedance.ui

import com.hydro.reedance.domain.targetLanguageOf
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.R
import com.hydro.reedance.data.*
import com.google.gson.JsonObject
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.latestSongs
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Covers bundled in the app (none now: the Turkish test song's cover was removed); others load from coverUrl. */
@Suppress("UNUSED_PARAMETER") fun cover(id: String): Int? = null
// Approx. 6MB maximum, shared across Home/Explore; no image decode on the UI thread.
private val coverCache = object : LruCache<Int, Bitmap>(6 * 1024 * 1024) {
    override fun sizeOf(key: Int, value: Bitmap) = value.allocationByteCount
}
@Composable fun CoverImage(id: String, description: String, modifier: Modifier = Modifier, shapeProgress: Float = 0f, coverUrl: String = "", cornerRadius: Dp = GroupedCardRadius) {
    val resource = cover(id)
    val context = LocalContext.current.applicationContext
    val resources = context.resources
    val bitmap by produceState<Bitmap?>(resource?.let { coverCache.get(it) }, resource) {
        value = resource?.let { coverCache.get(it) } ?: if(resource == null) null else withContext(Dispatchers.IO) {
            coverCache.get(resource) ?: BitmapFactory.decodeResource(resources, resource,
                BitmapFactory.Options().apply { inSampleSize = 2; inScaled = false })?.also { coverCache.put(resource, it) }
        }
    }
    // Start from the in-memory copy so a scrolled-back tile doesn't flash its placeholder.
    val online by produceState(cachedRemoteCover(coverUrl)?.let { coverUrl to it }, coverUrl) {
        remoteCover(context, coverUrl)?.let { value = coverUrl to it }
    }
    // Draw-time clipping is independent of lazy animateItem/retained graphics layers.
    // Apply it to both placeholder and decoded image on every draw.
    Box(modifier.drawWithCache {
        val baseRadius = minOf(cornerRadius.toPx(), size.minDimension / 2f)
        val circleRadius = minOf(size.width, size.height) / 2f
        val radius = baseRadius + (circleRadius - baseRadius) * shapeProgress.coerceIn(0f, 1f)
        val outline = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(radius))) }
        onDrawWithContent { clipPath(outline) { this@onDrawWithContent.drawContent() } }
    }.background(MaterialTheme.colorScheme.secondaryContainer)) {
        (online?.takeIf { it.first == coverUrl }?.second ?: bitmap)?.let { Image(it.asImageBitmap(), description, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
    }
}
@Composable internal fun CatalogScreen(model: AppModel, home: Boolean, openSong: (String) -> Unit, openLibrary: () -> Unit,
    artistKey: String?, onArtist: (String?) -> Unit, explorePager: PagerState,
    openPremium: () -> Unit, openReeView: (String?) -> Unit = {}, explore: () -> Unit) {
    // The song list is the Explore "Songs" tab, without an artist selected.
    val openSongs = { onArtist(null); explorePager.requestScrollToPage(0); explore() }
    // Home's artists «همه ›»: the Explore "Artists" tab.
    val openArtists = { onArtist(null); explorePager.requestScrollToPage(1); explore() }
    if(home) CatalogFeed(model, true, openSong, openLibrary, explore, openSongs, openPremium,
        openReeView = openReeView, openArtists = openArtists) { key ->
        onArtist(key)
        explore()
    }
    else ExploreCatalogScreen(model, openSong, artistKey, onArtist, explorePager)
}

/** Two rows of the two-column grid. */
private const val HomeSongsBeforePremium = 4

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun CatalogFeed(model: AppModel, home: Boolean, openSong: (String) -> Unit, openLibrary: () -> Unit, explore: () -> Unit, openSongs: () -> Unit = explore, openPremium: (() -> Unit)? = null, openReeView: (String?) -> Unit = {}, openArtists: () -> Unit = explore, openArtist: (String) -> Unit) {
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val targetLanguage = settings.targetLanguage
    val registry by model.artists.collectAsStateWithLifecycle()
    // Home lists only artists that already have songs; Explore also shows announced artists.
    val homeArtists = remember(catalog, registry, targetLanguage, home) {
        if(home) exploreArtists(catalog.filter { it.s("language") == targetLanguage },
            registry.filter { it.s("language") == targetLanguage }).filter { it.songs.isNotEmpty() }
        else emptyList()
    }
    var query by rememberSaveable { mutableStateOf("") }
    var access by rememberSaveable { mutableIntStateOf(0) }
    val grid = rememberLazyGridState()
    val lesson by model.lesson.collectAsStateWithLifecycle()
    val installedIds by model.installedIds.collectAsStateWithLifecycle()
    val reduced = LocalReducedMotion.current
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val filtered = remember(catalog, targetLanguage, home, access, installedIds, query) { catalog.filter { s ->
        (s.s("language") == targetLanguage) &&
        (home || query.isBlank() || listOf(s.s("title"), s.s("artist")).any { it.contains(query.trim(), ignoreCase = true) }) && when(if(home) 0 else access) {
            1 -> !model.isPaidSong(s.s("id")); 2 -> model.isPaidSong(s.s("id")); 3 -> s.s("id") in installedIds; else -> true
        }
    }.let { if(home) latestSongs(it) else it } }
    val entitlementState by com.hydro.reedance.domain.PremiumEntitlement.state.collectAsStateWithLifecycle()
    // Home: the ReeView films of this language (an empty list hides the section). ReeView is hidden for now
    // (ui/ReeViewVisibility.kt), so Home keeps its songs and artists and the films section waits with the tab.
    val homeFilms = if(home && ReeViewVisible) rememberHomeFilms(model, targetLanguage) else emptyList()
    // Home: pull down to refresh (new songs and artists once the content server is connected).
    val refreshing by model.refreshing.collectAsStateWithLifecycle()
    val refreshState = rememberPullToRefreshState()
    // Under the floating header (test) the feed runs behind the header: it starts below it and the pull indicator drops from under it.
    val headerInset = LocalOverlayTopInset.current
    PullToRefreshBox(refreshing, model::refreshContent, Modifier.fillMaxSize(), state = refreshState,
        indicator = {
            PullToRefreshDefaults.Indicator(state = refreshState, isRefreshing = refreshing, modifier = Modifier.align(Alignment.TopCenter).padding(top = headerInset),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, color = MaterialTheme.colorScheme.primary)
        }) {
        LazyVerticalGrid(columns = GridCells.Fixed(2), state = grid, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp + headerInset, bottom = 20.dp + LocalOverlayBottomInset.current), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            // §10.3 of PREMIUM_ACCESS_ANDROID_FA.md: 3 days and 1 day before the subscription ends.
            if(home && openPremium != null && com.hydro.reedance.domain.expiryReminderThreshold(entitlementState) != null) {
                item(key = "expiry-reminder", span = { GridItemSpan(maxLineSpan) }) { ExpiryReminderBanner(openPremium) }
            }
            if(homeArtists.isNotEmpty()) {
                // A section title like the films' and the songs' («آرتیست‌ها», «همه ›» opens Explore's artists).
                item(key = "home-artists", span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        HomeSectionHeader(tr("آرتیست‌ها", "Artists"), tr("با آهنگ‌های خواننده‌های محبوبت یاد بگیر", "Learn with the singers you love"),
                            UiIcons.UserFilled, TabTint.Artists, tr("همه", "All"), openArtists)
                        HomeArtistStrip(homeArtists, openArtist)
                    }
                }
            }
            if(home) item(key = "hero", span = { GridItemSpan(maxLineSpan) }) {
                // The community banner opens the Telegram channel (the song list keeps its own row below).
                val context = LocalContext.current
                val telegramFailed = tr("لینک تلگرام باز نشد.", "Could not open Telegram.")
                Box(Modifier.padding(top = 6.dp)) { HomePager { openTelegramChannel(context, telegramFailed) } }
            }
            if(home && homeFilms.isNotEmpty()) item(key = "home-films", span = { GridItemSpan(maxLineSpan) }) {
                HomeFilmsSection(homeFilms, openFilm = { openReeView(it) }, openReeView = { openReeView(null) },
                    openPremium = { openPremium?.invoke() })
            }
            // Home: the songs get a section title like the films («آهنگ‌های تازه», «همه ›» opens the song list).
            if(home && filtered.isNotEmpty()) item(key = "home-songs-heading", span = { GridItemSpan(maxLineSpan) }) {
                HomeSectionHeader(tr("آهنگ‌های تازه", "New songs"), tr("بشنو، بخون و کلمه‌ها رو یاد بگیر", "Listen, sing along and learn the words"),
                    UiIcons.LyricsFilled, MaterialTheme.colorScheme.primary, tr("همه", "All"), openSongs)
            }
            if(!home) item(key = "heading", span = { GridItemSpan(maxLineSpan) }) {
                Heading(if(home) tr("آخرین آهنگ‌ها", "Latest songs") else tr("کشف موسیقی", "Discover music"), tr("موسیقی رو بشنو، کلمه‌ها رو کشف کن.", "Good music. Words that stay with you."))
            }
            if(!home) item(key = "filters", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CatalogSearchField(query, { query = it }, tr("جست‌وجوی آهنگ یا خواننده", "Search songs or artists"))
                    PillTabs(listOf(
                        PillOption(tr("همه", "All"), UiIcons.All, filledIcon = UiIcons.AllFilled, color = UiTint.Blue),
                        PillOption(tr("رایگان", "Free"), UiIcons.Play, filledIcon = UiIcons.PlayFilled, color = TabTint.Free),
                        PillOption(tr("پریمیوم", "Premium"), UiIcons.Crown, filledIcon = UiIcons.CrownFilled, color = TabTint.Premium),
                        PillOption(tr("دانلودشده‌ها", "Downloaded"), UiIcons.Check, filledIcon = UiIcons.CheckFilled, color = TabTint.Downloaded)
                    ), access) { access = it }
                }
            }
            fun songItems(songs: List<JsonObject>) = items(songs, key = { it.s("id") }, contentType = { "song" }) { song ->
                SongTile(song, Modifier.fillMaxWidth().animateItem(
                    fadeInSpec = tween(if(reduced) 0 else 180),
                    placementSpec = tween(if(reduced) 0 else 220),
                    fadeOutSpec = tween(if(reduced) 0 else 140)
                ), compact = home) { openSong(song.s("id")) }
            }
            // Home: the Premium banner sits after the first two rows (four songs); members don't see it.
            val premiumBanner = if(home && !subscribed && filtered.isNotEmpty()) openPremium else null
            if(premiumBanner != null) {
                songItems(filtered.take(HomeSongsBeforePremium))
                item(key = "premium-banner", span = { GridItemSpan(maxLineSpan) }, contentType = "premium-banner") {
                    HomePremiumBanner(premiumBanner, Modifier.animateItem(fadeInSpec = tween(if(reduced) 0 else 180),
                        placementSpec = tween(if(reduced) 0 else 220), fadeOutSpec = tween(if(reduced) 0 else 140)))
                }
                songItems(filtered.drop(HomeSongsBeforePremium))
            } else songItems(filtered)
            if(filtered.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                Panel { Text(if(home) tr("هنوز آهنگی برای این زبان منتشر نشده.", "No songs published for this language yet.") else tr("آهنگی پیدا نشد؛ فیلترها رو تغییر بده.", "No songs found. Try another filter.")) }
            }
            if(home) item(key = "saved-preview", span = { GridItemSpan(maxLineSpan) }) {
                HomeSavedPreview(model, catalog, openSong, openLibrary)
            }
            item(key = "credits", span = { GridItemSpan(maxLineSpan) }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    DeveloperCredit()
                }
            }
        }
    }
}
internal data class ExploreArtist(val key: String, val name: String, val songs: List<JsonObject>,
    val imageUrl: String = "", val nameFa: String = "")

internal fun artistKey(name: String) = name.trim().replace(artistSpace, " ").lowercase(Locale.ROOT)

/**
 * Songs grouped by artist, merged with the registered artists in assets/artists.json: a registered
 * artist appears (with its profile image) before any song exists, and songs whose `artist` matches
 * its name join it automatically.
 */
internal fun exploreArtists(songs: List<JsonObject>, registry: List<JsonObject> = emptyList()): List<ExploreArtist> {
    val grouped = songs.filter { it.s("artist").isNotBlank() }.groupBy { artistKey(it.s("artist")) }
    val registered = registry.filter { it.s("name").isNotBlank() }.associateBy { artistKey(it.s("name")) }
    return (grouped.keys + registered.keys).map { key ->
        val entry = registered[key]
        val artistSongs = grouped[key].orEmpty()
        ExploreArtist(key, entry?.s("name")?.trim() ?: artistSongs.first().s("artist").trim(), artistSongs,
            entry?.s("imageUrl").orEmpty(), entry?.s("nameFa").orEmpty())
    }.sortedBy { it.key }
}

private val artistSpace = Regex("\\s+")

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun ExploreCatalogScreen(model: AppModel, openSong: (String) -> Unit, artistKey: String?, onArtist: (String?) -> Unit, pagerState: PagerState) {
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val targetLanguage = settings.targetLanguage
    val registry by model.artists.collectAsStateWithLifecycle()
    val songs = remember(catalog, targetLanguage) { catalog.filter { it.s("language") == targetLanguage } }
    val artists = remember(songs, registry, targetLanguage) {
        exploreArtists(songs, registry.filter { it.s("language") == targetLanguage })
    }
    var query by rememberSaveable { mutableStateOf("") }
    val selectedArtist = artists.firstOrNull { it.key == artistKey }
    val tabOptions = listOf(
        PillOption(tr("آهنگ‌ها", "Songs"), UiIcons.Lyrics, filledIcon = UiIcons.LyricsFilled, color = TabTint.Songs),
        PillOption(tr("آرتیست‌ها", "Artists"), UiIcons.User, filledIcon = UiIcons.UserFilled, color = TabTint.Artists)
    )
    val scope = rememberCoroutineScope()
    var compact by rememberSaveable(targetLanguage) { mutableStateOf(false) }
    val songGrid = rememberLazyGridState()
    val artistGrid = rememberLazyGridState()
    // Keep this effect outside the artist replacement branch: returning to the
    // grid is not a new search and must not reset or cancel its scroll.
    val term = query.trim()
    LaunchedEffect(term, targetLanguage) {
        if(songGrid.firstVisibleItemIndex != 0 || songGrid.firstVisibleItemScrollOffset != 0) songGrid.requestScrollToItem(0)
        if(artistGrid.firstVisibleItemIndex != 0 || artistGrid.firstVisibleItemScrollOffset != 0) artistGrid.requestScrollToItem(0)
    }
    if(artistKey != null) {
        key(artistKey) {
            ArtistSongs(selectedArtist, { onArtist(null) }, openSong)
        }
        return
    }

    // Explore is a main tab (the bar's slot beside Home), so it draws under the status bar itself and starts its content
    // below it, like Home; as a page under the plain header the inset is 0 and nothing changes.
    Column(Modifier.fillMaxSize().padding(top = LocalOverlayTopInset.current)) {
        AnimatedVisibility(
            visible = !compact,
            enter = fadeIn(tween(170)) + expandVertically(tween(190)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(190))
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // The header says «کشف»: the page opens with the search, under one line of what it is for.
                PageHint(tr("موسیقی رو بشنو، کلمه‌ها رو کشف کن.", "Good music. Words that stay with you."))
                CatalogSearchField(query, { query = it },
                    if(pagerState.settledPage == 1) tr("جست‌وجوی آرتیست", "Search artists")
                    else tr("جست‌وجوی آهنگ یا خواننده", "Search songs or artists"), visible = !compact)
            }
        }
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                CollapsingPillTabs(tabOptions, pagerState.currentPage, compact, stretchExpanded = true) { target ->
                    scope.launch { pagerState.animateScrollToPage(target) }
                }
            }
        }
        val visibleSongs = remember(songs, term) {
            songs.filter { term.isEmpty() || it.s("title").contains(term, true) || it.s("artist").contains(term, true) }
        }
        val visibleArtists = remember(artists, term) {
            artists.filter { it.name.contains(term, true) || it.nameFa.contains(term, true) }
        }
        // Swipeable inside the shell's main-tab pager: Songs ⇄ Artists scroll first, then (nested scrolling)
        // the drag continues to Home or Study.
        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { page ->
            val threshold = with(LocalDensity.current) { 40.dp.toPx() }
            val scrollConnection = remember(page, threshold) {
                LibraryScrollConnection(threshold) { collapsed ->
                    if(pagerState.settledPage == page && !pagerState.isScrollInProgress) compact = collapsed
                }
            }
            val gridState = if(page == 0) songGrid else artistGrid
            LazyVerticalGrid(
                columns = GridCells.Fixed(2), state = gridState,
                modifier = Modifier.fillMaxSize().nestedScroll(scrollConnection),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 20.dp + LocalOverlayBottomInset.current),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                if(page == 0) {
                    items(visibleSongs, key = { it.s("id") }, contentType = { "song" }) { song ->
                        SongTile(song, Modifier.fillMaxWidth()) { openSong(song.s("id")) }
                    }
                } else {
                    items(visibleArtists, key = { it.key }, contentType = { "artist" }) { artist ->
                        ArtistTile(artist) { onArtist(artist.key) }
                    }
                }
                if(if(page == 0) visibleSongs.isEmpty() else visibleArtists.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    Panel { Text(if(page == 0) tr("آهنگی پیدا نشد.", "No songs found.") else tr("آرتیستی پیدا نشد.", "No artists found.")) }
                }
            }
        }
    }
}

private val homeArtistColors = listOf(
    Color(0xFFE98974), Color(0xFF9C8CE7), Color(0xFF79C7BB),
    Color(0xFFE7B86A), Color(0xFF80AFE5), Color(0xFFE2A2C4)
)

internal fun homeArtistCountBadge(count: Int, persian: Boolean): String {
    val number = count.coerceIn(0, 13).toString()
    val digits = if(persian) number.map { "۰۱۲۳۴۵۶۷۸۹"[it - '0'] }.joinToString("") else number
    return if(count > 13) "+$digits" else digits
}

/**
 * Home's artist cards: a soft card in the artist's colour with the round photo (a ring in the card's colour and the
 * song count on a badge), the name and "N songs". The row runs to the screen's edges and starts in line with the page.
 */
@Composable private fun HomeArtistStrip(artists: List<ExploreArtist>, openArtist: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    LazyRow(Modifier.fillMaxWidth().layout { measurable, constraints ->
        // Out to the screen's edges past the grid's 20dp padding.
        val bleed = 20.dp.roundToPx()
        val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * bleed, maxWidth = constraints.maxWidth + 2 * bleed))
        layout(constraints.maxWidth, placeable.height) { placeable.place(-bleed, 0) }
    }, contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(artists, key = { it.key }) { artist ->
            val count = artist.songs.size
            val countLabel = artistSongCount(count)
            // The palette only covers the moment before the photo is read: the card, its ring and the count badge
            // then take the artist's own cover colour (ui/ArtistTone.kt).
            val fallback = homeArtistColors[Math.floorMod(artist.key.hashCode(), homeArtistColors.size)]
            val tint = rememberArtistTone(artistPhotoUrl(artist), fallback)
            val name = artist.name
            Column(Modifier.width(HomeArtistCardWidth).clip(GroupedCardShape)
                .background(tint.copy(alpha = if(dark) .2f else .16f))
                .clickable(role = Role.Button) { openArtist(artist.key) }
                .semantics(mergeDescendants = true) { contentDescription = "$name, $countLabel" }
                .padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(HomeArtistPhotoSize + 6.dp)) {
                    // The photo inside a ring of the card's colour.
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(tint).padding(3.dp)) {
                        ArtistCover(artist, Modifier.fillMaxSize().clip(CircleShape))
                    }
                    Box(Modifier.align(Alignment.BottomEnd).size(28.dp).clip(CircleShape).background(colors.surface).padding(2.5.dp)
                        .clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
                        Text(homeArtistCountBadge(count, LocalFa.current), style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Black, color = Color.White, textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(name, Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(2.dp))
                Text(countLabel, Modifier.fillMaxWidth(), maxLines = 1, style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    }
}

private val HomeArtistCardWidth = 112.dp
private val HomeArtistPhotoSize = 74.dp

@Composable private fun ArtistTile(artist: ExploreArtist, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(GroupedCardShape).clickable(onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ArtistCover(artist, Modifier.fillMaxWidth(.86f).aspectRatio(1f))
        Text(artist.name, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium)
        Text(if(artist.songs.isEmpty()) tr("به‌زودی", "Coming soon") else artistSongCount(artist.songs.size),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun ArtistCover(artist: ExploreArtist, modifier: Modifier) {
    val url = artistPhotoUrl(artist)
    val song = artist.songs.firstOrNull { s -> url.isNotBlank() && s.s("coverUrl") == url }
    // A registered profile image wins over the first song's cover; both are the URL the card's colour comes from.
    if(url.isNotBlank()) CoverImage(song?.let { songCoverId(it) } ?: "", if(song == null) artist.name else "", modifier,
        shapeProgress = 1f, coverUrl = url)
    else Box(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Text(artist.name.split(artistSpace).take(2).joinToString("") { it.take(1).uppercase(Locale.ROOT) },
            color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.headlineMedium)
    }
}

@Composable private fun artistSongCount(count: Int) = tr("$count آهنگ", if(count == 1) "1 song" else "$count songs")

@Composable private fun ArtistSongs(artist: ExploreArtist?, back: () -> Unit, openSong: (String) -> Unit) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        HeaderSurface {
            Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp)) {
                if(artist != null) {
                    Text(artist.name, Modifier.align(Alignment.Center).padding(horizontal = 52.dp),
                        style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                PressIconButton(back, Modifier.align(Alignment.CenterStart)) {
                    AppIcon(UiIcons.Back, tr("بازگشت به آرتیست‌ها", "Back to artists"))
                }
            }
        }
        if(artist == null) return@Column
        if(artist.songs.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(20.dp)) {
                Panel { Text(tr("آهنگ‌های ${artist.nameFa.ifBlank { artist.name }} به‌زودی اضافه می‌شن.",
                    "${artist.name}'s songs are coming soon.")) }
            }
            return@Column
        }
        LazyVerticalGrid(columns = GridCells.Fixed(2), modifier = Modifier.weight(1f).navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            items(artist.songs, key = { it.s("id") }, contentType = { "song" }) { song ->
                SongTile(song, Modifier.fillMaxWidth()) { openSong(song.s("id")) }
            }
        }
    }
}

internal fun songCoverId(song: JsonObject): String = song.s("id")

/**
 * A catalog tile's Premium mark (the same answer as AppModel.isPaidSong for a tile): an installed song's tile carries
 * the tier recorded from its pack (LocalContentRepository), the others the catalog's value, where anything but `free`
 * counts as Premium (PREMIUM_ACCESS_ANDROID_FA.md §4.5).
 */
internal fun tilePremium(song: JsonObject): Boolean = com.hydro.reedance.domain.catalogAccessOf(song) != "free"

@Composable internal fun SongTile(song: JsonObject, modifier: Modifier, compact: Boolean = false, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            CoverImage(songCoverId(song), song.s("title"), Modifier.fillMaxWidth().aspectRatio(1f), coverUrl = song.s("coverUrl"),
                cornerRadius = if(compact) 32.dp else GroupedCardRadius)
            // Media offload: the learner removed this song's audio (its lyrics and words are still here).
            if(song.has("audioRemoved")) NoAudioBadge(Modifier.align(Alignment.BottomStart).padding(8.dp))
        }
        // Title, artist and details always start at the left, in Persian too (they're the song's own, foreign text).
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SongTitle(song.s("title"), premium = tilePremium(song))
                Text(song.s("artist"), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Left)
                if(!compact) Text("${targetLanguageOf(song.s("language"))?.emoji.orEmpty()}  ${song.s("level")}  ·  ${localDigits(song.s("duration"))}",
                    Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Left)
            }
        }
    }
}
