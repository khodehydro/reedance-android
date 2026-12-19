package com.hydro.reedance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** True when the row holds a single entry: it keeps the full-width look (icon, title, description). */
private val LocalPracticeTileWide = compositionLocalOf { true }

/**
 * Under the lesson tabs: «مهم‌ترین‌های این آهنگ», «گوش بده و کامل کن» and «گوش بده و بخون» side by side, so the three
 * take one short row instead of three tall ones. Each keeps its look (its colour wash, white icon in its colour's
 * circle, bold title); the description moves to TalkBack. A lone entry keeps the full-width row with its description.
 */
@Composable internal fun SongPracticeTiles(count: Int, content: @Composable RowScope.() -> Unit) {
    if(count <= 0) return
    CompositionLocalProvider(LocalPracticeTileWide provides (count == 1)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

/**
 * One entry: [circle] is its colour, [container] its wash. [needsAudio]: the game needs the song's audio, which was
 * removed — a small download mark on the icon and «دانلود صوت» under the title (a tap downloads it).
 */
@Composable internal fun RowScope.PracticeTile(title: String, note: String, icon: Int, circle: Color, container: Color, needsAudio: Boolean = false,
    chevron: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val audioNote = tr("این بازی صوت آهنگ رو لازم داره · دانلود صوت", "This game needs the song's audio · Download audio")
    val shown = if(needsAudio) audioNote else note
    val wide = LocalPracticeTileWide.current
    Surface(onClick = onClick, modifier = Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = "$title، $shown" },
        shape = InsetControlShape, color = container, contentColor = colors.onSurface) {
        if(wide) Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TileIcon(icon, circle, needsAudio = false)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(shown, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if(chevron) AppIcon(UiIcons.Back, null, Modifier.size(18.dp).rotate(180f), tint = colors.onSurfaceVariant)
        } else Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TileIcon(icon, circle, needsAudio)
            Text(title, style = MaterialTheme.typography.titleSmall, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if(needsAudio) Text(tr("دانلود صوت", "Download audio"), style = MaterialTheme.typography.labelSmall, color = circle,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

@Composable private fun TileIcon(icon: Int, circle: Color, needsAudio: Boolean) {
    Box {
        Box(Modifier.size(36.dp).clip(CircleShape).background(circle), contentAlignment = Alignment.Center) {
            AppIcon(icon, null, Modifier.size(19.dp), tint = Color.White)
        }
        if(needsAudio) Box(Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp).size(18.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface).border(1.5.dp, circle, CircleShape), contentAlignment = Alignment.Center) {
            AppIcon(UiIcons.CloudDownloadFilled, null, Modifier.size(11.dp), tint = circle)
        }
    }
}
