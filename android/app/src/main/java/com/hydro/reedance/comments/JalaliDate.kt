package com.hydro.reedance.comments

import java.time.Instant
import java.time.ZoneId

/** A Solar Hijri (Shamsi) calendar date. [month] is 1..12. */
internal data class JalaliDate(val year: Int, val month: Int, val day: Int) {
    companion object {
        /** Gregorian → Jalali (the arithmetic of jalaali-js; exact for 1600–2600 CE, well past the app's lifetime). */
        fun fromGregorian(gy: Int, gm: Int, gd: Int): JalaliDate {
            val monthStart = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
            val gy2 = if(gm > 2) gy + 1 else gy
            var days = 355666 + 365 * gy + (gy2 + 3) / 4 - (gy2 + 99) / 100 + (gy2 + 399) / 400 + gd + monthStart[gm - 1]
            var jy = -1595 + 33 * (days / 12053)
            days %= 12053
            jy += 4 * (days / 1461)
            days %= 1461
            if(days > 365) {
                jy += (days - 1) / 365
                days = (days - 1) % 365
            }
            return if(days < 186) JalaliDate(jy, 1 + days / 31, 1 + days % 31)
            else JalaliDate(jy, 7 + (days - 186) / 30, 1 + (days - 186) % 30)
        }

        fun of(epochMs: Long, zone: ZoneId): JalaliDate {
            val date = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
            return fromGregorian(date.year, date.monthValue, date.dayOfMonth)
        }
    }
}

internal object JalaliText {
    private val monthsFa = listOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")
    private val monthsEn = listOf("Farvardin", "Ordibehesht", "Khordad", "Tir", "Mordad", "Shahrivar", "Mehr", "Aban", "Azar", "Dey", "Bahman", "Esfand")
    private const val PersianDigits = "۰۱۲۳۴۵۶۷۸۹"

    fun digits(value: String, fa: Boolean): String =
        if(!fa) value else value.map { if(it in '0'..'9') PersianDigits[it - '0'] else it }.joinToString("")
    fun digits(value: Int, fa: Boolean): String = digits(value.toString(), fa)

    fun month(month: Int, fa: Boolean): String = (if(fa) monthsFa else monthsEn)[month - 1]

    /** "۱۰ آذر ۱۴۰۵" / "10 Azar 1405"; without the year when [withYear] is false. */
    fun date(date: JalaliDate, fa: Boolean, withYear: Boolean = true): String {
        val text = "${digits(date.day, fa)} ${month(date.month, fa)}"
        return if(withYear) "$text ${digits(date.year, fa)}" else text
    }
}

/** How a comment's time is written; chosen by [CommentsConfig.dateStyle]. */
internal enum class CommentDateStyle(val key: String) {
    /** "۵ دقیقه پیش" for the last week, then the Shamsi date. */
    RELATIVE("relative"),
    /** Always the Shamsi date. */
    DATE("date"),
    /** The Shamsi date and the time, "۱۰ آذر ۱۴۰۵، ۱۴:۳۰". */
    DATE_TIME("datetime");

    companion object { fun parse(value: String?) = entries.firstOrNull { it.key == value } ?: RELATIVE }
}

/** The visible date of a comment written at [createdAtMs], seen at [nowMs]. Shamsi in both interface languages. */
internal fun commentDateLabel(createdAtMs: Long, nowMs: Long, fa: Boolean, style: CommentDateStyle = CommentDateStyle.RELATIVE,
    zone: ZoneId = ZoneId.systemDefault()): String {
    val minutes = (nowMs - createdAtMs).coerceAtLeast(0) / 60_000
    if(style == CommentDateStyle.RELATIVE && minutes < 7 * 24 * 60) return when {
        minutes < 1 -> if(fa) "همین حالا" else "Just now"
        minutes < 60 -> if(fa) "${JalaliText.digits(minutes.toInt(), true)} دقیقه پیش" else "${minutes}m ago"
        minutes < 24 * 60 -> (minutes / 60).toInt().let { if(fa) "${JalaliText.digits(it, true)} ساعت پیش" else "${it}h ago" }
        else -> (minutes / (24 * 60)).toInt().let { if(fa) "${JalaliText.digits(it, true)} روز پیش" else "${it}d ago" }
    }
    val date = JalaliDate.of(createdAtMs, zone)
    val sameYear = date.year == JalaliDate.of(nowMs, zone).year
    val text = JalaliText.date(date, fa, withYear = !sameYear || style != CommentDateStyle.RELATIVE)
    if(style != CommentDateStyle.DATE_TIME) return text
    val time = Instant.ofEpochMilli(createdAtMs).atZone(zone)
    val clock = JalaliText.digits(String.format(java.util.Locale.ROOT, "%02d:%02d", time.hour, time.minute), fa)
    return if(fa) "$text، $clock" else "$text, $clock"
}

/** The full date for TalkBack, whatever the visible style. */
internal fun commentDateDescription(createdAtMs: Long, fa: Boolean, zone: ZoneId = ZoneId.systemDefault()): String =
    commentDateLabel(createdAtMs, createdAtMs, fa, CommentDateStyle.DATE_TIME, zone)
