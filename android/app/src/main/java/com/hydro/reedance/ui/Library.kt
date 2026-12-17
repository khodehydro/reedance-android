package com.hydro.reedance.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalFoundationApi::class)
@Composable fun LibraryScreen(model: AppModel, song: (String) -> Unit) {
    val bookmarks by model.bookmarks.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val subscribed by com.hydro.reedance.domain.PremiumEntitlement.active.collectAsStateWithLifecycle()
    val catalog by model.catalog.collectAsStateWithLifecycle()
    // Grammar, notes and sentences & expressions are separate tabs (Studio 1.0.74).
    val types = listOf("song", "vocabulary", "grammar", "notes", "sentences", "voice")
    val pagerState = rememberPagerState(pageCount = { types.size })
    val scope = rememberCoroutineScope()
    val catalogById = remember(catalog) { catalog.associateBy { it.s("id") } }
    var compact by rememberSaveable(settings.targetLanguage) { mutableStateOf(false) }
    val selectedPage = pagerState.currentPage.coerceAtMost(types.lastIndex)
    var query by rememberSaveable(settings.targetLanguage) { mutableStateOf("") }
    var sourceFilter by rememberSaveable(settings.targetLanguage) { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf(LibraryOrder.NEWEST) }
    val fa = LocalFa.current
    val sources = remember(bookmarks, catalogById, selectedPage, fa) {
        bookmarks.asSequence().filter { matchesLibraryTab(it, types[selectedPage]) }.map { it.songId }.distinct()
            .map { id ->
                // A ReeView film: its title from the ReeView catalog (REEVIEW_ANDROID_FA.md §9.3).
                val film = if(com.hydro.reedance.domain.isReeViewSongId(id)) model.reeViewFilm(com.hydro.reedance.domain.reeViewMovieId(id)) else null
                id to (film?.let { if(fa) it.titleFa else it.titleEn } ?: catalogById[id]?.s("title")).orEmpty().ifBlank { id }
            }
            .sortedBy { it.second.lowercase() }.toList()
    }

    Column(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = !compact,
            enter = fadeIn(tween(170)) + expandVertically(tween(190)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(190))
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Heading(tr("کتابخانهٔ تو", "Your little collection"), tr("آهنگ‌ها و نکته‌هایی که ذخیره کردی.", "Songs and learning items you’ve saved."))
                val selectedCount = bookmarks.count { matchesLibraryTab(it, types[selectedPage]) }
                Text(
                    tr("$selectedCount مورد نشان‌شده", "$selectedCount saved items"),
                    style = MaterialTheme.typography.labelMedium
                )
                LibraryControls(query, { query = it }, sources, sourceFilter, { sourceFilter = it }, order, { order = it }, visible = !compact)
            }
        }
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                CollapsingPillTabs(listOf(
                    PillOption(tr("آهنگ‌ها", "Songs"), UiIcons.Lyrics, filledIcon = UiIcons.LyricsFilled, color = TabTint.Songs),
                    PillOption(tr("لغت‌ها", "Words"), UiIcons.Words, filledIcon = UiIcons.WordsFilled, color = TabTint.Words),
                    PillOption(tr("گرامر", "Grammar"), UiIcons.Notes, filledIcon = UiIcons.NotesFilled, color = TabTint.Grammar),
                    PillOption(tr("نکته‌ها", "Notes"), UiIcons.Bulb, filledIcon = UiIcons.Bulb, color = TabTint.Notes),
                    PillOption(tr("جمله‌ها و اصطلاحات", "Sentences & expressions"), UiIcons.Phrases, filledIcon = UiIcons.PhrasesFilled, color = TabTint.Expressions),
                    // Teacher voice boxes saved from a song's voices tab (SONG_VOICES_FA.md §6.6).
                    PillOption(tr("ویس‌ها", "Voices"), UiIcons.Comment, filledIcon = UiIcons.CommentFilled, color = TabTint.Voices)
                ), selectedPage, compact) { target ->
                    scope.launch {
                        if(kotlin.math.abs(target - pagerState.currentPage) > 1) pagerState.scrollToPage(target)
                        else pagerState.animateScrollToPage(target)
                    }
                }
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f),
            key = { types[it] }
        ) { page ->
            val requestKey = LibraryRequest(settings.targetLanguage, page, query.trim(), sourceFilter, order)
            val threshold = with(LocalDensity.current) { 40.dp.toPx() }
            val scrollConnection = remember(settings.targetLanguage, page, threshold) {
                LibraryScrollConnection(threshold) { collapsed ->
                    if(page == pagerState.settledPage && !pagerState.isScrollInProgress) compact = collapsed
                }
            }
            val preparedEntries by produceState<PreparedLibraryEntries?>(null, bookmarks, requestKey, catalogById, subscribed) {
                val rows = prepareLibraryRows(bookmarks, types[page], requestKey, catalogById,
                    locked = { !subscribed && model.contentPremium(it) }, load = model::libraryItem)
                val initialWindow = libraryInitialWindow(rows, model::libraryItem)
                value = PreparedLibraryEntries(requestKey, rows, initialWindow)
            }
            val prepared = preparedEntries?.takeIf { it.key == requestKey }
            val preparingEntries = prepared == null
            val entries = prepared?.entries.orEmpty()

            // The page in its tab chip's colour (ColorTabs.kt).
            TabTinted(libraryTabTint(page)) {
            androidx.compose.runtime.key(settings.targetLanguage, page) {
                // A tab starts at the top on revisit, but the header belongs to the whole pager.
                val listState = remember(requestKey) { androidx.compose.foundation.lazy.LazyListState() }
                LaunchedEffect(listState, pagerState, page) {
                    snapshotFlow {
                        pagerState.settledPage != page && !pagerState.isScrollInProgress && !listState.isScrollInProgress
                    }.collect { inactiveAndIdle ->
                        if(inactiveAndIdle && (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0)) {
                            listState.requestScrollToItem(0)
                        }
                    }
                }
                LaunchedEffect(listState, entries) {
                    snapshotFlow {
                        val visible = listState.layoutInfo.visibleItemsInfo
                        val start = visible.firstOrNull()?.index ?: 0
                        val end = visible.lastOrNull()?.index ?: 0
                        start to end
                    }.distinctUntilChanged().collectLatest { (start, end) ->
                        delay(100) // Coalesce range changes during a fling instead of chasing each row.
                        // A small rolling window, never the complete saved library.
                        val from = (start - 2).coerceIn(0, entries.size)
                        val until = (end + 9).coerceIn(from, minOf(entries.size, from + 24))
                        entries.subList(from, until)
                            .filter { it.itemType != "song" }.distinctBy { it.songId }.take(4).forEach { mark ->
                                try { if(model.cachedLibraryItem(mark) == null) model.libraryItem(mark) }
                                catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch(_: Exception) { /* The visible card supplies the unavailable state. */ }
                            }
                    }
                }
                androidx.compose.foundation.lazy.LazyColumn(
                    Modifier.fillMaxSize().nestedScroll(scrollConnection),
                    state = listState,
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp + LocalOverlayBottomInset.current),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if(preparingEntries) item(key = "preparing") {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    else if(entries.isEmpty()) item(key = "empty") {
                        Panel {
                            if(query.isNotBlank() || sourceFilter.isNotEmpty()) {
                                Text(tr("نتیجه‌ای پیدا نشد.", "No matching saved items."))
                                PressTextButton({ query = ""; sourceFilter = "" }) { Text(tr("پاک‌کردن جستجو و فیلتر", "Clear search and filters")) }
                            } else Text(tr("در این بخش هنوز موردی نشان نکردی.", "No saved items in this tab yet."))
                        }
                    }
                    items(entries, key = { "${it.songId}:${it.itemType}:${it.itemId}" }, contentType = { it.itemType }) { mark ->
                        LibraryBookmarkCard(model, mark, catalogById[mark.songId], song,
                            preloaded = prepared?.initialWindow?.containsKey(mark) == true,
                            preloadedContent = prepared?.initialWindow?.get(mark), audioEnabled = page == selectedPage)
                    }
                }
            }
            }
        }
    }
}

@Composable private fun LibraryControls(query: String, onQuery: (String) -> Unit, sources: List<Pair<String, String>>,
    source: String, onSource: (String) -> Unit, order: LibraryOrder, onOrder: (LibraryOrder) -> Unit, visible: Boolean) {
    var filtersOpen by remember { mutableStateOf(false) }
    var sortingOpen by remember { mutableStateOf(false) }
    val allSongs = tr("همهٔ آهنگ‌ها", "All songs")
    val sourceTitle = sources.firstOrNull { it.first == source }?.second ?: source
    val sortLabels = listOf(tr("جدیدترین", "Newest first"), tr("قدیمی‌ترین", "Oldest first"), tr("نام آهنگ", "Song title"))
    val filterLabel = tr("فیلتر آهنگ", "Filter by song")
    val sortLabel = tr("مرتب‌سازی", "Sort")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CatalogSearchField(query, onQuery, tr("جست‌وجو در این تب", "Search this tab"), visible = visible)
        Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    LibraryFilterButton(filterLabel, if(source.isEmpty()) allSongs else sourceTitle,
                        active = source.isNotEmpty(), icon = UiIcons.All) { filtersOpen = true }
                    DropdownMenu(expanded = filtersOpen, onDismissRequest = { filtersOpen = false },
                        modifier = Modifier.heightIn(max = 320.dp), shape = GroupedCardShape,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        (listOf("" to allSongs) + sources + (if(source.isNotEmpty() && sources.none { it.first == source }) listOf(source to sourceTitle) else emptyList())).forEach { (id, title) ->
                            DropdownMenuItem(text = { Text(title) }, onClick = { onSource(id); filtersOpen = false },
                                trailingIcon = if(id == source) ({ AppIcon(UiIcons.Check, null, tint = MaterialTheme.colorScheme.primary) }) else null)
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    LibraryFilterButton(sortLabel, sortLabels[order.ordinal], active = order != LibraryOrder.NEWEST) { sortingOpen = true }
                    DropdownMenu(expanded = sortingOpen, onDismissRequest = { sortingOpen = false },
                        shape = GroupedCardShape, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        LibraryOrder.entries.forEach { option ->
                            DropdownMenuItem(text = { Text(sortLabels[option.ordinal]) }, onClick = { onOrder(option); sortingOpen = false },
                                trailingIcon = if(option == order) ({ AppIcon(UiIcons.Check, null, tint = MaterialTheme.colorScheme.primary) }) else null)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun LibraryFilterButton(label: String, value: String, active: Boolean, icon: Int? = null,
    onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(InsetControlShape)
        .then(if(active) Modifier.background(colors.surfaceBright) else Modifier)
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }
        .heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        if(icon != null) AppIcon(icon, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.labelLarge, color = if(active) colors.primary else colors.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("▾", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
}

/** The colours of the library tabs, in their order (songs, words, grammar, notes, sentences, voices): the chips' and the pages'. */
private fun libraryTabTint(page: Int): Color = when(page) {
    1 -> TabTint.Words
    2 -> TabTint.Grammar
    3 -> TabTint.Notes
    4 -> TabTint.Expressions
    5 -> TabTint.Voices
    else -> TabTint.Songs
}
