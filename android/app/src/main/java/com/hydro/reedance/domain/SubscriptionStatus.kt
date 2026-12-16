package com.hydro.reedance.domain

/**
 * What the subscription page, the lock sheet and the home reminder show (PREMIUM_ACCESS_ANDROID_FA.md §10), read only
 * from the evaluated envelope ([PremiumEntitlement.state]). Reminders never lock anything: the lock is `evaluate`'s.
 */
enum class SubscriptionStatus { ACTIVE, EXPIRED, REVOKED, NONE, NOT_STARTED, OFFLINE_TOO_LONG, UNVERIFIED }

/** §10.1 "وضعیت", by `reason`. */
fun subscriptionStatus(e: EntEvaluation?): SubscriptionStatus = when {
    e == null -> SubscriptionStatus.NONE
    e.active -> SubscriptionStatus.ACTIVE
    else -> when(e.reason) {
        "expired" -> SubscriptionStatus.EXPIRED
        "not-active" -> if(e.payload?.status == "revoked") SubscriptionStatus.REVOKED else SubscriptionStatus.EXPIRED
        "none", "no-entitlement" -> SubscriptionStatus.NONE
        "not-started" -> SubscriptionStatus.NOT_STARTED
        "offline-too-long" -> SubscriptionStatus.OFFLINE_TOO_LONG
        else -> SubscriptionStatus.UNVERIFIED // other-device, bad-signature, unknown-key, malformed, older
    }
}

/** A span split for "۱۹ روز و ۳ ساعت" (a day or more) or "۵ ساعت و ۱۲ دقیقه" (under 24 hours). */
data class RemainingParts(val days: Long, val hours: Long, val minutes: Long) {
    val underADay: Boolean get() = days == 0L
}

fun remainingParts(ms: Long): RemainingParts {
    val minutes = ms.coerceAtLeast(0) / 60_000L
    return RemainingParts(minutes / (24 * 60), minutes / 60 % 24, minutes % 60)
}

private const val DayMs = 86_400_000L

/**
 * §10.3: the in-app reminder on the home page — 3 days before the end, then again 1 day before. The number is the
 * threshold (3 or 1); null when no reminder is due (not active, or more than three days left).
 */
fun expiryReminderThreshold(e: EntEvaluation?): Int? = when {
    e == null || !e.active -> null
    e.remainingMs <= DayMs -> 1
    e.remainingMs <= 3 * DayMs -> 3
    else -> null
}

/** Whole days left for the reminder line ("۳ روز دیگه"); a part of a day counts as one. */
fun reminderDaysLeft(e: EntEvaluation): Long = ((e.remainingMs + DayMs - 1) / DayMs).coerceAtLeast(1)

/** §10.2: the lock sheet says when the subscription ended if the learner ever had one; null when never subscribed. */
fun lockedSinceMs(e: EntEvaluation?): Long? =
    e?.payload?.takeIf { it.subscriptionCount > 0 && subscriptionStatus(e) == SubscriptionStatus.EXPIRED }?.expiresAtMs?.takeIf { it > 0 }
