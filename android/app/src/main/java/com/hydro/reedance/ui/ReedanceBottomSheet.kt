package com.hydro.reedance.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

internal val LocalSheetDismiss = staticCompositionLocalOf<((() -> Unit) -> Unit)> { { action -> action() } }

/** The sheets' fill: near-white (#F9F9FB, or a faint wash on tinted pages) in light mode, the soft charcoal in dark mode. */
internal fun sheetContainerColor(colors: ColorScheme): Color =
    if(colors.background.luminance() < .5f) colors.surfaceContainerLow else lerp(colors.surfaceContainerLow, colors.surface, .6f)

/**
 * Shared sheet palette in light/dark mode, including buttons and radio controls.
 * [fullScreen] (the full player): the sheet always fills the whole screen edge to edge — from behind the status bar to
 * behind the navigation bar, square, with no drag handle or insets of its own — and never stops part-way into the
 * status bar. Its content draws its own background, keeps clear of the system bars and has its own handle / close.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ReedanceBottomSheet(onDismissRequest: () -> Unit, fullScreen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val motion = LocalBackgroundMotion.current
    DisposableEffect(motion) {
        motion.overlays++
        onDispose { motion.overlays-- }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    val dismiss: (() -> Unit) -> Unit = { afterHidden ->
        if(!closing) {
            closing = true
            scope.launch {
                try {
                    sheetState.hide()
                    if(!sheetState.isVisible) {
                        afterHidden()
                        latestDismiss()
                    }
                } finally { closing = false }
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val handle: (@Composable () -> Unit)? = if(fullScreen) null else {
        { BottomSheetDefaults.DragHandle(color = colors.onSurfaceVariant) }
    }
    val insets: @Composable () -> WindowInsets = if(fullScreen) {
        { WindowInsets(0, 0, 0, 0) }
    } else {
        { BottomSheetDefaults.windowInsets }
    }
    MaterialTheme(colorScheme = colors) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            // Light sheets stay near-white (#F9F9FB, or a faint wash on tinted pages); dark sheets keep the soft charcoal fill.
            containerColor = sheetContainerColor(colors),
            contentColor = colors.onSurface,
            tonalElevation = 0.dp,
            shape = if(fullScreen) RectangleShape else BottomSheetDefaults.ExpandedShape,
            dragHandle = handle,
            contentWindowInsets = insets,
            content = {
                CompositionLocalProvider(LocalSheetDismiss provides dismiss) {
                    // Notices above the sheet (NoticeBanner.kt): the sheet is its own window, so it hosts its own banner.
                    SheetNoticeHost()
                    if(fullScreen) Column(Modifier.fillMaxSize()) { content() } else content()
                }
            }
        )
    }
}
