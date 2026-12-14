package com.hydro.reedance

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.hydro.reedance.data.Settings
import com.hydro.reedance.ui.*
import org.junit.Rule
import org.junit.Test

class OnboardingTest {
    @get:Rule val compose = createComposeRule()

    // After the logo has risen the number and the invite code appear; nothing goes on without a number, no Cancel.
    @Test fun setupAsksForTheNumberAndAnOptionalInviteCode() {
        compose.mainClock.autoAdvance = true
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides false) {
                ReedanceTheme(Settings()) { Setup(showWelcome = true) {} }
            }
        }
        compose.mainClock.advanceTimeBy(2_500)
        compose.onNodeWithText("Welcome to Reedance").assertExists()
        compose.onNodeWithText("Required").assertExists()
        compose.onNodeWithText("Optional").assertExists()
        compose.onNodeWithText("Step 1 of 3").assertExists()
        compose.onNodeWithText("Send code").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
        compose.onNodeWithText("Slide to start").assertDoesNotExist()
    }

    @Test fun afterSigningOutTheNumberIsThereAtOnce() {
        compose.setContent {
            CompositionLocalProvider(LocalFa provides true, LocalReducedMotion provides true) {
                ReedanceTheme(Settings(language = "fa")) { Setup(showWelcome = false) {} }
            }
        }
        compose.onNodeWithText("الزامی").assertExists()
        compose.onNodeWithText("اختیاری").assertExists()
    }
}
