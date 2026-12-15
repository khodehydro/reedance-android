package com.hydro.reedance

import androidx.compose.ui.unit.LayoutDirection
import com.hydro.reedance.ui.mainTabAfterSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainTabSwipeTest {
    // The bar's order: Player, ReeView, Home (in the middle), Learn, Account. Explore is a page of its own, not a tab.
    @Test fun swipesMoveOneTabAndDoNotWrap() {
        assertEquals("reeview", mainTabAfterSwipe("player", true, LayoutDirection.Ltr))
        assertEquals("home", mainTabAfterSwipe("reeview", true, LayoutDirection.Ltr))
        assertEquals("study", mainTabAfterSwipe("home", true, LayoutDirection.Ltr))
        assertEquals("account", mainTabAfterSwipe("study", true, LayoutDirection.Ltr))
        assertEquals("study", mainTabAfterSwipe("account", false, LayoutDirection.Ltr))
        assertEquals("home", mainTabAfterSwipe("study", false, LayoutDirection.Ltr))
        assertEquals("reeview", mainTabAfterSwipe("home", false, LayoutDirection.Ltr))
        assertEquals("player", mainTabAfterSwipe("reeview", false, LayoutDirection.Ltr))
        assertNull(mainTabAfterSwipe("account", true, LayoutDirection.Ltr))
        assertNull(mainTabAfterSwipe("player", false, LayoutDirection.Ltr))
        assertNull(mainTabAfterSwipe("library", true, LayoutDirection.Ltr))
    }

    @Test fun persianLayoutMirrorsSwipeDirection() {
        assertEquals("study", mainTabAfterSwipe("home", false, LayoutDirection.Rtl))
        assertEquals("reeview", mainTabAfterSwipe("home", true, LayoutDirection.Rtl))
    }

    @Test fun exploreIsNotATab() {
        assertNull(mainTabAfterSwipe("explore", true, LayoutDirection.Ltr))
        assertNull(mainTabAfterSwipe("explore", false, LayoutDirection.Ltr))
    }
}
