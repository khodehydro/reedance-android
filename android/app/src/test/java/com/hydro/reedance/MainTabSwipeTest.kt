package com.hydro.reedance

import androidx.compose.ui.unit.LayoutDirection
import com.hydro.reedance.ui.mainTabAfterSwipe
import com.hydro.reedance.ui.explorePageForMainSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainTabSwipeTest {
    // The bar's order: Explore, ReeView, Home (in the middle), Learn, Account.
    @Test fun swipesMoveOneTabAndDoNotWrap() {
        assertEquals("reeview", mainTabAfterSwipe("explore", true, LayoutDirection.Ltr))
        assertEquals("home", mainTabAfterSwipe("reeview", true, LayoutDirection.Ltr))
        assertEquals("study", mainTabAfterSwipe("home", true, LayoutDirection.Ltr))
        assertEquals("account", mainTabAfterSwipe("study", true, LayoutDirection.Ltr))
        assertEquals("study", mainTabAfterSwipe("account", false, LayoutDirection.Ltr))
        assertEquals("home", mainTabAfterSwipe("study", false, LayoutDirection.Ltr))
        assertEquals("reeview", mainTabAfterSwipe("home", false, LayoutDirection.Ltr))
        assertEquals("explore", mainTabAfterSwipe("reeview", false, LayoutDirection.Ltr))
        assertNull(mainTabAfterSwipe("account", true, LayoutDirection.Ltr))
        assertNull(mainTabAfterSwipe("explore", false, LayoutDirection.Ltr))
        assertNull(mainTabAfterSwipe("library", true, LayoutDirection.Ltr))
    }

    @Test fun persianLayoutMirrorsSwipeDirection() {
        assertEquals("study", mainTabAfterSwipe("home", false, LayoutDirection.Rtl))
        assertEquals("reeview", mainTabAfterSwipe("home", true, LayoutDirection.Rtl))
    }

    @Test fun exploreOnlyExitsAfterReachingTheMatchingEdge() {
        assertEquals(1, explorePageForMainSwipe("explore", "reeview", 0))
        assertNull(explorePageForMainSwipe("explore", "reeview", 1))
        assertEquals(1, explorePageForMainSwipe("reeview", "explore", 0))
        assertNull(explorePageForMainSwipe("home", "explore", 1)) // Home is no longer Explore's neighbour
        assertNull(explorePageForMainSwipe("study", "explore", 0))
    }
}
