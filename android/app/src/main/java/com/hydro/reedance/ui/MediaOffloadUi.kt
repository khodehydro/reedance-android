package com.hydro.reedance.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.s
import com.hydro.reedance.domain.MediaGroup
import com.hydro.reedance.domain.OfflineFeatures
import com.hydro.reedance.domain.PackStorage
import com.hydro.reedance.domain.formatBytes
import com.hydro.reedance.domain.isEssentialSongId
import kotlinx.coroutines.CancellationException

/*
 * Media offload on screen (MEDIA_OFFLOAD_ANDROID_FA.md §8): the learner frees space by removing a song's audio (or a
 * film's videos) and gets exactly the same files back later. Nothing is ever removed automatically, an essential song
 * offers no removal, and a feature without its audio is hidden rather than shown disabled.
 */

/** What still works for this installed song, recomposed whenever a removal or a restore changes the record. */
@Composable internal fun rememberSongFeatures(model: AppModel, lesson: JsonObject?): OfflineFeatures {
    val records by model.mediaOffload.changes.collectAsStateWithLifecycle()
    return remember(records, lesson) { lesson?.let(model::songFeatures) ?: OfflineFeatures.ALL }
}

@Composable private fun groupName(group: MediaGroup) = tr(group.fa, group.en)
@Composable private fun bytesText(bytes: Long) = formatBytes(bytes, LocalFa.current)

/**
 * The song page's ⋮: «حذف صوت (⟨حجم⟩)» while some audio is on the phone, «دانلود صوت» once some was removed. The
 * removal sheet lists only the groups this pack has, each with its size.
 */
@Composable internal fun SongMediaMenu(model: AppModel, songId: String, lesson: JsonObject?) {
    if(lesson == null || isEssentialSongId(songId)) return
    val records by model.mediaOffload.changes.collectAsStateWithLifecycle()
    val removed = records.items[songId]?.removed.orEmpty()
    val storage by produceState<PackStorage?>(null, songId, lesson, records) {
        value = try { model.songStorage(songId) } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
    }
    val present = storage?.groups.orEmpty().filter { it.first !in removed && it.second > 0 }
    if(present.isEmpty() && removed.isEmpty()) return
    var menu by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    Box {
        PressIconButton({ menu = true }) { AppIcon(UiIcons.MoreDots, tr("گزینه‌های بیشتر", "More options")) }
        DropdownMenu(menu, { menu = false }) {
            if(present.isNotEmpty()) DropdownMenuItem({ Text(tr("حذف صوت", "Remove audio") + " (${bytesText(present.sumOf { it.second })})") },
                { menu = false; sheet = true }, leadingIcon = { AppIcon(UiIcons.Trash, null, Modifier.size(18.dp)) })
            if(removed.isNotEmpty()) DropdownMenuItem({ Text(tr("دانلود صوت", "Download audio")) },
                { menu = false; model.restoreSongMedia(songId) }, leadingIcon = { AppIcon(UiIcons.CloudDownload, null, Modifier.size(18.dp)) })
        }
    }
    if(sheet) RemoveMediaSheet(present, { sheet = false }) { groups -> sheet = false; model.removeSongMedia(songId, groups) }
}

/** One checkbox per group (all ticked at first), the total, and «حذف». */
@Composable internal fun RemoveMediaSheet(groups: List<Pair<MediaGroup, Long>>, dismiss: () -> Unit, remove: (Set<MediaGroup>) -> Unit) {
    var chosen by remember(groups) { mutableStateOf(groups.map { it.first }.toSet()) }
    ReedanceBottomSheet(dismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("حذف صوت برای آزاد کردن فضا", "Remove audio to free space"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(tr("متن، واژه‌ها، لایتنر، نشان‌ها و پیشرفتت می‌مونن. هر وقت خواستی همین صوت رو دوباره دانلود می‌کنی.",
                "The text, words, Leitner cards, bookmarks and your progress stay. Download the same audio again any time."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            groups.forEach { (group, bytes) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { chosen = if(group in chosen) chosen - group else chosen + group },
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(group in chosen, { chosen = if(it) chosen + group else chosen - group })
                    Text(groupName(group), Modifier.weight(1f))
                    Text(bytesText(bytes), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val total = groups.filter { it.first in chosen }.sumOf { it.second }
            Action(tr("حذف", "Remove") + if(chosen.isEmpty()) "" else " (${bytesText(total)})", Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty(),
                icon = UiIcons.Trash) { remove(chosen) }
        }
    }
}

/** In place of the player when the song's audio was removed: the lyrics, words and quiz stay. */
/**
 * The audio of an installed song was removed. «دانلود صوت» downloads the installed version again; when the catalog
 * already has a higher one ([updateAvailable]) an update is offered instead (it brings the audio back too).
 */
@Composable internal fun SongAudioRemovedBar(model: AppModel, songId: String, updateAvailable: Boolean = false) {
    val busy by model.busy.collectAsStateWithLifecycle()
    val transfer by model.installTransfer.collectAsStateWithLifecycle()
    Panel {
        Text(tr("صوت این آهنگ حذف شده.", "This song's audio was removed."), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(tr("متن، واژه‌ها و تمرین‌های بدون صوت سر جاشونه.", "The lyrics, words and the practice without audio are still here."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if(busy) {
            val fraction = transfer?.fraction?.takeIf { transfer?.phase == "download" }
            if(fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape))
            else LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape))
        } else if(updateAvailable) Action(tr("به‌روزرسانی", "Update"), Modifier.fillMaxWidth(), icon = UiIcons.CloudDownloadFilled) { model.installPackage(songId) }
        else Action(tr("دانلود صوت", "Download audio"), Modifier.fillMaxWidth(), icon = UiIcons.CloudDownloadFilled) { model.restoreSongMedia(songId) }
    }
}

/** «بدون صوت» on a song tile whose audio was removed. */
@Composable internal fun NoAudioBadge(modifier: Modifier = Modifier) {
    Surface(modifier, shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
        Text(tr("بدون صوت", "No audio"), Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/** Every downloaded song with what it keeps and what can go, biggest first. */
internal const val StorageRoute = "storage"

/** Settings → «حافظه و دانلودها» (§8.3); the app header above it carries the title and the back button. */
@Composable internal fun StorageScreen(model: AppModel) {
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val records by model.mediaOffload.changes.collectAsStateWithLifecycle()
    val installed = remember(catalog) { catalog.filter { it.has("installedVersion") && !isEssentialSongId(it.s("id")) } }
    val rows by produceState<List<Pair<JsonObject, PackStorage>>?>(null, installed, records) {
        value = installed.mapNotNull { song ->
            try { model.songStorage(song.s("id"))?.let { song to it } } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
        }.sortedByDescending { it.second.keptBytes + it.second.removableBytes }
    }
    var removing by remember { mutableStateOf<Pair<String, List<Pair<MediaGroup, Long>>>?>(null) }
    Column(Modifier.fillMaxSize()) {
        val list = rows
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(tr("هنوز آهنگی دانلود نکردی.", "You haven't downloaded any songs yet."), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item(key = "total") {
                    val used = list.sumOf { it.second.keptBytes + it.second.removableBytes }
                    val freed = records.items.values.sumOf { it.freedBytes }
                    Text(tr("آهنگ‌ها: ${bytesText(used)}", "Songs: ${bytesText(used)}") +
                        if(freed > 0) " · " + tr("${bytesText(freed)} آزاد شده", "${bytesText(freed)} freed") else "",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(list, key = { it.first.s("id") }) { (song, storage) ->
                    val id = song.s("id")
                    val removed = records.items[id]?.removed.orEmpty()
                    val present = storage.groups.filter { it.first !in removed && it.second > 0 }
                    Panel {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(song.s("title"), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                                Text(song.s("artist"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if(MediaGroup.SONG in removed) NoAudioBadge()
                        }
                        Text(tr("روی گوشی: ${bytesText(storage.keptBytes + present.sumOf { it.second })}", "On this phone: ${bytesText(storage.keptBytes + present.sumOf { it.second })}"),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if(present.isNotEmpty()) Action(tr("حذف صوت", "Remove audio") + " (${bytesText(present.sumOf { it.second })})", Modifier.weight(1f),
                                icon = UiIcons.Trash) { removing = id to present }
                            if(removed.isNotEmpty()) Action(tr("دانلود صوت", "Download audio"), Modifier.weight(1f), icon = UiIcons.CloudDownload) { model.restoreSongMedia(id) }
                        }
                    }
                }
            }
        }
    }
    removing?.let { (id, groups) -> RemoveMediaSheet(groups, { removing = null }) { chosen -> removing = null; model.removeSongMedia(id, chosen) } }
}
