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
 * Home's subscription card, shown after the first two rows of songs and hidden for members. The Premium sheet's brand
 * blue (Premium.kt) fills the whole card with its floating sky; the setup mascot stands on the lower edge at the end, and
 * at the start the crown, "Buy a Reedance subscription", the sheet's line and a white "Get a subscription" pill, all in
 * white. The whole card opens the Premium sheet.
 */
@Composable internal fun HomePremiumBanner(openPremium: () -> Unit, modifier: Modifier = Modifier) {
    val brand = colorResource(R.color.reedance_splash_background)
    // Surface(onClick) is a button that reads its texts to TalkBack.
    Surface(onClick = openPremium, modifier = modifier.fillMaxWidth().height(BannerHeight),
        shape = GroupedCardShape, color = brand, contentColor = Color.White) {
        Box(Modifier.fillMaxSize()) {
            // The sheet's floating stars, moon and friends across the whole card.
            FloatingSky(Modifier.matchParentSize())
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight().padding(start = 18.dp, end = 8.dp, top = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppIcon(UiIcons.CrownFilled, null, Modifier.size(18.dp), tint = UiTint.Amber)
                        Text(tr("خرید اشتراک ری‌دنس", "Get Reedance"), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(tr("با موسیقی، بی‌مرز یاد بگیر", "Learn without limits, with music"), style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = .85f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    // White pill, brand-blue text: the card's one action.
                    Text(tr("تهیهٔ اشتراک", "Subscribe"), Modifier.clip(InsetControlShape).background(Color.White)
                        .padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold, color = brand, maxLines = 1)
                }
                // The setup mascot on the card's lower edge.
                Box(Modifier.weight(.44f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                    rememberResourceBitmap(R.drawable.reedance_setup_mascot, PremiumMascotDecodeWidth)?.let { mascot ->
                        Image(mascot, contentDescription = null, modifier = Modifier.width(96.dp).aspectRatio(BannerMascotAspect))
                    }
                }
            }
        }
    }
}
