package com.hydro.reedance.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Test only (the user's request): the main screen's header as a floating card like the bottom bar. Set to false to
 * bring back the flat full-width header; nothing else depends on it.
 */
internal const val FloatingHeaderTest = true

/**
 * The header's height over the page, for pages that let their content run behind the floating header: they start
 * their scroll content this far down (so nothing begins hidden under it) and then scroll on behind it, as they do
 * behind the bottom bar with [LocalOverlayBottomInset]. Zero on pages that sit below the header.
 */
val LocalOverlayTopInset = staticCompositionLocalOf { 0.dp }

/** Pages whose scroll content runs behind the floating header (their containers add [LocalOverlayTopInset]). */
internal val behindHeaderRoutes = setOf("home", PlayerRoute, StudyHubRoute, AccountRoute, "profile", EqualizerRoute, FloatingLyricsRoute, StorageRoute)

private val FloatingHeaderShape = RoundedCornerShape(28.dp)
internal val FloatingHeaderHeight: Dp = 56.dp

/** The floating header's card: the app blue (#0090FF) in both themes, with white content ([FloatingHeaderContent]). */
internal val FloatingHeaderBlue = UiTint.Blue

/**
 * The floating header: detached from the screen edges like [FloatingNavigation] — the same width (centred, clamped to
 * the screen), large rounded corners, on a soft shadow — but filled with the app blue. Over ReeView it turns dark
 * with the bar, following the swipe ([night], 0…1). A soft wash of the page colour under the
 * status bar keeps the clock readable while content scrolls behind; it fades out over ReeView's film backdrop.
 */
@Composable internal fun FloatingHeaderBar(night: () -> Float, content: @Composable RowScope.() -> Unit) {
    val theme = MaterialTheme.colorScheme
    val wash = theme.background
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxWidth().drawBehind {
            // Only under the status bar (and a little below), so the page stays visible beside and behind the card.
            val fade = 1f - night()
            val height = (statusBar + 10.dp).toPx()
            if(fade > 0f) drawRect(Brush.verticalGradient(0f to wash.copy(alpha = .92f * fade), .6f to wash.copy(alpha = .75f * fade),
                1f to Color.Transparent, startY = 0f, endY = height), Offset.Zero, Size(size.width, height))
        }
        .statusBarsPadding().padding(horizontal = navigationMenuHorizontalInset).padding(top = 6.dp, bottom = 8.dp),
        contentAlignment = Alignment.TopCenter) {
        Row(Modifier.navigationBarWidth { navigationMenuWidth(false) }.height(FloatingHeaderHeight)
            .shadow(8.dp, FloatingHeaderShape, clip = false)
            .drawBehind {
                val color = lerp(FloatingHeaderBlue, CharcoalDarkColors.surface, night())
                drawOutline(FloatingHeaderShape.createOutline(size, layoutDirection, this), color)
            }
            .padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/**
 * White content on the blue card: the flag, the brand logos (tinted with the content colour), tab names, back and the
 * gear (its round chip a see-through white). Over ReeView ([dark]) the dark scheme's light content is used as before.
 */
@Composable internal fun FloatingHeaderContent(dark: Boolean, content: @Composable () -> Unit) {
    ReeViewDarkThemeIf(dark) {
        val scheme = MaterialTheme.colorScheme
        val colors = if(dark) scheme else scheme.copy(onSurface = Color.White, onBackground = Color.White,
            onSurfaceVariant = Color.White.copy(alpha = .82f), primary = Color.White,
            surfaceContainerHigh = Color.White.copy(alpha = .2f))
        MaterialTheme(colorScheme = colors, shapes = MaterialTheme.shapes, typography = MaterialTheme.typography) {
            CompositionLocalProvider(LocalContentColor provides colors.onSurface, LocalHeaderSheetScheme provides scheme, content = content)
        }
    }
}

/** The page's own colours, for sheets opened from the header (the language list): not the card's white-on-blue. */
internal val LocalHeaderSheetScheme = staticCompositionLocalOf<ColorScheme?> { null }

/** Restores the page's colours for a sheet opened from inside the floating header. */
@Composable internal fun HeaderSheetTheme(content: @Composable () -> Unit) {
    val scheme = LocalHeaderSheetScheme.current
    if(scheme == null) content()
    else MaterialTheme(colorScheme = scheme, shapes = MaterialTheme.shapes, typography = MaterialTheme.typography) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface, LocalHeaderSheetScheme provides null, content = content)
    }
}
