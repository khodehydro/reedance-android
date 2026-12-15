package com.hydro.reedance.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The tips the user closed: once closed with ×, a tip never shows again (kept across launches). */
internal class TipPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("dismissed_tips", Context.MODE_PRIVATE)
    fun dismissed(key: String) = prefs.getBoolean(key, false)
    fun dismiss(key: String) { prefs.edit().putBoolean(key, true).apply() }
}

/** One key per tip. */
internal object TipKeys {
    /** The song page's lyrics: what tapping a word, the card, play, the turtle, … does. */
    const val SongLyrics = "song_lyrics_help"
    /** The same help on a ReeView card's lines. */
    const val ReeViewLines = "reeview_lines_help"
}

@Stable internal class TipState(private val prefs: TipPrefs, private val key: String) {
    var shown by mutableStateOf(!prefs.dismissed(key))
        private set
    fun close() { shown = false; prefs.dismiss(key) }
}

@Composable internal fun rememberTip(key: String): TipState {
    val context = LocalContext.current
    return remember(context, key) { TipState(TipPrefs(context), key) }
}

private val TipShape = RoundedCornerShape(18.dp)

/**
 * A tip in an orange box: a bulb and «راهنما» on top, the text under it and a × that closes it for good
 * ([TipState.close]). Stateless: the caller decides whether it is shown (a lazy list drops its item, so no gap stays).
 */
@Composable internal fun TipBox(text: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val orange = UiTint.Orange
    Column(modifier.fillMaxWidth().clip(TipShape).background(orange.copy(alpha = if(dark) .16f else .09f))
        .border(1.dp, orange.copy(alpha = if(dark) .36f else .26f), TipShape)
        .padding(start = 14.dp, end = 4.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppIcon(UiIcons.Bulb, null, Modifier.size(16.dp), tint = orange)
            Text(tr("راهنما", "Tip"), Modifier.weight(1f), color = orange, fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelLarge)
            PressIconButton(onClose, Modifier.size(40.dp)) {
                AppIcon(UiIcons.Cross, tr("بستن راهنما", "Close tip"), Modifier.size(12.dp), tint = orange)
            }
        }
        Text(text, Modifier.padding(end = 10.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
    }
}
