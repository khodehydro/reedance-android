package com.hydro.reedance.account

import kotlinx.coroutines.flow.StateFlow

/** A signed-in user. [phone] is the canonical Iranian mobile number (`09XXXXXXXXX`). */
internal data class AccountSession(
    val userId: String,
    val phone: String,
    val token: String,
    val createdAtMs: Long,
    /** The invite code given when the account was made, if any. */
    val inviteCode: String? = null,
    /** True when this sign-in made the account (first time with this number). */
    val newAccount: Boolean = false,
)

/**
 * A one-time code on its way to [phone]. [testCode] is only set by the test repository (no SMS is sent yet):
 * the sign-in page shows it so the flow can be tried end to end.
 */
internal data class OtpChallenge(
    val id: String,
    val phone: String,
    val codeLength: Int,
    val expiresAtMs: Long,
    /** No new code before this time. */
    val resendAtMs: Long,
    val testCode: String? = null,
)

internal enum class AccountError { INVALID_PHONE, INVALID_INVITE, TOO_MANY_REQUESTS, WRONG_CODE, CODE_EXPIRED, TOO_MANY_ATTEMPTS, NETWORK }

internal class AccountException(val error: AccountError, val attemptsLeft: Int? = null, val retryAtMs: Long? = null) : Exception(error.name)

/**
 * Sign-in with an Iranian mobile number and a one-time SMS code. [LocalTestAccountRepository] runs the whole flow on
 * the device until the server is ready; a server implementation replaces it behind this interface without touching
 * the UI (requestCode → SMS, verify → session token).
 */
internal interface AccountRepository {
    /** True while sign-in is a device-only test (shown as a notice, and the code is shown instead of sent). */
    val isTest: Boolean
    val session: StateFlow<AccountSession?>
    /** Sends a code to [phone] (canonical, see [normalizeIranMobile]). */
    suspend fun requestCode(phone: String): OtpChallenge
    /** Checks [code]; on success signs in (making the account the first time, with the optional [inviteCode]). */
    suspend fun verify(challenge: OtpChallenge, code: String, inviteCode: String?): AccountSession
    /** The signed-in user's own invite code and how many people joined with it (and how many of them are confirmed). */
    suspend fun inviteStats(session: AccountSession): InviteStats
    fun signOut()
}

/**
 * The user's own invite code ([code], shared with friends), how many accounts were made with it ([invited]) and how
 * many of those are confirmed ([confirmed]: installed Reedance and verified their number; the server decides). Each
 * confirmed invite is a successful one and gives the inviter [com.hydro.reedance.domain.InviteRewardDays] days of
 * Premium, added after what is left ([com.hydro.reedance.domain.extendInviteReward]); [rewardUntilMs] is the end the
 * server computed (null: none earned or none left).
 */
internal data class InviteStats(val code: String, val invited: Int, val confirmed: Int, val rewardUntilMs: Long? = null) {
    val rewardDays: Int get() = com.hydro.reedance.domain.inviteRewardDays(confirmed)
}

/** Reads the invite stats and passes the server's reward end to [com.hydro.reedance.domain.PremiumEntitlement]. */
internal suspend fun AccountRepository.refreshInvites(session: AccountSession): InviteStats =
    inviteStats(session).also { com.hydro.reedance.domain.PremiumEntitlement.updateFromVerifiedInviteReward(it.rewardUntilMs) }

private const val InviteAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" // no 0/O or 1/I: easy to read and type

/**
 * Each user's own invite code: `RD` and 6 characters made from the user id, so it never changes for an account.
 * A valid [normalizeInviteCode] code (8 letters and digits).
 */
internal fun personalInviteCode(userId: String): String {
    var hash = -0x340d631b7bdddcdbL // FNV-1a 64
    for(byte in userId.toByteArray()) { hash = hash xor (byte.toLong() and 0xff); hash *= 0x100000001b3L }
    return "RD" + (0 until 6).joinToString("") { InviteAlphabet[((hash ushr (it * 5)) and 31).toInt()].toString() }
}

private const val PersianDigits = "۰۱۲۳۴۵۶۷۸۹"
private const val ArabicDigits = "٠١٢٣٤٥٦٧٨٩"

/** Persian and Arabic-Indic digits to ASCII; everything else unchanged. */
internal fun asciiDigits(text: String): String = buildString(text.length) {
    for(c in text) append(when {
        c in PersianDigits -> '0' + PersianDigits.indexOf(c)
        c in ArabicDigits -> '0' + ArabicDigits.indexOf(c)
        else -> c
    })
}

/**
 * An Iranian mobile number as `09XXXXXXXXX`, or `null`. Accepts Persian digits, spaces, dashes and brackets, and the
 * forms 09…, 9…, +989…, 00989…, 989…. Mobile prefixes: 090x, 091x, 092x, 093x, 094x, 099x (MCI, Irancell, Rightel…).
 */
internal fun normalizeIranMobile(input: String): String? {
    val digits = asciiDigits(input).filterNot { it == ' ' || it == '-' || it == '(' || it == ')' || it == '\u200c' || it == '\u200f' || it == '\u200e' }
    val plain = digits.removePrefix("+")
    if(plain.any { !it.isDigit() }) return null
    val national = when {
        plain.startsWith("0098") -> plain.removePrefix("0098")
        plain.startsWith("98") && plain.length == 12 -> plain.removePrefix("98")
        plain.startsWith("0") -> plain.removePrefix("0")
        else -> plain
    }
    return if(Regex("9[0-49]\\d{8}").matches(national)) "0$national" else null
}

/** Digits typed so far for the national part (no leading 0 / +98), at most 10: what the phone field keeps. */
internal fun phoneFieldDigits(input: String): String {
    var digits = asciiDigits(input).filter { it.isDigit() }
    digits = when {
        digits.startsWith("0098") -> digits.removePrefix("0098")
        digits.startsWith("98") && digits.length > 10 -> digits.removePrefix("98")
        digits.startsWith("0") -> digits.removePrefix("0")
        else -> digits
    }
    return digits.take(10)
}

/** `912 345 6789` while typing (grouped 3-3-4). */
internal fun groupPhoneDigits(digits: String): String = buildString {
    digits.forEachIndexed { index, c -> if(index == 3 || index == 6) append(' '); append(c) }
}

/** `0912 345 6789` for display; Persian digits when [fa]. */
internal fun displayPhone(phone: String, fa: Boolean): String {
    val grouped = if(phone.length == 11) "${phone.substring(0, 4)} ${phone.substring(4, 7)} ${phone.substring(7)}" else phone
    return if(fa) grouped.map { if(it in '0'..'9') PersianDigits[it - '0'] else it }.joinToString("") else grouped
}

/** The operator of a canonical number, for a hint under the field; `null` when unknown. */
internal fun iranOperator(phone: String): Pair<String, String>? {
    if(phone.length < 4) return null
    val prefix = phone.substring(0, 4)
    return when {
        prefix.startsWith("091") || prefix in setOf("0990", "0991", "0992", "0993", "0994") -> "همراه اول" to "MCI"
        prefix.startsWith("093") || prefix.startsWith("090") || prefix == "0941" -> "ایرانسل" to "Irancell"
        prefix.startsWith("092") -> "رایتل" to "Rightel"
        else -> null
    }
}

/** An invite code: letters and digits only, upper case, 4…16 characters; blank → no code; `null` when malformed. */
internal fun normalizeInviteCode(input: String): String? {
    val code = asciiDigits(input).trim().uppercase().filterNot { it == ' ' || it == '-' }
    if(code.isEmpty()) return ""
    return code.takeIf { it.length in 4..16 && it.all { c -> c in 'A'..'Z' || c in '0'..'9' } }
}
