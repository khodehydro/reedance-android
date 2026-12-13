package com.hydro.reedance

import com.hydro.reedance.comments.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class CommentsTest {
    private val tehran = ZoneId.of("Asia/Tehran")
    private fun at(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0) =
        LocalDateTime.of(y, m, d, h, min).atZone(tehran).toInstant().toEpochMilli()

    @Test fun gregorianToJalaliMatchesKnownDates() {
        assertEquals(JalaliDate(1405, 9, 10), JalaliDate.fromGregorian(2026, 12, 1))
        assertEquals(JalaliDate(1404, 1, 1), JalaliDate.fromGregorian(2025, 3, 21))
        assertEquals(JalaliDate(1403, 1, 1), JalaliDate.fromGregorian(2024, 3, 20))
        // 1403 is a leap year: Esfand has 30 days.
        assertEquals(JalaliDate(1403, 12, 30), JalaliDate.fromGregorian(2025, 3, 20))
        assertEquals(JalaliDate(1399, 10, 11), JalaliDate.fromGregorian(2020, 12, 31))
        assertEquals(JalaliDate(1405, 6, 31), JalaliDate.fromGregorian(2026, 9, 22))
        assertEquals(JalaliDate(1405, 7, 1), JalaliDate.fromGregorian(2026, 9, 23))
    }

    @Test fun dateLabelsAreRelativeForAWeekThenShamsiInBothLanguages() {
        val now = at(2026, 12, 1, 18, 0)
        assertEquals("همین حالا", commentDateLabel(now - 20_000, now, true, zone = tehran))
        assertEquals("۵ دقیقه پیش", commentDateLabel(now - 5 * 60_000, now, true, zone = tehran))
        assertEquals("5m ago", commentDateLabel(now - 5 * 60_000, now, false, zone = tehran))
        assertEquals("۳ ساعت پیش", commentDateLabel(now - 3 * 3_600_000, now, true, zone = tehran))
        assertEquals("۲ روز پیش", commentDateLabel(now - 2 * 86_400_000, now, true, zone = tehran))
        // Older than a week: Shamsi date, year only when it differs.
        assertEquals("۱ آبان", commentDateLabel(at(2026, 10, 23), now, true, zone = tehran))
        assertEquals("1 Aban", commentDateLabel(at(2026, 10, 23), now, false, zone = tehran))
        assertEquals("۲۰ اسفند ۱۴۰۴", commentDateLabel(at(2026, 3, 11), now, true, zone = tehran))
        // Other styles always show the date (with the year), optionally the time.
        assertEquals("۱۰ آذر ۱۴۰۵", commentDateLabel(now - 60_000, now, true, CommentDateStyle.DATE, tehran))
        assertEquals("۱۰ آذر ۱۴۰۵، ۱۷:۵۹", commentDateLabel(now - 60_000, now, true, CommentDateStyle.DATE_TIME, tehran))
        assertEquals("10 Azar 1405, 17:59", commentDateLabel(now - 60_000, now, false, CommentDateStyle.DATE_TIME, tehran))
        // A clock that is slightly behind never shows a negative age.
        assertEquals("همین حالا", commentDateLabel(now + 30_000, now, true, zone = tehran))
    }

    @Test fun configParsesSwitchesKeepsDefaultsAndRejectsBadValues() {
        val defaults = CommentsConfig()
        assertEquals(defaults, CommentsConfig.parse("{}"))
        assertEquals(defaults, CommentsConfig.parse("not json"))
        val hidden = CommentsConfig.parse("""{ "showDates": false, "dateStyle": "datetime", "showLikeCounts": false,
            "sections": { "reetalk": false }, "maxLength": 3, "visibleReplies": 0, "future": 1 }""")
        assertFalse(hidden.showDates)
        assertEquals(CommentDateStyle.DATE_TIME, hidden.dateStyle)
        assertFalse(hidden.showLikeCounts)
        assertEquals(defaults.maxLength, hidden.maxLength) // out of range → default
        assertEquals(0, hidden.visibleReplies)
        assertTrue(hidden.enabledFor(CommentThreadKind.SONG))
        assertFalse(hidden.enabledFor(CommentThreadKind.REETALK))
        assertTrue(hidden.enabledFor(CommentThreadKind.REEVIEW))
        assertFalse(CommentsConfig.parse("""{ "sections": { "reeview": false } }""").enabledFor(CommentThreadKind.REEVIEW))
        assertEquals("reeview:en-iyanu-the-war-of-twin-princes", CommentThread(CommentThreadKind.REEVIEW, "en-iyanu-the-war-of-twin-princes").key)
        assertFalse(CommentsConfig.parse("""{ "enabled": false }""").enabledFor(CommentThreadKind.SONG))
        assertEquals(CommentDateStyle.RELATIVE, CommentsConfig.parse("""{ "dateStyle": "weird" }""").dateStyle)
    }

    @Test fun textAndNamesAreNormalizedAndLimited() {
        assertEquals("سلام دنیا\n\nخط بعد", normalizeCommentText("  سلام    دنیا \n\n\n\n خط بعد  "))
        assertNull(normalizeCommentText("   "))
        assertNull(normalizeCommentText("a"))
        assertNull(normalizeCommentText("x".repeat(501)))
        assertEquals(500, normalizeCommentText("x".repeat(500))!!.length)
        assertEquals("Sara A", normalizeCommentName("  Sara   A "))
        assertNull(normalizeCommentName("S"))
        assertNull(normalizeCommentName("x".repeat(25)))
        assertEquals("SA", commentInitials("sara ahmadi"))
        assertEquals("ن", commentInitials("نگار"))
        assertEquals("?", commentInitials("  "))
    }

    private fun c(id: String, at: Long, likes: Int = 0, parent: String? = null) =
        Comment(id, "song:x", parent, "a", "A", "t", at, likes)

    @Test fun arrangeSortsRootsAndKeepsRepliesChronological() {
        val list = listOf(c("old", 1, likes = 9), c("new", 5, likes = 1), c("mid", 3, likes = 9),
            c("r2", 8, parent = "old"), c("r1", 6, parent = "old"), c("orphan", 7, parent = "gone"))
        val newest = arrangeComments(list, CommentSort.NEWEST)
        assertEquals(listOf("new", "mid", "old"), newest.map { it.root.id })
        assertEquals(listOf("r1", "r2"), newest.last().replies.map { it.id })
        assertEquals(listOf("mid", "old", "new"), arrangeComments(list, CommentSort.TOP).map { it.root.id })
    }

    @Test fun localStateLikesReportsDeletesSeedsAndRoundTrips() {
        val root = StoredComment("1", "song:x", null, "me", "Me", "hi", 10, 2)
        val reply = StoredComment("2", "song:x", "1", "you", "You", "yo", 20, 0, replyToName = "Me")
        var state = LocalCommentState().add(root).add(reply)
        state = state.setLiked("1", true)
        assertEquals(3, state.comments[0].likeCount)
        assertEquals(state, state.setLiked("1", true)) // idempotent
        state = state.setLiked("1", false).setLiked("2", false)
        assertEquals(2, state.comments[0].likeCount)
        assertEquals(0, state.comments[1].likeCount)
        state = state.report("2", CommentReportReason.SPAM)
        val shown = state.thread("song:x").map { it.toComment("me") }
        assertTrue(shown[0].mine && !shown[1].mine && shown[1].reportedByMe && shown[1].replyToName == "Me")
        assertEquals(state, LocalCommentState.parse(state.toJson()))
        assertEquals(LocalCommentState(), LocalCommentState.parse("{broken"))
        // Deleting a top-level comment removes its replies.
        assertTrue(state.delete("1").comments.isEmpty())
        assertEquals(1, state.delete("2").comments.size)
        // Samples are added once per thread, even after they were deleted.
        val samples = sampleComments("song:x", 1_000_000_000L)
        val seeded = LocalCommentState().seed("song:x", samples)
        assertEquals(samples.size, seeded.comments.size)
        assertEquals(seeded, seeded.seed("song:x", samples))
        assertTrue(seeded.delete(samples[0].id).seed("song:x", samples).comments.none { it.id == samples[0].id })
    }

    @Test fun samplesAreDeterministicOneLevelAndInThePast() {
        val now = 2_000_000_000_000L
        val a = sampleComments("reetalk:en-t01-s01", now)
        assertEquals(a, sampleComments("reetalk:en-t01-s01", now))
        val ids = a.map { it.id }.toSet()
        assertEquals(a.size, ids.size)
        val roots = a.filter { it.parentId == null }.map { it.id }.toSet()
        assertTrue(a.all { it.parentId == null || it.parentId in roots })
        assertTrue(a.all { it.createdAtMs < now })
        assertTrue(a.all { it.parentId == null || it.createdAtMs > a.first { r -> r.id == it.parentId }.createdAtMs })
    }

    @Test fun lyricLineQuoteRoundTripsAsPlainText() {
        val text = quoteCommentText("  The sun   goes\tdown  ", "این خط خیلی قشنگه")
        assertEquals("> The sun goes down\nاین خط خیلی قشنگه", text)
        assertEquals(QuotedComment("The sun goes down", "این خط خیلی قشنگه"), splitCommentQuote(text))
        // No quote: the text is unchanged and parses back without one.
        assertEquals("سلام", quoteCommentText(null, "سلام"))
        assertEquals("سلام", quoteCommentText("   ", "سلام"))
        assertEquals(QuotedComment(null, "سلام\n> نه"), splitCommentQuote("سلام\n> نه"))
        assertEquals(QuotedComment(null, ">no space"), splitCommentQuote(">no space"))
        assertEquals(QuotedComment("only quote", ""), splitCommentQuote("> only quote"))
        // A multi-line body keeps its lines; the quote is only the first line.
        assertEquals(QuotedComment("line", "a\n\nb"), splitCommentQuote("> line\na\n\nb"))
    }

    @Test fun longQuotesAreCutOnCodePoints() {
        val long = "😀".repeat(MAX_COMMENT_QUOTE + 10)
        val cut = cleanCommentQuote(long)!!
        assertEquals(MAX_COMMENT_QUOTE, cut.codePointCount(0, cut.length))
        assertTrue(cut.endsWith("…"))
        assertEquals("a > b", cleanCommentQuote("> a > b"))
        assertNull(cleanCommentQuote(" \n "))
        assertEquals(cleanCommentQuote("Hello  world"), splitCommentQuote(quoteCommentText("Hello\nworld", "x")).quote)
    }
}
