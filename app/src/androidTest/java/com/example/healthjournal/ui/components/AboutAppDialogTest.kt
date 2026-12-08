package com.example.healthjournal.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.healthjournal.BuildConfig
import com.example.healthjournal.ui.theme.HealthJournalTheme
import org.junit.Rule
import org.junit.Test

class AboutAppDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun aboutAppDialog_displaysVersionNameCodeTimestampAndBuildType() {
        composeTestRule.setContent {
            HealthJournalTheme {
                AboutAppDialog(onDismiss = {})
            }
        }

        val versionNode = composeTestRule.onNodeWithTag("about_version_text")
        versionNode.assertIsDisplayed()
        versionNode.assertTextContains(BuildConfig.VERSION_NAME, substring = true)
        versionNode.assertTextContains(BuildConfig.VERSION_CODE.toString(), substring = true)
        versionNode.assertTextContains(BuildConfig.BUILD_TIMESTAMP, substring = true)

        composeTestRule
            .onNodeWithTag("about_build_type_text")
            .assertIsDisplayed()
            .assertTextContains(BuildConfig.BUILD_TYPE, substring = true)
    }
}
