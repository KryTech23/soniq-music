package com.soniq.music

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import android.Manifest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Tests actual startup and UI navigation in an Android emulator. */
@RunWith(AndroidJUnit4::class)
class LaunchSmokeTest {
    @get:Rule(order = 0)
    val permissions = GrantPermissionRule.grant(Manifest.permission.READ_EXTERNAL_STORAGE)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun djStudioIsReachableWithoutAnExistingSong() {
        composeRule.waitUntil(timeoutMillis = 20000) {
            composeRule.onAllNodesWithText("soniq").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("DJ Mix Studio").performClick()
        composeRule.onNodeWithText("BEAT SYNC").assertExists()
        composeRule.onNodeWithText("Beat loop").assertExists()
        composeRule.onNodeWithText("Detect BPM").assertExists()
    }

    @Test
    fun canOpenHomeAndNavigateWithoutCrashing() {
        composeRule.waitUntil(timeoutMillis = 20000) {
            composeRule.onAllNodesWithText("soniq").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("soniq").assertExists()
        composeRule.onNodeWithText("Search").performClick()
        composeRule.onNodeWithText("Artists, songs, stations…").assertExists()
        composeRule.onNodeWithText("Library").performClick()
        composeRule.onNodeWithText("Your library").assertExists()
    }
}
