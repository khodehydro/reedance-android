package com.hydro.reedance

import com.hydro.reedance.data.NoticeKind
import com.hydro.reedance.data.Notices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The banner queue (data/Notices.kt): in order, one per text, at most four waiting. */
class NoticesTest {
    @Before fun clear() { Notices.queue.value.forEach { Notices.done(it.id) } }

    @Test fun noticesWaitInOrderAndLeaveWhenDone() {
        Notices.show("یک / One", NoticeKind.SUCCESS)
        Notices.show("دو / Two", NoticeKind.ERROR)
        assertEquals(listOf("یک / One", "دو / Two"), Notices.queue.value.map { it.text })
        assertEquals(listOf(NoticeKind.SUCCESS, NoticeKind.ERROR), Notices.queue.value.map { it.kind })
        Notices.done(Notices.queue.value.first().id)
        assertEquals(listOf("دو / Two"), Notices.queue.value.map { it.text })
    }

    @Test fun theSameTextAgainRestartsItInsteadOfASecondBanner() {
        Notices.show("کپی شد / Copied", NoticeKind.SUCCESS)
        val first = Notices.queue.value.single()
        Notices.show("  کپی شد / Copied ", NoticeKind.SUCCESS)
        val again = Notices.queue.value.single()
        assertEquals(first.id, again.id)
        assertEquals(first.repeat + 1, again.repeat)
    }

    @Test fun blankTextIsIgnoredAndAtMostFourWait() {
        Notices.show("   ")
        assertTrue(Notices.queue.value.isEmpty())
        for(i in 1..6) Notices.show("پیام $i / Message $i")
        assertEquals((3..6).map { "پیام $it / Message $it" }, Notices.queue.value.map { it.text })
    }
}
