package com.hydro.reedance

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.hydro.reedance.ui.LocalFa
import com.hydro.reedance.ui.PremiumSheet
import org.junit.Rule
import org.junit.Test

class PremiumScreenTest {
    @get:Rule val compose = createComposeRule()

    // Premium is a bottom sheet; even with the app in English it is Persian only.
    @Test fun premiumSheetIsPersianEvenInEnglishAndSubscribeUsesTheSelectedPlan() {
        compose.setContent {
            CompositionLocalProvider(LocalFa provides false) { PremiumSheet {} }
        }
        compose.onNodeWithText("یک ماه رایگان").performScrollTo().assertExists()
        compose.onNodeWithText("دسترسی کامل به فیلم‌ها و انیمیشن‌های ری‌ویو").assertExists()
        compose.onNodeWithText("Subscribe").assertDoesNotExist()
        compose.onNodeWithText("ماهیانه").performScrollTo().performClick()
        compose.onNodeWithText("خرید اشتراک ماهیانه · ۲۸۰٬۰۰۰ تومان").performScrollTo().performClick()
        compose.onNodeWithText("طرح ماهیانه · ۲۸۰٬۰۰۰ تومان", substring = true).assertIsDisplayed()
    }
}
