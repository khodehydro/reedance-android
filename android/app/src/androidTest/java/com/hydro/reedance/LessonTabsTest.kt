package com.hydro.reedance

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.hydro.reedance.data.Settings
import com.hydro.reedance.ui.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LessonTabsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun modeSwitchesAndQuizUsesActionWhileOtherTabsHideModes() {
        var tab by mutableIntStateOf(0)
        var mode by mutableIntStateOf(0)
        var quizzes = 0
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true) {
                ReedanceTheme(Settings(language = "en")) {
                    LessonTabs(tab, { tab = it }, mode, { mode = it }, false, {}, { quizzes++ })
                }
            }
        }
        compose.onNodeWithText("Lyrics: Original").performClick()
        compose.onNodeWithText("Lyrics: Line by line").assertExists()
        // The story tile is gone with Studio 1.0.76: the song page has no story action any more.
        compose.onNodeWithText("Story").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, mode) }
        compose.onNodeWithText("Quiz").performClick()
        compose.runOnIdle { assertEquals(1, quizzes); assertEquals(0, tab) }
        compose.onNodeWithText("Sentences & expressions").performClick()
        compose.onNodeWithText("Lyrics: Line by line").assertDoesNotExist()
        compose.onNodeWithText("Lyrics").performClick()
        compose.onNodeWithText("Lyrics: Line by line").assertExists()
    }
    @Test fun autoScrollKeepsItsSlotButIsDisabledInSingleView() {
        var single by mutableStateOf(false)
        var autoScroll by mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true) {
                ReedanceTheme(Settings(language = "en")) {
                    LessonTabs(0, {}, 0, {}, single, { single = !single }, {},
                        compact = true, autoScroll = autoScroll, onAutoScroll = { autoScroll = it })
                }
            }
        }
        val toggle = compose.onNodeWithContentDescription("Auto-scroll lyrics")
        toggle.assertIsOn().performClick()
        toggle.assertIsOff()
        compose.onNodeWithContentDescription("Show single lyric").performClick()
        toggle.assertIsNotEnabled()
        compose.onNodeWithContentDescription("Show lyrics list").performClick()
        toggle.assertIsEnabled().assertIsOff()
    }
}
