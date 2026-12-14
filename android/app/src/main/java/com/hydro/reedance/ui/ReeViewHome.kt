package com.hydro.reedance.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.google.gson.JsonObject
import com.hydro.reedance.data.ReeViewProgress
import com.hydro.reedance.data.a
import com.hydro.reedance.data.n
import com.hydro.reedance.data.obj
import com.hydro.reedance.data.s
import com.hydro.reedance.install.InstalledReeView
import com.hydro.reedance.install.ReeViewFilm
import kotlinx.coroutines.launch
import kotlin.math.abs

/*
 * ReeView's home, its own main tab between Explore and Learn (after the film-app references: Letterboxd's poster
 * behind the page, a poster carousel with the film's year, title and chips under it, and rows of films with
 * «مشاهدهٔ همه»). It runs under the app header: the featured film's cover sits behind the header and the top of the
 * page, darkened and fading into the background, and changes with the carousel.
 */

/** One film as ReeView's home and the app's Home show it: its catalog record, the installed pack (if any) and the viewer's progress. */
internal class ReeViewEntry(val film: ReeViewFilm, val installed: InstalledReeView?, val watched: Int, val cards: Int, val durationMs: Long,
    val last: JsonObject?, val locked: Boolean) {
    val id get() = film.movieId
    val watchedFraction get() = if(cards > 0) (watched.toFloat() / cards).coerceIn(0f, 1f) else 0f
    /** Opened before and not finished: «ادامهٔ تماشا». */
    val inProgress get() = installed != null && last != null && watched < cards
}

internal fun reeViewEntries(films: List<ReeViewFilm>, installed: Map<String, InstalledReeView>, progress: ReeViewProgress,
    subscribed: Boolean): List<ReeViewEntry> = films.map { film ->
    val local = installed[film.movieId]
    val cards = local?.film?.a("cards")
    val last = progress.last(film.movieId)?.let { id -> cards?.firstOrNull { it.s("id") == id } }
    ReeViewEntry(film, local, progress.watched(film.movieId).size, cards?.size ?: film.cardCount,
        cards?.sumOf { it.obj("clip").n("durationMs") } ?: film.durationMs, last,
        locked = film.premium && !subscribed && local == null)
}

@Composable internal fun ReeViewHome(films: List<ReeViewFilm>, installed: Map<String, InstalledReeView>, progress: ReeViewProgress,
    revision: Int, subscribed: Boolean, topInset: Dp, openPremium: () -> Unit, openFilm: (String) -> Unit, openAll: () -> Unit,
    openCard: (movieId: String, cardId: String) -> Unit) {
    val entries = remember(films, installed, revision, subscribed) { reeViewEntries(films, installed, progress, subscribed) }
    // «همه» and one tab per kind present (انیمیشن، فیلم، سریال), like the reference's Trending / Movies / Series.
    val kinds = remember(entries) { entries.map { it.film.kind }.filter { it.isNotBlank() }.distinct() }
    var kind by rememberSaveable { mutableStateOf("") }
    val selectedKind = kind.takeIf { it in kinds }.orEmpty()
    val shown = remember(entries, selectedKind) { entries.filter { selectedKind.isBlank() || it.film.kind == selectedKind } }
    val list = rememberLazyListState()
    val background = MaterialTheme.colorScheme.background
    fun open(entry: ReeViewEntry) { if(entry.locked) openPremium() else openFilm(entry.id) }

    if(entries.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(top = topInset + 48.dp, start = 32.dp, end = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppIcon(UiIcons.Film, null, Modifier.size(44.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            Text(tr("هنوز فیلمی برای این زبان منتشر نشده است.", "No films have been published for this language yet."),
                style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    key(selectedKind) {
        val pager = rememberPagerState { shown.size }
        val featured = shown.getOrNull(pager.currentPage.coerceIn(0, (shown.size - 1).coerceAtLeast(0)))
        Box(Modifier.fillMaxSize()) {
            // The featured film's cover behind the header and the top of the page; it crossfades with the carousel.
            Crossfade(featured?.id, label = "reeview-home-backdrop") { id ->
                val entry = entries.firstOrNull { it.id == id }
                if(entry != null) ReeViewBackdrop(entry.film, entry.installed, height = topInset + 560.dp) {
                    if(list.firstVisibleItemIndex > 0) Float.MAX_VALUE else list.firstVisibleItemScrollOffset.toFloat()
                }
            }
            LazyColumn(Modifier.fillMaxSize(), state = list,
                contentPadding = PaddingValues(top = topInset + 4.dp, bottom = 32.dp + LocalOverlayBottomInset.current)) {
                if(kinds.isNotEmpty()) item(key = "kinds") { KindTabs(kinds, selectedKind) { kind = it } }
                item(key = "carousel") { PosterCarousel(pager, shown) { page, entry ->
                    if(page == pager.currentPage) open(entry)
                } }
                if(featured != null) item(key = "featured") {
                    FeaturedInfo(featured, pager, shown.size, onPrimary = {
                        val card = featured.last ?: featured.installed?.film?.a("cards")?.firstOrNull()
                        when {
                            featured.locked -> openPremium()
                            featured.installed != null && card != null -> openCard(featured.id, card.s("id"))
                            else -> openFilm(featured.id)
                        }
                    }, onDetails = { open(featured) })
                }
                val watching = entries.filter { it.inProgress }
                if(watching.isNotEmpty()) item(key = "continue") {
                    HomeRow(tr("ادامهٔ تماشا", "Continue watching")) {
                        items(watching, key = { it.id }) { entry -> ReeViewContinueCard(entry) { openCard(entry.id, entry.last!!.s("id")) } }
                    }
                }
                item(key = "all") {
                    HomeRow(tr("همهٔ فیلم‌ها", "All films"), action = tr("مشاهدهٔ همه", "See all"), onAction = openAll) {
                        items(entries, key = { it.id }) { entry -> PosterCard(entry) { open(entry) } }
                    }
                }
                val downloaded = entries.filter { it.installed != null && !it.inProgress }
                if(downloaded.isNotEmpty()) item(key = "downloaded") {
                    HomeRow(tr("دانلودشده‌ها", "Downloaded")) {
                        items(downloaded, key = { it.id }) { entry -> PosterCard(entry) { open(entry) } }
                    }
                }
            }
            // Under the clear app header: a soft wash at rest so it reads over the cover, solid once the page scrolls
            // (the films never run under the header's text).
            Box(Modifier.fillMaxWidth().height(topInset).drawBehind {
                val scrolled = if(list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemScrollOffset / (120.dp.toPx())).coerceIn(0f, 1f)
                drawRect(Brush.verticalGradient(listOf(background.copy(alpha = .55f + .45f * scrolled), background.copy(alpha = scrolled))))
            })
        }
    }
}

/** «همه · انیمیشن · فیلم · سریال»: the app's colour chips (ColorTabs.kt), each kind its own colour. */
@Composable private fun KindTabs(kinds: List<String>, selected: String, select: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        (listOf("") + kinds).forEach { key ->
            val active = key == selected
            val label = if(key.isBlank()) tr("همه", "All") else filmKindName(key)
            val option = when(key) {
                "" -> PillOption(label, UiIcons.All, filledIcon = UiIcons.AllFilled, color = UiTint.Blue)
                "movie" -> PillOption(label, UiIcons.Film, filledIcon = UiIcons.FilmFilled, color = UiTint.Red)
                "animation" -> PillOption(label, UiIcons.Star, color = UiTint.Orange)
                "series" -> PillOption(label, UiIcons.Play, filledIcon = UiIcons.PlayFilled, color = UiTint.Purple)
                else -> PillOption(label, UiIcons.Film, filledIcon = UiIcons.FilmFilled, color = UiTint.Teal)
            }
            ColorChip(option, option.color!!, active, { select(key) })
        }
    }
}

@Composable internal fun filmKindName(kind: String): String = when(kind) {
    "movie" -> tr("فیلم", "Movies")
    "animation" -> tr("انیمیشن", "Animation")
    "series" -> tr("سریال", "Series")
    else -> kind
}

/**
 * The poster carousel: the current film big in the middle, its neighbours smaller, dimmer and tucked behind it on
 * both sides; it follows the finger. Tapping the middle poster opens the film, a side one brings it to the middle.
 */
@Composable private fun PosterCarousel(pager: PagerState, films: List<ReeViewEntry>, onTap: (Int, ReeViewEntry) -> Unit) {
    val scope = rememberCoroutineScope()
    val direction = if(LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        val posterWidth = (maxWidth * .6f).coerceAtMost(280.dp)
        val side = (maxWidth - posterWidth) / 2
        HorizontalPager(pager, Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = side), pageSpacing = 0.dp,
            beyondViewportPageCount = 2, key = { films[it].id }) { page ->
            val entry = films[page]
            val distance by remember(pager, page) { derivedStateOf { abs(pager.currentPage - page + pager.currentPageOffsetFraction).coerceIn(0f, 1.5f) } }
            val title = tr(entry.film.titleFa, entry.film.titleEn)
            Box(Modifier.fillMaxWidth().zIndex(-distance).graphicsLayer {
                val offset = (pager.currentPage - page + pager.currentPageOffsetFraction).coerceIn(-1.5f, 1.5f)
                val d = abs(offset).coerceAtMost(1f)
                scaleX = 1f - .16f * d
                scaleY = scaleX
                alpha = 1f - .4f * d
                // Neighbours slide in toward the middle poster, so they peek from behind it.
                translationX = offset * size.width * .16f * direction
            }, contentAlignment = Alignment.Center) {
                Surface(onClick = {
                        if(page == pager.currentPage) onTap(page, entry)
                        else scope.launch { pager.animateScrollToPage(page) }
                    }, modifier = Modifier.fillMaxWidth().aspectRatio(.7f).semantics { contentDescription = title },
                    shape = RoundedCornerShape(26.dp), shadowElevation = 12.dp, color = Color.Black) {
                    Box {
                        ReeViewCover(entry.film, entry.installed, Modifier.fillMaxSize())
                        PosterBadges(entry, Modifier.matchParentSize().padding(10.dp))
                    }
                }
            }
        }
    }
}

/** Over a poster: the CEFR level (top start, green like the reference's score) and a crown or lock (top end). */
@Composable internal fun PosterBadges(entry: ReeViewEntry, modifier: Modifier) {
    Box(modifier) {
        if(entry.film.level.isNotBlank()) Surface(Modifier.align(Alignment.TopStart), shape = RoundedCornerShape(8.dp),
            color = FreeGreen, contentColor = Color.White) {
            Text(entry.film.level, Modifier.padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Black)
        }
        if(entry.locked || entry.film.premium) Surface(Modifier.align(Alignment.TopEnd).size(28.dp), shape = CircleShape,
            color = Color.Black.copy(alpha = .55f), contentColor = if(entry.locked) Color.White else PremiumGold) {
            Box(contentAlignment = Alignment.Center) {
                AppIcon(if(entry.locked) UiIcons.Lock else UiIcons.CrownFilled, if(entry.locked) tr("قفل", "Locked") else null, Modifier.size(15.dp))
            }
        }
        if(entry.installed != null && entry.watched > 0) LinearProgressIndicator(progress = { entry.watchedFraction },
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp).clip(CircleShape), color = ReeViewRed,
            trackColor = Color.White.copy(alpha = .35f), gapSize = 0.dp, drawStopIndicator = {})
    }
}

/** Under the carousel: year · kind, the title, chips (level, length, access), the main button, details and the dots. */
@Composable private fun FeaturedInfo(entry: ReeViewEntry, pager: PagerState, count: Int, onPrimary: () -> Unit, onDetails: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val film = entry.film
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val work = entry.installed?.film?.obj("work")
        val year = (work?.get("year")?.takeIf { it.isJsonPrimitive }?.asInt ?: film.year)?.let { reeViewNumber(it) }
        val over = listOfNotNull(year, filmKindName(work?.s("kind")?.ifBlank { null } ?: film.kind).ifBlank { null }).joinToString(" · ")
        if(over.isNotBlank()) Text(over, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        Text(tr(film.titleFa, film.titleEn), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            if(film.level.isNotBlank()) InfoChip(tr("سطح ${film.level}", "Level ${film.level}"))
            val minutes = ((entry.durationMs + 59_999) / 60_000).toInt().coerceAtLeast(1)
            if(entry.cards > 0) InfoChip(tr("${reeViewNumber(entry.cards)} صحنه", "${entry.cards} scenes"))
            if(entry.durationMs > 0) InfoChip(tr("${reeViewNumber(minutes)} دقیقه", "$minutes min"))
            InfoChip(if(film.premium) tr("پریمیوم", "Premium") else tr("رایگان", "Free"), if(film.premium) PremiumGold else FreeGreen)
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            val (label, icon) = when {
                entry.locked -> tr("باز کردن با پریمیوم", "Unlock with Premium") to UiIcons.CrownFilled
                entry.installed != null && entry.last != null -> tr("ادامهٔ تماشا", "Continue") to UiIcons.PlayFilled
                entry.installed != null -> tr("شروع تماشا", "Start watching") to UiIcons.PlayFilled
                else -> tr("دریافت فیلم", "Get the film") to UiIcons.CloudDownloadFilled
            }
            // The white pill of the reference (light: the ink colour), and a quiet «جزئیات و نظرها» beside it.
            Surface(onClick = onPrimary, shape = CircleShape, color = colors.onSurface, contentColor = colors.surface,
                modifier = Modifier.heightIn(min = 46.dp), shadowElevation = 4.dp) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppIcon(icon, null, Modifier.size(18.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            Surface(onClick = onDetails, shape = CircleShape, color = colors.surface.copy(alpha = .55f), contentColor = colors.onSurface,
                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .6f)), modifier = Modifier.heightIn(min = 46.dp)) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppIcon(UiIcons.Comment, null, Modifier.size(17.dp))
                    Text(tr("جزئیات و نظرها", "Details"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        if(count > 1) PagerDots(pager, count)
    }
}

@Composable private fun InfoChip(text: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .8f), contentColor = color) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** The page dots under the carousel: the current one a short pill. */
@Composable private fun PagerDots(pager: PagerState, count: Int) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count.coerceAtMost(12)) { index ->
            val active = index == pager.currentPage
            val width by animateDpAsState(if(active) 18.dp else 6.dp, tween(if(LocalReducedMotion.current) 0 else 200), label = "reeview-dot")
            Box(Modifier.height(6.dp).width(width).clip(CircleShape).background(if(active) colors.onSurface else colors.onSurfaceVariant.copy(alpha = .35f)))
        }
    }
}

/** A titled row of cards with an optional «مشاهدهٔ همه», like the reference's Favorites / Upcoming. */
@Composable private fun HomeRow(title: String, action: String? = null, onAction: () -> Unit = {},
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StoreSectionTitle(title, action = action, onAction = onAction)
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

/** A wide card for a film being watched: its last scene's picture, the film and scene, a play mark and the progress. */
@Composable internal fun ReeViewContinueCard(entry: ReeViewEntry, open: () -> Unit) {
    val card = entry.last ?: return
    val title = tr(entry.film.titleFa, entry.film.titleEn)
    val scene = learningFa(card, "title")
    val frameMs = remember(card) { reeViewSceneFrameMs(card) }
    Box(Modifier.width(272.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(22.dp))
        .clickable(role = Role.Button, onClick = open).semantics(mergeDescendants = true) { contentDescription = "$title، $scene" }) {
        ReeViewSceneThumb(entry.installed?.clips?.get(card.s("id")), frameMs, Modifier.matchParentSize(), width = 480)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent, .45f to Color.Transparent, 1f to Color.Black.copy(alpha = .78f))))
        Surface(Modifier.align(Alignment.TopEnd).padding(10.dp).size(38.dp), shape = CircleShape, color = Color.White.copy(alpha = .9f),
            contentColor = Color.Black) {
            Box(contentAlignment = Alignment.Center) { AppIcon(UiIcons.PlayFilled, null, Modifier.size(16.dp)) }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if(scene.isNotBlank()) Text(scene, color = Color.White.copy(alpha = .82f), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            LinearProgressIndicator(progress = { entry.watchedFraction }, Modifier.padding(top = 4.dp).fillMaxWidth().height(4.dp).clip(CircleShape),
                color = ReeViewRed, trackColor = Color.White.copy(alpha = .3f), gapSize = 0.dp, drawStopIndicator = {})
        }
    }
}

/** A poster in a row: the cover with its badges, then the title and «B1 · ۲۴ صحنه». */
@Composable private fun PosterCard(entry: ReeViewEntry, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val title = tr(entry.film.titleFa, entry.film.titleEn)
    Column(Modifier.width(150.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = open)
        .semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(.7f).clip(RoundedCornerShape(18.dp))) {
            ReeViewCover(entry.film, entry.installed, Modifier.fillMaxSize())
            PosterBadges(entry, Modifier.matchParentSize().padding(8.dp))
        }
        SongTitle(title, entry.film.premium)
        val meta = listOf(entry.film.level, if(entry.cards > 0) tr("${reeViewNumber(entry.cards)} صحنه", "${entry.cards} scenes") else "")
            .filter { it.isNotBlank() }.joinToString(" · ")
        if(meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}
