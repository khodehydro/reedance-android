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
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.LessonAccess
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.teachingVocabulary
import com.hydro.reedance.domain.foreignOnlyLexemes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest

@Composable fun ReviewScreen(model: AppModel) {
    val reviews by model.reviews.collectAsStateWithLifecycle()
    val pageActive = LocalPageActive.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(pageActive) {
        if(pageActive) while(true) { delay(1000); now = System.currentTimeMillis() }
    }
    val installed by model.installedIds.collectAsStateWithLifecycle()
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val foreignWords by produceState<Map<String, Set<String>>>(emptyMap(), reviews.map { it.songId }.toSet(), installed) {
        value = buildMap {
            for(songId in reviews.map { it.songId }.distinct().filter { it in installed }) {
                val source = try { model.lessonForReview(songId) }
                catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch(_: Exception) { null }
                if(source != null) put(songId, source.foreignOnlyLexemes())
            }
        }
    }
    val teachableReviews = remember(reviews, foreignWords) {
        reviews.filterNot { it.lexemeId in foreignWords[it.songId].orEmpty() }
    }
    val due = teachableReviews.filter { it.dueAt <= now }
    val candidates = remember(due, installed) { due.filter { it.songId in installed } }
    val ready by produceState<Triple<ReviewCard, com.google.gson.JsonObject, com.google.gson.JsonObject>?>(null, candidates) {
        value = null
        val lessons = mutableMapOf<String, com.google.gson.JsonObject?>()
        for(candidate in candidates) {
            if(!lessons.containsKey(candidate.songId)) {
                lessons[candidate.songId] = try { model.lessonForReview(candidate.songId) }
                catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch(_: Exception) { null }
            }
            val source = lessons[candidate.songId] ?: continue
            val word = source.teachingVocabulary().find { it.s("lexemeId") == candidate.lexemeId } ?: continue
            value = Triple(candidate, source, word)
            break
        }
    }
    val selection = ready?.takeIf { it.first in candidates }
    val card = selection?.first
    val reviewLesson = selection?.second
    val word = selection?.third
    var subscriptionInfo by remember { mutableStateOf(false) }
    if(subscriptionInfo) ClipSubscriptionInfo(model) { subscriptionInfo = false }
    val paid = catalog.any { it.s("id") == card?.songId && it.s("access") == "paid" } || reviewLesson?.s("access") == "paid"
    val access = LessonAccess(paid, subscribed)
    var relatedWord by remember(card) { mutableStateOf<com.google.gson.JsonObject?>(null) }
    val unlockRelated = { relatedWord = null; subscriptionInfo = true }
    if(pageActive && reviewLesson != null) relatedWord?.let { target ->
        SongWordLearningSheet(model, reviewLesson, target, access, unlockRelated,
            onOpen = { relatedWord = it }, onDismiss = { relatedWord = null })
    }
    var reveal by remember(card?.songId, card?.lexemeId) { mutableStateOf(false) }
    var busy by remember(card) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fa = LearningLanguage.persian
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 24.dp + LocalOverlayBottomInset.current), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Heading(tr("جعبهٔ لایتنر", "Words that stay"), tr("یادگیری، یک مرور کوتاه در هر روز.", "A little practice. A lasting memory."))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { (1..5).forEach { stage -> Column {
            Text("$stage", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Text("${teachableReviews.count { it.stage == stage }}", style = MaterialTheme.typography.bodySmall)
        } } }
        Text(tr("${due.size} واژه آمادهٔ مرور", "${due.size} words ready to review"))
        if(card != null && word != null) {
            Deck("${card.songId}:${card.lexemeId}") {
                Panel(tone = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(tr("کارت واژه · خانهٔ ${card.stage}", "WORD CARD · STAGE ${card.stage}"), style = MaterialTheme.typography.labelMedium)
                    Foreign(word.s("lemma"), large = true)
                    WrittenPronunciation(word)
                    if(reviewLesson != null) {
                        SongCardAudio(model, reviewLesson, word, "vocabulary", access, { subscriptionInfo = true })
                    }
                    RevealButton(reveal, { reveal = !reveal }, meaning = true)
                    if(reveal) {
                        PersianText(word.tr("translation", fa), style = MaterialTheme.typography.titleLarge)
                        RelatedWordSections(word, reviewLesson?.let { source ->
                            { id -> openRelatedSongWord(source, id, access, unlockRelated) { relatedWord = it } }
                        })
                        Foreign(word.obj("example").s("text")); PersianText(word.obj("example").tr("translation", fa))
                        if(!access.preview) word.a("tables").forEach { LearningTable(it) }
                        ReviewAnswerButtons(enabled = !busy) { remembered ->
                            if(!busy) {
                                busy = true
                                scope.launch {
                                    try { model.review(card, remembered).join() }
                                    finally { busy = false }
                                }
                            }
                        }
                    }
                }
            }
        } else Panel {
            Text(if(reviews.isEmpty()) tr("در تب لغت‌های آهنگ، واژه‌ای را نشان کن تا به جعبه‌ات بیاید.", "Save a word in the song lesson to start your collection.") else if(due.any { it.songId !in installed }) tr("برای نمایش کارت‌ها، بستهٔ آهنگ را دوباره نصب کن. پیشرفتت حفظ شده است.", "Reinstall the song to view these cards. Your progress is preserved.") else tr("عالی بود! واژه‌ها در موعد بعدی برمی‌گردند.", "All caught up! Your words will return when they are due."))
        }
        Text(tr("پاسخ درست: خانهٔ بعد با فاصلهٔ ۲، ۴، ۸ و ۱۶ روز. فراموشی: خانهٔ اول، یک دقیقهٔ دیگر.", "Remembered: next stage in 2, 4, 8 or 16 days. Forgotten: stage one, due in one minute."), style = MaterialTheme.typography.bodySmall)
    }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable fun LibraryScreen(model: AppModel, song: (String) -> Unit) {
    val bookmarks by model.bookmarks.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val types = listOf("song", "vocabulary", "grammar", "phrases")
    val pagerState = rememberPagerState(pageCount = { types.size })
    val scope = rememberCoroutineScope()
    val catalogById = remember(catalog) { catalog.associateBy { it.s("id") } }
    var compact by rememberSaveable(settings.targetLanguage) { mutableStateOf(false) }
    val selectedPage = pagerState.currentPage.coerceAtMost(types.lastIndex)
    var query by rememberSaveable(settings.targetLanguage) { mutableStateOf("") }
    var sourceFilter by rememberSaveable(settings.targetLanguage) { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf(LibraryOrder.NEWEST) }
    val sources = remember(bookmarks, catalogById, selectedPage) {
        bookmarks.asSequence().filter { matchesLibraryTab(it, types[selectedPage]) }.map { it.songId }.distinct()
            .map { id -> id to catalogById[id]?.s("title").orEmpty().ifBlank { id } }
            .sortedBy { it.second.lowercase() }.toList()
    }

    Column(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = !compact,
            enter = fadeIn(tween(170)) + expandVertically(tween(190)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(190))
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Heading(tr("کتابخانهٔ تو", "Your little collection"), tr("آهنگ‌ها و نکته‌هایی که ذخیره کرده‌ای.", "Songs and learning items you’ve saved."))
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
                    PillOption(tr("آهنگ‌ها", "Songs"), UiIcons.Lyrics, filledIcon = UiIcons.LyricsFilled),
                    PillOption(tr("لغت‌ها", "Words"), UiIcons.Words, filledIcon = UiIcons.WordsFilled),
                    PillOption(tr("نکته‌ها", "Notes"), UiIcons.Notes, filledIcon = UiIcons.NotesFilled),
                    PillOption(tr("جمله‌ها و اصطلاحات", "Sentences & expressions"), UiIcons.Phrases, filledIcon = UiIcons.PhrasesFilled)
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
            val preparedEntries by produceState<PreparedLibraryEntries?>(null, bookmarks, requestKey, catalogById) {
                val rows = prepareLibraryRows(bookmarks, types[page], requestKey, catalogById, model::libraryItem)
                val initialWindow = libraryInitialWindow(rows, model::libraryItem)
                value = PreparedLibraryEntries(requestKey, rows, initialWindow)
            }
            val prepared = preparedEntries?.takeIf { it.key == requestKey }
            val preparingEntries = prepared == null
            val entries = prepared?.entries.orEmpty()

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
                            } else Text(tr("در این بخش هنوز موردی نشان نکرده‌ای.", "No saved items in this tab yet."))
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
