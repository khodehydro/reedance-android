package com.hydro.reedance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * A page's search, kept by the app header and read by the page (the Library today): the header shows the page name
 * with a magnifier at its end, and the field takes the header's row only while [open] — the user's request, the field
 * is never always on screen. [query] stays applied to the list while the keyboard is away, so scrolling the results
 * does not wipe them; closing drops it.
 */
@Stable internal class HeaderSearchState {
    var open by mutableStateOf(false)
        private set
    var query by mutableStateOf("")

    fun show() { open = true }
    /** Closes the field and drops the query: the page returns to everything it holds. */
    fun close() { open = false; query = "" }
}

/**
 * The search field that lives in the app header (App.kt, inside the plain header row): a pill in the header's own
 * height, the magnifier before it, and a clear button once something is typed. It takes focus as it appears, and
 * reports to [LocalSearchFocus] so a tap outside or the system back only hides the keyboard (SearchDismiss.kt).
 */
@Composable internal fun HeaderSearchField(query: String, onQuery: (String) -> Unit, placeholder: String,
    modifier: Modifier = Modifier) {
    val session = LocalSearchFocus.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val colors = MaterialTheme.colorScheme
    // After the header has swapped to the field (its fade-in): the same pattern the app's other fields use.
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { focus.requestFocus() }
        keyboard?.show()
    }
    DisposableEffect(session) {
        onDispose {
            if(session != null) session.focused = false
            keyboard?.hide()
        }
    }
    Row(modifier.heightIn(min = 40.dp).clip(InsetControlShape).background(colors.surfaceContainerHigh)
        .padding(start = 12.dp, end = 4.dp).semantics { contentDescription = placeholder },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppIcon(UiIcons.Search, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
        Box(Modifier.weight(1f)) {
            if(query.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(query, onQuery, Modifier.fillMaxWidth().focusRequester(focus)
                .onFocusChanged {
                    if(session != null) {
                        session.focused = it.isFocused
                        if(it.isFocused) session.bounds = bounds
                    }
                }
                .onGloballyPositioned {
                    bounds = it.boundsInRoot()
                    if(session?.focused == true) session.bounds = bounds
                },
                singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }))
        }
        if(query.isNotEmpty()) PressIconButton({ onQuery("") }, Modifier.size(36.dp)) {
            AppIcon(UiIcons.Cross, tr("پاک کردن", "Clear"), Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        } else Box(Modifier.size(8.dp))
    }
}
