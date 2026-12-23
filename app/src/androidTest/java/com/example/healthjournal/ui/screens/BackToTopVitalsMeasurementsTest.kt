package com.example.healthjournal.ui.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.example.healthjournal.data.BodyMeasurementRepository
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.ProfileRepository
import com.example.healthjournal.data.local.BodyMeasurementEntry
import com.example.healthjournal.data.local.GoalDao
import com.example.healthjournal.data.local.GoalEntity
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.ProfileEntity
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.ui.components.AnimatorScaleOverride
import com.example.healthjournal.ui.components.BACK_TO_TOP_FAB_TAG
import com.example.healthjournal.ui.components.LocalAnimatorScaleOverride
import com.example.healthjournal.ui.theme.HealthJournalTheme
import com.example.healthjournal.util.FakeActiveProfileProvider
import com.example.healthjournal.viewmodel.BodyAnalyticsViewModel
import com.example.healthjournal.viewmodel.BodyMeasurementViewModel
import com.example.healthjournal.viewmodel.VitalMetricTab
import com.example.healthjournal.viewmodel.VitalsTimeWindow
import com.example.healthjournal.viewmodel.VitalsViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackToTopVitalsMeasurementsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = UnconfinedTestDispatcher()

    private fun vitalEntries(count: Int, nowMillis: Long = System.currentTimeMillis()): List<JournalEntry> =
        (0 until count).map { index ->
            val pad = index.toString().padStart(3, '0')
            JournalEntry(
                entry_id = "vital-$pad",
                description = "",
                timestamp = nowMillis - (index * 3_600_000L),
                bp_systolic = 110.0 + (index % 25),
                bp_diastolic = 70.0 + (index % 15),
                heart_rate_avg = 60 + (index % 30)
            )
        }

    private fun measurementEntries(count: Int, nowMillis: Long = System.currentTimeMillis()): List<BodyMeasurementEntry> =
        (0 until count).map { index ->
            val pad = index.toString().padStart(3, '0')
            BodyMeasurementEntry(
                entry_id = "bm-$pad",
                timestamp = nowMillis - (index * 3_600_000L),
                weight_kg = 70.0 + (index % 20) * 0.5,
                waist_cm = 80.0 + (index % 10) * 0.5
            )
        }

    private class VitalsHarness(
        val vitalsFlow: MutableStateFlow<List<JournalEntry>>,
        val activeProfileProvider: FakeActiveProfileProvider,
        val viewModel: VitalsViewModel
    )

    private fun setVitalsContent(
        initialEntries: List<JournalEntry>,
        animatorScale: AnimatorScaleOverride = AnimatorScaleOverride.Fixed(1.0f)
    ): VitalsHarness {
        val journalRepository: JournalRepository = mockk(relaxed = true)
        val activeProfileProvider = FakeActiveProfileProvider(SELF_PROFILE_ID)
        val vitalsFlow = MutableStateFlow(initialEntries)
        val unitSystemFlow = MutableStateFlow(UnitSystem.METRIC)

        every { journalRepository.vitalsEntries } returns vitalsFlow
        every { journalRepository.currentProfileId() } answers { activeProfileProvider.currentProfileId() }
        coEvery { journalRepository.insert(any<String>(), any()) } returns Unit
        coEvery { journalRepository.delete(any<String>(), any<String>()) } returns Unit

        val viewModel = VitalsViewModel(
            journalRepository = journalRepository,
            activeProfileProvider = activeProfileProvider,
            unitSystemFlow = unitSystemFlow,
            dispatcher = testDispatcher
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalAnimatorScaleOverride provides animatorScale) {
                HealthJournalTheme {
                    VitalsScreen(
                        viewModel = viewModel,
                        onBack = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        return VitalsHarness(vitalsFlow, activeProfileProvider, viewModel)
    }

    private class MeasurementsHarness(
        val entriesFlow: MutableStateFlow<List<BodyMeasurementEntry>>,
        val activeProfileFlow: MutableStateFlow<ProfileEntity?>,
        val viewModel: BodyMeasurementViewModel,
        val analyticsViewModel: BodyAnalyticsViewModel
    )

    private fun setMeasurementsContent(
        initialEntries: List<BodyMeasurementEntry>,
        initialProfile: ProfileEntity? = ProfileEntity(id = SELF_PROFILE_ID, name = "Me", relationship = "SELF"),
        animatorScale: AnimatorScaleOverride = AnimatorScaleOverride.Fixed(1.0f)
    ): MeasurementsHarness {
        val repository: BodyMeasurementRepository = mockk(relaxed = true)
        val entriesFlow = MutableStateFlow(initialEntries)
        val activeProfileFlow = MutableStateFlow(initialProfile)
        val profileRepository: ProfileRepository = mockk(relaxed = true)
        val goalsFlow = MutableStateFlow(emptyList<GoalEntity>())
        val goalsDao = mockk<GoalDao>(relaxed = true)

        every { repository.allEntries } returns entriesFlow
        every { profileRepository.activeProfile } returns activeProfileFlow
        every { goalsDao.observeAll(any()) } returns goalsFlow

        val goalsRepository = GoalsRepository(goalsDao, FakeActiveProfileProvider())
        val viewModel = BodyMeasurementViewModel(
            repository = repository,
            ioDispatcher = testDispatcher,
            journalRepository = mockk(relaxed = true),
            profileRepository = profileRepository
        )
        val analyticsViewModel = BodyAnalyticsViewModel(
            repository = repository,
            goalsRepository = goalsRepository,
            ioDispatcher = testDispatcher
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalAnimatorScaleOverride provides animatorScale) {
                HealthJournalTheme {
                    MeasurementsScreen(
                        viewModel = viewModel,
                        analyticsViewModel = analyticsViewModel,
                        onBack = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        return MeasurementsHarness(entriesFlow, activeProfileFlow, viewModel, analyticsViewModel)
    }

    @Test
    fun vitalsScreen_entryOnlyThreshold_stacking_scrollToTopPreservesMetricAndWindow() {
        val harness = setVitalsContent(emptyList())
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        harness.vitalsFlow.value = vitalEntries(25)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vitals_window_ALL").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        composeTestRule.onNodeWithTag("vitals_history_list").performScrollToIndex(2)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        composeTestRule.onNodeWithTag("vitals_history_list").performScrollToIndex(3)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        val backBounds = composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).getUnclippedBoundsInRoot()
        val addBounds = composeTestRule.onNodeWithTag("vitals_fab_log").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected >= 12.dp visual gap above vitals_fab_log, was ${addBounds.top - backBounds.bottom}",
            addBounds.top - backBounds.bottom >= 11.5.dp
        )
        val backTouchBottom = with(composeTestRule.density) {
            composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).fetchSemanticsNode().touchBoundsInRoot.bottom.toDp()
        }
        val addTouchTop = with(composeTestRule.density) {
            composeTestRule.onNodeWithTag("vitals_fab_log").fetchSemanticsNode().touchBoundsInRoot.top.toDp()
        }
        assertTrue(
            "Expected >= 8.dp touch-target gap above vitals_fab_log, was ${addTouchTop - backTouchBottom}",
            addTouchTop - backTouchBottom >= 7.5.dp
        )

        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag("vitals_delete_vital-000").assertIsDisplayed()
        assertEquals(VitalMetricTab.BLOOD_PRESSURE, harness.viewModel.uiState.value.selectedMetric)
        assertEquals(VitalsTimeWindow.ALL, harness.viewModel.uiState.value.selectedWindow)
    }

    @Test
    fun vitalsScreen_contextChangesAutoResetToTop() {
        val harness = setVitalsContent(vitalEntries(25))
        composeTestRule.onNodeWithTag("vitals_window_ALL").performClick()
        composeTestRule.waitForIdle()

        // Metric tab change resets scroll.
        composeTestRule.onNodeWithTag("vitals_history_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag("vitals_tab_HEART_RATE").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        // Time window change resets scroll.
        composeTestRule.onNodeWithTag("vitals_history_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag("vitals_window_DAYS_90").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        // Active profile change resets scroll.
        composeTestRule.onNodeWithTag("vitals_history_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
        harness.activeProfileProvider.switchTo("child")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()
    }

    @Test
    fun measurementsScreen_threshold_stacking_tabPreservation_nullProfileGuard_andProfileReset() {
        val harness = setMeasurementsContent(emptyList())
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        harness.entriesFlow.value = measurementEntries(25)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        composeTestRule.onNodeWithTag("measurements_list").performScrollToIndex(2)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        composeTestRule.onNodeWithTag("measurements_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        val backBounds = composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).getUnclippedBoundsInRoot()
        val addBounds = composeTestRule.onNodeWithContentDescription("Add body measurements")
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Expected >= 12.dp visual gap above measurements add FAB, was ${addBounds.top - backBounds.bottom}",
            addBounds.top - backBounds.bottom >= 11.5.dp
        )

        // Switching chart tab MUST preserve scroll position (G13).
        composeTestRule.onNodeWithText("Waist").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        // Transient null activeProfile MUST NOT reset scroll (G21).
        harness.activeProfileFlow.value = null
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        // Actual switch to a different profile ID MUST reset scroll.
        harness.activeProfileFlow.value = ProfileEntity(id = "spouse", name = "Alex", relationship = "SPOUSE")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()
    }

    @Test
    fun measurementsScreen_dynamicPrependAnchorsVisibleItemKey_withoutAutoReset() {
        val now = System.currentTimeMillis()
        val initial = measurementEntries(25, nowMillis = now)
        val harness = setMeasurementsContent(initial)

        composeTestRule.onNodeWithTag("measurements_list").performScrollToIndex(8)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        val newEntry = BodyMeasurementEntry(
            entry_id = "bm-new",
            timestamp = now + 60_000L,
            weight_kg = 99.5
        )
        harness.entriesFlow.value = listOf(newEntry) + initial
        composeTestRule.waitForIdle()

        // Anchoring on visible item key keeps scroll away from 0 and button visible (G11).
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText("99.5 kg").assertDoesNotExist()
    }

    @Test
    fun measurementsScreen_deepList520Rows_preSnapScrollsToTopCleanly() {
        val harness = setMeasurementsContent(measurementEntries(520))

        composeTestRule.onNodeWithTag("measurements_list").performScrollToIndex(400)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithText("70 kg", substring = true).assertIsDisplayed()
    }
}
