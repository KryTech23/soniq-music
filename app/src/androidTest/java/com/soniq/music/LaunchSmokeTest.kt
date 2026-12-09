package com.soniq.music

import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Tests actual startup and UI navigation in an Android emulator. */
@RunWith(AndroidJUnit4::class)
class LaunchSmokeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun canOpenHomeAndNavigateWithoutCrashing() {
        composeRule.waitUntil(timeoutMillis = 20000) {
            composeRule.onAllNodesWithText("SONIQ").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("SONIQ").assertExists()
        composeRule.onNodeWithText("Search").performClick()
        composeRule.onNodeWithText("Search music & live radio").assertExists()
        composeRule.onNodeWithText("Library").performClick()
        composeRule.onNodeWithText("Your library").assertExists()
    }
}
