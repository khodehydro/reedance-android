package com.hydro.reedance

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.hydro.reedance.data.Settings
import com.hydro.reedance.ui.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class StudyHubTest {
    @get:Rule val compose = createComposeRule()

    @Test fun eachRowOpensItsOwnDestination() {
        val opened = mutableListOf<String>()
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false) {
                ReedanceTheme(Settings()) { StudyHubScreen("en") { opened.add(it) } }
            }
        }
        listOf("Leitner", "Gym", "SpellPad", "504 Words", "1100 Words", "4000 Words", "Game", "Library").forEach { compose.onNodeWithText(it).performScrollTo().performClick() }
        compose.onNodeWithText("Stories").performScrollTo().performClick()
        compose.onNodeWithText("ReeTalk").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("review", "gym", "spelling", "words504", "words1100", "words4000", "game", "library", "stories", "dialogues"), opened) }
    }
}
