package com.hydro.reedance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val PremiumGold = Color(0xFFFFC83D)

/**
 * Home's Premium banner, shown after the first two rows of songs. The whole card opens the
 * Premium purchase screen; it is hidden for members.
 */
@Composable internal fun HomePremiumBanner(openPremium: () -> Unit, modifier: Modifier = Modifier) {
    val title = tr("ری‌دنس پریمیوم", "Reedance Premium")
    val headline = tr("با پریمیوم، بی‌مرز یاد بگیر", "Learn without limits")
    val action = tr("تهیهٔ اشتراک", "Get Premium")
    val shape = RoundedCornerShape(28.dp)
    // Surface(onClick) is a button that reads its texts to TalkBack.
    Surface(onClick = openPremium, modifier = modifier.fillMaxWidth(), shape = shape, color = Deep, contentColor = Color.White) {
        Box(Modifier.background(Brush.linearGradient(listOf(Deep, Blue, Color(0xFF6F5BD8))))) {
            // A large faint crown at the far edge; decorative only.
            AppIcon(UiIcons.CrownFilled, null, Modifier.align(Alignment.CenterEnd).offset(x = 18.dp).size(132.dp)
                .graphicsLayer { alpha = .14f; rotationZ = -14f }, tint = Color.White)
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.clip(CircleShape).background(Color.White.copy(alpha = .16f))
                    .padding(start = 8.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppIcon(UiIcons.CrownFilled, null, Modifier.size(16.dp), tint = PremiumGold)
                    Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
                Text(headline, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(tr("همهٔ آهنگ‌های پریمیوم، آموزش کامل هر آهنگ و نشان‌گذاری نامحدود.",
                    "All Premium songs, full lessons for every song and unlimited saved items."),
                    style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .88f))
                Surface(shape = CircleShape, color = Color.White, contentColor = Deep) {
                    Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(action, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        AppIcon(UiIcons.CrownFilled, null, Modifier.size(16.dp), tint = Color(0xFFE6A800))
                    }
                }
            }
        }
    }
}
