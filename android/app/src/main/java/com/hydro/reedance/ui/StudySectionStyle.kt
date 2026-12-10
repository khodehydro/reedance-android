package com.hydro.reedance.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp

/** The Gym tile's green (Study hub), also the Gym page's wash. */
internal val GymGreen = Color(0xFF12A150)

/** The second colour of a section's wash: the tile's hue turned 40° (blue → sky, green → lime). */
internal fun washPartner(tile: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(tile.toArgb(), hsv)
    hsv[0] = ((hsv[0] - 40f) % 360f + 360f) % 360f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/**
 * The look shared by the study sections (Leitner, Gym), after the pastel flash-card mockup: a wash in the section's
 * tile colour behind a big title, white cards on light grey (deep grey on near-black in dark mode), a tinted primary
 * pill, a dark counter strip and an accent pill. Every colour has a light and a dark value; the tinted ones come from
 * [tile].
 */
internal class StudyPalette(val dark: Boolean, val tile: Color) {
    val partner = washPartner(tile)
    val glowStart = if(dark) lerp(tile, Color.Black, .45f) else lerp(tile, Color.White, .55f)
    val glowEnd = if(dark) lerp(partner, Color.Black, .5f) else lerp(partner, Color.White, .5f)
    val card = if(dark) Color(0xFF1E1E21) else Color.White
    val sheet = if(dark) Color(0xFF2A2A2F).copy(alpha = .88f) else Color.White.copy(alpha = .66f)
    val chip = if(dark) Color(0xFF2E2E33) else Color(0xFFF0F0F4)
    val repeat = if(dark) Color(0xFF1E1E21) else Color.White
    val repeatInk = if(dark) Color(0xFFF2F2F2) else Color(0xFF17171A)
    val know = if(dark) lerp(tile, Color.Black, .55f) else lerp(tile, Color.White, .74f)
    val knowInk = if(dark) lerp(tile, Color.White, .74f) else lerp(tile, Color.Black, .62f)
    val bar = if(dark) Color(0xFF2A2A2F) else Color(0xFF1B1B1E)
    val barInk = if(dark) Color(0xFFF2F2F2) else Color.White
    val ask = if(dark) lerp(partner, Color.White, .15f) else lerp(partner, Color.White, .45f)
    val askInk = lerp(partner, Color.Black, .72f)
    val dot = lerp(tile, Color.White, if(dark) .35f else .3f)
    /** Icons and rings in the section colour, lifted in dark mode so they stay readable. */
    val accent = if(dark) lerp(tile, Color.White, .3f) else tile
    val word = if(dark) Color(0xFFF7F7F7) else Color(0xFF111113)
    val title = if(dark) listOf(Color(0xFFF5F5F5), Color(0xFFB9B9C0)) else listOf(Color(0xFF1C1C1F), Color(0xFF5C5C66))
}

@Composable internal fun studyPalette(tile: Color): StudyPalette {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    return remember(dark, tile) { StudyPalette(dark, tile) }
}

/** The section's wash at the top of the page, melting into the background. */
@Composable internal fun StudyBackdrop(palette: StudyPalette) {
    val background = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().height(440.dp)
        .background(Brush.linearGradient(listOf(palette.glowStart, palette.glowEnd), start = Offset.Zero, end = Offset(Float.POSITIVE_INFINITY, 0f)))
        .background(Brush.verticalGradient(0f to background.copy(alpha = 0f), .45f to background.copy(alpha = .25f), 1f to background)))
}

/** A study page: the wash behind edge-to-edge content (the page draws its own header under the status bar). */
@Composable internal fun StudyPage(palette: StudyPalette, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        StudyBackdrop(palette)
        content()
    }
}

/** Back, the big two-tone title with a subtitle, and a round progress badge with the section icon. */
@Composable internal fun StudySectionHeader(palette: StudyPalette, title: String, subtitle: String, progress: Float,
    progressDescription: String, icon: Int, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), tween(if(reduced) 0 else 420), label = "Section progress")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(shape = CircleShape, color = palette.card.copy(alpha = if(palette.dark) .55f else .7f), contentColor = colors.onSurface) {
            PressIconButton(onBack, Modifier.size(40.dp)) { AppIcon(UiIcons.Back, tr("بازگشت", "Back"), Modifier.size(20.dp)) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.displayMedium.copy(
                    brush = Brush.verticalGradient(palette.title), fontWeight = FontWeight.Black, letterSpacing = (-1).sp))
                if(subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Box(Modifier.padding(top = 6.dp).size(56.dp).semantics { contentDescription = progressDescription }, contentAlignment = Alignment.Center) {
                Surface(Modifier.matchParentSize(), shape = CircleShape, color = palette.card, shadowElevation = 3.dp) {}
                CircularProgressIndicator(progress = { shown }, modifier = Modifier.size(48.dp), color = ReviewGreen,
                    trackColor = palette.chip, strokeWidth = 4.dp, strokeCap = StrokeCap.Round, gapSize = 0.dp)
                AppIcon(icon, null, Modifier.size(20.dp), tint = palette.accent)
            }
        }
    }
}

/** The dark strip under the card: something at the start, the "3/10" counter in the middle, a note at the end. */
@Composable internal fun StudyCounterBar(palette: StudyPalette, counter: String, trailing: String,
    leading: @Composable RowScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = InsetControlShape, color = palette.bar, contentColor = palette.barInk) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically, content = leading)
            Text(counter, style = MaterialTheme.typography.labelLarge, color = palette.barInk.copy(alpha = .7f), textAlign = TextAlign.Center)
            Text(trailing, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = palette.barInk.copy(alpha = .7f),
                textAlign = TextAlign.End, maxLines = 1)
        }
    }
}

/** A white (dark grey) card with the soft shadow of the mockup. */
@Composable internal fun StudyCard(palette: StudyPalette, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = LargePanelShape, color = palette.card, contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = if(palette.dark) 0.dp else 8.dp) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** A message card (empty, done, failed) with a big emoji. */
@Composable internal fun StudyMessageCard(palette: StudyPalette, emoji: String, message: String, action: (@Composable () -> Unit)? = null) {
    Surface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = LargePanelShape, color = palette.card,
        shadowElevation = if(palette.dark) 0.dp else 8.dp) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(emoji, fontSize = 44.sp)
            Text(message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            action?.invoke()
        }
    }
}

/** Pulls a sheet up under the card above it by [tuck]; the parent only reserves the part that shows. */
internal fun Modifier.tuckedUnder(tuck: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val overlap = tuck.roundToPx().coerceAtMost(placeable.height)
    layout(placeable.width, placeable.height - overlap) { placeable.place(0, -overlap) }
}.zIndex(-1f)

/**
 * The translucent sheet tucked beneath a study card ("Word in use" in Leitner, the context in Gym): an italic bold
 * grey [label] over its content.
 */
@Composable internal fun StudyTuckedSheet(palette: StudyPalette, label: String, tuck: Dp, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.padding(horizontal = 8.dp).tuckedUnder(tuck).fillMaxWidth(), shape = LargePanelShape, color = palette.sheet,
        border = BorderStroke(1.dp, if(palette.dark) Color.White.copy(alpha = .06f) else Color.White.copy(alpha = .9f)),
        shadowElevation = if(palette.dark) 0.dp else 3.dp) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = tuck + 14.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}
