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
    @Test fun knowAndDontKnowShareRowAndSizeAndKeepIndependentActions() {
        val answers = mutableListOf<ReviewGrade>()
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true) {
                ReedanceTheme(Settings(language = "en")) { ReviewAnswerButtons(true) { answers.add(it) } }
            }
        }
        val dontKnow = compose.onNodeWithText("Don't know")
        val know = compose.onNodeWithText("I know it")
        val first = dontKnow.fetchSemanticsNode().boundsInRoot
        val second = know.fetchSemanticsNode().boundsInRoot
        assertEquals(first.top, second.top, 1f)
        assertEquals(first.width, second.width, 1f)
        assertTrue(first.right <= second.left)
        dontKnow.performClick()
        know.performClick()
        compose.runOnIdle { assertEquals(listOf(ReviewGrade.DontKnow, ReviewGrade.Know), answers) }
    }

    @Test fun hardAndEasySitUnderTheMainAnswersWithTheirIntervals() {
        val answers = mutableListOf<ReviewGrade>()
        val intervals = mapOf(ReviewGrade.DontKnow to 1, ReviewGrade.Hard to 5, ReviewGrade.Know to 13, ReviewGrade.Easy to 120)
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true) {
                ReedanceTheme(Settings(language = "en")) { ReviewAnswerButtons(true, intervals = intervals) { answers.add(it) } }
            }
        }
        val know = compose.onNodeWithText("I know it").fetchSemanticsNode().boundsInRoot
        val hard = compose.onNodeWithText("Hard")
        val easy = compose.onNodeWithText("Easy")
        assertTrue(hard.fetchSemanticsNode().boundsInRoot.top >= know.bottom)
        assertEquals(hard.fetchSemanticsNode().boundsInRoot.top, easy.fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.onNodeWithText("13 days", substring = true).assertExists()
        compose.onNodeWithText("4 months", substring = true).assertExists()
        hard.performClick()
        easy.performClick()
        compose.runOnIdle { assertEquals(listOf(ReviewGrade.Hard, ReviewGrade.Easy), answers) }
    }

    @Test fun disabledAnswersIgnoreTaps() {
        val answers = mutableListOf<ReviewGrade>()
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true) {
                ReedanceTheme(Settings(language = "en")) { ReviewAnswerButtons(false) { answers.add(it) } }
            }
        }
        compose.onNodeWithText("I know it").assertIsNotEnabled().performClick()
        compose.runOnIdle { assertTrue(answers.isEmpty()) }
    }
}
