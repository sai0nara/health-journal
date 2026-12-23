package com.example.healthjournal.pages

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.example.healthjournal.R
import com.example.healthjournal.ui.components.BACK_TO_TOP_FAB_TAG
import com.example.healthjournal.util.targetString

/**
 * Page object encapsulating selectors and user interactions for the shared `BackToTopFab`
 * and its four chronological history lists (`HistoryScreen`, `ArchiveScreen`, `VitalsScreen`,
 * and `MeasurementsScreen`). Tests keep zero raw tags or string resource IDs.
 */
class BackToTopPage(private val rule: ComposeTestRule) {

    val backToTopLabel: String = targetString(R.string.history_cd_back_to_top)
    val undoLabel: String = targetString(R.string.history_undo)

    fun scrollHistoryTo(index: Int) {
        rule.onNodeWithTag("history_list").performScrollToIndex(index)
        rule.waitForIdle()
    }

    fun scrollArchiveTo(index: Int) {
        rule.onNodeWithTag("archive_list").performScrollToIndex(index)
        rule.waitForIdle()
    }

    fun scrollMeasurementsTo(index: Int) {
        rule.onNodeWithTag("measurements_list").performScrollToIndex(index)
        rule.waitForIdle()
    }

    fun tapBackToTop() {
        rule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).performClick()
    }

    fun swipeLeftOnHistoryList() {
        rule.onNodeWithTag("history_list").performTouchInput {
            swipeLeft()
        }
    }

    fun swipeLeftOnHistoryRow(rowText: String) {
        rule.onNodeWithText(rowText, substring = true).performTouchInput {
            swipeLeft()
        }
    }

    fun replaceSearchText(text: String) {
        val searchNode = rule.onNode(hasSetTextAction())
        searchNode.performTextClearance()
        searchNode.performTextInput(text)
        rule.waitForIdle()
    }

    fun awaitTextDisplayed(substring: String, timeoutMillis: Long = 10_000) {
        rule.waitUntil(timeoutMillis = timeoutMillis) {
            rule.onAllNodesWithText(substring, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    fun awaitBackToTopVisible(timeoutMillis: Long = 5_000) {
        rule.waitUntil(timeoutMillis = timeoutMillis) {
            rule.onAllNodesWithText(backToTopLabel).fetchSemanticsNodes().isNotEmpty() ||
                runCatching {
                    rule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).fetchSemanticsNode()
                    true
                }.getOrDefault(false)
        }
    }

    fun isBackToTopVisible(): Boolean =
        rule.onAllNodesWithText(backToTopLabel).fetchSemanticsNodes().isNotEmpty() ||
            runCatching {
                rule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).fetchSemanticsNode()
                true
            }.getOrDefault(false)

    fun assertBackToTopVisible() {
        rule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertIsDisplayed()
        rule.onNodeWithContentDescription(backToTopLabel).assertIsDisplayed()
    }

    fun assertBackToTopHidden() {
        rule.onNodeWithTag(BACK_TO_TOP_FAB_TAG).assertDoesNotExist()
    }

    fun assertTextDisplayed(substring: String) {
        rule.onNodeWithText(substring, substring = true).assertIsDisplayed()
    }

    fun assertTextHidden(substring: String) {
        rule.onNodeWithText(substring, substring = true).assertDoesNotExist()
    }

    fun assertUndoSnackbarAbsent() {
        rule.onNodeWithText(undoLabel).assertDoesNotExist()
    }
}
