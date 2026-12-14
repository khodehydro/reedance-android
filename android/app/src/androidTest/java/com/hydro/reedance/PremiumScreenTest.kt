package com.hydro.reedance

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.hydro.reedance.ui.LocalFa
import com.hydro.reedance.ui.PremiumScreen
import org.junit.Rule
import org.junit.Test

class PremiumScreenTest {
    @get:Rule val compose = createComposeRule()

    // Even with the app in English, the purchase page is Persian only.
    @Test fun plansArePersianEvenInEnglishAndSubscribeUsesTheSelectedPlan() {
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false) { PremiumScreen {} }
        }
        compose.onNodeWithText("یک ماه رایگان").assertExists()
        compose.onNodeWithText("۵۶۰٬۰۰۰").assertExists()
        compose.onNodeWithText("دسترسی کامل به فیلم‌ها و انیمیشن‌های ری‌ویو").assertExists()
        compose.onNodeWithText("Subscribe").assertDoesNotExist()
        compose.onNodeWithText("ماهیانه").performScrollTo().performClick()
        compose.onNodeWithText("خرید اشتراک").performScrollTo().performClick()
        compose.onNodeWithText("طرح ماهیانه · ۲۸۰٬۰۰۰ تومان", substring = true).assertIsDisplayed()
    }
}
