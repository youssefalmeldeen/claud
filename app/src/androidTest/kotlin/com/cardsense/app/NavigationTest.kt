package com.cardsense.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Rule
import org.junit.Test

@HiltAndroidTest
class NavigationTest {

    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun everyTabOpensItsScreen() {
        listOf("transactions", "analytics", "cards", "settings", "home").forEach { route ->
            compose.onNodeWithTag("tab_$route").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("screen_$route").assertIsDisplayed()
        }
    }
}
