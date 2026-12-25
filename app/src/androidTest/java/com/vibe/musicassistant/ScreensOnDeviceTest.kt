package com.vibe.musicassistant

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opens each screen of the app and checks it renders. */
@RunWith(AndroidJUnit4::class)
class ScreensOnDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Before fun setUp() {
        TestSetup.grantAll()
        runBlocking {
            TestSetup.app.preferences.setOnboardingDone()
            TestSetup.app.preferences.setAssistantEnabled(false)
        }
    }

    @Test fun homeSettingsDiagnosticsAndPermissions() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Settings").performClick()
            compose.onNodeWithText("Speech language").assertIsDisplayed()
            compose.onNodeWithText("Diagnostics").performScrollTo().performClick()
            compose.onNodeWithText("THIS PHONE").assertIsDisplayed()
            compose.onNodeWithText("Copy").performClick()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithText("Permissions").performScrollTo().performClick()
            compose.onNodeWithText("Display over other apps").assertExists()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        }
    }
}
