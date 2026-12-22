package com.hydro.reedance.ui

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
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

/**
 * One Home banner: artwork (4:5) with a title, a line about it and a call to action in its footer, over a soft shade
 * so the words read on any picture — and where a tap leads.
 */
internal data class HomeBanner(val id: String, @androidx.annotation.DrawableRes val artwork: Int,
    val titleFa: String, val titleEn: String, val subtitleFa: String, val subtitleEn: String,
    val actionFa: String, val actionEn: String, val open: () -> Unit)

/**
 * Home's banners: the community banner opens the Telegram channel ([openCommunity]). More banners slide (with dots) once
 * there are several.
 */
@Composable internal fun HomePager(openCommunity: () -> Unit) {
    val community by rememberUpdatedState(openCommunity)
    val pages = remember {
        listOf(HomeBanner("community", R.drawable.home_banner_community,
            "کامیونیتی ری‌دنس", "The Reedance community",
            "هر روز یه جمله و ویس تازه از بچه‌ها؛ بیا تو گپ", "A new line and a new voice every day — come join the chat",
            "پیوستن به گپ", "Join the chat") { community() })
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
                    val next = (pager.currentPage + 1) % pager.pageCount.coerceAtLeast(1)
                    com.hydro.reedance.AppLog.d("home", "banners auto-advance to ${next + 1}/${pager.pageCount}")
                    pager.animateScrollToPage(next)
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
            // The page count can briefly lag behind the list when a banner appears or disappears.
            val banner = pages.getOrNull(page) ?: return@HorizontalPager
            // tr() is composable: resolve the banner's lines outside the semantics and Image blocks.
            val title = tr(banner.titleFa, banner.titleEn)
            val subtitle = tr(banner.subtitleFa, banner.subtitleEn)
            val action = tr(banner.actionFa, banner.actionEn)
            Surface(onClick = banner.open, modifier = Modifier.fillMaxSize().semantics { contentDescription = "$title، $subtitle" },
                shape = RoundedCornerShape(42.dp), color = colors.surfaceContainer) {
                Box(Modifier.fillMaxSize()) {
                    // The banner already has the artwork's ratio; FillBounds draws the whole picture (no cropping).
                    // Decoded once off the UI thread and cached: no main-thread decode when the pager or grid recomposes it.
                    rememberResourceBitmap(banner.artwork)?.let { artwork ->
                        Image(artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    }
                    // A soft shade rising from the footer: the title, the line and the button stay readable on any art.
                    // The footer shade is the app's own blue (ReviewBlue), not black: it belongs to the brand and keeps
                    // the white words crisp. Only the bottom quarter is covered, and it is nearly solid at the edge.
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.54f to Color.Transparent,
                        0.70f to ReviewBlue.copy(alpha = .22f), 0.84f to ReviewBlue.copy(alpha = .50f),
                        0.92f to ReviewBlue.copy(alpha = .72f), 1f to ReviewBlue.copy(alpha = .86f))))
                    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .padding(start = 28.dp, end = 28.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .88f))
                        Spacer(Modifier.height(10.dp))
                        PressButton(banner.open, shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF171719))) {
                            Text(action, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                            Spacer(Modifier.width(6.dp))
                            AppIcon(UiIcons.ChevronForward, null, Modifier.size(16.dp))
                        }
                    }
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

/** The banner artwork is 1122×1402 px; the banner uses that exact ratio so nothing is cut off. */
private const val bannerHeightPerWidth = 1402f / 1122f

/** Width from the parent; height follows the artwork ratio (rounded up), with only a generous 720dp ceiling. */
private fun Modifier.bannerSize(): Modifier = layout { measurable, constraints ->
    val width = if(constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
    val height = minOf(kotlin.math.ceil(width * bannerHeightPerWidth).toInt(), 720.dp.roundToPx())
        .coerceIn(constraints.minHeight, constraints.maxHeight)
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(width, height) { placeable.place(0, 0) }
}
