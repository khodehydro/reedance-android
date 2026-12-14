package com.hydro.reedance

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.hydro.reedance.data.Settings
import com.hydro.reedance.ui.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class OnboardingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun startCompletesWelcomeSetup() {
        var completed = 0
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true) {
                ReedanceTheme(Settings()) { OnboardingScreen { completed++ } }
            }
        }
        compose.onNodeWithText("Welcome to Reedance").assertExists()
        // TalkBack/accessibility action on the slide-to-start capsule.
        compose.onNodeWithContentDescription("Slide to start").performClick()
        compose.runOnIdle { assertEquals(1, completed) }
        compose.onNodeWithText("Welcome to Reedance").assertExists()
    }

    @Test fun draggingTheHandleRightCompletesOnce() {
        var completed = 0
        compose.setContent {
            CompositionLocalProvider(LocalFa provides true, LocalReducedMotion provides true) {
                ReedanceTheme(Settings()) { OnboardingScreen { completed++ } }
            }
        }
        val capsule = compose.onNodeWithContentDescription("برای شروع بکشید")
        capsule.performTouchInput { swipe(Offset(left + 10f, centerY), Offset(left + width * .2f, centerY)) }
        compose.runOnIdle { assertEquals(0, completed) } // a short drag springs back
        capsule.performTouchInput { swipeRight(startX = left + 10f, endX = right) }
        compose.runOnIdle { assertEquals(1, completed) }
        capsule.performTouchInput { swipeRight(startX = left + 10f, endX = right) }
        compose.runOnIdle { assertEquals(1, completed) }
    }

    // The account is required: the number is marked Required, the invite code Optional, and nothing goes on without a number.
    @Test fun accountStepAsksForTheNumberAndAnOptionalInviteCode() {
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true) {
                ReedanceTheme(Settings()) { AccountSignIn(onSignedIn = {}, onExit = null) }
            }
        }
        compose.onNodeWithText("Required").assertExists()
        compose.onNodeWithText("Optional").assertExists()
        compose.onNodeWithText("Step 1 of 3").assertExists()
        compose.onNodeWithText("Send code").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
    }
}
