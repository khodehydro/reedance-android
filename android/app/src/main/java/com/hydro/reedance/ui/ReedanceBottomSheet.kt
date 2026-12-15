package com.hydro.reedance.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

internal val LocalSheetDismiss = staticCompositionLocalOf<((() -> Unit) -> Unit)> { { action -> action() } }

/** Shared sheet palette in light/dark mode, including buttons and radio controls. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ReedanceBottomSheet(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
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
            containerColor = if(colors.background.luminance() < .5f) colors.surfaceContainerLow
                else lerp(colors.surfaceContainerLow, colors.surface, .6f),
            contentColor = colors.onSurface,
            tonalElevation = 0.dp,
            dragHandle = { BottomSheetDefaults.DragHandle(color = colors.onSurfaceVariant) },
            content = {
                CompositionLocalProvider(LocalSheetDismiss provides dismiss) { content() }
            }
        )
    }
}
