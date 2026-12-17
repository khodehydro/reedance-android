package com.hydro.reedance.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.annotation.DrawableRes
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import com.hydro.reedance.BuildConfig
import com.hydro.reedance.R
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.data.*

/**
 * Settings, in the account tab's grouped look (GroupedUi.kt): appearance, the app's language and text size, playback,
 * the team and support. The account and Premium live in the account tab; the library is on Home.
 */
@Composable fun ProfileScreen(model: AppModel, premium: () -> Unit, openEqualizer: () -> Unit = {}, openFloatingLyrics: () -> Unit = {}, openStorage: () -> Unit = {}) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var picker by rememberSaveable { mutableStateOf("") }
    var legalSheet by rememberSaveable { mutableStateOf(false) }
    val languages = listOf("English", "فارسی")
    val sizes = listOf(tr("کوچک", "Small"), tr("معمولی", "Default"), tr("بزرگ", "Large"))
    val languageIndex = if(settings.language == "en") 0 else 1
    val sizeIndex = settings.textSize.coerceIn(sizes.indices)
    val unavailable = tr("لینک تلگرام باز نشد.", "Could not open the Telegram link.")
    val scheme = MaterialTheme.colorScheme
    // The title is in the plain header next to back (App.kt), not repeated here.
    GroupedPage(Modifier.background(scheme.background), top = 8.dp) {
        // The account, the invite code and Premium live in their own tab now (AccountTab.kt).
        SettingsSection(tr("ظاهر", "Appearance")) {
            AppearancePicker(settings.theme, model::theme)
        }
        SettingsSection(tr("تنظیمات برنامه", "App settings")) {
            SettingsAction(UiIcons.GlobeFilled, tr("زبان رابط", "App language"), languages[languageIndex], UiTint.Blue) { picker = "language" }
            GroupedDivider()
            SettingsAction(UiIcons.WordModeFilled, tr("اندازهٔ نوشته", "Text size"), sizes[sizeIndex], UiTint.Purple) { picker = "size" }
            GroupedDivider()
            // The song equalizer (songs only): ten bands, bass and depth, on its own page.
            SettingsAction(UiIcons.EqualizerFilled, tr("اکولایزر", "Equalizer"), equalizerSummary(), UiTint.Orange, onClick = openEqualizer)
            GroupedDivider()
            // Floating lyrics (Premium): its own page like the equalizer; the old «پخش» section is gone.
            SettingsAction(UiIcons.LyricsFilled, tr("متن شناور آهنگ", "Floating lyrics"), floatingLyricsSummary(model), UiTint.Pink,
                onClick = openFloatingLyrics)
            GroupedDivider()
            // Media offload (MEDIA_OFFLOAD_ANDROID_FA.md §8.3): what each download takes and the audio that can go.
            SettingsAction(UiIcons.CloudDownloadFilled, tr("حافظه و دانلودها", "Storage and downloads"), color = UiTint.Teal, onClick = openStorage)
        }
        SettingsSection(tr("اعضای ری‌دنس", "Reedance team")) {
            ReedanceMember("حمید رضا سلیم وند", "Hamidreza Salimvand", "HS",
                tr("بنیان‌گذار ری‌دنس", "Reedance founder"), portrait = R.drawable.reedance_founder, onInstagram = {
                    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/8.25.4.18.15/"))) }
                    catch(_: ActivityNotFoundException) { Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show() }
                })
            GroupedDivider(84.dp)
            ReedanceMember("سجاد علی وزیری", "Sajjad Alivaziri", "SA",
                tr("مدیر بخش محتوا", "Content lead"))
        }
        SettingsSection(tr("پشتیبانی و دربارهٔ برنامه", "Support & about")) {
            SettingsAction(UiIcons.ShareFilled, tr("اشتراک‌گذاری برنامه", "Share Reedance"), color = UiTint.Green) {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "Reedance — learn languages through music. https://github.com/khodehydro/reedance-android"), "Reedance"))
            }
            GroupedDivider()
            SettingsAction(UiIcons.SendFilled, tr("پشتیبانی در تلگرام", "Telegram support"), color = UiTint.Sky) {
                try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/reedance"))) }
                catch(_: ActivityNotFoundException) { Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show() }
            }
            GroupedDivider()
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    IconBadge(UiIcons.Star, UiTint.Amber)
                    Text(tr("به تجربه‌ات امتیاز بده", "How does it feel?"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                }
                Row(Modifier.padding(start = GroupedRowInset - 16.dp)) { (1..5).forEach { rating -> PressIconButton({ model.rating(rating) }, Modifier.weight(1f)) {
                    AppIcon(UiIcons.Star, "$rating", tint = if(settings.rating >= rating) UiTint.Amber else scheme.outlineVariant)
                } } }
                Text(tr("این امتیاز فقط محلیه و به فروشگاه ارسال نمی‌شه.", "This rating is local only. It is not sent to a store."),
                    Modifier.padding(start = GroupedRowInset - 16.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            GroupedDivider()
            GroupedRow(UiIcons.SystemFilled, UiTint.Gray, tr("نسخه", "Version"), value = BuildConfig.VERSION_NAME)
            GroupedDivider()
            GroupedRow(UiIcons.Pencil, UiTint.Gray, tr("تاریخ ساخت", "Build date"), value = BuildConfig.BUILD_DATE)
            GroupedDivider()
            Box(Modifier.padding(start = GroupedRowInset, end = 16.dp, top = 8.dp, bottom = 14.dp)) { DeveloperCredit() }
        }
        // Above the FAQ: the privacy policy and terms of use, in full (LegalSheet), as accepted in setup.
        SettingsSection(tr("قوانین و حریم خصوصی", "Terms & privacy")) {
            GroupedRow(UiIcons.ShieldCheckFilled, UiTint.Teal, tr("سیاست حریم خصوصی و شرایط استفاده", "Privacy policy & terms of use"),
                subtitle = tr("اطلاعاتت، حق نشر و نکته‌های فرهنگی محتوا", "Your data, copyright and cultural notes on the content"),
                onClick = { legalSheet = true })
        }
        // The bottom of the list: frequently asked questions, an accordion by topic (SettingsFaq.kt).
        SettingsFaqSection()
    }
    if(legalSheet) LegalSheet { legalSheet = false }
    if(picker.isNotEmpty()) {
        val language = picker == "language"
        SettingsChoiceDialog(if(language) tr("زبان رابط", "App language") else tr("اندازهٔ نوشته", "Text size"),
            if(language) languages else sizes, if(language) languageIndex else sizeIndex, { picker = "" }) {
            if(language) model.language(if(it == 0) "en" else "fa") else model.textSize(it)
            picker = ""
        }
    }
}

@Composable private fun ReedanceMember(nameFa: String, nameEn: String, initials: String, role: String,
    @DrawableRes portrait: Int? = null, onInstagram: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(Modifier.size(52.dp), shape = CircleShape, color = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer) {
            if(portrait != null) {
                Image(painterResource(portrait), contentDescription = null,
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Text(initials, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tr(nameFa, nameEn), style = MaterialTheme.typography.titleMedium)
            Text(tr(nameEn, nameFa), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(role, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
        if(onInstagram != null) {
            PressIconButton(onInstagram) {
                AppIcon(R.drawable.uicon_instagram, tr("اینستاگرام $nameFa", "$nameEn on Instagram"), Modifier.size(22.dp))
            }
        }
    }
}
