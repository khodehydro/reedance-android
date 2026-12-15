package com.hydro.reedance

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import com.google.gson.JsonParser
import com.hydro.reedance.data.Settings
import com.hydro.reedance.ui.*
import org.junit.Rule
import org.junit.Test

class LayoutTest {
    @get:Rule val compose = createComposeRule()
    @Test fun headerSelectsSongLanguageWithoutChangingInterfaceLanguage() {
        var selected by mutableStateOf("en")
        var openedProfile = false
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true) {
                ReedanceTheme(Settings(language = "en")) {
                    MainHeader(selected, { selected = it }, { openedProfile = true })
                }
            }
        }
        compose.onNodeWithContentDescription("Choose song language: English").performClick()
        // Turkish is «coming soon»: it can't be chosen, the song language stays English.
        compose.onNodeWithText("Turkish").assertIsNotEnabled()
        compose.runOnIdle { org.junit.Assert.assertEquals("en", selected) }
        compose.onNodeWithText("English").performClick()
        compose.onNodeWithContentDescription("Choose song language: English").assertIsDisplayed()
        compose.onNodeWithContentDescription("My space and settings").performClick()
        compose.runOnIdle { org.junit.Assert.assertTrue(openedProfile) }
    }

    @Test fun languageSheetListsSevenLanguagesAndTheLastRowScrollsIntoViewAtLargestFont() {
        var selected by mutableStateOf("en")
        compose.setContent {
            val density = androidx.compose.ui.platform.LocalDensity.current
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true,
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, fontScale = 2f)) {
                ReedanceTheme(Settings(language = "en")) { MainHeader(selected, { selected = it }, {}) }
            }
        }
        compose.onNodeWithContentDescription("Choose song language: English").performClick()
        for(name in listOf("English", "Turkish", "Spanish", "Korean", "German", "French", "Russian")) {
            compose.onNodeWithText(name).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("English").performScrollTo().assertIsEnabled()
        for(name in listOf("Turkish", "Spanish", "Korean", "German", "French", "Russian")) {
            compose.onNodeWithText(name).performScrollTo().assertIsNotEnabled()
        }
        compose.onNodeWithText("Russian").performClick()
        compose.runOnIdle { org.junit.Assert.assertEquals("en", selected) }
    }

    @Test fun persianTableAndLatinTextRemainReadableInRtl() {
        val table = JsonParser.parseString("""{"titleFa":"جدول واژه‌ها","columns":[{"fa":"واژه","en":"Word"},{"fa":"معنی","en":"Meaning"}],"rows":[["hope",{"fa":"امید","en":"hope"}]]}""").asJsonObject
        compose.setContent {
            CompositionLocalProvider(LocalFa provides true, LocalReducedMotion provides true, LocalLayoutDirection provides LayoutDirection.Rtl) {
                ReedanceTheme(Settings(language = "fa")) { LearningTable(table) }
            }
        }
        compose.onNodeWithText("جدول واژه‌ها").assertIsDisplayed()
        compose.onNodeWithText("hope").assertIsDisplayed()
        compose.onNodeWithText("امید").assertIsDisplayed()
    }
    @Test fun englishTableUsesEnglishLabels() {
        val table = JsonParser.parseString("""{"titleEn":"Words","columns":[{"fa":"واژه","en":"Word"}],"rows":[["sí"]]}""").asJsonObject
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true, LocalLayoutDirection provides LayoutDirection.Ltr) {
                ReedanceTheme(Settings(language = "en")) { LearningTable(table) }
            }
        }
        compose.onNodeWithText("Word").assertIsDisplayed()
        compose.onNodeWithText("sí").assertIsDisplayed()
    }
    @Test fun flagTabsHaveAccessibleNamesAndUpdateSelection() {
        compose.setContent {
            var selected by remember { mutableIntStateOf(0) }
            CompositionLocalProvider(LocalFa provides true, LocalReducedMotion provides true, LocalLayoutDirection provides LayoutDirection.Rtl) {
                ReedanceTheme(Settings(language = "fa")) {
                    PillTabs(listOf(PillOption("همه", description = "All languages"), PillOption("🇬🇧", description = "English")), selected) { selected = it }
                }
            }
        }
        compose.onNodeWithContentDescription("All languages").assertIsSelected()
        compose.onNodeWithContentDescription("English").performClick().assertIsSelected()
        compose.onNodeWithContentDescription("All languages").assertIsNotSelected()
    }

    @Test fun compactNavigationHidesLabelsButKeepsAccessibleSelectedTabs() {
        compose.setContent {
            var compact by remember { mutableStateOf(false) }
            var page by remember { mutableStateOf("home") }
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides true) {
                ReedanceTheme(Settings(language = "en")) {
                    androidx.compose.foundation.layout.Column {
                        androidx.compose.material3.Button(onClick = { compact = !compact }) { androidx.compose.material3.Text("Toggle size") }
                        FloatingNavigation(page, compact, onNavigate = { page = it })
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Home").assertIsSelected()
        // Every slot shows its name (the bar's five equal slots); compact hides them.
        compose.onNodeWithText("Home").assertIsDisplayed()
        compose.onNodeWithText("Explore").assertIsDisplayed()
        compose.onNodeWithContentDescription("Explore").performClick().assertIsSelected()
        compose.onNodeWithText("Toggle size").performClick()
        compose.onNodeWithText("Explore").assertDoesNotExist()
        compose.onNodeWithContentDescription("Explore").assertIsSelected()
        val compactTab = compose.onNodeWithContentDescription("Explore").fetchSemanticsNode().boundsInRoot
        check(kotlin.math.abs(compactTab.width - compactTab.height) <= 1f) { "Compact tab must be square: $compactTab" }
        compose.onNodeWithText("Toggle size").performClick()
        compose.onNodeWithText("Explore").assertIsDisplayed()
        compose.onNodeWithContentDescription("Learn").performClick().assertIsSelected()
        compose.onNodeWithText("Learn").assertIsDisplayed()
    }

    @Test fun hiddenNavigationPageIsNotMeasuredAndRetainsItsState() {
        var active by mutableStateOf(false)
        var measures = 0
        compose.setContent {
            Box(Modifier.visiblePageLayout(active)) {
                var count by remember { mutableIntStateOf(0) }
                androidx.compose.material3.Button(onClick = { count++ }, modifier = Modifier.layout { child, constraints ->
                    measures++
                    val placeable = child.measure(constraints)
                    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
                }) { Text("Visited $count") }
            }
        }
        compose.runOnIdle {
            org.junit.Assert.assertEquals(0, measures)
            active = true
        }
        compose.onNodeWithText("Visited 0").performClick()
        compose.onNodeWithText("Visited 1").assertIsDisplayed()
        compose.runOnIdle { active = false }
        compose.onNodeWithText("Visited 1").assertDoesNotExist()
        compose.runOnIdle { active = true }
        compose.onNodeWithText("Visited 1").assertIsDisplayed()
    }

    @Test fun pressFeedbackPreservesClickSemanticsAndCancel() {
        compose.setContent {
            var count by remember { mutableIntStateOf(0) }
            CompositionLocalProvider(LocalFa provides false, LocalReducedMotion provides false) {
                ReedanceTheme(Settings(language = "en")) {
                    PressButton(onClick = { count++ }) { androidx.compose.material3.Text("Clicks: $count") }
                }
            }
        }
        compose.onNodeWithText("Clicks: 0").performTouchInput { down(center); cancel() }
        compose.onNodeWithText("Clicks: 0").assertIsDisplayed().performClick()
        compose.onNodeWithText("Clicks: 1").assertIsDisplayed()
    }

}
