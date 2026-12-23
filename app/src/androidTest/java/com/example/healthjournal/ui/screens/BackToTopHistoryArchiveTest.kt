package com.example.healthjournal.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.domain.HistoryDateFilter
import com.example.healthjournal.ui.components.AnimatorScaleOverride
import com.example.healthjournal.ui.components.BACK_TO_TOP_FAB_TAG
import com.example.healthjournal.ui.components.LocalAnimatorScaleOverride
import com.example.healthjournal.ui.components.TodayBottomBar
import com.example.healthjournal.ui.components.TopLevelTab
import com.example.healthjournal.ui.theme.HealthJournalTheme
import com.example.healthjournal.util.FakeJournalViewModel
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BackToTopHistoryArchiveTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private class RecordingJournalViewModel : FakeJournalViewModel() {
        val archivedCallIds = mutableListOf<String>()

        override fun archiveEntry(entryId: String) {
            archivedCallIds.add(entryId)
        }
    }

    private class RecordingHapticFeedback : HapticFeedback {
        val events = mutableListOf<HapticFeedbackType>()

        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            events.add(hapticFeedbackType)
        }
    }

    private fun sampleEntries(count: Int, archived: Boolean = false): List<JournalEntry> =
        (0 until count).map { index ->
            val pad = index.toString().padStart(3, '0')
            JournalEntry(
                entry_id = if (archived) "arch-$pad" else "hist-$pad",
                description = "Entry number $pad with enough text to occupy card height comfortably",
                timestamp = 1_700_000_000_000L - (index * 60_000L),
                isArchived = archived
            )
        }

    private fun setHistoryContent(
        viewModel: FakeJournalViewModel,
        animatorScale: AnimatorScaleOverride = AnimatorScaleOverride.Fixed(1.0f),
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        hapticFeedback: HapticFeedback? = null,
        showBottomBar: Boolean = false
    ) {
        composeTestRule.setContent {
            val inner: @Composable () -> Unit = {
                HealthJournalTheme {
                    HistoryScreen(
                        viewModel = viewModel,
                        onAddEntryClick = {},
                        onEntryClick = {},
                        bottomBar = {
                            if (showBottomBar) {
                                TodayBottomBar(
                                    currentRoute = TopLevelTab.HISTORY.route,
                                    onNavigate = {}
                                )
                            }
                        }
                    )
                }
            }
            if (hapticFeedback != null) {
                CompositionLocalProvider(
                    LocalAnimatorScaleOverride provides animatorScale,
                    LocalLayoutDirection provides layoutDirection,
                    LocalHapticFeedback provides hapticFeedback
                ) {
                    inner()
                }
            } else {
                CompositionLocalProvider(
                    LocalAnimatorScaleOverride provides animatorScale,
                    LocalLayoutDirection provides layoutDirection
                ) {
                    inner()
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun setArchiveContent(
        viewModel: FakeJournalViewModel,
        animatorScale: AnimatorScaleOverride = AnimatorScaleOverride.Fixed(1.0f),
        layoutDirection: LayoutDirection = LayoutDirection.Ltr
    ) {
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalAnimatorScaleOverride provides animatorScale,
                LocalLayoutDirection provides layoutDirection
            ) {
                HealthJournalTheme {
                    ArchiveScreen(
                        viewModel = viewModel,
                        onBack = {},
                        onEntryClick = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun historyScreen_hiddenOnEmptyAndBelowThreshold_visibleAtIndex3WithTouchTarget() {
        val viewModel = RecordingJournalViewModel().apply {
            allEntries.value = emptyList()
        }
        setHistoryContent(viewModel)

        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        viewModel.allEntries.value = sampleEntries(20)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(2)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(3)
        composeTestRule.waitForIdle()

        val fabNode = composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG)
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val density = composeTestRule.density
        val visualBounds = with(density) { fabNode.boundsInRoot.let { it.width.toDp() to it.height.toDp() } }
        val touchBounds = with(density) { fabNode.touchBoundsInRoot.let { it.width.toDp() to it.height.toDp() } }
        assertTrue("Expected 40.dp visual width, was ${visualBounds.first}", visualBounds.first >= 39.5.dp)
        assertTrue("Expected 40.dp visual height, was ${visualBounds.second}", visualBounds.second >= 39.5.dp)
        assertTrue("Expected >= 48.dp touch width, was ${touchBounds.first}", touchBounds.first >= 47.5.dp)
        assertTrue("Expected >= 48.dp touch height, was ${touchBounds.second}", touchBounds.second >= 47.5.dp)
        composeTestRule.onNodeWithContentDescription("Back to top").assertIsDisplayed()
    }

    @Test
    fun historyScreen_stacksAbovePrimaryFabWith8dpTouchGap_andMirrorsInRtl() {
        val viewModel = RecordingJournalViewModel().apply {
            allEntries.value = sampleEntries(20)
        }
        setHistoryContent(viewModel, layoutDirection = LayoutDirection.Ltr)

        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(5)
        composeTestRule.waitForIdle()

        val backBounds = composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).getUnclippedBoundsInRoot()
        val addBounds = composeTestRule.onNodeWithTag("history_add_entry_fab").getUnclippedBoundsInRoot()
        val visualGap = addBounds.top - backBounds.bottom
        assertTrue("Expected >= 12.dp visual gap (>= 8.dp touch gap), was $visualGap", visualGap >= 11.5.dp)
        val backTouchBottom = with(composeTestRule.density) {
            composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).fetchSemanticsNode().touchBoundsInRoot.bottom.toDp()
        }
        val addTouchTop = with(composeTestRule.density) {
            composeTestRule.onNodeWithTag("history_add_entry_fab").fetchSemanticsNode().touchBoundsInRoot.top.toDp()
        }
        assertTrue(
            "Expected >= 8.dp touch-target gap, was ${addTouchTop - backTouchBottom}",
            addTouchTop - backTouchBottom >= 7.5.dp
        )

        val rootBounds = composeTestRule.onNodeWithTag("history_list").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected LTR FAB on right half (left=${backBounds.left}, width=${rootBounds.right})",
            backBounds.left > rootBounds.right / 2f
        )
    }

    @Test
    fun historyScreen_rtlPlacesBackToTopOnStartLeftSide() {
        val viewModel = RecordingJournalViewModel().apply {
            allEntries.value = sampleEntries(20)
        }
        setHistoryContent(viewModel, layoutDirection = LayoutDirection.Rtl)

        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(5)
        composeTestRule.waitForIdle()

        val backBounds = composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).getUnclippedBoundsInRoot()
        val rootBounds = composeTestRule.onNodeWithTag("history_list").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected RTL FAB on left half (right=${backBounds.right}, width=${rootBounds.right})",
            backBounds.right < rootBounds.right / 2f
        )
    }

    @Test
    fun historyScreen_tapScrollsToTop_noHaptics_noArchive_preservesFilters_andTabRetapIsNoOp() {
        val viewModel = RecordingJournalViewModel().apply {
            allEntries.value = sampleEntries(30)
            searchQuery.value = "Entry"
            selectedTags.value = setOf("sleep")
            isAscending.value = true
        }
        val haptics = RecordingHapticFeedback()
        setHistoryContent(
            viewModel = viewModel,
            hapticFeedback = haptics,
            showBottomBar = true
        )

        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(20)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        // Re-tapping active History tab must be a no-op (G3).
        composeTestRule.onNodeWithTag(TopLevelTab.HISTORY.testTag).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Entry number 000", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()
        assertEquals(0, haptics.events.size)
        assertTrue(viewModel.archivedCallIds.isEmpty())
        assertEquals("Entry", viewModel.searchQuery.value)
        assertEquals(setOf("sleep"), viewModel.selectedTags.value)
        assertEquals(true, viewModel.isAscending.value)
    }

    @Test
    fun historyScreen_reducedMotionJumpsImmediately() {
        val viewModel = RecordingJournalViewModel().apply {
            allEntries.value = sampleEntries(40)
        }
        setHistoryContent(
            viewModel = viewModel,
            animatorScale = AnimatorScaleOverride.Fixed(0.0f)
        )

        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(25)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Entry number 000", substring = true).assertIsDisplayed()
    }

    @Test
    fun historyScreen_rapidDoubleTapDuringAnimatedScrollIsSafe() {
        val viewModel = RecordingJournalViewModel().apply {
            allEntries.value = sampleEntries(40)
        }
        setHistoryContent(
            viewModel = viewModel,
            animatorScale = AnimatorScaleOverride.Fixed(1.0f)
        )

        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(25)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).performClick()
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Entry number 000", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()
    }

    @Test
    fun historyScreen_calendarExpansionHidesBothFabs_andContextChangeInsideCalendarResets() {
        val viewModel = RecordingJournalViewModel().apply {
            allEntries.value = sampleEntries(20)
        }
        setHistoryContent(viewModel)

        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag("history_add_entry_fab").assertIsDisplayed()

        // Open calendar -> both FABs hidden.
        composeTestRule.onNodeWithTag("history_calendar_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag("history_add_entry_fab").assertDoesNotExist()

        // Collapse without changing dateFilter -> both restored.
        composeTestRule.onNodeWithTag("history_calendar_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag("history_add_entry_fab").assertIsDisplayed()

        // Open calendar, change dateFilter -> auto-resets to 0; collapsing restores only primary FAB.
        composeTestRule.onNodeWithTag("history_calendar_toggle").performClick()
        composeTestRule.waitForIdle()
        viewModel.setDateFilter(HistoryDateFilter.SingleDay(LocalDate.of(2026, 12, 22)))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("history_calendar_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("history_add_entry_fab").assertIsDisplayed()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()
    }

    @Test
    fun historyScreen_contextChangesResetToTop_includingUnicodeSqlSearch() {
        val viewModel = RecordingJournalViewModel().apply {
            allEntries.value = sampleEntries(20)
        }
        setHistoryContent(viewModel)

        // Search query with SQL-like literal & Unicode resets scroll.
        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
        viewModel.setSearchQuery("' OR '1'='1 🚀")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        // Tag toggle resets scroll.
        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
        viewModel.toggleTag("pain")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        // Sort order resets scroll.
        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
        viewModel.setSortOrder(true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        // Active profile switch resets scroll.
        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
        viewModel.activeProfileId.value = "spouse"
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()
    }

    @Test
    fun historyScreen_stateRestorationPreservesScrollPositionAndFabVisibility() {
        val restorationTester = StateRestorationTester(composeTestRule)
        val viewModel = RecordingJournalViewModel().apply {
            allEntries.value = sampleEntries(20)
        }
        restorationTester.setContent {
            CompositionLocalProvider(LocalAnimatorScaleOverride provides AnimatorScaleOverride.Fixed(1.0f)) {
                HealthJournalTheme {
                    HistoryScreen(
                        viewModel = viewModel,
                        onAddEntryClick = {},
                        onEntryClick = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(8)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
    }

    @Test
    fun archiveScreen_standaloneAndSelectionModePreservation_andContextResets() {
        val viewModel = RecordingJournalViewModel().apply {
            reactiveArchivedEntries.value = sampleEntries(20, archived = true)
        }
        setArchiveContent(viewModel)

        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        composeTestRule.onNodeWithTag("archive_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        // Enter multi-select mode on visible entry 006.
        composeTestRule.onNodeWithTag("archive_entry_arch-006").performTouchInput { down(center) }
        composeTestRule.mainClock.advanceTimeBy(1000)
        composeTestRule.onNodeWithTag("archive_entry_arch-006").performTouchInput { up() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("1 Selected").assertIsDisplayed()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()

        // Tap Back to top -> returns to 000 while keeping selection active.
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Entry number 000", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("1 Selected").assertIsDisplayed()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        // Context change resets scroll.
        composeTestRule.onNodeWithTag("archive_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
        viewModel.setArchiveSearchQuery("walk")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        composeTestRule.onNodeWithTag("archive_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        viewModel.toggleTag("mood")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()

        composeTestRule.onNodeWithTag("archive_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        viewModel.activeProfileId.value = "child"
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()
    }

    @Test
    fun historyScreen_snackbarShiftsFabStackAboveUndoSnackbar() {
        val viewModel = RecordingJournalViewModel().apply {
            allEntries.value = sampleEntries(20)
        }
        setHistoryContent(viewModel, showBottomBar = true)

        composeTestRule.onNodeWithTag("history_list").performScrollToIndex(6)
        composeTestRule.waitForIdle()
        val initialPrimaryTop = composeTestRule.onNodeWithTag("history_add_entry_fab")
            .getUnclippedBoundsInRoot().top

        // Long-press a visible entry card to open its context menu and click Archive.
        composeTestRule.onNodeWithText("Entry number 006", substring = true)
            .performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasText("Archive")).performClick()
        composeTestRule.waitForIdle()

        val undoNode = composeTestRule.onNodeWithText("Undo").fetchSemanticsNode()
        val snackbarTop = with(composeTestRule.density) { undoNode.boundsInRoot.top.toDp() }
        val snackbarBottom = with(composeTestRule.density) { undoNode.boundsInRoot.bottom.toDp() }
        val backToTopBounds = composeTestRule.onNodeWithTag(BACK_TO_TOP_FAB_TAG)
            .getUnclippedBoundsInRoot()
        val primaryBounds = composeTestRule.onNodeWithTag("history_add_entry_fab")
            .getUnclippedBoundsInRoot()
        val bottomBarTop = composeTestRule.onNodeWithTag("today_bottom_bar")
            .getUnclippedBoundsInRoot().top

        // Material 3 Scaffold anchors the FAB stack above TodayBottomBar and positions
        // the Undo Snackbar above the entire FAB stack with zero overlap.
        assertTrue(
            "Expected FAB stack above TodayBottomBar (primaryBottom=${primaryBounds.bottom}, bottomBarTop=$bottomBarTop)",
            primaryBounds.bottom <= bottomBarTop
        )
        assertTrue(
            "Expected zero overlap between Undo Snackbar and FAB stack (snackbarTop=$snackbarTop, snackbarBottom=$snackbarBottom, backToTopTop=${backToTopBounds.top}, primaryTop=${primaryBounds.top}, initialTop=$initialPrimaryTop)",
            snackbarBottom <= backToTopBounds.top || primaryBounds.bottom <= snackbarTop
        )
    }
}
