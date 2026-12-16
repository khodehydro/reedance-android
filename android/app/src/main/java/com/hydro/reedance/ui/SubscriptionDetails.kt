package com.hydro.reedance.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.comments.JalaliDate
import com.hydro.reedance.comments.JalaliText
import com.hydro.reedance.domain.EntEvaluation
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.RemainingParts
import com.hydro.reedance.domain.SubscriptionStatus
import com.hydro.reedance.domain.expiryReminderThreshold
import com.hydro.reedance.domain.lockedSinceMs
import com.hydro.reedance.domain.reminderDaysLeft
import com.hydro.reedance.domain.remainingParts
import com.hydro.reedance.domain.subscriptionStatus

/*
 * The subscription's own words (PREMIUM_ACCESS_ANDROID_FA.md §10): the status rows of the account tab's Premium card,
 * the lock text of installed Premium content, and the home reminder 3 days and 1 day before the end. Everything is
 * read from the evaluated envelope ([PremiumEntitlement.state]); nothing here locks or unlocks.
 */

internal fun subscriptionDate(ms: Long, fa: Boolean): String =
    JalaliText.date(JalaliDate.of(ms, java.time.ZoneId.systemDefault()), fa)

private fun subscriptionDateTime(ms: Long, fa: Boolean): String {
    val time = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
    return "${subscriptionDate(ms, fa)} · ${JalaliText.digits("%02d:%02d".format(time.hour, time.minute), fa)}"
}

/** "۱۹ روز و ۳ ساعت"; under a day "۵ ساعت و ۱۲ دقیقه". */
internal fun remainingText(parts: RemainingParts, fa: Boolean): String {
    fun n(value: Long) = JalaliText.digits(value.toString(), fa)
    return if(fa) {
        if(parts.underADay) "${n(parts.hours)} ساعت و ${n(parts.minutes)} دقیقه" else "${n(parts.days)} روز و ${n(parts.hours)} ساعت"
    } else {
        if(parts.underADay) "${parts.hours} h ${parts.minutes} min" else "${parts.days} days ${parts.hours} h"
    }
}

/** §10.1 "وضعیت". */
internal fun subscriptionStatusText(e: EntEvaluation?, fa: Boolean): String = when(subscriptionStatus(e)) {
    SubscriptionStatus.ACTIVE -> if(fa) "فعال" else "Active"
    SubscriptionStatus.EXPIRED -> if(fa) "تموم شده" else "Ended"
    SubscriptionStatus.REVOKED -> if(fa) "لغو شده" else "Cancelled"
    SubscriptionStatus.NONE -> if(fa) "اشتراک نداری" else "No subscription"
    SubscriptionStatus.NOT_STARTED -> e?.payload?.activeFromMs?.let { from ->
        if(fa) "از ${subscriptionDate(from, true)} فعال می‌شه" else "Starts on ${subscriptionDate(from, false)}"
    } ?: if(fa) "هنوز شروع نشده" else "Not started yet"
    SubscriptionStatus.OFFLINE_TOO_LONG -> if(fa) "برای ادامه یه بار به اینترنت وصل شو" else "Connect to the internet once to continue"
    SubscriptionStatus.UNVERIFIED -> if(fa) "اشتراک روی این گوشی تأیید نشد؛ به اینترنت وصل شو" else
        "Your subscription couldn't be confirmed on this phone; connect to the internet"
}

/** "۲ روز پیش" / "۳ ساعت پیش" / "همین الان", from the last envelope's server time. */
private fun agoText(fromMs: Long, nowMs: Long, fa: Boolean): String {
    val minutes = ((nowMs - fromMs).coerceAtLeast(0)) / 60_000L
    fun n(value: Long) = JalaliText.digits(value.toString(), fa)
    return when {
        minutes < 1 -> if(fa) "همین الان" else "just now"
        minutes < 60 -> if(fa) "${n(minutes)} دقیقه پیش" else "$minutes min ago"
        minutes < 24 * 60 -> if(fa) "${n(minutes / 60)} ساعت پیش" else "${minutes / 60} h ago"
        else -> if(fa) "${n(minutes / (24 * 60))} روز پیش" else "${minutes / (24 * 60)} days ago"
    }
}

/**
 * §10.1 under the Premium card's title: status, time left, end, purchases, total days, the periods (newest first), the
 * last check with the server and the clock warning. Rows the envelope doesn't have are left out.
 */
@Composable internal fun SubscriptionDetailRows() {
    val fa = LocalFa.current
    val state by PremiumEntitlement.state.collectAsStateWithLifecycle()
    val e = state
    val payload = e?.payload
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    @Composable fun row(label: String, value: String) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = small, color = muted)
            Text(value, Modifier.weight(1f), style = small)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // "Active" is already the card's badge; any other state says why.
        if(subscriptionStatus(e) != SubscriptionStatus.ACTIVE) Text(subscriptionStatusText(e, fa), style = small, fontWeight = FontWeight.Bold, color = muted)
        if(e?.active == true) row(tr("مونده:", "Left:"), remainingText(remainingParts(e.remainingMs), fa))
        if(payload != null && payload.expiresAtMs > 0) row(tr("پایان:", "Ends:"), subscriptionDateTime(payload.expiresAtMs, fa))
        if(payload != null && payload.subscriptionCount > 0) {
            row(tr("تعداد اشتراک:", "Purchases:"), tr("${appNumber(payload.subscriptionCount.toInt())} بار خرید", "${payload.subscriptionCount}"))
            row(tr("مجموع:", "In total:"), tr("${appNumber(payload.totalDays.toInt())} روز", "${payload.totalDays} days"))
        }
        payload?.periods?.sortedByDescending { it.startsAtMs }?.forEach { period ->
            Text(tr("${appNumber(period.days.toInt())} روز · ${subscriptionDate(period.startsAtMs, true)} تا ${subscriptionDate(period.endsAtMs, true)}",
                "${period.days} days · ${subscriptionDate(period.startsAtMs, false)} – ${subscriptionDate(period.endsAtMs, false)}"),
                style = small, color = muted)
        }
        if(e != null && payload != null) row(tr("آخرین تأیید:", "Last checked:"), agoText(payload.serverTimeMs, e.trustedNowMs, fa))
        if(e?.clockMovedBack == true) Text(tr(
            "ساعت گوشی عقب‌تر از زمان واقعیه. زمان اشتراک از آخرین زمان معتبر حساب می‌شه. برای درست شدنش، به اینترنت وصل شو.",
            "Your phone's clock is behind the real time. Your subscription is counted from the last trusted time. Connect to the internet to fix it."),
            style = small, color = MaterialTheme.colorScheme.error)
    }
}

/**
 * §10.2: the text for installed Premium content that is locked now — when the subscription ended (if the learner ever
 * had one) and that everything comes back with the same progress; otherwise just "get a subscription".
 */
@Composable internal fun lockedContentText(): String {
    val fa = LocalFa.current
    val state by PremiumEntitlement.state.collectAsStateWithLifecycle()
    val since = lockedSinceMs(state)
    return if(since != null) tr("اشتراکت ${subscriptionDate(since, true)} تموم شد. با تمدید، همهٔ درس‌ها، واژه‌ها و کارت‌های مرور این محتوا با همون پیشرفت برمی‌گردن.",
        "Your subscription ended on ${subscriptionDate(since, false)}. Renew and every lesson, word and review card of this content comes back with the same progress.")
    else if(fa) "برای باز کردن این محتوا اشتراک بگیر." else "Get a subscription to open this content."
}

private const val ReminderPrefs = "subscription_reminder"

/**
 * §10.3: on the home page, 3 days and again 1 day before the end, "your subscription ends in N days" with Renew. Closing
 * it hides that reminder (the 3-day one or the 1-day one) for this end date only.
 */
@Composable internal fun ExpiryReminderBanner(openPremium: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by PremiumEntitlement.state.collectAsStateWithLifecycle()
    val e = state ?: return
    val threshold = expiryReminderThreshold(e) ?: return
    val key = "${e.expiresAtMs}-$threshold"
    val prefs = remember(context) { context.getSharedPreferences(ReminderPrefs, Context.MODE_PRIVATE) }
    var closed by remember(key) { mutableStateOf(prefs.getBoolean(key, false)) }
    if(closed) return
    val days = reminderDaysLeft(e)
    Surface(modifier.fillMaxWidth(), shape = GroupedCardShape, color = UiTint.Amber.copy(alpha = .14f)) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(UiIcons.CrownFilled, null, Modifier.size(22.dp), tint = UiTint.Amber)
            Text(tr("اشتراکت ${appNumber(days.toInt())} روز دیگه تموم می‌شه", "Your subscription ends in $days ${if(days == 1L) "day" else "days"}"),
                Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            PressTextButton(openPremium, Modifier.heightIn(min = 48.dp)) { Text(tr("تمدید", "Renew"), fontWeight = FontWeight.Bold) }
            PressTextButton({ prefs.edit().putBoolean(key, true).apply(); closed = true }, Modifier.heightIn(min = 48.dp)) {
                Text(tr("بستن", "Close"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
