package com.hydro.reedance

import androidx.compose.ui.unit.LayoutDirection
import com.hydro.reedance.ui.mainTabAfterSwipe
import com.hydro.reedance.ui.explorePageForMainSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainTabSwipeTest {
    @Test fun swipesMoveOneTabAndDoNotWrap() {
        assertEquals("explore", mainTabAfterSwipe("home", true, LayoutDirection.Ltr))
        assertEquals("reeview", mainTabAfterSwipe("explore", true, LayoutDirection.Ltr))
        assertEquals("study", mainTabAfterSwipe("reeview", true, LayoutDirection.Ltr))
        assertEquals("reeview", mainTabAfterSwipe("study", false, LayoutDirection.Ltr))
        assertEquals("explore", mainTabAfterSwipe("reeview", false, LayoutDirection.Ltr))
        assertEquals("account", mainTabAfterSwipe("study", true, LayoutDirection.Ltr)) // the account tab comes after Learn
        assertEquals("study", mainTabAfterSwipe("account", false, LayoutDirection.Ltr))
        assertNull(mainTabAfterSwipe("account", true, LayoutDirection.Ltr))
        assertNull(mainTabAfterSwipe("home", false, LayoutDirection.Ltr))
        assertNull(mainTabAfterSwipe("library", true, LayoutDirection.Ltr))
    }

    @Test fun persianLayoutMirrorsSwipeDirection() {
        assertEquals("explore", mainTabAfterSwipe("home", false, LayoutDirection.Rtl))
        assertEquals("home", mainTabAfterSwipe("explore", true, LayoutDirection.Rtl))
    }
    @Test fun exploreOnlyExitsAfterReachingTheMatchingEdge() {
        assertEquals(1, explorePageForMainSwipe("explore", "reeview", 0))
        assertNull(explorePageForMainSwipe("explore", "reeview", 1))
        assertEquals(0, explorePageForMainSwipe("explore", "home", 1))
        assertNull(explorePageForMainSwipe("explore", "home", 0))
        assertEquals(0, explorePageForMainSwipe("home", "explore", 1))
        assertEquals(1, explorePageForMainSwipe("reeview", "explore", 0))
        assertNull(explorePageForMainSwipe("study", "explore", 0)) // Learn is no longer Explore's neighbour
    }
}
