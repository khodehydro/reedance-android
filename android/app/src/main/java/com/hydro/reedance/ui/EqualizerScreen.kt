package com.hydro.reedance.ui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.media.EqualizerBandsHz
import com.hydro.reedance.media.EqualizerMaxGainDb
import com.hydro.reedance.media.SongEqualizer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Settings → Equalizer: its own page under the app header (back + «اکولایزر»). */
internal const val EqualizerRoute = "equalizer"

/** The value on the Settings row. */
@Composable internal fun equalizerSummary(): String {
    val context = LocalContext.current
    remember(context) { SongEqualizer.ensureLoaded(context); true }
    val state by SongEqualizer.state.collectAsStateWithLifecycle()
    return if(state.enabled) tr("روشن", "On") else tr("خاموش", "Off")
}

/**
 * The song equalizer: an on/off row, ten vertical band bars (31 Hz … 16 kHz, ±12 dB, drag up or down, double-tap for
 * 0) and two rotary knobs, bass and depth. Icons only, no presets: the learner sets every band. It changes the sound of
 * songs only (PlaybackService's player); a change is heard at once and saved when the finger lifts.
 */
@Composable fun EqualizerScreen() {
    val context = LocalContext.current
    remember(context) { SongEqualizer.ensureLoaded(context); true }
    val state by SongEqualizer.state.collectAsStateWithLifecycle()
    val save = remember(context) { { SongEqualizer.save(context) } }
    val colors = MaterialTheme.colorScheme
    val active = state.enabled
    GroupedPage(top = 8.dp) {
        GroupedCard {
            Row(Modifier.fillMaxWidth().toggleable(active, role = Role.Switch) { on -> SongEqualizer.update { it.copy(enabled = on) }; save() }
                .padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconBadge(UiIcons.EqualizerFilled, UiTint.Orange)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("اکولایزر آهنگ‌ها", "Song equalizer"), style = MaterialTheme.typography.bodyLarge)
                    Text(tr("فقط صدای آهنگ‌ها رو تغییر می‌ده.", "Changes the sound of songs only."),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                PressSwitch(active, null)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    GroupedSectionTitle(tr("باندها", "Bands"), tr("هر باند رو بالا یا پایین بکش؛ دو بار بزنی صفر می‌شه.",
                        "Drag a band up or down; double-tap to set it to 0."))
                }
                PressIconButton({ SongEqualizer.update { it.copy(bands = it.bands.map { 0f }, bass = 0f, depth = 0f) }; save() },
                    enabled = active && !state.flat) {
                    AppIcon(UiIcons.RotateLeft, tr("صفر کردن همه", "Reset all"))
                }
            }
            GroupedCard {
                // Low to high from left to right in every language, like any equalizer.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(Modifier.fillMaxWidth().alpha(if(active) 1f else .45f).padding(horizontal = 6.dp, vertical = 16.dp)) {
                        EqualizerBandsHz.forEachIndexed { index, hz ->
                            EqualizerBar(state.bands[index], hz, active, Modifier.weight(1f),
                                { value -> SongEqualizer.update { it.copy(bands = it.bands.toMutableList().also { list -> list[index] = value }) } }, save)
                        }
                    }
                }
            }
        }
        GroupedSection(tr("بیس و عمق", "Bass and depth"), tr("دکمه‌ها رو بچرخون.", "Turn the knobs.")) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth().alpha(if(active) 1f else .45f).padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly) {
                    EqualizerKnob(tr("بیس", "Bass"), UiIcons.SpeakerFilled, UiTint.Orange, state.bass, active,
                        { value -> SongEqualizer.update { it.copy(bass = value) } }, save)
                    EqualizerKnob(tr("عمق", "Depth"), UiIcons.WaveformFilled, UiTint.Purple, state.depth, active,
                        { value -> SongEqualizer.update { it.copy(depth = value) } }, save)
                }
            }
        }
        Text(if(active) tr("تغییرها همون لحظه روی آهنگ شنیده می‌شن. فیلم‌های ری‌ویو، تلفظ واژه‌ها و تمرین‌ها همون‌طور می‌مونن.",
                "Changes are heard on the song right away. ReeView films, word sounds and practice stay as they are.")
            else tr("برای تنظیم باندها، اکولایزر رو روشن کن.", "Turn the equalizer on to adjust the bands."),
            Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

private fun frequencyLabel(hz: Int): String = if(hz >= 1000) "${hz / 1000}k" else "$hz"

/** «+3»، «−1.5»، «0» (dB). */
private fun gainLabel(gain: Float): String {
    if(gain == 0f) return "0"
    val size = abs(gain)
    val number = if(size % 1f == 0f) size.toInt().toString() else "%.1f".format(java.util.Locale.US, size)
    return (if(gain > 0) "+" else "−") + number
}

/** One band: a vertical track with the fill from the 0 dB line to the value and a round thumb. */
@Composable private fun EqualizerBar(gain: Float, hz: Int, enabled: Boolean, modifier: Modifier, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = colors.primary
    val track = colors.surfaceContainerHigh
    val tick = colors.onSurfaceVariant.copy(alpha = .35f)
    val thumbFill = colors.surface
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val name = frequencyLabel(hz)
    val shown = gainLabel(gain)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(shown, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1,
            color = if(gain == 0f) colors.onSurfaceVariant else accent)
        Box(Modifier.fillMaxWidth().height(196.dp)
            .semantics {
                contentDescription = "$name Hz"
                stateDescription = "$shown dB"
                progressBarRangeInfo = ProgressBarRangeInfo(gain, -EqualizerMaxGainDb..EqualizerMaxGainDb, steps = 47)
                if(enabled) setProgress { value -> change(value); done(); true }
            }
            .pointerInput(enabled) {
                if(!enabled) return@pointerInput
                val inset = BarThumbRadius.toPx()
                fun valueAt(y: Float): Float {
                    val half = (size.height - 2 * inset) / 2f
                    return ((size.height / 2f - y) / half).coerceIn(-1f, 1f) * EqualizerMaxGainDb
                }
                detectVerticalDragGestures(onDragStart = { change(valueAt(it.y)) }, onDragEnd = { done() }, onDragCancel = { done() }) { pointer, _ ->
                    pointer.consume()
                    change(valueAt(pointer.position.y))
                }
            }
            .pointerInput(enabled) { if(enabled) detectTapGestures(onDoubleTap = { change(0f); done() }) }
            .drawBehind {
                val width = 6.dp.toPx()
                val radius = BarThumbRadius.toPx()
                val centerX = size.width / 2f
                val top = radius
                val bottom = size.height - radius
                val zero = (top + bottom) / 2f
                drawRoundRect(track, Offset(centerX - width / 2f, top), Size(width, bottom - top), CornerRadius(width / 2f))
                val tickHalf = 9.dp.toPx()
                drawLine(tick, Offset(centerX - tickHalf, zero), Offset(centerX + tickHalf, zero), 1.5.dp.toPx(), StrokeCap.Round)
                val y = zero - gain / EqualizerMaxGainDb * (bottom - top) / 2f
                if(abs(y - zero) > .5f) drawRoundRect(accent, Offset(centerX - width / 2f, minOf(y, zero)), Size(width, abs(zero - y)), CornerRadius(width / 2f))
                drawCircle(thumbFill, radius, Offset(centerX, y))
                drawCircle(accent, radius - 1.5.dp.toPx(), Offset(centerX, y), style = Stroke(3.dp.toPx()))
            })
        Text(name, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
    }
}

private val BarThumbRadius = 10.dp
/** The knob's arc: 270° from the lower left, clockwise (Compose angles: 0° is 3 o'clock, clockwise). */
private const val KnobStart = 135f
private const val KnobSweep = 270f

/** A rotary knob (bass, depth): turn it clockwise to raise it; the arc and the dot on the dial show the amount. */
@Composable private fun EqualizerKnob(label: String, icon: Int, tint: Color, value: Float, enabled: Boolean,
    onChange: (Float) -> Unit, onDone: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val track = colors.surfaceContainerHigh
    val tickColor = colors.outlineVariant
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val current by rememberUpdatedState(value)
    val percent = (value * 100).roundToInt()
    val fa = LocalFa.current
    val percentText = if(fa) "${percent}٪" else "$percent%"
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(136.dp)
            .semantics {
                contentDescription = label
                stateDescription = percentText
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f, steps = 19)
                if(enabled) setProgress { target -> change(target); done(); true }
            }
            .pointerInput(enabled) {
                if(!enabled) return@pointerInput
                var lastAngle = 0f
                var amount = 0f
                fun angleOf(position: Offset): Float =
                    (atan2(position.y - size.height / 2f, position.x - size.width / 2f) * 180f / PI.toFloat())
                detectDragGestures(onDragStart = { lastAngle = angleOf(it); amount = current }, onDragEnd = { done() }, onDragCancel = { done() }) { pointer, _ ->
                    pointer.consume()
                    val angle = angleOf(pointer.position)
                    var delta = angle - lastAngle
                    if(delta > 180f) delta -= 360f
                    if(delta < -180f) delta += 360f
                    lastAngle = angle
                    amount = (amount + delta / KnobSweep).coerceIn(0f, 1f)
                    change(amount)
                }
            }
            .drawBehind {
                val stroke = 8.dp.toPx()
                val ringRadius = size.minDimension / 2f - 12.dp.toPx()
                val topLeft = Offset(center.x - ringRadius, center.y - ringRadius)
                val arcSize = Size(ringRadius * 2, ringRadius * 2)
                // The scale: small ticks just outside the ring.
                for(step in 0..20) {
                    val angle = (KnobStart + KnobSweep * step / 20f) * PI.toFloat() / 180f
                    val inner = ringRadius + stroke / 2f + 3.dp.toPx()
                    val outer = inner + if(step % 5 == 0) 5.dp.toPx() else 3.dp.toPx()
                    drawLine(if(step / 20f <= value && value > 0f) tint else tickColor,
                        Offset(center.x + cos(angle) * inner, center.y + sin(angle) * inner),
                        Offset(center.x + cos(angle) * outer, center.y + sin(angle) * outer), 1.5.dp.toPx(), StrokeCap.Round)
                }
                drawArc(track, KnobStart, KnobSweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                if(value > 0f) drawArc(tint, KnobStart, KnobSweep * value, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            },
            contentAlignment = Alignment.Center) {
            // The dial: a round body with a dot pointing at the amount.
            Surface(Modifier.size(84.dp), shape = androidx.compose.foundation.shape.CircleShape, color = colors.surfaceContainerLow,
                shadowElevation = 0.dp) {
                Box(Modifier.fillMaxSize().drawBehind {
                    val angle = (KnobStart + KnobSweep * value) * PI.toFloat() / 180f
                    val reach = size.minDimension / 2f - 10.dp.toPx()
                    drawCircle(tint, 4.dp.toPx(), Offset(center.x + cos(angle) * reach, center.y + sin(angle) * reach))
                }, contentAlignment = Alignment.Center) {
                    Text(percentText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = colors.onSurface)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppIcon(icon, null, Modifier.size(18.dp), tint = tint)
            Text(label, style = MaterialTheme.typography.titleSmall)
        }
    }
}
