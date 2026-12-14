package com.hydro.reedance.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.hydro.reedance.R

/** The setup mascot's proportions (`logo3_setup`, Account.kt): flat at the bottom, so it sits on the white sheet. */
private const val ShareMascotAspect = 480f / 465f

/**
 * "Share Reedance" (the mini player's invite button) in the setup's look (Account.kt): the brand blue band with the
 * setup mascot standing on a white sheet with rounded top corners, a bold title and a soft line, the app's blue
 * full-width action and a quiet "Not now". No artwork animates, so nothing behind it needs to move.
 */
@Composable internal fun ShareAppDialog(onDismiss: () -> Unit, onShare: () -> Unit) {
    val backgroundMotion = LocalBackgroundMotion.current
    DisposableEffect(backgroundMotion) {
        backgroundMotion.overlays++
        onDispose { backgroundMotion.overlays-- }
    }
    val colors = MaterialTheme.colorScheme
    val brand = colorResource(R.color.reedance_splash_background)
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.widthIn(max = 360.dp).fillMaxWidth().clip(LargePanelShape).background(brand)
            .verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(28.dp))
            // The setup mascot, its flat bottom on the sheet's edge.
            Image(painterResource(R.drawable.reedance_setup_mascot), null, Modifier.width(104.dp).aspectRatio(ShareMascotAspect))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(colors.surface)
                .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("موسیقی، با هم قشنگ‌تره", "Better with friends"), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black, textAlign = TextAlign.Center, color = colors.onSurface)
                Spacer(Modifier.height(8.dp))
                Text(tr("ری‌دنس را به دوستت معرفی کن؛ یک آهنگ، شروع یک زبان تازه.", "Send Reedance to a friend. One song could be the start of a new language."),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                PressButton(onShare, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = InsetControlShape,
                    colors = ButtonDefaults.buttonColors(containerColor = brand, contentColor = androidx.compose.ui.graphics.Color.White)) {
                    AppIcon(UiIcons.ShareFilled, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("اشتراک‌گذاری برنامه", "Share Reedance"), fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                PressTextButton(onDismiss, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(tr("فعلاً نه", "Not now"), color = colors.onSurfaceVariant)
                }
            }
        }
    }
}
