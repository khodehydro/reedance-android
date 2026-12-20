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
import com.hydro.reedance.comments.JalaliText

/** The Gym tile's green (Learn), also the Gym page's badge and rings. */
internal val GymGreen = UiTint.Green

/**
 * The look shared by the study sections (Leitner, Gym, the song quiz), in the app's grouped style (GroupedUi.kt): the
 * plain page background, flat white cards (deep grey in dark mode) without shadows or a colour wash, the section's
 * colour only on its badge, rings, dots and accent pills. The app header names the page (back + «لایتنر»/«باشگاه»).
 */
internal class StudyPalette(val dark: Boolean, val tile: Color) {
    val card = if(dark) Color(0xFF1C1C1C) else Color.White
    /** The panel tucked under a card ("Word in use", a Gym question's context): one step off the card. */
    val sheet = if(dark) Color(0xFF242424) else Color(0xFFF0F0F4)
    val chip = if(dark) Color(0xFF282828) else Color(0xFFEDEDF2)
    val repeat = if(dark) Color(0xFF1C1C1C) else Color.White
    val repeatInk = if(dark) Color(0xFFF2F2F2) else Color(0xFF171719)
    val know = if(dark) lerp(tile, Color.Black, .55f) else lerp(tile, Color.White, .84f)
    val knowInk = if(dark) lerp(tile, Color.White, .74f) else lerp(tile, Color.Black, .35f)
    /** The counter strip: a flat card like the rest, not a dark band. */
    val bar = card
    val barInk = if(dark) Color(0xFFF2F2F2) else Color(0xFF171719)
    /** The Ask pill: filled in the section colour, like the Get pill. */
    val ask = if(dark) lerp(tile, Color.White, .15f) else tile
    val askInk = Color.White
    /** Icons and rings in the section colour, lifted in dark mode so they stay readable. */
    val accent = if(dark) lerp(tile, Color.White, .3f) else tile
    val dot = accent
    val word = if(dark) Color(0xFFF2F2F2) else Color(0xFF171719)
}

@Composable internal fun studyPalette(tile: Color): StudyPalette {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    return remember(dark, tile) { StudyPalette(dark, tile) }
}

/** A study page on the app's plain background. */
@Composable internal fun StudyPage(palette: StudyPalette, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), content = content)
}

/**
 * The section's status card: its badge, the status line («خانهٔ ۲ از ۵ · ۱۲ واژه آمادهٔ مرور») and a progress ring.
 * Pages under the app header (Leitner, Gym) pass no [onBack]; the song quiz, which has no app header, gets a back and
 * title row in the header's style above it.
 */
@Composable internal fun StudySectionHeader(palette: StudyPalette, title: String, subtitle: String, progress: Float,
    progressDescription: String, icon: Int, onBack: (() -> Unit)?, action: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val fa = LocalFa.current
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), tween(if(reduced) 0 else 420), label = "Section progress")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if(onBack != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            PressIconButton(onBack) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1)
            // The page's own action (Leitner: adding a word of one's own); most pages have none.
            action?.invoke()
        }
        // A page whose back and title the app header already draws (Leitner) still gets its action, in a row of its
        // own above the card — otherwise the + would sit in a row that is never composed.
        else if(action != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { action() }
        Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = palette.card, contentColor = colors.onSurface) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconBadge(icon, palette.tile, size = 40.dp)
                Text(subtitle.ifBlank { title }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                Box(Modifier.size(48.dp).semantics { contentDescription = progressDescription }, contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(progress = { shown }, modifier = Modifier.fillMaxSize(), color = palette.accent,
                        trackColor = palette.chip, strokeWidth = 4.dp, strokeCap = StrokeCap.Round, gapSize = 0.dp)
                    val percent = (shown * 100).toInt()
                    Text(if(fa) "${JalaliText.digits(percent, true)}٪" else "$percent%", style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

/** The counter strip under the card: something at the start, the "3/10" counter in the middle, a note at the end. */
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

/** A flat white (dark grey) card. */
@Composable internal fun StudyCard(palette: StudyPalette, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = LargePanelShape, color = palette.card, contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 0.dp) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** A message card (empty, done, failed) with a big emoji. */
@Composable internal fun StudyMessageCard(palette: StudyPalette, emoji: String, message: String, action: (@Composable () -> Unit)? = null) {
    Surface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = LargePanelShape, color = palette.card,
        shadowElevation = 0.dp) {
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
        shadowElevation = 0.dp) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = tuck + 14.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}
