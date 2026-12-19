package com.hydro.reedance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The app's grouped look, first made for the account tab and shared by every list-like page (settings, the account,
 * sheets' option lists, Learn): a page title, section titles above flat rounded cards, rows that start with a flat
 * colour squircle holding a white glyph, a bold value and a chevron, dividers that start after the badge, and soft
 * tinted stat tiles. No gradients; light, dark and TalkBack read the same.
 */

/** The flat colours of the badges, the chart and the stat tiles. */
internal object UiTint {
    val Blue = Color(0xFF0090FF)
    val Orange = Color(0xFFFF6A2B)
    val Purple = Color(0xFF6246D8)
    val Pink = Color(0xFFEE5F99)
    val Green = Color(0xFF1E9A50)
    val Amber = Color(0xFFF2A516)
    val Teal = Color(0xFF119DA4)
    val Sky = Color(0xFF2AABEE)
    val Indigo = Color(0xFF3F51B5)
    val Gray = Color(0xFF8E8E93)
    val Red = Color(0xFFE5484D)
}

private const val GroupedDigits = "۰۱۲۳۴۵۶۷۸۹"
/** A count in the app language's digits (Persian digits in Persian, grouped Latin digits in English). */
@Composable internal fun appNumber(value: Int): String =
    if(LocalFa.current) "$value".map { if(it in '0'..'9') GroupedDigits[it - '0'] else it }.joinToString("") else "%,d".format(value)

/** A main page's scrolling column: the same side margins, spacing and room for the floating bar (and, under the floating header test, the header) everywhere. */
@Composable internal fun GroupedPage(modifier: Modifier = Modifier, top: Dp = 8.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(start = 20.dp, end = 20.dp, top = top + LocalOverlayTopInset.current, bottom = 28.dp + LocalOverlayBottomInset.current),
        verticalArrangement = Arrangement.spacedBy(24.dp), content = content)
}

/** The big title of a page, with an optional line under it. */
@Composable internal fun PageTitle(title: String, subtitle: String = "") {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground)
        if(subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The one-line hint under a sub-page's header. Every sub-page names itself in the app header (one plain header on all
 * of them), so a page never repeats its name as a big title: only the useful line under it (what the page holds).
 */
@Composable internal fun PageHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A section's title above its card, with an optional hint under it. */
@Composable internal fun GroupedSectionTitle(title: String, subtitle: String = "") {
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        if(subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A titled section: the title (and hint) above one flat rounded card. */
@Composable internal fun GroupedSection(title: String, subtitle: String = "", content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GroupedSectionTitle(title, subtitle)
        GroupedCard(content = content)
    }
}

/** The flat rounded card the sections are made of. */
@Composable internal fun GroupedCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = GroupedCardShape, color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/** A flat colour squircle with a white glyph (like the Learn books' icons and the chart's kinds). */
@Composable internal fun IconBadge(icon: Int, color: Color, size: Dp = 34.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(RoundedCornerShape(size * .3f)).background(color), contentAlignment = Alignment.Center) {
        AppIcon(icon, null, Modifier.size(size * .52f), tint = Color.White)
    }
}

/** The start of a row's text after its badge: dividers begin there. */
internal val GroupedRowInset = 64.dp

/** A divider between rows; it starts after the badges, like the account tab's list. */
@Composable internal fun GroupedDivider(inset: Dp = GroupedRowInset) {
    HorizontalDivider(Modifier.padding(start = inset), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
}

/**
 * One row of a grouped card: the badge, the title (and an optional line under it), an optional value (bold for counts)
 * and a chevron when it opens something. [destructive] paints the title red (sign out, delete).
 */
@Composable internal fun GroupedRow(icon: Int, color: Color, title: String, modifier: Modifier = Modifier, subtitle: String? = null,
    value: String? = null, boldValue: Boolean = false, destructive: Boolean = false, chevron: Boolean = true,
    trailing: (@Composable RowScope.() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().then(if(onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = title, onClick = onClick) else Modifier)
        .heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconBadge(icon, if(destructive) UiTint.Red else color)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if(destructive) colors.error else colors.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if(!subtitle.isNullOrEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if(value != null) Text(value, style = if(boldValue) MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            else MaterialTheme.typography.bodyMedium, color = if(boldValue) colors.onSurface else colors.onSurfaceVariant, maxLines = 1)
        trailing?.invoke(this)
        if(onClick != null && chevron && !destructive) AppIcon(UiIcons.ChevronForward, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}

/** A soft tinted tile with a label and a big number (the invite counts, the Premium state). */
@Composable internal fun StatTile(icon: Int, label: String, value: String, tint: Color, modifier: Modifier = Modifier) {
    Column(modifier.clip(InsetControlShape).background(tint.copy(alpha = .1f)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppIcon(icon, null, Modifier.size(16.dp), tint = tint)
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Black), maxLines = 1)
    }
}
