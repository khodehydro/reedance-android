package com.hydro.reedance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.ReeViewProgress
import com.hydro.reedance.data.ReeViewProgressStore
import com.hydro.reedance.data.s
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.install.ReeViewFilm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/*
 * Home's film section (ReeView on Home): a titled section like ReeView's own home — wide cinema cards (the film's
 * cover behind, darkened; the poster, title, facts and a watch button over it) that rotate on their own, and the
 * «ادامهٔ تماشا» row. A tap opens the film (or the scene) in the ReeView tab; back returns to Home.
 */

/** The films of [language] with their installs and progress, re-read whenever Home comes back on screen. */
@Composable internal fun rememberHomeFilms(model: AppModel, language: String): List<ReeViewEntry> {
    val context = LocalContext.current.applicationContext
    val active = LocalPageActive.current
    val revision by model.contentRevision.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val films by produceState(emptyList<ReeViewFilm>(), language, revision) { value = loadReeViewFilms(context, language) }
    val progress = remember(context) { ReeViewProgress(ReeViewProgressStore(context)) }
    val entries by produceState(emptyList<ReeViewEntry>(), films, active, subscribed) {
        // Off screen: keep what is shown; the next return to Home reads installs and progress again.
        if(!active && value.isNotEmpty()) return@produceState
        val installed = films.mapNotNull { film -> model.reeView.installed(film.movieId)?.let { film.movieId to it } }.toMap()
        value = withContext(Dispatchers.IO) { reeViewEntries(films, installed, progress, subscribed) }
    }
    return entries
}

/**
 * A Home section title: a coloured icon tile, the title with a short line under it, and an optional action
 * («همه ›») at the end.
 */
@Composable internal fun HomeSectionHeader(title: String, subtitle: String?, icon: Int, tint: Color, action: String? = null,
    onAction: () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(tint.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
            AppIcon(icon, null, Modifier.size(22.dp), tint)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if(subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        if(action != null) Surface(onClick = onAction, shape = CircleShape, color = colors.surfaceContainerHigh, contentColor = colors.onSurface) {
            Row(Modifier.padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(action, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                AppIcon(UiIcons.ChevronForward, null, Modifier.size(16.dp))
            }
        }
    }
}

/** How many films the Home cards show (the rest are one tap away in the ReeView tab). */
private const val HomeFeaturedFilms = 5

/**
 * Home's film section. [openFilm] gets `movieId` or `movieId#cardId` (a scene to continue); [openReeView] opens the
 * ReeView tab itself; [openPremium] is for a locked paid film.
 */
@Composable internal fun HomeFilmsSection(entries: List<ReeViewEntry>, openFilm: (String) -> Unit, openReeView: () -> Unit,
    openPremium: () -> Unit) {
    if(entries.isEmpty()) return
    val featured = remember(entries) {
        // Films being watched first, then the rest in catalog order.
        (entries.filter { it.inProgress } + entries.filterNot { it.inProgress }).take(HomeFeaturedFilms)
    }
    val watching = remember(entries) { entries.filter { it.inProgress } }
    fun open(entry: ReeViewEntry) { if(entry.locked) openPremium() else openFilm(entry.id) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HomeSectionHeader(tr("یادگیری با فیلم", "Learn with films"), tr("صحنه‌های واقعی، زیرنویس دوبخشی و تمرین", "Real scenes, dual subtitles and practice"),
            UiIcons.FilmFilled, ReeViewRed, tr("ری‌ویو", "ReeView"), openReeView)
        HomeFilmCards(featured, ::open) { entry ->
            val card = entry.last
            when {
                entry.locked -> openPremium()
                card != null && entry.installed != null -> openFilm("${entry.id}#${card.s("id")}")
                else -> openFilm(entry.id)
            }
        }
        if(watching.isNotEmpty()) {
            Text(tr("ادامهٔ تماشا", "Continue watching"), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(watching, key = { it.id }) { entry ->
                    ReeViewContinueCard(entry) { openFilm("${entry.id}#${entry.last!!.s("id")}") }
                }
            }
        }
    }
}

/** The wide cinema cards: they follow the finger, peek at the next one and move on by themselves every few seconds. */
@Composable private fun HomeFilmCards(entries: List<ReeViewEntry>, open: (ReeViewEntry) -> Unit, watch: (ReeViewEntry) -> Unit) {
    val pager = rememberPagerState { entries.size }
    val dragging by pager.interactionSource.collectIsDraggedAsState()
    val active = LocalPageActive.current
    val reducedMotion = LocalReducedMotion.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pager, active, dragging, reducedMotion, lifecycle, entries.size) {
        if(!active || dragging || reducedMotion || entries.size < 2) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(isActive) {
                delay(6_000)
                if(!pager.isScrollInProgress) {
                    val next = (pager.currentPage + 1) % pager.pageCount.coerceAtLeast(1)
                    com.hydro.reedance.AppLog.d("home", "film cards auto-advance to ${next + 1}/${pager.pageCount}")
                    pager.animateScrollToPage(next)
                }
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalPager(pager, Modifier.fillMaxWidth(), pageSpacing = 12.dp,
            contentPadding = if(entries.size > 1) PaddingValues(end = 34.dp) else PaddingValues(0.dp), key = { entries.getOrNull(it)?.id ?: "film-$it" }) { page ->
            val entry = entries.getOrNull(page) ?: return@HorizontalPager
            HomeFilmCard(entry, { open(entry) }) { watch(entry) }
        }
        if(entries.size > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
            repeat(entries.size) { index ->
                val selected = pager.currentPage == index
                Box(Modifier.size(width = if(selected) 15.dp else 5.dp, height = 5.dp).background(
                    if(selected) ReeViewRed else colors.outlineVariant, CircleShape))
            }
        }
    }
}

/**
 * One cinema card: the cover filling the card (enlarged, darkened, fading to near-black on the poster's side and at
 * the bottom), the poster at the start, and the film's label, title, facts and watch button beside it.
 */
@Composable private fun HomeFilmCard(entry: ReeViewEntry, open: () -> Unit, watch: () -> Unit) {
    val film = entry.film
    val title = tr(film.titleFa, film.titleEn)
    val ink = Color(0xFF120E16)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Surface(onClick = open, modifier = Modifier.fillMaxWidth().height(236.dp).semantics { contentDescription = title },
        shape = RoundedCornerShape(32.dp), color = ink, contentColor = Color.White) {
        Box {
            ReeViewCover(film, entry.installed, Modifier.matchParentSize().graphicsLayer { scaleX = 1.45f; scaleY = 1.45f; alpha = .7f }, label = false)
            // Dark on the poster's (start) side so the text reads, and at the bottom for the button.
            val side = listOf(ink.copy(alpha = .92f), ink.copy(alpha = .55f), ink.copy(alpha = .25f))
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(if(rtl) side.reversed() else side)))
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent, .55f to Color.Transparent, 1f to ink.copy(alpha = .85f))))
            Row(Modifier.matchParentSize().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Surface(Modifier.fillMaxHeight().aspectRatio(.7f), shape = RoundedCornerShape(22.dp), shadowElevation = 10.dp, color = Color.Black) {
                    Box {
                        ReeViewCover(film, entry.installed, Modifier.fillMaxSize())
                        PosterBadges(entry, Modifier.matchParentSize().padding(8.dp))
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = CircleShape, color = ReeViewRed, contentColor = Color.White) {
                            Row(Modifier.padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                AppIcon(UiIcons.FilmFilled, null, Modifier.size(12.dp))
                                Text(tr("ری‌ویو", "ReeView"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                        val kind = filmKindName(film.kind)
                        if(kind.isNotBlank()) Text(kind, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .75f), maxLines = 1)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        val minutes = ((entry.durationMs + 59_999) / 60_000).toInt().coerceAtLeast(1)
                        val facts = listOfNotNull(
                            film.level.ifBlank { null },
                            if(entry.cards > 0) tr("${reeViewNumber(entry.cards)} صحنه", "${entry.cards} scenes") else null,
                            if(entry.durationMs > 0) tr("${reeViewNumber(minutes)} دقیقه", "$minutes min") else null,
                            if(film.premium) tr("پریمیوم", "Premium") else tr("رایگان", "Free")
                        ).joinToString(" · ")
                        Text(facts, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .78f), maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val (label, icon) = when {
                            entry.locked -> tr("پریمیوم", "Premium") to UiIcons.CrownFilled
                            entry.inProgress -> tr("ادامه", "Continue") to UiIcons.PlayFilled
                            entry.installed != null -> tr("تماشا", "Watch") to UiIcons.PlayFilled
                            else -> tr("دریافت", "Get") to UiIcons.CloudDownloadFilled
                        }
                        Surface(onClick = watch, shape = CircleShape, color = Color.White, contentColor = ink,
                            modifier = Modifier.heightIn(min = 40.dp).semantics(mergeDescendants = true) { contentDescription = "$label، $title" }) {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AppIcon(icon, null, Modifier.size(16.dp))
                                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                        if(entry.installed != null && entry.watched > 0) Text(
                            tr("${reeViewNumber(entry.watched)} از ${reeViewNumber(entry.cards)}", "${entry.watched} of ${entry.cards}"),
                            style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .78f), maxLines = 1)
                    }
                }
            }
        }
    }
}
