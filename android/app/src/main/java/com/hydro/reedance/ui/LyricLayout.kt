package com.hydro.reedance.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import com.google.gson.JsonObject
import com.hydro.reedance.data.*

/** Follow the media clock, not an independent timer; hold the last line through musical gaps. */
internal fun timedLyricLine(lines: List<JsonObject>, positionMs: Long): JsonObject? =
    lines.lastOrNull { it.n("startMs") <= positionMs } ?: lines.firstOrNull()

/**
 * Clock observations are confined to this one lazy item, never the whole song screen. It follows
 * the model's boundary-timed active line (not the twice-a-second progress sample), so the single
 * line view switches together with the list highlight. A locked active line holds the last visible one.
 */
@Composable internal fun TimedLyricBox(model: AppModel, songId: String, lines: List<JsonObject>, visibleLines: List<JsonObject>,
    renderLine: @Composable (JsonObject) -> Unit) {
    val activeLineId by model.activeLineId.collectAsStateWithLifecycle()
    val activePlayback by model.activePlayback.collectAsStateWithLifecycle()
    val activeStart = if(activePlayback?.songId == songId) lines.firstOrNull { it.s("id") == activeLineId }?.n("startMs") ?: 0L else 0L
    val line = timedLyricLine(visibleLines, activeStart)
    Box(Modifier.fillMaxWidth().heightIn(min = 148.dp)) {
        if(line != null) renderLine(line)
        else Panel { Text(tr("متن لیریک در دسترس نیست.", "No lyrics available.")) }
    }
}
