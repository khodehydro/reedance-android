package com.hydro.reedance.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hydro.reedance.R

private val GoldLight = Color(0xFFFFE08A)
private val Gold = Color(0xFFF7C14A)
private val GoldDeep = Color(0xFFE39B1B)
private val GoldInk = Color(0xFF3D2A05)

private val BannerHeight = 156.dp
// premium_char.png is 1003×898; the character is cut at the bottom, so it stands on the banner's bottom edge.
private val CharacterHeight = 138.dp
private val CharacterWidth = CharacterHeight * (1003f / 898f)
/** Decoded at half size (about 500 px wide): still sharper than the ~150 dp it is drawn at. */
internal const val PremiumCharacterDecodeWidth = 480

/**
 * Home's gold Premium banner, shown after the first two rows of songs: the crowned mascot in the
 * bottom-right corner, a short title and a "Get Premium" pill. The whole card opens the Premium
 * purchase screen; it is hidden for members.
 */
@Composable internal fun HomePremiumBanner(openPremium: () -> Unit, modifier: Modifier = Modifier) {
    // Surface(onClick) is a button that reads its texts to TalkBack.
    Surface(onClick = openPremium, modifier = modifier.fillMaxWidth().height(BannerHeight),
        shape = RoundedCornerShape(28.dp), color = Gold, contentColor = GoldInk) {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(GoldLight, Gold, GoldDeep)))) {
            // Physically on the right in both Persian and English, anchored to the bottom corner.
            rememberResourceBitmap(R.drawable.premium_char, PremiumCharacterDecodeWidth)?.let { character -> Image(character, contentDescription = null,
                modifier = Modifier.align(AbsoluteAlignment.BottomRight).absolutePadding(right = 6.dp)
                    .size(CharacterWidth, CharacterHeight), contentScale = ContentScale.Fit) }
            Column(Modifier.align(AbsoluteAlignment.CenterLeft).fillMaxHeight()
                .absolutePadding(left = 20.dp, right = CharacterWidth + 6.dp, top = 18.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                Text(tr("ری‌دنس پریمیوم", "Reedance Premium"), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(tr("بی‌مرز یاد بگیر", "Learn without limits"), style = MaterialTheme.typography.bodyMedium,
                    color = GoldInk.copy(alpha = .78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Surface(shape = CircleShape, color = GoldInk, contentColor = GoldLight) {
                    Text(tr("تهیهٔ اشتراک", "Get Premium"), Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
