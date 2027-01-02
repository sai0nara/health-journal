package com.example.healthjournal.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.example.healthjournal.R
import com.example.healthjournal.data.local.HealthSyncSettings
import com.example.healthjournal.data.local.ProfileEntity
import com.example.healthjournal.data.local.ProfileRelationship
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.sync.wear.SmartwatchCompanionUiState
import com.example.healthjournal.sync.wear.WatchCompanionConnectionStatus
import com.example.healthjournal.ui.theme.HealthJournalTheme
import com.example.healthjournal.util.FakeJournalViewModel
import com.example.healthjournal.util.targetString
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun settingsScreen_rendersExternalizedStrings() {
        composeTestRule.setContent {
            HealthJournalTheme {
                SettingsScreen(viewModel = FakeJournalViewModel(), onBack = {})
            }
        }

        composeTestRule.onNodeWithText(targetString(R.string.settings_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(targetString(R.string.settings_section_general)).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(targetString(R.string.action_back_label)).assertExists()
        composeTestRule.onNodeWithTag("settings_unit_system").performClick()
        composeTestRule.onNodeWithTag("settings_unit_system_metric")
            .assertIsDisplayed()
            .assertTextEquals(targetString(R.string.unit_system_metric))
        composeTestRule.onNodeWithTag("settings_unit_system_imperial")
            .assertIsDisplayed()
            .assertTextEquals(targetString(R.string.unit_system_imperial))
    }

    @Test
    fun settingsScreen_healthSyncToggle_defaultsOffAndPersists() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        HealthSyncSettings.write(targetContext, false)
        try {
            composeTestRule.setContent {
                HealthJournalTheme {
                    SettingsScreen(viewModel = FakeJournalViewModel(), onBack = {})
                }
            }

            composeTestRule.onNodeWithTag("settings_health_sync_toggle")
                .assertIsDisplayed()
                .assertIsOff()
            assertFalse(HealthSyncSettings.read(targetContext))

            composeTestRule.onNodeWithTag("settings_health_sync_toggle").performClick()

            composeTestRule.onNodeWithTag("settings_health_sync_toggle").assertIsOn()
            assertTrue(HealthSyncSettings.read(targetContext))
        } finally {
            HealthSyncSettings.write(targetContext, false)
        }
    }

    @Test
    fun settingsScreen_signedOut_showsSignInAndCallsViewModel() {
        val viewModel = FakeJournalViewModel()
        viewModel.isUserSignedIn.value = false
        composeTestRule.setContent {
            HealthJournalTheme {
                SettingsScreen(viewModel = viewModel, onBack = {})
            }
        }

        composeTestRule.onNodeWithText(targetString(R.string.settings_section_account)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_sign_in").assertIsDisplayed().performClick()
        assertTrue(viewModel.signInCalled)
    }

    @Test
    fun settingsScreen_signedIn_showsEmailAndSignOut() {
        val viewModel = object : FakeJournalViewModel() {
            override val syncStatus = MutableStateFlow<String?>("Synced")
        }
        viewModel.isUserSignedIn.value = true
        viewModel.userEmail.value = "test@example.com"
        composeTestRule.setContent {
            HealthJournalTheme {
                SettingsScreen(viewModel = viewModel, onBack = {})
            }
        }

        composeTestRule.onNodeWithText("test@example.com").assertIsDisplayed()
        composeTestRule.onNodeWithText("Synced").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_sign_out").assertIsDisplayed().performClick()
        assertTrue(viewModel.signOutCalled)
    }

    @Test
    fun settingsScreen_signedInAuthRequired_showsReauthorizeAndCallsViewModel() {
        val viewModel = FakeJournalViewModel()
        viewModel.isUserSignedIn.value = true
        viewModel.userEmail.value = "test@example.com"
        viewModel.authRequired.value = true
        composeTestRule.setContent {
            HealthJournalTheme {
                SettingsScreen(viewModel = viewModel, onBack = {})
            }
        }

        composeTestRule.onNodeWithTag("settings_reauth")
            .assertIsDisplayed()
            .assertTextEquals(targetString(R.string.settings_reauth_drive))
            .performClick()
        assertTrue(viewModel.requestDriveAuthCalled)
    }

    @Test
    fun settingsScreen_signedInWithoutAuthRequired_hidesReauthorize() {
        val viewModel = FakeJournalViewModel()
        viewModel.isUserSignedIn.value = true
        viewModel.userEmail.value = "test@example.com"
        composeTestRule.setContent {
            HealthJournalTheme {
                SettingsScreen(viewModel = viewModel, onBack = {})
            }
        }

        composeTestRule.onNodeWithTag("settings_reauth").assertDoesNotExist()
    }

    @Test
    fun settingsScreen_weeklyWorkoutGoal_stepperUpdatesTarget() {
        val targetUpdates = mutableListOf<Int>()
        composeTestRule.setContent {
            HealthJournalTheme {
                SettingsScreen(
                    viewModel = FakeJournalViewModel(),
                    onBack = {},
                    weeklyWorkoutTarget = 4,
                    onWeeklyWorkoutTargetChange = { targetUpdates.add(it) }
                )
            }
        }

        composeTestRule.onNodeWithTag("settings_weekly_workout_goal_value")
            .assertIsDisplayed()
            .assertTextEquals("4 / week")
        composeTestRule.onNodeWithTag("settings_weekly_workout_goal_inc").performClick()
        composeTestRule.onNodeWithTag("settings_weekly_workout_goal_dec").performClick()
        org.junit.Assert.assertEquals(listOf(5, 3), targetUpdates)
    }

    @Test
    fun settingsScreen_watchCompanion_connectedSwitchAndSyncNow() {
        val switches = mutableListOf<Pair<String, Boolean>>()
        var syncClicks = 0
        val profiles = listOf(
            ProfileEntity(SELF_PROFILE_ID, "Me", ProfileRelationship.SELF.name),
            ProfileEntity("kid-1", "Alex", ProfileRelationship.CHILD.name)
        )
        val state = SmartwatchCompanionUiState(
            connectionStatus = WatchCompanionConnectionStatus.CONNECTED,
            nodeName = "Pixel Watch",
            boundProfileId = SELF_PROFILE_ID,
            watchBindingEpoch = 2L,
            lastSyncTimestampMs = null,
            syncError = false
        )
        composeTestRule.setContent {
            HealthJournalTheme {
                SettingsScreen(
                    viewModel = FakeJournalViewModel(),
                    onBack = {},
                    watchCompanionState = state,
                    availableWatchProfiles = profiles,
                    onSelectWatchProfile = { id, force -> switches += id to force },
                    onSyncWatchNow = { syncClicks++ }
                )
            }
        }

        composeTestRule.onNodeWithTag("settings_watch_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_watch_status").assertTextEquals("Connected — Pixel Watch")
        composeTestRule.onNodeWithTag("settings_watch_sync_now").performClick()
        org.junit.Assert.assertEquals(1, syncClicks)

        composeTestRule.onNodeWithTag("settings_watch_bound_profile").performClick()
        composeTestRule.onNodeWithTag("settings_watch_profile_kid-1").performClick()
        composeTestRule.onNodeWithTag("settings_watch_switch_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_watch_switch_confirm").performClick()
        org.junit.Assert.assertEquals(listOf("kid-1" to false), switches)
    }

    @Test
    fun settingsScreen_watchCompanion_disconnectedForceSwitchAndUnpairedError() {
        val switches = mutableListOf<Pair<String, Boolean>>()
        val profiles = listOf(
            ProfileEntity(SELF_PROFILE_ID, "Me", ProfileRelationship.SELF.name),
            ProfileEntity("kid-1", "Alex", ProfileRelationship.CHILD.name)
        )
        val disconnectedState = SmartwatchCompanionUiState(
            connectionStatus = WatchCompanionConnectionStatus.DISCONNECTED,
            nodeName = "Wear Watch",
            boundProfileId = SELF_PROFILE_ID,
            watchBindingEpoch = 1L,
            lastSyncTimestampMs = null,
            syncError = true
        )
        composeTestRule.setContent {
            HealthJournalTheme {
                SettingsScreen(
                    viewModel = FakeJournalViewModel(),
                    onBack = {},
                    watchCompanionState = disconnectedState,
                    availableWatchProfiles = profiles,
                    onSelectWatchProfile = { id, force -> switches += id to force }
                )
            }
        }

        composeTestRule.onNodeWithTag("settings_watch_status").assertTextEquals("Disconnected — Wear Watch")
        composeTestRule.onNodeWithTag("settings_watch_sync_error")
            .assertIsDisplayed()
            .assertTextEquals(targetString(R.string.settings_watch_sync_error))

        composeTestRule.onNodeWithTag("settings_watch_bound_profile").performClick()
        composeTestRule.onNodeWithTag("settings_watch_profile_kid-1").performClick()
        composeTestRule.onNodeWithTag("settings_watch_force_switch").performClick()
        org.junit.Assert.assertEquals(listOf("kid-1" to true), switches)
    }
}
