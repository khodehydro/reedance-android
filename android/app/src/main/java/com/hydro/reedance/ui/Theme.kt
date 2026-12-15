package com.hydro.reedance.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.*
import com.hydro.reedance.R
import com.hydro.reedance.data.Settings
import com.hydro.reedance.domain.usesCyrillic
import androidx.compose.ui.text.TextStyle
val Blue = Color(0xFF0090FF)
val BrandFont = FontFamily(Font(R.font.estedad_black, FontWeight.Black))
/** The website's font (Estedad, OFL) for Persian and English text, in the landing page's weights 400/700/900. */
internal val EstedadFamily = FontFamily(Font(R.font.estedad, FontWeight.Normal), Font(R.font.estedad_bold, FontWeight.Bold),
    Font(R.font.estedad_black, FontWeight.Black))
val Deep = Color(0xFF102D5C)
/** Light mode's page background: a neutral grey very close to white (#F7F7FA); the white cards still stand out on it. */
val Paper = Color(0xFFF7F7FA)
// Keep nested elements visibly tighter than the surfaces that contain them.
internal val DetailShape = RoundedCornerShape(8.dp)
internal val NestedTileShape = RoundedCornerShape(12.dp)
internal val InsetControlShape = RoundedCornerShape(14.dp)
internal val GroupedCardRadius = 20.dp
internal val GroupedCardShape = RoundedCornerShape(GroupedCardRadius)
internal val LargePanelShape = RoundedCornerShape(24.dp)
internal val HeroShape = RoundedCornerShape(28.dp)
val LocalOverlayBottomInset = staticCompositionLocalOf { 0.dp }
val LocalFa = staticCompositionLocalOf { true }
/** Font for song-language text when the app font cannot draw it ([targetFontFor]); null = theme font. */
internal val LocalTargetFont = staticCompositionLocalOf<FontFamily?> { null }
internal val ManropeFamily = FontFamily(Font(R.font.manrope, FontWeight.Normal), Font(R.font.manrope_bold, FontWeight.Bold))
/**
 * Each song language gets one font that has all of its letters, so no word mixes two fonts:
 * Estedad covers English, Spanish, Turkish, German and French; Russian uses Manrope (Google Fonts, Cyrillic)
 * and Korean the system Korean font (Noto Sans CJK). null = the theme font (Estedad).
 */
internal fun targetFontFor(code: String): FontFamily? = when {
    usesCyrillic(code) -> ManropeFamily
    code == "ko" -> FontFamily.Default
    else -> null
}
/** IPA symbols Estedad lacks (ʊ ɑ θ ˈ ˌ ː ɜ ɒ): a transcription that uses IPA letters is drawn entirely in the system font. */
internal fun hasIpaSymbols(text: String): Boolean = text.any { it in '\u0250'..'\u02FF' || it in '\u1D00'..'\u1DBF' || it == 'θ' }
internal fun TextStyle.forIpa(text: String): TextStyle = if(hasIpaSymbols(text)) copy(fontFamily = FontFamily.Default) else this
/** Song-language text style: the song language's own font when Estedad cannot draw it, otherwise unchanged. */
@Composable internal fun TextStyle.target(): TextStyle = LocalTargetFont.current?.let { copy(fontFamily = it) } ?: this
val LocalReducedMotion = staticCompositionLocalOf { false }
@Stable internal class BackgroundMotion {
    var overlays by mutableIntStateOf(0)
    val paused: Boolean get() = overlays > 0
}
internal val LocalBackgroundMotion = staticCompositionLocalOf { BackgroundMotion() }
/** Neutral charcoal surfaces, independent of the deliberately blue brand accents. */
internal val CharcoalDarkColors = darkColorScheme(
    primary = Color(0xFF9BC4FF), onPrimary = Color(0xFF121212),
    primaryContainer = Color(0xFF303030), onPrimaryContainer = Color(0xFFF5F5F5),
    secondary = Color(0xFFCBCBCB), onSecondary = Color(0xFF121212),
    secondaryContainer = Color(0xFF2A2A2A), onSecondaryContainer = Color(0xFFF5F5F5),
    tertiary = Color(0xFFD6D6D6), onTertiary = Color(0xFF121212),
    tertiaryContainer = Color(0xFF303030), onTertiaryContainer = Color(0xFFF5F5F5),
    background = Color(0xFF0B0B0B), onBackground = Color(0xFFF5F5F5),
    surface = Color(0xFF1C1C1C), onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF282828), onSurfaceVariant = Color(0xFFB3B3B3),
    surfaceDim = Color(0xFF101010), surfaceBright = Color(0xFF363636),
    surfaceContainerLowest = Color(0xFF0B0B0B), surfaceContainerLow = Color(0xFF181818),
    surfaceContainer = Color(0xFF1E1E1E), surfaceContainerHigh = Color(0xFF282828),
    surfaceContainerHighest = Color(0xFF333333),
    // Tonal elevation must not reintroduce a blue/purple wash on neutral cards/dialogs.
    surfaceTint = Color.Transparent,
    outline = Color(0xFF737373), outlineVariant = Color(0xFF393939),
    inverseSurface = Color(0xFFE6E6E6), inverseOnSurface = Color(0xFF1C1C1C),
    inversePrimary = Color(0xFF0090FF), scrim = Color.Black,
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6)
)

internal val GroupedLightColors = lightColorScheme(
    primary = Color(0xFF0090FF), onPrimary = Color.White,
    background = Paper, onBackground = Color(0xFF171719),
    surface = Color.White, onSurface = Color(0xFF171719),
    surfaceVariant = Color(0xFFE7E7ED), onSurfaceVariant = Color(0xFF55555F),
    // The softest fill sits just below the page tone so inset panels stay visible on the page and on white cards.
    surfaceContainerLow = Color(0xFFF0F0F4), surfaceContainer = Color(0xFFEDEDF2),
    surfaceContainerHigh = Color(0xFFE4E4EA), surfaceBright = Color.White, surfaceTint = Color.Transparent,
    secondaryContainer = Color(0xFFEDF4FF), outlineVariant = Color(0xFFCDCDD4)
)

@Composable fun tr(fa: String, en: String) = if(LocalFa.current) fa else en
/**
 * ReeView is always dark, whatever the app theme (a cinema): its tab, the full film list, a film's page, a scene, the
 * film's discussion and every sheet or dialog opened from them. Shapes, type and the rest of the locals stay the app's.
 */
@Composable internal fun ReeViewDarkTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = CharcoalDarkColors, shapes = MaterialTheme.shapes, typography = MaterialTheme.typography) {
        CompositionLocalProvider(LocalContentColor provides CharcoalDarkColors.onBackground, content = content)
    }
}
/** [ReeViewDarkTheme] only while [dark] (the app header over the ReeView tab); one structure, so nothing restarts on a switch. */
@Composable internal fun ReeViewDarkThemeIf(dark: Boolean, content: @Composable () -> Unit) {
    val contentColor = if(dark) CharcoalDarkColors.onBackground else LocalContentColor.current
    MaterialTheme(colorScheme = if(dark) CharcoalDarkColors else MaterialTheme.colorScheme, shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography) {
        CompositionLocalProvider(LocalContentColor provides contentColor, content = content)
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ReedanceTheme(settings: Settings, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val dark = settings.theme == "dark" || (settings.theme == "system" && systemDark)
    val colors = if(dark) CharcoalDarkColors
        else GroupedLightColors
    val backgroundMotion = remember { BackgroundMotion() }
    // Built once: a fresh Typography/Shapes on every theme recomposition would make every Text re-read them.
    val typography = remember { appTypography(EstedadFamily) }
    MaterialTheme(colorScheme = colors, shapes = AppShapes, typography = typography) {
        CompositionLocalProvider(LocalIndication provides rememberPressFeedback(), LocalRippleConfiguration provides null, LocalBackgroundMotion provides backgroundMotion,
            LocalTargetFont provides targetFontFor(settings.targetLanguage), content = content)
    }
}

// Opaque and elevation-independent: headers never reveal scrolling content or
// acquire a Material tonal overlay when the song header collapses.
@Composable internal fun HeaderSurface(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        content = content
    )
}

private val AppShapes = Shapes(extraSmall = DetailShape, small = InsetControlShape, medium = GroupedCardShape,
    large = LargePanelShape, extraLarge = HeroShape)

private fun appTypography(font: FontFamily): Typography {
    val base = Typography()
    return Typography(
        displayLarge = base.displayLarge.copy(fontFamily = font), displayMedium = base.displayMedium.copy(fontFamily = font), displaySmall = base.displaySmall.copy(fontFamily = font),
        headlineSmall = base.headlineSmall.copy(fontFamily = font, fontWeight = FontWeight.Bold),
        bodyLarge = base.bodyLarge.copy(fontFamily = font), bodyMedium = base.bodyMedium.copy(fontFamily = font), bodySmall = base.bodySmall.copy(fontFamily = font),
        titleLarge = base.titleLarge.copy(fontFamily = font, fontWeight = FontWeight.Bold), titleMedium = base.titleMedium.copy(fontFamily = font, fontWeight = FontWeight.Bold), titleSmall = base.titleSmall.copy(fontFamily = font),
        headlineLarge = base.headlineLarge.copy(fontFamily = font, fontWeight = FontWeight.Bold), headlineMedium = base.headlineMedium.copy(fontFamily = font, fontWeight = FontWeight.Bold),
        labelLarge = base.labelLarge.copy(fontFamily = font), labelMedium = base.labelMedium.copy(fontFamily = font), labelSmall = base.labelSmall.copy(fontFamily = font)
    )
}
