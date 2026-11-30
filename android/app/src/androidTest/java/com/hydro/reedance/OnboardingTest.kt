package com.hydro.reedance

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.hydro.reedance.data.Settings
import com.hydro.reedance.ui.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class OnboardingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun startCompletesSetupFromFirstSlideWithoutAdvancing() {
        var completed = 0
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false) {
                ReedanceTheme(Settings()) { OnboardingScreen { completed++ } }
            }
        }
        compose.onNodeWithText("1 of 4").assertExists()
        compose.onNodeWithText("Start").performClick()
        compose.runOnIdle { assertEquals(1, completed) }
        compose.onNodeWithText("1 of 4").assertExists()
    }
}
