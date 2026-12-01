package com.hydro.reedance

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.hydro.reedance.data.Settings
import com.hydro.reedance.domain.ReviewGrade
import com.hydro.reedance.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReviewAnswerButtonsTest {
    @get:Rule val compose = createComposeRule()
    @Test fun emojiGradesShareRowAndSizeAndKeepIndependentActions() {
        val answers = mutableListOf<ReviewGrade>()
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true) {
                ReedanceTheme(Settings(language = "en")) { ReviewAnswerButtons(true) { answers.add(it) } }
            }
        }
        val hard = compose.onNodeWithText("Hard")
        val medium = compose.onNodeWithText("Medium")
        val easy = compose.onNodeWithText("Easy")
        val bounds = listOf(hard, medium, easy).map { it.fetchSemanticsNode().boundsInRoot }
        bounds.zipWithNext().forEach { (first, second) ->
            assertEquals(first.top, second.top, 1f)
            assertEquals(first.width, second.width, 1f)
            assertTrue(first.right <= second.left)
        }
        hard.performClick()
        medium.performClick()
        easy.performClick()
        compose.runOnIdle { assertEquals(listOf(ReviewGrade.Hard, ReviewGrade.Medium, ReviewGrade.Easy), answers) }
    }

    @Test fun disabledGradesIgnoreTaps() {
        val answers = mutableListOf<ReviewGrade>()
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true) {
                ReedanceTheme(Settings(language = "en")) { ReviewAnswerButtons(false) { answers.add(it) } }
            }
        }
        compose.onNodeWithText("Easy").assertIsNotEnabled().performClick()
        compose.runOnIdle { assertTrue(answers.isEmpty()) }
    }
}
