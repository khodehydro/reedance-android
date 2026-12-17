package com.hydro.reedance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.hydro.reedance.install.PackVersions
import com.hydro.reedance.install.Update
import kotlin.math.roundToInt

/**
 * The button state of a catalog song (desktop `decideUpdate`): the catalog `packageVersion` against `installedVersion`.
 * The version alone identifies a pack (Studio 1.0.72), so nothing else is compared.
 */
internal fun songUpdate(song: JsonObject): Update =
    PackVersions.state(PackVersions.version(song), PackVersions.version(song, "installedVersion"), mediaRemoved = song.has("mediaRemoved"))

/** Whether [failure] (an installer error) is the host still serving the previous pack (the installed one stays). */
internal fun isStaleHost(failure: String?): Boolean = failure?.startsWith(PackVersions.STALE_HOST_FA) == true

/** What a [PackUpdateCard] updates: its title names a song or a ReeView film. */
internal enum class PackContent { SONG, FILM }

/**
 * Shown on an installed song or film only when the trusted catalog announces a higher version ([Update.AVAILABLE]),
 * with the «نسخهٔ تازه» badge. The installed content stays usable (also offline) until the new pack is fully verified
 * and activated; [content]: a song or a film (the title names it); [staleHost]: the last try found the host still
 * serving the previous pack.
 */
@Composable internal fun PackUpdateCard(content: PackContent, state: Update, version: Int?, busy: Boolean, fraction: Float?, failed: Boolean,
    staleHost: Boolean = false, onUpdate: () -> Unit) {
    if(state != Update.AVAILABLE) return
    val colors = MaterialTheme.colorScheme
    val title = when(content) {
        PackContent.SONG -> tr("نسخهٔ تازهٔ این آهنگ آماده‌ست", "A new version of this song is ready")
        PackContent.FILM -> tr("نسخهٔ تازهٔ این فیلم آماده‌ست", "A new version of this film is ready")
    }
    val body = when {
        busy -> fraction?.let { "${(it * 100f).roundToInt()}% · " + tr("در حال به‌روزرسانی", "Updating") } ?: tr("در حال به‌روزرسانی", "Updating")
        failed && staleHost -> tr("${PackVersions.STALE_HOST_FA}؛ نسخهٔ فعلی سالم و در دسترسه.",
            "The new version isn’t on the server yet; your current version is safe.")
        failed -> tr("به‌روزرسانی انجام نشد؛ نسخهٔ فعلی سالم و در دسترسه.", "The update didn’t finish; your current version is safe.")
        else -> (version?.let { tr("نسخهٔ $it", "Version $it") + " · " } ?: "") +
            tr("پیشرفت و نشانک‌ها حفظ می‌شن.", "Progress and bookmarks are kept.")
    }
    Surface(Modifier.fillMaxWidth(), shape = InsetControlShape, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(colors.primary), contentAlignment = Alignment.Center) {
                    Text("↑", color = colors.onPrimary, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        NewVersionBadge()
                    }
                    Text(body, style = MaterialTheme.typography.labelMedium)
                }
            }
            if(busy) {
                if(fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape))
                else LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape))
            } else {
                Action(if(failed) tr("تلاش دوباره", "Try again") else tr("به‌روزرسانی", "Update"), Modifier.fillMaxWidth(), onClick = onUpdate)
            }
        }
    }
}

/** The «نسخهٔ تازه» pill beside an update (the catalog has a higher version than installed). */
@Composable internal fun NewVersionBadge() {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.clip(CircleShape).background(colors.primary).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(tr("نسخهٔ تازه", "New version"), color = colors.onPrimary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
    }
}

/** The quiet line of an installed song or film whose catalog version equals the installed one (desktop `up-to-date`). */
@Composable internal fun UpToDateNote(modifier: Modifier = Modifier) {
    Text(tr("به‌روزه", "Up to date"), modifier, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
