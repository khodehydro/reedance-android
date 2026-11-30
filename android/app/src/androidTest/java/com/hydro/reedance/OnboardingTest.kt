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

    @Test fun continueAdvancesThroughAllPagesAndFinalButtonCompletesSetup() {
        var completed = 0
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true) {
                ReedanceTheme(Settings()) { OnboardingScreen { completed++ } }
            }
        }
        val initialButtonBounds = compose.onNodeWithText("Continue").getUnclippedBoundsInRoot()
        for (step in 1..3) {
            compose.onNodeWithText("$step of 4").assertExists()
            val button = compose.onNodeWithText("Continue")
            assertEquals(initialButtonBounds, button.getUnclippedBoundsInRoot())
            button.performClick()
        }
        compose.onNodeWithText("4 of 4").assertExists()
        compose.runOnIdle { assertEquals(0, completed) }
        val finalButton = compose.onNodeWithText("Start learning")
        assertEquals(initialButtonBounds, finalButton.getUnclippedBoundsInRoot())
        finalButton.performClick()
        compose.runOnIdle { assertEquals(1, completed) }
    }
}
