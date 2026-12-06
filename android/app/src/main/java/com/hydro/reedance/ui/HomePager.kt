package com.hydro.reedance.ui

import android.icu.util.Calendar
import android.icu.util.TimeZone
import android.icu.util.ULocale
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hydro.reedance.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import java.time.Instant
import java.time.ZoneId

internal data class PersianMonth(val year: Int, val month: Int, val today: Int, val offset: Int, val days: List<Long>)
internal fun currentPersianMonth(now: Long = System.currentTimeMillis()): PersianMonth {
    val zone = ZoneId.systemDefault()
    val calendar = Calendar.getInstance(TimeZone.getTimeZone(zone.id), ULocale("fa_IR@calendar=persian"))
    calendar.timeInMillis = now
    val year = calendar.get(Calendar.YEAR)
    val month = calendar.get(Calendar.MONTH)
    val today = calendar.get(Calendar.DAY_OF_MONTH)
    val count = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
    calendar.set(Calendar.DAY_OF_MONTH, 1)
    calendar.set(Calendar.HOUR_OF_DAY, 12)
    val offset = calendar.get(Calendar.DAY_OF_WEEK) % 7 // Saturday first.
    val days = (1..count).map { day ->
        calendar.set(Calendar.DAY_OF_MONTH, day)
        Instant.ofEpochMilli(calendar.timeInMillis).atZone(zone).toLocalDate().toEpochDay()
    }
    return PersianMonth(year, month, today, offset, days)
}

/** One Home banner: artwork (4:5), its accessible label, and where a tap leads. */
internal data class HomeBanner(val id: String, @androidx.annotation.DrawableRes val artwork: Int,
    val fa: String, val en: String, val open: () -> Unit)

/** Banner 1 opens the song list; banner 2 (shown when ReeTalk topics exist) opens the ReeTalk seasons list. */
@Composable internal fun HomePager(openSongs: () -> Unit, openReeTalk: (() -> Unit)?) {
    val songs by rememberUpdatedState(openSongs)
    val reeTalk by rememberUpdatedState(openReeTalk)
    val hasReeTalk = openReeTalk != null
    val pages = remember(hasReeTalk) {
        listOfNotNull(
            HomeBanner("songs", R.drawable.home_banner_songs, "آهنگ‌ها", "Songs") { songs() },
            if(hasReeTalk) HomeBanner("reetalk", R.drawable.home_banner_reetalk, "فصل‌های ری‌تاک", "ReeTalk seasons") { reeTalk?.invoke() } else null
        )
    }
    if(pages.isEmpty()) return
    val pager = rememberPagerState { pages.size }
    val dragging by pager.interactionSource.collectIsDraggedAsState()
    val active = LocalPageActive.current
    val reducedMotion = LocalReducedMotion.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pager, active, lifecycle) {
        if(!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Leaving Home can cancel an animation after it has moved the pager but
            // before it reaches a page boundary. Restore a full page on return.
            snapshotFlow { pager.isScrollInProgress }.first { scrolling -> !scrolling }
            if(pager.currentPageOffsetFraction != 0f) {
                pager.scrollToPage(pager.currentPage)
            }
        }
    }
    LaunchedEffect(pager, active, dragging, reducedMotion, lifecycle, pages.size) {
        if(!active || dragging || reducedMotion || pages.size < 2) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(isActive) {
                delay(5_000)
                if(!pager.isScrollInProgress) {
                    pager.animateScrollToPage((pager.currentPage + 1) % pager.pageCount.coerceAtLeast(1))
                }
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The supplied banners are 4:5: full width, height follows the artwork ratio, so the whole
        // artwork shows uncropped. A layout modifier sizes it without BoxWithConstraints' subcomposition.
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().bannerSize(),
            pageSpacing = 12.dp, key = { pages.getOrNull(it)?.id ?: "page-$it" }) { page ->
            // The page count can briefly lag behind the list when the ReeTalk banner appears or disappears.
            val banner = pages.getOrNull(page) ?: return@HorizontalPager
            val label = tr(banner.fa, banner.en) // tr() is composable: resolve it outside the semantics block.
            Surface(onClick = banner.open, modifier = Modifier.fillMaxSize().semantics { contentDescription = label },
                shape = RoundedCornerShape(42.dp), color = colors.surfaceContainer) {
                // The banner already has the artwork's ratio; FillBounds draws the whole picture (no cropping).
                // Decoded once off the UI thread and cached: no main-thread decode when the pager or grid recomposes it.
                rememberResourceBitmap(banner.artwork)?.let { artwork ->
                    Image(artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                }
            }
        }
        if(pages.size > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
            repeat(pages.size) { index ->
                val selected = pager.currentPage == index
                Box(Modifier.size(width = if(selected) 15.dp else 5.dp, height = 5.dp).background(
                    if(selected) colors.onSurface else colors.outlineVariant, CircleShape))
            }
        }
    }
}

/** The banner artwork is 1089×1361 px; the banner uses that exact ratio so nothing is cut off. */
private const val bannerHeightPerWidth = 1361f / 1089f

/** Width from the parent; height follows the artwork ratio (rounded up), with only a generous 720dp ceiling. */
private fun Modifier.bannerSize(): Modifier = layout { measurable, constraints ->
    val width = if(constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
    val height = minOf(kotlin.math.ceil(width * bannerHeightPerWidth).toInt(), 720.dp.roundToPx())
        .coerceIn(constraints.minHeight, constraints.maxHeight)
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(width, height) { placeable.place(0, 0) }
}
