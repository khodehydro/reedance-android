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
import androidx.compose.material3.Text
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

/** Update state of a catalog song: catalog `packageVersion`/`packageSha256` against `installedVersion`/`installedSha256`. */
internal fun songUpdate(song: JsonObject): Update {
    val installed = PackVersions.announced(song, "installedVersion", "installedSha256")
    return PackVersions.state(PackVersions.announced(song), PackVersions.Installed(installed.version, installed.sha256))
}

/**
 * Shown on an installed song / dialogue only when the trusted catalog announces a higher reviewed version
 * ([Update.AVAILABLE]) or the same version with different bytes ([Update.CONFLICT]). The installed content
 * stays usable (also offline) until the new pack is fully verified and activated.
 */
@Composable internal fun PackUpdateCard(state: Update, version: Int?, busy: Boolean, fraction: Float?, failed: Boolean,
    reetalk: Boolean = false, onUpdate: () -> Unit) {
    if(state != Update.AVAILABLE && state != Update.CONFLICT) return
    val colors = MaterialTheme.colorScheme
    val conflict = state == Update.CONFLICT
    val title = when {
        conflict -> tr("ناسازگاری نسخه", "Version mismatch")
        reetalk -> tr("نسخهٔ تازهٔ این گفت‌وگو آماده است", "A new version of this dialogue is ready")
        else -> tr("نسخهٔ تازهٔ این آهنگ آماده است", "A new version of this song is ready")
    }
    val body = when {
        conflict -> tr("فایل منتشرشده با نسخهٔ نصب‌شده هم‌شماره است اما محتوایش فرق دارد؛ نسخهٔ فعلی حفظ می‌شود.",
            "The published file has the installed version number but different content; your current version is kept.")
        busy -> fraction?.let { "${(it * 100f).roundToInt()}% · " + tr("در حال به‌روزرسانی", "Updating") } ?: tr("در حال به‌روزرسانی", "Updating")
        failed -> tr("به‌روزرسانی انجام نشد؛ نسخهٔ فعلی سالم و در دسترس است.", "The update didn’t finish; your current version is safe.")
        else -> (version?.let { tr("نسخهٔ $it", "Version $it") + " · " } ?: "") +
            tr("پیشرفت و نشانک‌ها حفظ می‌شوند.", "Progress and bookmarks are kept.")
    }
    Surface(Modifier.fillMaxWidth(), shape = InsetControlShape,
        color = if(conflict) colors.errorContainer else colors.primaryContainer,
        contentColor = if(conflict) colors.onErrorContainer else colors.onPrimaryContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(if(conflict) colors.error else colors.primary), contentAlignment = Alignment.Center) {
                    Text(if(conflict) "!" else "↑", color = if(conflict) colors.onError else colors.onPrimary, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(body, style = MaterialTheme.typography.labelMedium)
                }
            }
            if(busy) {
                if(fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape))
                else LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape))
            } else if(!conflict) {
                Action(if(failed) tr("تلاش دوباره", "Try again") else tr("به‌روزرسانی", "Update"), Modifier.fillMaxWidth(), onClick = onUpdate)
            }
        }
    }
}
