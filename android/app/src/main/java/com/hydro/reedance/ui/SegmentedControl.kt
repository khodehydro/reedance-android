package com.hydro.reedance.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal data class SegmentOption(val label: String, val icon: Int? = null, val filledIcon: Int? = null,
    val badge: String? = null, val description: String = if(badge == null) label else "$label، $badge")

private val SegmentTrackShape = RoundedCornerShape(12.dp)
private val SegmentThumbShape = RoundedCornerShape(10.dp)

/**
 * iOS-style segmented control: a grey track with one raised thumb that slides to the selected segment.
 * Used to switch between a page's sections (Playback / Comments) and for small sorts.
 * The thumb follows the layout direction, so it mirrors in RTL.
 */
@Composable internal fun SegmentedControl(options: List<SegmentOption>, selected: Int, onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier, height: Dp = 38.dp) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val position by animateFloatAsState(selected.toFloat(),
        if(reduced) snap() else spring(dampingRatio = .86f, stiffness = 520f), label = "segment-thumb")
    BoxWithConstraints(modifier.fillMaxWidth().height(height).clip(SegmentTrackShape)
        .background(colors.surfaceContainerHigh).padding(2.dp)) {
        val segment = maxWidth / options.size.coerceAtLeast(1)
        Surface(Modifier.width(segment).fillMaxHeight().offset(x = segment * position), shape = SegmentThumbShape,
            color = colors.surfaceBright, shadowElevation = 2.dp) { }
        Row(Modifier.fillMaxSize().selectableGroup()) {
            options.forEachIndexed { index, option ->
                val active = index == selected
                Row(Modifier.weight(1f).fillMaxHeight().clip(SegmentThumbShape)
                    .selectable(active, role = Role.Tab, onClick = { if(!active) onSelect(index) })
                    .semantics { contentDescription = option.description }
                    .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    val ink = if(active) colors.onSurface else colors.onSurfaceVariant
                    (if(active) option.filledIcon ?: option.icon else option.icon)?.let { AppIcon(it, null, Modifier.size(16.dp), ink) }
                    Text(option.label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, fontWeight = if(active) FontWeight.Bold else FontWeight.Normal)
                    option.badge?.let { badge ->
                        Text(badge, Modifier.clip(RoundedCornerShape(50)).background(if(active) colors.primary else colors.surfaceContainerHighest)
                            .padding(horizontal = 6.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall,
                            color = if(active) colors.onPrimary else colors.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
        }
    }
}
