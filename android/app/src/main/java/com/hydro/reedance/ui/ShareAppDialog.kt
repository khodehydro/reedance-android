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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.hydro.reedance.R
import kotlinx.coroutines.isActive
import kotlin.math.cos
import kotlin.math.sin

/** The setup mascot's proportions (`logo3_setup`, Account.kt): flat at the bottom, so it sits on the white sheet. */
private const val ShareMascotAspect = 480f / 465f

/**
 * "Share Reedance" (the mini player's invite button) in the setup's look (Account.kt): the brand blue band with the
 * setup mascot standing on a white sheet with rounded top corners, a bold title and a soft line, the app's blue
 * full-width action and a quiet "Not now". Behind the mascot, see-through stars, a moon and friends from the app's icon
 * pack drift restlessly ([FloatingSky]); the page behind the dialog stays still.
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
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                FloatingSky(Modifier.matchParentSize())
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(28.dp))
                    // The setup mascot, its flat bottom on the sheet's edge.
                    Image(painterResource(R.drawable.reedance_setup_mascot), null, Modifier.width(104.dp).aspectRatio(ShareMascotAspect))
                }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(colors.surface)
                .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("موسیقی، با هم قشنگ‌تره", "Better with friends"), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black, textAlign = TextAlign.Center, color = colors.onSurface)
                Spacer(Modifier.height(8.dp))
                Text(tr("ری‌دنس رو به دوستت معرفی کن؛ یک آهنگ، شروع یک زبان تازه.", "Send Reedance to a friend. One song could be the start of a new language."),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                PressButton(onShare, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = InsetControlShape,
                    colors = ButtonDefaults.buttonColors(containerColor = brand, contentColor = Color.White)) {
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

/** One drifting glyph: its place in the band (fractions), size, base opacity and the seed that sets its own path. */
private class SkyGlyph(val icon: Int, val x: Float, val y: Float, val size: Dp, val alpha: Float, val seed: Float)

// Kept off the mascot (the band's middle) except for a few small ones above its head.
private val SkyGlyphs = listOf(
    SkyGlyph(UiIcons.StarFilled, .10f, .24f, 18.dp, .30f, 0.0f),
    SkyGlyph(UiIcons.DarkFilled, .86f, .20f, 24.dp, .28f, 1.7f),
    SkyGlyph(UiIcons.SparklesFilled, .22f, .66f, 20.dp, .24f, 3.1f),
    SkyGlyph(UiIcons.StarFilled, .74f, .64f, 13.dp, .34f, 4.4f),
    SkyGlyph(UiIcons.MusicNoteFilled, .92f, .82f, 18.dp, .22f, 5.9f),
    SkyGlyph(UiIcons.PlanetFilled, .07f, .86f, 22.dp, .20f, 7.3f),
    SkyGlyph(UiIcons.StarFilled, .44f, .10f, 11.dp, .32f, 8.8f),
    SkyGlyph(UiIcons.HeartFilled, .66f, .30f, 12.dp, .22f, 10.2f),
    SkyGlyph(UiIcons.SparklesFilled, .30f, .30f, 12.dp, .26f, 11.6f),
    SkyGlyph(UiIcons.StarFilled, .58f, .14f, 9.dp, .30f, 13.1f),
)

/**
 * White, see-through stars, a moon, sparkles, a planet, a note and a heart (the app's Uicons) floating restlessly:
 * each one's drift, tilt, size and glow are sums of sines with unrelated speeds, so no two move alike and the paths
 * never visibly repeat (the share dialog and the Premium sheet). Draw-only (one frame clock read in graphicsLayer, no recomposition); still with reduced motion.
 */
@Composable internal fun FloatingSky(modifier: Modifier) {
    val reduced = LocalReducedMotion.current
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(reduced) {
        if(reduced) return@LaunchedEffect
        val start = withFrameNanos { it }
        while(isActive) withFrameNanos { clock.floatValue = (it - start) / 1_000_000_000f }
    }
    BoxWithConstraints(modifier) {
        val width = maxWidth
        val height = maxHeight
        SkyGlyphs.forEach { glyph ->
            AppIcon(glyph.icon, null, Modifier.offset(x = width * glyph.x - glyph.size / 2, y = height * glyph.y - glyph.size / 2)
                .size(glyph.size).graphicsLayer {
                    val t = clock.floatValue
                    val s = glyph.seed
                    translationX = (sin(t * .9f + s) * .6f + sin(t * 1.7f + s * 2.3f) * .4f) * 10.dp.toPx()
                    translationY = (cos(t * .7f + s * 1.3f) * .6f + sin(t * 2.3f + s * .7f) * .4f) * 8.dp.toPx()
                    rotationZ = sin(t * .5f + s) * 18f + sin(t * 1.3f + s * 1.9f) * 8f
                    val pulse = 1f + sin(t * 1.1f + s) * .08f
                    scaleX = pulse; scaleY = pulse
                    alpha = glyph.alpha * (.78f + .22f * sin(t * 1.9f + s * 3f))
                }, tint = Color.White)
        }
    }
}
