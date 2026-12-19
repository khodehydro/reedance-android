package com.hydro.reedance.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * A sub-page's header height over the page, for the pages that let their content run behind it (the flat header of
 * App.kt is opaque, so they start their scroll content this far down and nothing begins hidden under it, as they do
 * behind the bottom bar with [LocalOverlayBottomInset]). Zero on pages that sit below the header.
 */
val LocalOverlayTopInset = staticCompositionLocalOf { 0.dp }

/**
 * Pages whose scroll content runs behind the plain header (their containers add [LocalOverlayTopInset]). Only
 * sub-pages: the main tabs have no header at all.
 */
internal val behindHeaderRoutes = setOf(EqualizerRoute, FloatingLyricsRoute, StorageRoute)

/**
 * The main tabs have no header and run edge to edge under the status bar: this soft wash of the page colour (strong at
 * the top, gone a little below the status bar) keeps the clock readable over content scrolled behind it. [night]
 * (0…1, read while drawing) fades it out over ReeView's dark film backdrop.
 */
@Composable internal fun StatusBarWash(night: () -> Float) {
    val wash = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).drawBehind {
        val fade = 1f - night()
        if(fade > 0f) {
            val height = size.height + 12.dp.toPx()
            drawRect(Brush.verticalGradient(0f to wash.copy(alpha = .85f * fade), .65f to wash.copy(alpha = .55f * fade),
                1f to Color.Transparent, startY = 0f, endY = height), Offset.Zero, Size(size.width, height))
        }
    })
}
