package com.hydro.reedance.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.backgroundPlaybackAllowed

/** Settings → Floating lyrics: its own page under the app header (back + «متن شناور آهنگ»), like the equalizer. */
internal const val FloatingLyricsRoute = "floating-lyrics"

/** Android's "display over other apps" permission, read again whenever the screen comes back. */
@Composable private fun overlayPermission(context: Context): MutableState<Boolean> {
    val granted = remember(context) { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted.value = Settings.canDrawOverlays(context) }
    return granted
}

/** The value on the Settings row: on only when it really shows (switched on, allowed and available). */
@Composable internal fun floatingLyricsSummary(model: AppModel): String {
    val settings by model.settings.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val granted by overlayPermission(LocalContext.current)
    return if(settings.lyricsOverlay && granted && backgroundPlaybackAllowed(subscribed)) tr("روشن", "On") else tr("خاموش", "Off")
}

/**
 * The floating lyrics page: the on/off row (asks for Android's overlay permission the first time), the permission's
 * state, the lyric mode the card starts in (original, line by line, word by word) and how to use the card. Premium
 * only: without it the page offers Premium and the switch stays off.
 */
@Composable fun FloatingLyricsScreen(model: AppModel, premium: () -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val available = backgroundPlaybackAllowed(subscribed)
    val context = LocalContext.current
    var granted by overlayPermission(context)
    var settingsUnavailable by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        granted = Settings.canDrawOverlays(context)
        if(granted && backgroundPlaybackAllowed(PremiumEntitlement.active.value)) model.lyricsOverlay(true)
    }
    fun askPermission() {
        val request = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
        settingsUnavailable = runCatching { permission.launch(request) }.isFailure &&
            runCatching { permission.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }.isFailure
    }
    val on = settings.lyricsOverlay && granted && available
    val colors = MaterialTheme.colorScheme
    GroupedPage(top = 8.dp) {
        GroupedCard {
            Row(Modifier.fillMaxWidth().toggleable(on, enabled = available, role = Role.Switch) { enabled ->
                    if(!enabled) model.lyricsOverlay(false) else if(granted) model.lyricsOverlay(true) else askPermission()
                }
                .padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconBadge(UiIcons.LyricsFilled, UiTint.Pink)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("متن شناور آهنگ", "Floating lyrics"), style = MaterialTheme.typography.bodyLarge)
                    Text(tr("متن آهنگ در حال پخش، روی برنامه‌های دیگه نشون داده می‌شه.",
                        "Shows the playing song’s lyric over other apps."),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                PressSwitch(on, null, enabled = available)
            }
            if(!available) {
                GroupedDivider()
                GroupedRow(UiIcons.CrownFilled, UiTint.Amber, tr("مخصوص اشتراک پریمیوم", "A Premium feature"),
                    subtitle = tr("با اشتراک، متن آهنگ همراهت روی برنامه‌های دیگه میاد.", "With Premium, the lyrics follow you over other apps."),
                    onClick = premium)
            }
        }
        if(available) GroupedSection(tr("مجوز", "Permission")) {
            GroupedRow(if(granted) UiIcons.CheckFilled else UiIcons.Lock, if(granted) UiTint.Green else UiTint.Gray,
                tr("نمایش روی برنامه‌های دیگه", "Display over other apps"),
                subtitle = when {
                    granted -> null
                    settingsUnavailable -> tr("این تنظیم توی این گوشی در دسترس نیست.", "This setting is unavailable on this device.")
                    else -> tr("توی تنظیمات اندروید، ری‌دنس رو انتخاب کن و اجازه بده.", "In Android settings, select Reedance and allow it.")
                },
                value = if(granted) tr("داده شده", "Allowed") else tr("داده نشده", "Not allowed"),
                onClick = if(granted) null else ({ askPermission() }))
        }
        GroupedSection(tr("حالت متن", "Lyric mode"), tr("کارت با این حالت باز می‌شه؛ روی خود کارت هم عوض می‌شه.",
            "The card opens in this mode; you can change it on the card too.")) {
            val modes = listOf(
                Triple(UiIcons.OriginalFilled, tr("متن اصلی", "Original"), tr("فقط خط آهنگ", "The lyric line only")),
                Triple(UiIcons.LinesFilled, tr("ترجمهٔ خطی", "Line by line"), tr("خط آهنگ با ترجمه‌اش", "The line with its translation")),
                Triple(UiIcons.WordModeFilled, tr("کلمه‌به‌کلمه", "Word by word"), tr("خط آهنگ با معنی واژه‌ها", "The line with word meanings"))
            )
            Column(Modifier.selectableGroup().alpha(if(available) 1f else .5f)) {
                modes.forEachIndexed { index, (icon, title, hint) ->
                    if(index > 0) GroupedDivider()
                    val selected = settings.lyricsOverlayMode == index
                    Row(Modifier.fillMaxWidth().selectable(selected, enabled = available, role = Role.RadioButton) { model.lyricsOverlayMode(index) }
                        .heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        IconBadge(icon, UiTint.Pink)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(title, style = MaterialTheme.typography.bodyLarge)
                            Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        PressRadioButton(selected, null, enabled = available)
                    }
                }
            }
        }
        GroupedSection(tr("کار با کارت", "Using the card")) {
            GroupedRow(UiIcons.AllFilled, UiTint.Blue, tr("جابه‌جایی", "Move"),
                subtitle = tr("کارت رو بکش و هر جای صفحه که خواستی بذار؛ دفعهٔ بعد همون‌جا باز می‌شه.",
                    "Drag the card anywhere; it reopens in the same place."))
            GroupedDivider()
            GroupedRow(UiIcons.Lock, UiTint.Purple, tr("قفل", "Lock"),
                subtitle = tr("با قفل، لمس‌ها از روی کارت رد می‌شن و به برنامهٔ زیرش می‌رسن؛ برای باز کردن، قفل کوچیک رو بزن.",
                    "Locked, touches pass through the card to the app beneath; tap the small lock to unlock."))
            GroupedDivider()
            GroupedRow(UiIcons.LinesFilled, UiTint.Pink, tr("حالت متن", "Lyric mode"),
                subtitle = tr("دکمهٔ حالت روی کارت بین متن اصلی، ترجمهٔ خطی و کلمه‌به‌کلمه می‌چرخه.",
                    "The mode button on the card cycles Original, Line by line and Word by word."))
            GroupedDivider()
            GroupedRow(UiIcons.EyeClosed, UiTint.Gray, tr("بستن", "Close"),
                subtitle = tr("دکمهٔ بستن کارت رو تا برگشتنت به برنامه پنهان می‌کنه. با مکث آهنگ، متن همون‌جا می‌مونه.",
                    "Close hides the card until you come back to the app. Pausing keeps the lyric where it is."))
        }
    }
}
