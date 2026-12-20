package com.hydro.reedance.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.LessonAccess
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.isReeViewSongId
import com.hydro.reedance.domain.BidiText
import kotlinx.coroutines.CancellationException

internal fun matchesLibraryTab(row: Bookmark, type: String): Boolean = when(type) {
    // Notes (Studio 1.0.74): a song's `notes` and a ReeView scene's (REEVIEW_ANDROID_FA.md §9.3, itemType "reeview-note").
    "notes" -> row.itemType == "notes" || row.itemType == "reeview-note"
    else -> row.itemType == type
}

internal fun libraryBookmarks(rows: List<Bookmark>, type: String): List<Bookmark> =
    rows.filter { matchesLibraryTab(it, type) }.sortedByDescending { it.createdAt }

/** Resolve only visible bookmark cards from their own source package, never the currently playing song. */
@Composable internal fun LibraryBookmarkCard(model: AppModel, mark: Bookmark, catalogSong: JsonObject?, openSong: (String) -> Unit,
    preloaded: Boolean = false, preloadedContent: LibraryItemContent? = null, audioEnabled: Boolean = true) {
    val initial = remember(mark, preloaded, preloadedContent) { if(preloaded) preloadedContent else model.cachedLibraryItem(mark) }
    var loading by remember(mark, preloaded) { mutableStateOf(!preloaded && initial == null && mark.itemType != "song") }
    val data by produceState<LibraryItemContent?>(initial, mark, preloaded, preloadedContent) {
        if(preloaded) {
            value = preloadedContent
            loading = false
            return@produceState
        }
        loading = value == null && mark.itemType != "song"
        try {
            value = if(mark.itemType == "song") null else model.libraryItem(mark)
        } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { value = null } finally { loading = false }
    }
    val item = data?.item
    val reeView = isReeViewSongId(mark.songId)
    // A ReeView mark: the film title (in the app language, like the film list) and the scene it comes from (learning
    // content, so Persian), no audio button (§9.3).
    val source = if(reeView) listOfNotNull(tr(data?.title.orEmpty(), data?.titleEn ?: data?.title.orEmpty()).ifBlank { null },
        data?.detailFa.orEmpty().ifBlank { data?.detailEn.orEmpty() }.ifBlank { null }).joinToString(" · ") { BidiText.isolate(it) }.ifBlank { tr("ری‌ویو", "ReeView") }
        else catalogSong?.s("title") ?: data?.title ?: mark.songId
    val subscribed by PremiumEntitlement.active.collectAsState()
    // The box's state on a word card (a separate mark from this bookmark).
    val reviews by model.reviews.collectAsState()
    val access = LessonAccess(model.contentPremium(mark.songId, data?.lesson?.takeIf { it.s("songId") == mark.songId }), subscribed)
    var subscriptionInfo by remember(mark) { mutableStateOf(false) }
    if(subscriptionInfo) ClipSubscriptionInfo(model) { subscriptionInfo = false }
    val lesson = data?.lesson?.takeIf { it.s("songId") == mark.songId }
    var relatedWord by remember(mark, lesson) { mutableStateOf<JsonObject?>(null) }
    val unlockRelated = { relatedWord = null; subscriptionInfo = true }
    if(audioEnabled && LocalPageActive.current && lesson != null) relatedWord?.let { word ->
        SongWordLearningSheet(model, lesson, word, access, unlockRelated,
            onOpen = { relatedWord = it }, onDismiss = { relatedWord = null })
    }
    val audio: @Composable () -> Unit = {
        val lesson = data?.lesson
        if(item != null && lesson?.s("songId") == mark.songId && !reeView) {
            SongCardAudio(model, checkNotNull(lesson), item, mark.itemType, access, { subscriptionInfo = true }, audioEnabled, tonal = true)
        }
    }
    val remove: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Voice cards show the song (title and artist) in their body instead.
            if(mark.itemType != "song" && mark.itemType != "voice") Text(source, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Spacer(Modifier.weight(1f))
            // A saved word can still be chosen for the Leitner box (the two marks are separate, data/AppModel).
            if(mark.itemType == "vocabulary") LeitnerButton(reviews.any { it.songId == mark.songId && it.lexemeId == mark.itemId }) {
                model.toggleLeitner(mark.songId, mark.itemId)
            }
            ItemBookmarkButton(true) { model.removeBookmark(mark) }
        }
    }
    if(access.locked) {
        // Premium content without the subscription (PREMIUM_ACCESS_ANDROID_FA.md §9.2): only the title and a lock;
        // tapping it opens the subscription, and the mark can still be removed. Nothing of the content shows.
        Panel {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f).clickable { subscriptionInfo = true }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppIcon(UiIcons.Lock, tr("قفل", "Locked"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(source, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                ItemBookmarkButton(true) { model.removeBookmark(mark) }
            }
        }
        return
    }
    if(mark.itemType == "voice") {
        // A teacher voice box (SONG_VOICES_FA.md §6.6): title, note and song name; «گوش دادن» opens the song's voices tab
        // at this box and plays it.
        Panel {
            when {
                loading -> Surface(Modifier.fillMaxWidth().height(72.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, shape = InsetControlShape) {}
                item == null -> PersianText("برای شنیدن این ویس، بستهٔ آهنگ رو نصب کن. نشانت حفظ شده.")
                else -> {
                    PersianText(item.s("titleFa"), style = MaterialTheme.typography.titleMedium)
                    if(item.s("noteFa").isNotBlank()) PersianText(item.s("noteFa"), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // The song's own title (song language, left to right) and its artist. tr() is composable: read it here,
                    // not inside the semantics block.
                    val songLabel = tr("آهنگ: ", "Song: ") + source
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = songLabel }) {
                        AppIcon(UiIcons.Lyrics, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(1f)) {
                            Foreign(source)
                            (catalogSong?.s("artist") ?: data?.lesson?.s("artist"))?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    PressOutlinedButton({ model.voiceTarget.value = VoiceTarget(mark.songId, mark.itemId, play = true); openSong(mark.songId) },
                        shape = InsetControlShape) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppIcon(UiIcons.PlayFilled, null, Modifier.size(18.dp))
                            Text(tr("گوش دادن", "Listen"))
                        }
                    }
                }
            }
            remove()
        }
        return
    }
    if(mark.itemType == "grammar" && item != null) {
        LearningNote(item, fitTablesWhenPossible = true, audio = audio, save = remove)
    } else Panel {
        when {
            mark.itemType == "song" -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) { Foreign(source, large = true) }
                    PressOutlinedButton({ openSong(mark.songId) }, shape = InsetControlShape) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppIcon(UiIcons.PlayFilled, tr("باز کردن آهنگ", "Open song"), Modifier.size(18.dp))
                            Text(tr("باز کردن", "Open"))
                        }
                    }
                }
                catalogSong?.s("artist")?.takeIf { it.isNotBlank() }?.let { Foreign(it) }
            }
            loading -> {
                Column(Modifier.fillMaxWidth().heightIn(min = 160.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(Modifier.fillMaxWidth(.6f).height(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = DetailShape) {}
                    Surface(Modifier.fillMaxWidth().height(72.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, shape = InsetControlShape) {}
                }
            }
            item == null && reeView -> Text(tr("برای دیدن این مورد، فیلم رو دوباره دانلود کن. نشان و پیشرفتت حفظ شدن.",
                "Download the film again to see this item. Your bookmark and progress are kept."))
            item == null -> {
                Text(mark.itemId)
                PersianText("برای دیدن این مورد، بستهٔ آهنگ رو نصب کن. نشان و پیشرفتت حفظ شدن.")
            }
            mark.itemType == "reeview-note" || mark.itemType == "notes" -> LessonNoteContent(item)
            mark.itemType == "vocabulary" -> WordLearningContent(item, showTables = !access.locked,
                onRelatedWord = lesson?.let { source ->
                    { id -> openRelatedSongWord(source, id, access, unlockRelated) { relatedWord = it } }
                })
            mark.itemType == "sentences" -> PhraseLearningContent(item)
        }
        // One footer row: the round speaker (when the card has audio) and the mark/Leitner buttons side by side.
        CardFooter(audio, remove)
    }
}
