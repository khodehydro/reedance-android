package com.hydro.reedance.ui

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.account.AccountServices
import com.hydro.reedance.comments.CommentServices
import com.hydro.reedance.comments.CommentThread
import com.hydro.reedance.comments.CommentThreadKind
import com.hydro.reedance.comments.JalaliText
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.LessonAccess
import com.hydro.reedance.domain.formatBytes
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.reeViewCardKey
import com.hydro.reedance.domain.targetLanguageOf
import com.hydro.reedance.install.InstalledReeView
import com.hydro.reedance.install.ReeViewButton
import com.hydro.reedance.install.ReeViewCatalogAsset
import com.hydro.reedance.install.ReeViewFilm
import com.hydro.reedance.install.Update
import com.hydro.reedance.install.reeViewButton
import com.hydro.reedance.install.reeViewUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The films of [language] in the bundled catalog (REEVIEW_ANDROID_FA.md §8.2): records with a wrong movie id or
 * language are skipped; a film without a valid package has no download button. Empty in release for now.
 */
internal suspend fun loadReeViewFilms(context: Context, language: String): List<ReeViewFilm> = withContext(Dispatchers.IO) {
    // An installed film is Premium or free by the tier recorded from its own pack (PREMIUM_ACCESS_ANDROID_FA.md A-5),
    // not by today's catalog: every tile, badge and lock below reads `film.premium`, so it is set here once.
    val access = com.hydro.reedance.install.ContentAccessStore.get(context)
    ReeViewCatalogAsset.films(context).filter { it.language == language }.map { film ->
        access.recorded(com.hydro.reedance.domain.reeViewAccessKey(film.movieId))
            ?.let { film.copy(premium = it.tier == com.hydro.reedance.domain.AccessTier.PREMIUM) } ?: film
    }
}

/** Card progress of one film, re-read whenever [revision] changes (after watching, practising or a restart). */
internal data class ReeViewFilmProgress(val watched: Set<String>, val practiced: Set<String>, val last: String?)

internal fun reeViewFilmProgress(progress: ReeViewProgress, film: JsonObject?, movieId: String): ReeViewFilmProgress {
    val cards = film?.a("cards").orEmpty()
    return ReeViewFilmProgress(progress.watched(movieId),
        cards.filter { progress.isPracticed(movieId, it.s("id"), it.a("questions").size) }.map { it.s("id") }.toSet(),
        progress.last(movieId))
}

/**
 * ReeView (§10), a main tab of its own: its home (ReeViewHome.kt) under the app header, and — as pages of their own,
 * with their own header and back — the full film list, a film's store page and a card's page. [onDepth] tells the
 * shell when one of those is open (no bar, no tab swiping). The selection survives rotation and process death.
 */
@Composable internal fun ReeViewScreen(model: AppModel, targetLanguage: String, topInset: androidx.compose.ui.unit.Dp,
    onDepth: (Boolean) -> Unit, request: String? = null, close: (consumed: Boolean) -> Unit = {}, openPremium: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val films by produceState<List<ReeViewFilm>?>(null, targetLanguage) { value = loadReeViewFilms(context, targetLanguage) }
    var movieId by rememberSaveable { mutableStateOf<String?>(null) }
    var cardId by rememberSaveable { mutableStateOf<String?>(null) }
    // «مشاهدهٔ همه» on the home: every film in a two-column grid.
    var allFilms by rememberSaveable { mutableStateOf(false) }
    val deep = movieId != null || allFilms
    // 1: the film was opened from Home, 2: a scene was; back from that page returns to Home.
    var fromHome by rememberSaveable { mutableIntStateOf(0) }
    val currentClose by rememberUpdatedState(close)
    val currentDepth by rememberUpdatedState(onDepth)
    LaunchedEffect(deep) { currentDepth(deep) }
    DisposableEffect(Unit) { onDispose { currentDepth(false) } }
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val progress = remember(context) { ReeViewProgress(ReeViewProgressStore(context)) }
    var revision by remember { mutableIntStateOf(0) }
    // Installed films (one read of each film's reeview.json, cached by the installer), refreshed after an install,
    // an update or a removal.
    var installedRevision by remember { mutableIntStateOf(0) }
    val installed by produceState<Map<String, InstalledReeView>?>(null, films, installedRevision) {
        val list = films ?: return@produceState
        value = list.mapNotNull { film -> model.reeView.installed(film.movieId)?.let { film.movieId to it } }.toMap()
    }
    val film = films?.firstOrNull { it.movieId == movieId }
    val active = film?.let { installed?.get(it.movieId) }
    val card = cardId?.let { id -> active?.film?.a("cards")?.firstOrNull { it.s("id") == id } }
    // The clips' size on disk for «حذف ویدئوها (⟨حجم⟩)» (MEDIA_OFFLOAD_ANDROID_FA.md §8.1), from PackMediaPlan like a song's.
    val clipsBytes by produceState<Long?>(null, active) {
        value = active?.let { installedFilm ->
            try { model.reeViewStorage(installedFilm).removableBytes.takeIf { it > 0 } } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
        }
    }
    // One discussion per film (`reeview:<movieId>`), shared by its page and its scenes; it opens over the film page
    // like a song's.
    val commentsOn = remember(context) { CommentServices.config(context).enabledFor(CommentThreadKind.REEVIEW) }
    val thread = remember(movieId) { movieId?.let { CommentThread(CommentThreadKind.REEVIEW, it) } }
    var discussion by rememberSaveable(movieId) { mutableStateOf(false) }
    var writeComment by rememberSaveable(movieId) { mutableStateOf(false) }
    LaunchedEffect(request, films) {
        val asked = request ?: return@LaunchedEffect
        val list = films ?: return@LaunchedEffect
        val id = asked.substringBefore('#')
        val scene = asked.substringAfter('#', "").ifBlank { null }
        if(list.any { it.movieId == id }) {
            allFilms = false
            discussion = false
            movieId = id
            scene?.let { progress.opened(id, it) }
            cardId = scene
            fromHome = if(scene != null) 2 else 1
        }
        // The shell hid the bar ahead of time; a film that is not in the catalog leaves ReeView's home showing.
        currentDepth(movieId != null || allFilms)
        currentClose(true)
    }
    fun leaveToHome() { fromHome = 0; cardId = null; movieId = null; currentClose(false) }
    fun goBack() {
        when {
            cardId != null && fromHome == 2 -> leaveToHome()
            cardId != null -> cardId = null
            discussion -> discussion = false
            movieId != null && fromHome != 0 -> leaveToHome()
            movieId != null -> movieId = null
            allFilms -> allFilms = false
        }
    }
    // On the home, back belongs to the shell (to Home, like Explore).
    BackHandler(deep && LocalPageActive.current) { goBack() }
    // A card that no longer exists (an update removed it) or a removed film: back to the film page.
    LaunchedEffect(cardId, active, installed) {
        if(cardId != null && installed != null && card == null) cardId = null
    }
    if(film != null && active != null && card != null) {
        val index = active.film.a("cards").indexOf(card)
        val access = LessonAccess(premium = model.reeViewPremium(film), subscribed = subscribed)
        // A paid film is Premium as a whole: without a subscription no scene opens (limit 0), the Premium sheet does.
        if(index >= access.limit("reeview")) {
            LaunchedEffect(card) { cardId = null; openPremium() }
            return
        }
        // The next scene, when it is open to this user.
        val nextId = active.film.a("cards").getOrNull(index + 1)?.s("id")?.takeIf { index + 1 < access.limit("reeview") }
        val next: (() -> Unit)? = nextId?.let { id -> { progress.opened(film.movieId, id); cardId = id } }
        key(film.movieId, card.s("id"), active.dir.path) {
            ReeViewCardScreen(model, film, active, card, progress, { goBack() }, next, openPremium, thread.takeIf { commentsOn }) { revision++ }
        }
        return
    }
    val list = remember(movieId) { LazyListState() }
    val storePage = film != null && !discussion
    val titleInBar by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 320 } }
    // The film page: its cover across the top, under a clear header that turns solid once the page scrolls.
    val overCover = storePage && !titleInBar
    val titleAlpha by animateFloatAsState(if(!storePage || titleInBar) 1f else 0f,
        tween(if(LocalReducedMotion.current) 0 else 180), label = "reeview-bar-title")
    var menu by remember { mutableStateOf(false) }
    var confirmRemove by remember(movieId) { mutableStateOf(false) }
    var confirmRemoveClips by remember(movieId) { mutableStateOf(false) }
    var confirmRestart by remember(movieId) { mutableStateOf(false) }
    // «بررسی نسخهٔ تازه»: a fixed-name pack (01.rdpack) announces no version, so the app can only tell by downloading.
    val scope = rememberCoroutineScope()
    if(!deep) {
        if(films == null || installed == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else ReeViewHome(films.orEmpty(), installed.orEmpty(), progress, revision, subscribed, topInset, openPremium,
            openFilm = { id -> movieId = id }, openAll = { allFilms = true },
            openCard = { id, card -> movieId = id; progress.opened(id, card); cardId = card })
        return
    }
    Box(Modifier.fillMaxSize()) {
        if(storePage && film != null && installed != null) ReeViewBackdrop(film, active) {
            if(list.firstVisibleItemIndex > 0) Float.MAX_VALUE else list.firstVisibleItemScrollOffset.toFloat()
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            ReeViewHeaderSurface(solid = !overCover) {
                Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ReeViewHeaderButton(overCover) { PressIconButton(::goBack) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) } }
                    Text(when {
                        film == null -> tr("همهٔ فیلم‌ها", "All films")
                        discussion -> tr("نظرها و بحث", "Comments")
                        else -> tr(film.titleFa, film.titleEn)
                    }, Modifier.weight(1f).padding(horizontal = 4.dp).alpha(titleAlpha),
                        style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // The film page's menu (§11): start over, and remove the downloaded film.
                    if(film != null && active != null && !discussion) Box {
                        ReeViewHeaderButton(overCover) {
                            PressIconButton({ menu = true }) { AppIcon(UiIcons.MoreDots, tr("گزینه‌های بیشتر", "More options")) }
                        }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text(tr("شروع دوباره", "Start over")) }, { menu = false; confirmRestart = true },
                                leadingIcon = { AppIcon(UiIcons.Repeat, null, Modifier.size(18.dp)) })
                            // Media offload (MEDIA_OFFLOAD_ANDROID_FA.md §8): only the clips go; the cards' text, words and practice stay.
                            if(active.clips.isNotEmpty()) DropdownMenuItem({
                                Text(tr("حذف ویدئوها", "Remove videos") + (clipsBytes?.let { " (${formatBytes(it, LocalFa.current)})" } ?: ""))
                            }, { menu = false; confirmRemoveClips = true },
                                leadingIcon = { AppIcon(UiIcons.Film, null, Modifier.size(18.dp)) })
                            DropdownMenuItem({ Text(tr("حذف فیلم", "Remove film")) }, { menu = false; confirmRemove = true },
                                leadingIcon = { AppIcon(UiIcons.Trash, null, Modifier.size(18.dp)) })
                        }
                    }
                }
            }
            when {
                films == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                film != null -> if(installed == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    else key(film.movieId) {
                        val showDiscussion = discussion && thread != null
                        // The discussion opens over the film page, which stays composed underneath: a download that is
                        // running goes on while comments are read or written.
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            Column(Modifier.fillMaxSize().then(if(showDiscussion) Modifier.clearAndSetSemantics {} else Modifier)) {
                                val filmProgress = remember(film.movieId, active, revision) { reeViewFilmProgress(progress, active?.film, film.movieId) }
                                ReeViewFilmPage(model, film, active, subscribed, filmProgress, list, openPremium, thread, commentsOn,
                                    seeAll = { writeComment = false; discussion = true }, write = { writeComment = true; discussion = true },
                                    onInstalled = { installedRevision++ }, openCard = { id -> progress.opened(film.movieId, id); cardId = id })
                            }
                            if(showDiscussion && thread != null) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                                Column(Modifier.fillMaxSize()) { CommentsPane(thread, Modifier.weight(1f), focusComposer = writeComment) }
                            }
                        }
                    }
                else -> ReeViewFilmGrid(films.orEmpty(), installed.orEmpty(), progress, revision, subscribed, openPremium) { id -> movieId = id }
            }
        }
    }
    if(confirmRemove && film != null) AlertDialog(onDismissRequest = { confirmRemove = false },
        title = { Text(tr("حذف فیلم؟", "Remove the film?")) },
        text = { Text(tr("کلیپ‌های این فیلم از گوشی پاک می‌شن. پیشرفت، لایتنر و نشان‌هات می‌مونن و با دانلود دوباره برمی‌گردن.",
            "The film's clips are deleted from this phone. Your progress, Leitner cards and bookmarks stay and come back when you download it again.")) },
        confirmButton = { PressTextButton({
            confirmRemove = false
            scope.launch {
                try { model.reeView.remove(film.movieId) } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) {}
                installedRevision++
            }
        }) { Text(tr("حذف", "Remove"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { PressTextButton({ confirmRemove = false }) { Text(tr("انصراف", "Cancel")) } })
    if(confirmRemoveClips && film != null) AlertDialog(onDismissRequest = { confirmRemoveClips = false },
        title = { Text(tr("حذف ویدئوها؟", "Remove the videos?")) },
        text = { Text(tr("ویدئوی صحنه‌ها از گوشی پاک می‌شن. متن، واژه‌ها، تمرین‌ها و پیشرفتت می‌مونن و هر وقت خواستی ویدئوها رو دوباره دانلود می‌کنی.",
            "The scene videos are deleted from this phone. The text, words, practice and your progress stay; download the videos again any time.")) },
        confirmButton = { PressTextButton({
            confirmRemoveClips = false
            model.pause()
            scope.launch {
                // The model shows «… آزاد شد» or the failure; the film is re-read once the removal has finished.
                model.removeReeViewClips(film.movieId).join()
                installedRevision++
            }
        }) { Text(tr("حذف", "Remove"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { PressTextButton({ confirmRemoveClips = false }) { Text(tr("انصراف", "Cancel")) } })
    if(confirmRestart && film != null) AlertDialog(onDismissRequest = { confirmRestart = false },
        title = { Text(tr("شروع دوباره؟", "Start over?")) },
        text = { Text(tr("دیده‌شده‌ها و تمرین‌های این فیلم پاک می‌شن. لایتنر و نشان‌ها می‌مونن.",
            "This film's watched scenes and practice are cleared. Leitner cards and bookmarks stay.")) },
        confirmButton = { PressTextButton({
            confirmRestart = false
            val cards = active?.film?.a("cards").orEmpty().map { it.s("id") }
            scope.launch {
                withContext(Dispatchers.IO) {
                    progress.restart(film.movieId)
                    val practice = PracticeProgressStore(context)
                    cards.forEach { practice.save(reeViewCardKey(film.movieId, it), null) }
                }
                revision++
            }
        }) { Text(tr("شروع دوباره", "Start over")) } },
        dismissButton = { PressTextButton({ confirmRestart = false }) { Text(tr("انصراف", "Cancel")) } })
}

private val FilmDigits = "۰۱۲۳۴۵۶۷۸۹"
@Composable internal fun reeViewNumber(value: Int): String =
    if(LocalFa.current) "$value".map { if(it in '0'..'9') FilmDigits[it - '0'] else it }.joinToString("") else "$value"

/** «۵ صحنه · ۱ دقیقه» (§10.2): scenes and the whole length, rounded up to a minute. */
@Composable private fun filmLength(cards: Int, durationMs: Long): String {
    val minutes = ((durationMs + 59_999) / 60_000).toInt().coerceAtLeast(1)
    return listOfNotNull(cards.takeIf { it > 0 }?.let { tr("${reeViewNumber(it)} صحنه", if(it == 1) "1 scene" else "$it scenes") },
        durationMs.takeIf { it > 0 }?.let { tr("${reeViewNumber(minutes)} دقیقه", if(minutes == 1) "1 min" else "$minutes min") })
        .joinToString(" · ")
}

@Composable private fun kindName(kind: String): String = when(kind) {
    "movie" -> tr("فیلم", "Movie")
    "animation" -> tr("انیمیشن", "Animation")
    "series" -> tr("سریال", "Series")
    else -> ""
}

@Composable private fun ReeViewFilmGrid(films: List<ReeViewFilm>, installed: Map<String, InstalledReeView>, progress: ReeViewProgress,
    revision: Int, subscribed: Boolean, openPremium: () -> Unit, open: (String) -> Unit) {
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if(films.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text(tr("هنوز فیلمی برای این زبان منتشر نشده.", "No films have been published for this language yet."))
        }
        items(films, key = { it.movieId }) { film ->
            val local = installed[film.movieId]
            val watched = remember(film.movieId, revision) { progress.watched(film.movieId).size }
            val cards = local?.film?.a("cards")?.size ?: film.cardCount
            val duration = local?.film?.a("cards")?.sumOf { it.obj("clip").n("durationMs") } ?: film.durationMs
            // A paid film opens with Premium; one downloaded before the subscription ended opens its page, every scene locked.
            val locked = film.premium && !subscribed && local == null
            ReeViewFilmTile(film, local, locked, filmLength(cards, duration), if(cards > 0) (watched.toFloat() / cards).coerceIn(0f, 1f) else 0f) {
                if(locked) openPremium() else open(film.movieId)
            }
        }
    }
}

@Composable private fun ReeViewFilmTile(film: ReeViewFilm, installed: InstalledReeView?, locked: Boolean, length: String, watched: Float, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val title = tr(film.titleFa, film.titleEn)
    Column(Modifier.fillMaxWidth().clip(GroupedCardShape).clickable(role = Role.Button, onClick = open)
        .semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            ReeViewCover(film, installed, Modifier.fillMaxWidth().aspectRatio(1f).clip(GroupedCardShape))
            if(locked) Surface(Modifier.align(Alignment.TopEnd).padding(8.dp).size(30.dp), shape = CircleShape,
                color = Color.Black.copy(alpha = .55f), contentColor = Color.White) {
                Box(contentAlignment = Alignment.Center) { AppIcon(UiIcons.Lock, tr("قفل", "Locked"), Modifier.size(16.dp)) }
            }
        }
        SongTitle(title, film.premium)
        Text(listOf(film.level, length).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // Watched scenes out of all (§10.2).
        LinearProgressIndicator(progress = { watched }, Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
            color = colors.primary, trackColor = colors.surfaceContainerHigh)
    }
}

/** Decoded first-second frames of installed films (§8.1): the local cover when the catalog has none. */
private val filmFrames = object : LinkedHashMap<String, Bitmap>(8, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > 8
}

private fun firstFrame(clip: java.io.File): Bitmap? {
    synchronized(filmFrames) { filmFrames[clip.path] }?.let { return it }
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(clip.path)
        retriever.getFrameAtTime(1_000_000)?.also { synchronized(filmFrames) { filmFrames[clip.path] = it } }
    } catch(_: Exception) { null } finally { try { retriever.release() } catch(_: Exception) {} }
}

/** A network cover (the catalog's coverUrl), from the memory copy first; a failed load is retried while on screen. */
@Composable private fun ReeViewRemoteCover(url: String, modifier: Modifier) {
    val context = LocalContext.current.applicationContext
    // An image already shown is never replaced by "nothing" (offline, timeout).
    val image by produceState(cachedRemoteCover(url)?.let { url to it }, url) {
        if(url.isBlank()) return@produceState
        for(wait in listOf(0L, 3_000L, 10_000L, 30_000L)) {
            kotlinx.coroutines.delay(wait)
            remoteCover(context, url)?.let { value = url to it; return@produceState }
        }
    }
    Surface(modifier, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
        Box(contentAlignment = Alignment.Center) {
            val bitmap = image?.takeIf { it.first == url }?.second
            if(bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            else AppIcon(UiIcons.Film, null, Modifier.size(24.dp))
        }
    }
}

/** The catalog cover; without one, the first scene's frame once installed, else a coloured tile with the title. */
@Composable internal fun ReeViewCover(film: ReeViewFilm, installed: InstalledReeView?, modifier: Modifier, cornerRadius: androidx.compose.ui.unit.Dp? = null,
    label: Boolean = true) {
    val shaped = if(cornerRadius != null) modifier.clip(RoundedCornerShape(cornerRadius)) else modifier
    if(film.coverUrl.isNotBlank()) { ReeViewRemoteCover(film.coverUrl, shaped); return }
    val clip = installed?.clips?.get("c-1")
    val frame by produceState(clip?.let { file -> synchronized(filmFrames) { filmFrames[file.path] } }, clip) {
        if(clip != null && value == null) value = withContext(Dispatchers.IO) { firstFrame(clip) }
    }
    Surface(shaped, color = ReeViewRed, contentColor = Color.White) {
        Box(contentAlignment = Alignment.Center) {
            val bitmap = frame
            if(bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            else if(!label) AppIcon(UiIcons.PlayFilled, null, Modifier.size(18.dp))
            else Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(UiIcons.PlayFilled, null, Modifier.size(28.dp))
                Text(tr(film.titleFa, film.titleEn), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

internal val ReeViewRed = Color(0xFFDC2626)
/** A film's poster on its page: portrait 2:3 (a song's cover is square). */
internal val FilmPosterSize = DpSize(100.dp, 150.dp)

/** «فارسی / English» installer and validation messages: the half in the app language. */
@Composable private fun localizedFailure(message: String?): String? {
    val text = message?.takeIf { it.contains(" / ") } ?: return null
    return tr(text.substringBefore(" / ").trim(), text.substringAfter(" / ").trim())
}

/**
 * A film's page, laid out like a song's download page (App Store style): cover and button, the facts row, the
 * summary, the update card and — once downloaded — the scene list with ✓ watched and ★ practised (§10.3).
 */
@Composable private fun ColumnScope.ReeViewFilmPage(model: AppModel, film: ReeViewFilm, installed: InstalledReeView?, subscribed: Boolean,
    progress: ReeViewFilmProgress, list: LazyListState, openPremium: () -> Unit, thread: CommentThread?, commentsOn: Boolean,
    seeAll: () -> Unit, write: () -> Unit, onInstalled: () -> Unit, openCard: (String) -> Unit) {
    val context = LocalContext.current
    val commentsConfig = remember(context) { CommentServices.config(context) }
    val social = rememberStoreSocial(thread ?: CommentThread(CommentThreadKind.REEVIEW, film.movieId), null, commentsOn && thread != null)
    val scope = rememberCoroutineScope()
    val fa = LocalFa.current
    val colors = MaterialTheme.colorScheme
    var job by remember { mutableStateOf<Job?>(null) }
    var phase by remember { mutableStateOf("") }
    var fraction by remember { mutableStateOf<Float?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var upToDate by remember { mutableStateOf(false) }
    val busy = job != null
    val spec = film.pack
    val clipsRemoved = installed != null && installed.clips.isEmpty() && installed.film.a("cards").isNotEmpty()
    // Whether the host serves another pack than the installed one (a HEAD request; nothing is downloaded).
    var hostChanged by remember(film.movieId) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(film.movieId, installed?.version) {
        hostChanged = if(spec != null && installed != null) model.reeView.hostChanged(spec) else null
    }
    val update = spec?.let { reeViewUpdate(installed, hostChanged, clipsRemoved) }
    val button = reeViewButton(update)
    val access = LessonAccess(premium = model.reeViewPremium(film), subscribed = subscribed)
    fun startInstall() {
        val pack = spec ?: return
        if(film.premium && !PremiumEntitlement.active.value) { openPremium(); return }
        if(job != null) return
        // Like songs, films are downloaded with an account: sign in first, then the download starts.
        failed = false; failure = null; fraction = null; phase = "download"; upToDate = false
        model.pause()
        job = scope.launch {
            try {
                val before = installed?.dir?.path
                val after = model.reeView.install(pack, allowed = { !film.premium || PremiumEntitlement.active.value }) { step, bytes, total ->
                    phase = step
                    fraction = if(step == "download" && total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else null
                }
                // The same file came back: the newest version is already installed.
                upToDate = before != null && after.dir.path == before
                hostChanged = false // the host's pack is the installed one now (its stamp was recorded)
                onInstalled()
            } catch(cancelled: CancellationException) {
                throw cancelled
            } catch(error: Exception) {
                failed = true; failure = error.message
            } finally {
                job = null
            }
        }
    }
    // Media offload: the learner removed this film's clips; «دانلود ویدئوها» brings back exactly the same ones (§7.2).
    fun startRestore() {
        val pack = spec ?: return
        if(model.reeViewPremium(film) && !PremiumEntitlement.active.value) { openPremium(); return }
        if(job != null) return
        failed = false; failure = null; fraction = null; phase = "download"; upToDate = false
        job = scope.launch {
            try {
                model.reeView.restoreClips(pack, allowed = { !model.reeViewPremium(film) || PremiumEntitlement.active.value }) { step, bytes, total ->
                    phase = step
                    fraction = if(step == "download" && total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else null
                }
                onInstalled()
            } catch(cancelled: CancellationException) {
                throw cancelled
            } catch(error: com.hydro.reedance.install.MediaRestoreException) {
                failed = true; failure = com.hydro.reedance.install.mediaRestoreMessage(error)
            } catch(error: Exception) {
                failed = true; failure = error.message
            } finally {
                job = null
            }
        }
    }
    // The three steps of a download (§10.3): «دانلود» with a percentage, «باز کردن» and «بررسی کلیپ‌ها».
    val steps = listOf("download" to tr("دانلود", "Download"), "decrypt" to tr("باز کردن", "Unpack"), "validate" to tr("بررسی کلیپ‌ها", "Checking clips"))
    val stepIndex = steps.indexOfFirst { it.first == phase }.coerceAtLeast(0)
    val failureText = localizedFailure(failure)
    val sizeText = spec?.bytes?.takeIf { it > 0 }?.let { formatPackSize(it, fa) }
    val cards = installed?.film?.a("cards").orEmpty()
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)) {
        item(key = "hero") {
            val work = installed?.film?.obj("work")
            val subtitle = listOf(kindName(work?.s("kind") ?: film.kind),
                (work?.get("year")?.takeIf { it.isJsonPrimitive }?.asInt ?: film.year)?.let { reeViewNumber(it) }.orEmpty())
                .filter { it.isNotBlank() }.joinToString(" · ")
            // Like a song's page, but the film keeps the page's direction (its title right-aligned in Persian) and a
            // portrait 2:3 poster instead of a square cover.
            StoreHeroLayout(
                cover = { modifier -> ReeViewCover(film, installed, modifier, cornerRadius = 18.dp) },
                title = tr(film.titleFa, film.titleEn), premium = film.premium, subtitle = subtitle,
                coverSize = FilmPosterSize, titleFollowsDirection = true,
                button = {
                    when {
                        busy -> CancelRing(fraction) { job?.cancel() }
                        button == ReeViewButton.DOWNLOAD -> if(failed) GetPill({ startInstall() }, tr("تلاش دوباره", "Try again"), UiIcons.Repeat)
                            else GetPill({ startInstall() })
                        // A paid film without a subscription: nothing of it is free, so Start opens the Premium sheet.
                        installed != null && cards.isNotEmpty() && model.reeViewPremium(film) && !subscribed ->
                            GetPill(openPremium, tr("شروع", "Start"), UiIcons.PlayFilled)
                        installed != null && cards.isNotEmpty() -> {
                            // Downloaded: continue from the last opened scene, or start at the first.
                            val target = progress.last?.takeIf { id -> cards.any { it.s("id") == id } }
                                ?.takeIf { id -> cards.indexOfFirst { it.s("id") == id } < access.limit("reeview") } ?: cards.first().s("id")
                            GetPill({ openCard(target) }, if(progress.last != null) tr("ادامه", "Continue") else tr("شروع", "Start"), UiIcons.PlayFilled)
                        }
                        else -> ComingSoonPill()
                    }
                },
                // Only the download progress (or a failure) beside the button: free / premium is in the facts row below.
                caption = when {
                    busy -> {
                        val name = steps[stepIndex].second
                        if(phase == "download") fraction?.let { "${JalaliText.digits((it * 100f).roundToInt(), fa)}٪ · $name" } ?: name else name
                    }
                    failed -> tr("دریافت ناموفق بود", "Couldn't get it")
                    else -> null
                },
                captionColor = if(failed && !busy) colors.error else colors.primary
            )
            // The VPN tip right under the Get button, as on a song's page.
            if(spec != null && !busy && button == ReeViewButton.DOWNLOAD) VpnTip()
        }
        if(busy) item(key = "steps") { ReeViewInstallSteps(steps.map { it.second }, stepIndex) }
        if(clipsRemoved && !busy) item(key = "clips-removed") {
            Panel(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(tr("ویدئوهای این فیلم حذف شده. متن صحنه‌ها، واژه‌ها و تمرین‌ها سر جاشونه.",
                    "This film's videos were removed. The scenes' text, words and practice are still here."), style = MaterialTheme.typography.bodyMedium)
                // A higher version in the catalog: the update card below brings the clips back with it (no restore of the old one).
                if(spec != null && update == com.hydro.reedance.install.Update.RESTORE_MEDIA)
                    Action(tr("دانلود ویدئوها", "Download videos"), Modifier.fillMaxWidth(), icon = UiIcons.CloudDownloadFilled) { startRestore() }
            }
        }
        item(key = "facts") {
            StoreSectionDivider()
            ReeViewFacts(film, installed, subscribed, sizeText.takeIf { installed == null })
            StoreSectionDivider()
        }
        if(upToDate && !busy && !failed) item(key = "up-to-date") {
            UpToDateNote(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp))
        }
        if(failed || spec == null && installed == null) item(key = "availability") {
            Text(when {
                failed -> failureText ?: tr("دانلود یا بررسی بستهٔ فیلم ناموفق بود. اتصال اینترنت و نسخهٔ برنامه رو بررسی کن.",
                    "Could not download or verify the film. Check your connection and app version.")
                else -> tr("بستهٔ این فیلم هنوز منتشر نشده.", "This film's package has not been published yet.")
            }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall,
                color = if(failed) colors.error else colors.onSurfaceVariant)
        }
        // A higher reviewed version in the catalog: the installed film stays usable until it is replaced.
        if(installed != null && button == ReeViewButton.UPDATE && update != null) item(key = "update") {
            Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                PackUpdateCard(PackContent.FILM, update, busy, fraction.takeIf { phase == "download" }, failed) { startInstall() }
            }
        }
        if(model.reeViewPremium(film) && !subscribed) item(key = "premium") {
            PremiumNote(openPremium, tr("فیلم پریمیوم", "Premium film"),
                tr("این فیلم کامل پریمیومه و بخش رایگان نداره؛ برای دریافت و تماشاش اشتراک لازمه.",
                    "This film is Premium as a whole, with no free part; you need a subscription to get and watch it."))
        }
        // The film's story is learning content: Persian whatever the app language (English only fills a missing one).
        val summary = film.summaryFa.ifBlank { installed?.film?.let { learningFa(it, "summary") }.orEmpty() }.ifBlank { film.summaryEn }
        if(summary.isNotBlank()) item(key = "summary") {
            Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StoreSectionTitle(tr("داستان فیلم", "About the film"))
                PersianText(summary, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
        // Likes and comments, like a song's page; «مشاهدهٔ همه» and «نوشتن نظر» open the discussion.
        item(key = "likes") {
            if(summary.isNotBlank()) StoreSectionDivider()
            LikesAndComments(social.likes, social.comments, commentsOn && thread != null, commentsConfig, social.toggleLike,
                seeAll = seeAll, write = write, subjectFa = "این فیلم", subjectEn = "this film")
        }
        // Scene titles exist only in the pack: the list shows once the film is downloaded (§10.3).
        if(installed != null && cards.isNotEmpty()) {
            item(key = "cards-title") {
                StoreSectionDivider()
                StoreSectionTitle(tr("صحنه‌ها", "Scenes"), Modifier.padding(top = 16.dp, bottom = 10.dp))
            }
            itemsIndexed(cards, key = { _, card -> card.s("id") }) { index, card ->
                val id = card.s("id")
                val locked = index >= access.limit("reeview")
                ReeViewCardRow(index + 1, cards.size, card, installed.clips[id], id in progress.watched, id in progress.practiced, locked, progress.last == id) {
                    if(locked) openPremium() else openCard(id)
                }
            }
        }
    }
}

/** «۲۰۷ کیلوبایت» / «12.4 MB». */
private fun formatPackSize(bytes: Long, fa: Boolean): String {
    val (value, unitFa, unitEn) = if(bytes >= 1024L * 1024) Triple("%.1f".format(java.util.Locale.US, bytes / 1048576.0), "مگابایت", "MB")
        else Triple(((bytes + 1023) / 1024).toString(), "کیلوبایت", "KB")
    return if(fa) "${JalaliText.digits(value.replace('.', '٫'), true)} $unitFa" else "$value $unitEn"
}

@Composable private fun ReeViewInstallSteps(names: List<String>, current: Int) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEachIndexed { index, name ->
            val done = index < current
            val now = index == current
            Surface(Modifier.weight(1f), shape = InsetControlShape,
                color = if(now) colors.primaryContainer else colors.surfaceContainerLow,
                contentColor = if(now) colors.onPrimaryContainer else if(done) colors.onSurface else colors.onSurfaceVariant) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                    if(done) AppIcon(UiIcons.Check, null, Modifier.size(14.dp))
                    Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable private fun ReeViewFacts(film: ReeViewFilm, installed: InstalledReeView?, subscribed: Boolean, size: String? = null) {
    val accessName = if(film.premium) tr("پریمیوم", "Premium") else tr("رایگان", "Free")
    val accessSub = when { !film.premium -> tr("همهٔ صحنه‌ها", "All scenes"); subscribed -> tr("باز برای تو", "Unlocked"); else -> tr("با اشتراک", "With Premium") }
    val cards = installed?.film?.a("cards")
    val count = cards?.size ?: film.cardCount
    val duration = cards?.sumOf { it.obj("clip").n("durationMs") } ?: film.durationMs
    val words = cards?.flatMap { it.a("vocabulary") }?.map { it.s("lexemeId") }?.distinct()?.size
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically) {
        FactCell(false, tr("دسترسی", "Access"), accessSub, "$accessName، $accessSub") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if(film.premium) AppIcon(UiIcons.CrownFilled, null, Modifier.size(18.dp), PremiumGold)
                Text(accessName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = if(film.premium) PremiumGold else FreeGreen)
            }
        }
        if(film.level.isNotBlank()) FactCell(true, tr("سطح", "Level"), "CEFR", tr("سطح ${film.level}", "Level ${film.level}")) { FactValue(film.level) }
        val name = languageDisplayName(film.language)
        val emoji = targetLanguageOf(film.language)?.emoji.orEmpty()
        FactCell(true, tr("زبان", "Language"), name, name) { Text(emoji.ifBlank { film.language.uppercase() }, style = MaterialTheme.typography.titleLarge) }
        if(count > 0) {
            val scenes = reeViewNumber(count)
            FactCell(true, tr("صحنه‌ها", "Scenes"), tr("کلیپ", "clips"), tr("$scenes صحنه", "$count scenes")) { FactValue(scenes) }
        }
        if(duration > 0) {
            val minutes = reeViewNumber(((duration + 59_999) / 60_000).toInt().coerceAtLeast(1))
            FactCell(true, tr("مدت", "Length"), tr("دقیقه", "minutes"), tr("$minutes دقیقه", "$minutes minutes")) { FactValue(minutes) }
        }
        if(words != null && words > 0) {
            val value = reeViewNumber(words)
            FactCell(true, tr("لغت", "Words"), tr("واژهٔ آموزشی", "to learn"), tr("$value واژه", "$words words")) { FactValue(value) }
        }
        // The download size (it used to sit beside the Get button), before the film is downloaded.
        if(size != null) FactCell(true, tr("حجم", "Size"), size.substringAfterLast(' '), size) { FactValue(size.substringBeforeLast(' ')) }
    }
}

/**
 * One scene as a video row (§10.3, §11): its picture with the scene number and length on it, a red bar under a
 * watched one and a lock over a closed one, then the title, «صحنهٔ ۳ · ادامه از اینجا» and ★ once practised.
 */
@Composable private fun ReeViewCardRow(number: Int, total: Int, card: JsonObject, clip: java.io.File?, watched: Boolean, practiced: Boolean,
    locked: Boolean, last: Boolean, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val durationMs = card.obj("clip").n("durationMs")
    val seconds = ((durationMs + 500) / 1000).toInt()
    val title = learningFa(card, "title")
    val length = tr("${reeViewNumber(seconds)} ثانیه", "$seconds s")
    val state = listOfNotNull(if(watched) tr("دیده‌شده", "watched") else null, if(practiced) tr("تمرین‌شده", "practised") else null,
        if(locked) tr("قفل", "locked") else null).joinToString("، ")
    val description = tr("صحنهٔ ${reeViewNumber(number)} از ${reeViewNumber(total)}، $title، $length", "Scene $number of $total, $title, $length") +
        if(state.isNotBlank()) "، $state" else ""
    val frameMs = remember(card) { reeViewSceneFrameMs(card) }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).semantics(mergeDescendants = true) { contentDescription = description }
        .padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val shape = RoundedCornerShape(12.dp)
        Box(Modifier.width(136.dp).aspectRatio(16f / 9f).clip(shape)
            .then(if(last) Modifier.border(2.dp, ReeViewRed, shape) else Modifier)) {
            ReeViewSceneThumb(clip, frameMs, Modifier.matchParentSize())
            if(locked) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .5f)), contentAlignment = Alignment.Center) {
                AppIcon(UiIcons.Lock, null, Modifier.size(20.dp), Color.White)
            }
            // The scene number (top) and its length (bottom), on small dark chips like a video player's.
            Surface(Modifier.align(Alignment.TopStart).padding(6.dp), shape = RoundedCornerShape(6.dp), color = Color.Black.copy(alpha = .62f),
                contentColor = Color.White) {
                Text(reeViewNumber(number), Modifier.padding(horizontal = 6.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold)
            }
            if(durationMs > 0) Surface(Modifier.align(Alignment.BottomEnd).padding(6.dp), shape = RoundedCornerShape(6.dp),
                color = Color.Black.copy(alpha = .62f), contentColor = Color.White) {
                Text(JalaliText.digits(clock(durationMs), LocalFa.current), Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
            if(watched) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(ReeViewRed))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(listOfNotNull(tr("صحنهٔ ${reeViewNumber(number)}", "Scene $number"), if(last) tr("ادامه از اینجا", "Continue here") else null)
                    .joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = if(last) ReeViewRed else colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if(watched) AppIcon(UiIcons.CheckFilled, null, Modifier.size(16.dp), FreeGreen)
                if(practiced) AppIcon(UiIcons.Star, null, Modifier.size(16.dp), PremiumGold)
            }
        }
    }
}
