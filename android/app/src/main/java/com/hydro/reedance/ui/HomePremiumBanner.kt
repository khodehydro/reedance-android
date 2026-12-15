package com.hydro.reedance.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hydro.reedance.R

private val BannerHeight = 148.dp
/** The setup mascot (`logo3_setup`, 480×465): flat at the bottom, so it stands on the blue panel's lower edge. */
private const val BannerMascotAspect = 480f / 465f
/** The mascot file's own width: decoded once off the UI thread and cached (ResourceBitmaps.kt). */
internal const val PremiumMascotDecodeWidth = 480

/**
 * Home's Premium card, shown after the first two rows of songs and hidden for members. It is the Premium sheet
 * (Premium.kt) in a row: a white grouped card like the rest of Home, the brand blue panel with the setup mascot and the
 * floating sky at the end, and at the start the crown, the name, the sheet's line and a blue "Get Premium" pill.
 * The whole card opens the Premium sheet.
 */
@Composable internal fun HomePremiumBanner(openPremium: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val brand = colorResource(R.color.reedance_splash_background)
    // Surface(onClick) is a button that reads its texts to TalkBack.
    Surface(onClick = openPremium, modifier = modifier.fillMaxWidth().height(BannerHeight),
        shape = GroupedCardShape, color = colors.surface, contentColor = colors.onSurface) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = 18.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppIcon(UiIcons.CrownFilled, null, Modifier.size(18.dp), tint = UiTint.Amber)
                    Text(tr("ری‌دنس پریمیوم", "Reedance Premium"), style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(tr("با موسیقی، بی‌مرز یاد بگیر", "Learn without limits, with music"), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                // The sheet's blue purchase button, as a pill.
                Text(tr("تهیهٔ اشتراک", "Get Premium"), Modifier.clip(InsetControlShape).background(brand)
                    .padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
            }
            // The brand panel of the Premium sheet and the share dialog: floating sky, the mascot on its lower edge.
            Box(Modifier.weight(.44f).fillMaxHeight().background(brand), contentAlignment = Alignment.BottomCenter) {
                FloatingSky(Modifier.matchParentSize())
                rememberResourceBitmap(R.drawable.reedance_setup_mascot, PremiumMascotDecodeWidth)?.let { mascot ->
                    Image(mascot, contentDescription = null, modifier = Modifier.width(96.dp).aspectRatio(BannerMascotAspect))
                }
            }
        }
    }
}
