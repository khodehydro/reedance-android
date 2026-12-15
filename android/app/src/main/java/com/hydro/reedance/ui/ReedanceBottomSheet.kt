package com.hydro.reedance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
 * Shared sheet palette in light/dark mode, including buttons and radio controls. [topColor] paints the strip with the
 * drag handle (the full player: its cover's colour runs from the very top of the sheet into its content).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ReedanceBottomSheet(onDismissRequest: () -> Unit, topColor: Color? = null, content: @Composable ColumnScope.() -> Unit) {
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
    MaterialTheme(colorScheme = colors) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            // Light sheets stay near-white (#F9F9FB, or a faint wash on tinted pages); dark sheets keep the soft charcoal fill.
            containerColor = sheetContainerColor(colors),
            contentColor = colors.onSurface,
            tonalElevation = 0.dp,
            dragHandle = {
                if(topColor == null) BottomSheetDefaults.DragHandle(color = colors.onSurfaceVariant)
                else Box(Modifier.fillMaxWidth().background(topColor), contentAlignment = Alignment.Center) {
                    BottomSheetDefaults.DragHandle(color = colors.onSurface.copy(alpha = .45f))
                }
            },
            content = {
                CompositionLocalProvider(LocalSheetDismiss provides dismiss) { content() }
            }
        )
    }
}
