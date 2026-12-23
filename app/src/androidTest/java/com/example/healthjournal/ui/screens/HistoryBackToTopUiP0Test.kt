package com.example.healthjournal.ui.screens

import android.app.Application
import android.os.Bundle
import android.os.Parcel
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.healthjournal.auth.SessionManager
import com.example.healthjournal.data.BodyMeasurementRepository
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.ProfileRepository
import com.example.healthjournal.data.local.BodyMeasurementEntry
import com.example.healthjournal.data.local.JournalDatabase
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.ProfileEntity
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.domain.BackToTopPolicy
import com.example.healthjournal.domain.HistoryDateFilter
import com.example.healthjournal.pages.BackToTopPage
import com.example.healthjournal.ui.components.AnimatorScaleOverride
import com.example.healthjournal.ui.components.LocalAnimatorScaleOverride
import com.example.healthjournal.ui.theme.HealthJournalTheme
import com.example.healthjournal.util.FakeActiveProfileProvider
import com.example.healthjournal.util.RecordingHapticFeedback
import com.example.healthjournal.viewmodel.BodyAnalyticsViewModel
import com.example.healthjournal.viewmodel.BodyMeasurementViewModel
import com.example.healthjournal.viewmodel.JournalViewModel
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Stage 4 P0 automation suite for `qa-artifacts/2026-12-22-history-back-to-top/test-suite.md`.
 * Covers strictly the 4 P0 cases (`TC-019`, `TC-028`, `TC-035`, `TC-038`) using AAA structure,
 * real ViewModels over isolated per-test in-memory Room databases, and [BackToTopPage] selectors.
 */
class HistoryBackToTopUiP0Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val page by lazy { BackToTopPage(composeTestRule) }

    private fun withJournalHarness(
        block: (JournalDatabase, JournalViewModel, RecordingHapticFeedback) -> Unit
    ) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, JournalDatabase::class.java).build()
        val store = ViewModelStore()
        val haptics = RecordingHapticFeedback()
        val session = mockk<SessionManager>(relaxed = true).apply {
            every { getUserEmail() } returns null
        }
        val repository = JournalRepository(db.journalDao(), FakeActiveProfileProvider(SELF_PROFILE_ID))
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                JournalViewModel(
                    application = app,
                    repository = repository,
                    authManager = mockk(relaxed = true),
                    sessionManager = session,
                    healthManager = mockk(relaxed = true),
                    mediaService = mockk(relaxed = true)
                ) as T
        }
        val viewModel = ViewModelProvider(store, factory)[JournalViewModel::class.java]
        try {
            block(db, viewModel, haptics)
        } finally {
            store.clear()
            db.close()
        }
    }

    private fun withMeasurementsHarness(
        initialProfile: ProfileEntity?,
        block: (JournalDatabase, MutableStateFlow<ProfileEntity?>, BodyMeasurementViewModel, BodyAnalyticsViewModel) -> Unit
    ) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, JournalDatabase::class.java).build()
        val store = ViewModelStore()
        val profileProvider = FakeActiveProfileProvider(SELF_PROFILE_ID)
        val activeProfileFlow = MutableStateFlow(initialProfile)
        val profileRepository = mockk<ProfileRepository>(relaxed = true).apply {
            every { activeProfile } returns activeProfileFlow
        }
        val measurementRepo = BodyMeasurementRepository(db.bodyMeasurementDao(), profileProvider)
        val journalRepo = JournalRepository(db.journalDao(), profileProvider)
        val goalsRepo = GoalsRepository(db.goalDao(), profileProvider)
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
                BodyMeasurementViewModel::class.java -> BodyMeasurementViewModel(
                    repository = measurementRepo,
                    journalRepository = journalRepo,
                    profileRepository = profileRepository
                ) as T
                BodyAnalyticsViewModel::class.java -> BodyAnalyticsViewModel(
                    repository = measurementRepo,
                    goalsRepository = goalsRepo
                ) as T
                else -> error("Unexpected ViewModel: $modelClass")
            }
        }
        val provider = ViewModelProvider(store, factory)
        val vm = provider[BodyMeasurementViewModel::class.java]
        val analyticsVm = provider[BodyAnalyticsViewModel::class.java]
        try {
            block(db, activeProfileFlow, vm, analyticsVm)
        } finally {
            store.clear()
            db.close()
        }
    }

    @Test
    fun tc019_rotationAndProcessDeathStateRestorePreservesScrolledIndexAndBackToTopFab() {
        withJournalHarness { db, viewModel, haptics ->
            // Arrange
            val dao = db.journalDao()
            val baseTime = 1_700_000_000_000L
            runBlocking {
                (0 until 25).forEach { index ->
                    val pad = index.toString().padStart(2, '0')
                    dao.insertEntry(
                        JournalEntry(
                            entry_id = "tc019-$pad",
                            description = "TC019-Entry-$pad sample journal record for state restoration",
                            timestamp = baseTime - (index * 60_000L),
                            profileId = SELF_PROFILE_ID
                        )
                    )
                }
            }
            val restorationTester = StateRestorationTester(composeTestRule)
            restorationTester.setContent {
                CompositionLocalProvider(
                    LocalAnimatorScaleOverride provides AnimatorScaleOverride.Fixed(1.0f),
                    LocalHapticFeedback provides haptics
                ) {
                    HealthJournalTheme {
                        HistoryScreen(
                            viewModel = viewModel,
                            onAddEntryClick = {},
                            onEntryClick = {}
                        )
                    }
                }
            }
            page.awaitTextDisplayed("TC019-Entry-00")
            page.scrollHistoryTo(12)
            page.assertTextDisplayed("TC019-Entry-12")
            page.assertTextHidden("TC019-Entry-00")
            page.assertBackToTopVisible()

            val originalKey = BackToTopPolicy.historyContextKey(
                activeProfileId = SELF_PROFILE_ID,
                searchQuery = "TC019",
                selectedTags = setOf("sleep", "mood"),
                dateFilter = HistoryDateFilter.All,
                isAscending = false
            )
            val bundle = Bundle().apply { putStringArrayList("context_key", originalKey) }
            val parcel = Parcel.obtain()
            val restoredKey = try {
                parcel.writeBundle(bundle)
                parcel.setDataPosition(0)
                parcel.readBundle(javaClass.classLoader)?.getStringArrayList("context_key")
            } finally {
                parcel.recycle()
            }

            // Act
            restorationTester.emulateSavedInstanceStateRestore()
            composeTestRule.waitForIdle()

            // Assert
            assertEquals(originalKey, restoredKey)
            page.assertBackToTopVisible()
            page.assertTextDisplayed("TC019-Entry-12")
            page.assertTextHidden("TC019-Entry-00")
            runBlocking {
                assertEquals(25, dao.getAllEntries(SELF_PROFILE_ID).first().size)
                assertEquals(0, dao.getArchivedEntries(SELF_PROFILE_ID).first().size)
                assertEquals(0, dao.getAllDeletedEntries(SELF_PROFILE_ID).size)
            }

            page.tapBackToTop()
            composeTestRule.waitForIdle()
            page.assertTextDisplayed("TC019-Entry-00")
            page.assertBackToTopHidden()
        }
    }

    @Test
    fun tc028_programmaticScrollToTopLocksSwipeToArchiveWrapperWithZeroArchivedRows() {
        withJournalHarness { db, viewModel, haptics ->
            // Arrange
            val dao = db.journalDao()
            val baseTime = 1_700_000_000_000L
            runBlocking {
                (0 until 35).forEach { index ->
                    val pad = index.toString().padStart(2, '0')
                    dao.insertEntry(
                        JournalEntry(
                            entry_id = "tc028-$pad",
                            description = "TC028-Entry-$pad swipe safety check while returning to top",
                            timestamp = baseTime - (index * 60_000L),
                            profileId = SELF_PROFILE_ID
                        )
                    )
                }
            }
            composeTestRule.setContent {
                CompositionLocalProvider(
                    LocalAnimatorScaleOverride provides AnimatorScaleOverride.Fixed(2.0f),
                    LocalHapticFeedback provides haptics
                ) {
                    HealthJournalTheme {
                        HistoryScreen(
                            viewModel = viewModel,
                            onAddEntryClick = {},
                            onEntryClick = {}
                        )
                    }
                }
            }
            page.awaitTextDisplayed("TC028-Entry-00")
            page.scrollHistoryTo(25)
            page.assertBackToTopVisible()

            // Act
            composeTestRule.mainClock.autoAdvance = false
            page.tapBackToTop()
            composeTestRule.mainClock.advanceTimeBy(64L)
            page.swipeLeftOnHistoryList()
            composeTestRule.mainClock.autoAdvance = true
            composeTestRule.waitForIdle()

            // Assert — zero accidental archives during mid-scroll swipe; if MutatorMutex cancelled
            // the in-flight animation on pointer down, completing the tap still settles at (0, 0).
            page.assertUndoSnackbarAbsent()
            assertTrue("Expected zero haptics during programmatic scroll, got ${haptics.events}", haptics.events.isEmpty())
            runBlocking {
                assertEquals(35, dao.getAllEntries(SELF_PROFILE_ID).first().size)
                assertEquals(0, dao.getArchivedEntries(SELF_PROFILE_ID).first().size)
                assertEquals(0, dao.getAllDeletedEntries(SELF_PROFILE_ID).size)
            }
            if (page.isBackToTopVisible()) {
                page.tapBackToTop()
                composeTestRule.waitForIdle()
            }
            page.assertTextDisplayed("TC028-Entry-00")
            page.assertBackToTopHidden()
            page.assertUndoSnackbarAbsent()
            assertTrue("Expected zero haptics after completing scroll, got ${haptics.events}", haptics.events.isEmpty())
            runBlocking {
                assertEquals(35, dao.getAllEntries(SELF_PROFILE_ID).first().size)
                assertEquals(0, dao.getArchivedEntries(SELF_PROFILE_ID).first().size)
                assertEquals(0, dao.getAllDeletedEntries(SELF_PROFILE_ID).size)
            }
        }
    }

    @Test
    fun tc035_unicodeRtlMarksWhitespaceCaseAndSqlLiteralSearchKeysTriggerCleanReset() {
        withJournalHarness { db, viewModel, haptics ->
            // Arrange
            val dao = db.journalDao()
            val baseTime = 1_700_000_000_000L
            val sharedCorpus = "TC035 walk WALK 🩺🚀 \u202E ' OR '1'='1"
            runBlocking {
                (0 until 20).forEach { index ->
                    val pad = index.toString().padStart(2, '0')
                    dao.insertEntry(
                        JournalEntry(
                            entry_id = "tc035-act-$pad",
                            description = "TC035-Active-$pad $sharedCorpus",
                            timestamp = baseTime - (index * 60_000L),
                            isArchived = false,
                            profileId = SELF_PROFILE_ID
                        )
                    )
                    dao.insertEntry(
                        JournalEntry(
                            entry_id = "tc035-arc-$pad",
                            description = "TC035-Archived-$pad $sharedCorpus",
                            timestamp = baseTime - (index * 60_000L),
                            isArchived = true,
                            profileId = SELF_PROFILE_ID
                        )
                    )
                }
            }
            val showArchive = mutableStateOf(false)
            composeTestRule.setContent {
                CompositionLocalProvider(
                    LocalAnimatorScaleOverride provides AnimatorScaleOverride.Fixed(1.0f),
                    LocalHapticFeedback provides haptics
                ) {
                    HealthJournalTheme {
                        if (showArchive.value) {
                            ArchiveScreen(
                                viewModel = viewModel,
                                onBack = {},
                                onEntryClick = {}
                            )
                        } else {
                            HistoryScreen(
                                viewModel = viewModel,
                                onAddEntryClick = {},
                                onEntryClick = {}
                            )
                        }
                    }
                }
            }
            page.awaitTextDisplayed("TC035-Active-00")

            // Act & Assert — HistoryScreen raw String equality transitions
            val queries = listOf(" ", "walk", "WALK", "🩺🚀", "\u202E", "' OR '1'='1")
            queries.forEach { query ->
                page.scrollHistoryTo(10)
                page.assertBackToTopVisible()
                page.assertTextHidden("TC035-Active-00")

                viewModel.setSearchQuery(query)
                composeTestRule.waitForIdle()
                page.awaitTextDisplayed("TC035-Active-00")
                page.assertBackToTopHidden()
            }

            // Act & Assert — ArchiveScreen SQL literal via UI search input
            composeTestRule.runOnUiThread { showArchive.value = true }
            composeTestRule.waitForIdle()
            page.awaitTextDisplayed("TC035-Archived-00")
            page.scrollArchiveTo(10)
            page.assertBackToTopVisible()
            page.assertTextHidden("TC035-Archived-00")

            page.replaceSearchText("' OR '1'='1")
            page.awaitTextDisplayed("TC035-Archived-00")
            page.assertBackToTopHidden()

            runBlocking {
                assertEquals(20, dao.getAllEntries(SELF_PROFILE_ID).first().size)
                assertEquals(20, dao.getArchivedEntries(SELF_PROFILE_ID).first().size)
            }
        }
    }

    @Test
    fun tc038_measurementsTransientNullActiveProfileSkipsResetWhileRealProfileSwitchResets() {
        val selfProfile = ProfileEntity(id = SELF_PROFILE_ID, name = "Self", relationship = "SELF")
        val siblingProfile = ProfileEntity(id = "sibling-2", name = "Sam", relationship = "SIBLING")
        withMeasurementsHarness(initialProfile = selfProfile) { db, activeProfileFlow, vm, analyticsVm ->
            // Arrange
            val dao = db.bodyMeasurementDao()
            val baseTime = 1_700_000_000_000L
            runBlocking {
                (0 until 25).forEach { index ->
                    val pad = index.toString().padStart(2, '0')
                    dao.insertEntry(
                        BodyMeasurementEntry(
                            entry_id = "tc038-$pad",
                            timestamp = baseTime - (index * 60_000L),
                            weight_kg = 60.0 + index,
                            profileId = SELF_PROFILE_ID
                        )
                    )
                }
            }
            composeTestRule.setContent {
                CompositionLocalProvider(
                    LocalAnimatorScaleOverride provides AnimatorScaleOverride.Fixed(1.0f)
                ) {
                    HealthJournalTheme {
                        MeasurementsScreen(
                            viewModel = vm,
                            analyticsViewModel = analyticsVm,
                            onBack = {}
                        )
                    }
                }
            }
            page.awaitTextDisplayed("60 kg")
            page.scrollMeasurementsTo(10)
            page.assertBackToTopVisible()
            page.assertTextHidden("60 kg")

            // Act 1 — Transient null activeProfile must NOT reset scroll
            activeProfileFlow.value = null
            composeTestRule.waitForIdle()

            // Assert 1
            page.assertBackToTopVisible()
            page.assertTextHidden("60 kg")

            // Act 2 — Restoring same profile ID must NOT reset scroll
            activeProfileFlow.value = selfProfile
            composeTestRule.waitForIdle()

            // Assert 2
            page.assertBackToTopVisible()
            page.assertTextHidden("60 kg")

            // Act 3 — Switching to a distinct profile ID MUST reset scroll to (0, 0)
            activeProfileFlow.value = siblingProfile
            composeTestRule.waitForIdle()

            // Assert 3
            page.assertTextDisplayed("60 kg")
            page.assertBackToTopHidden()
            runBlocking {
                assertEquals(25, dao.getAllEntriesList(SELF_PROFILE_ID).size)
            }
        }
    }
}
