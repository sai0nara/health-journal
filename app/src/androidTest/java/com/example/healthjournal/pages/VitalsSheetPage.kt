package com.example.healthjournal.pages

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.EntryVitals
import com.example.healthjournal.domain.VitalCategory
import com.example.healthjournal.domain.VitalField
import com.example.healthjournal.ui.components.LocalIs24HourFormatOverride
import com.example.healthjournal.ui.components.LocalTouchExplorationEnabledOverride
import com.example.healthjournal.ui.components.LocalVitalClock
import com.example.healthjournal.ui.components.LocalVitalInitialTimestampOverride
import com.example.healthjournal.ui.components.VitalLogSheet
import com.example.healthjournal.ui.components.VitalsEntrySheet
import com.example.healthjournal.ui.screens.AddEntryScreen
import com.example.healthjournal.ui.screens.MainScreen
import com.example.healthjournal.ui.screens.VitalsScreen
import com.example.healthjournal.ui.theme.HealthJournalTheme
import com.example.healthjournal.util.FakeJournalViewModel
import com.example.healthjournal.viewmodel.TodayDashboardViewModel
import com.example.healthjournal.viewmodel.VitalMetricTab
import com.example.healthjournal.viewmodel.VitalsViewModel
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/** Deterministic test spy for [SoftwareKeyboardController] show/hide invocations. */
class FakeSoftwareKeyboardController : SoftwareKeyboardController {
    var showCount: Int = 0
        private set
    var hideCount: Int = 0
        private set

    override fun show() {
        showCount += 1
    }

    override fun hide() {
        hideCount += 1
    }
}

/**
 * Page Object encapsulating selectors, localized CompositionLocals, focus/cursor/IME queries,
 * touch-target checks, and user actions for [VitalLogSheet], [VitalsEntrySheet], and the inline
 * vitals editor on [AddEntryScreen].
 */
class VitalsSheetPage(
    private val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>
) {

    fun mountVitalLogSheet(
        initialMetric: VitalMetricTab,
        unitSystem: UnitSystem = UnitSystem.METRIC,
        localeTag: String = "en",
        touchExploration: Boolean = false,
        clock: () -> Long = { System.currentTimeMillis() },
        initialTimestampMillis: Long? = null,
        is24HourOverride: Boolean? = null,
        fakeIme: FakeSoftwareKeyboardController = FakeSoftwareKeyboardController(),
        onDismiss: () -> Unit = {},
        onSave: (EntryVitals, Long) -> Unit = { _, _ -> }
    ): FakeSoftwareKeyboardController {
        val (localizedContext, localizedConfig) = applyLocale(localeTag)
        rule.setContent {
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig,
                LocalSoftwareKeyboardController provides fakeIme,
                LocalTouchExplorationEnabledOverride provides touchExploration,
                LocalVitalClock provides clock,
                LocalVitalInitialTimestampOverride provides initialTimestampMillis,
                LocalIs24HourFormatOverride provides is24HourOverride
            ) {
                HealthJournalTheme {
                    var isOpen by remember { mutableStateOf(true) }
                    if (isOpen) {
                        VitalLogSheet(
                            initialMetric = initialMetric,
                            unitSystem = unitSystem,
                            onDismiss = {
                                isOpen = false
                                onDismiss()
                            },
                            onSave = onSave
                        )
                    }
                }
            }
        }
        waitForSheetSettled("vital_log_sheet_title")
        return fakeIme
    }

    fun mountVitalsScreen(
        viewModel: VitalsViewModel,
        initialMetric: VitalMetricTab? = null,
        localeTag: String = "en",
        touchExploration: Boolean = false,
        clock: () -> Long = { System.currentTimeMillis() },
        initialTimestampMillis: Long? = null,
        is24HourOverride: Boolean? = null,
        fakeIme: FakeSoftwareKeyboardController = FakeSoftwareKeyboardController()
    ): FakeSoftwareKeyboardController {
        val (localizedContext, localizedConfig) = applyLocale(localeTag)
        rule.setContent {
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig,
                LocalSoftwareKeyboardController provides fakeIme,
                LocalTouchExplorationEnabledOverride provides touchExploration,
                LocalVitalClock provides clock,
                LocalVitalInitialTimestampOverride provides initialTimestampMillis,
                LocalIs24HourFormatOverride provides is24HourOverride
            ) {
                HealthJournalTheme {
                    VitalsScreen(
                        viewModel = viewModel,
                        onBack = {},
                        initialMetric = initialMetric
                    )
                }
            }
        }
        rule.waitForIdle()
        return fakeIme
    }

    fun mountMainScreenWithTodayVm(
        viewModel: TodayDashboardViewModel,
        localeTag: String = "en",
        touchExploration: Boolean = false,
        clock: () -> Long = { System.currentTimeMillis() },
        initialTimestampMillis: Long? = null,
        is24HourOverride: Boolean? = null,
        fakeIme: FakeSoftwareKeyboardController = FakeSoftwareKeyboardController()
    ): FakeSoftwareKeyboardController {
        val (localizedContext, localizedConfig) = applyLocale(localeTag)
        rule.setContent {
            val state by viewModel.uiState.collectAsState()
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig,
                LocalSoftwareKeyboardController provides fakeIme,
                LocalTouchExplorationEnabledOverride provides touchExploration,
                LocalVitalClock provides clock,
                LocalVitalInitialTimestampOverride provides initialTimestampMillis,
                LocalIs24HourFormatOverride provides is24HourOverride
            ) {
                HealthJournalTheme {
                    MainScreen(
                        state = state,
                        onSaveVital = { vitals, timestamp -> viewModel.logVital(vitals, timestamp) }
                    )
                }
            }
        }
        rule.waitForIdle()
        return fakeIme
    }

    fun mountVitalsEntrySheetDynamicLocale(
        entry: JournalEntry,
        unitSystem: UnitSystem = UnitSystem.METRIC,
        initialLocaleTag: String = "en",
        touchExploration: Boolean = false,
        fakeIme: FakeSoftwareKeyboardController = FakeSoftwareKeyboardController(),
        onDismiss: () -> Unit = {},
        onSave: (VitalCategory, EntryVitals) -> Unit = { _, _ -> }
    ): Pair<FakeSoftwareKeyboardController, (String) -> Unit> {
        var localeTag by mutableStateOf(initialLocaleTag)
        var localePair by mutableStateOf(applyLocale(initialLocaleTag))
        rule.setContent {
            val (localizedContext, localizedConfig) = localePair
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig,
                LocalSoftwareKeyboardController provides fakeIme,
                LocalTouchExplorationEnabledOverride provides touchExploration
            ) {
                HealthJournalTheme {
                    var isOpen by remember { mutableStateOf(true) }
                    if (isOpen) {
                        VitalsEntrySheet(
                            entry = entry,
                            unitSystem = unitSystem,
                            onDismiss = {
                                isOpen = false
                                onDismiss()
                            },
                            onSave = { cat, vitals ->
                                isOpen = false
                                onSave(cat, vitals)
                            }
                        )
                    }
                }
            }
        }
        waitForSheetSettled("vitals_sheet_title")
        val switchLocale: (String) -> Unit = { newTag ->
            if (localeTag != newTag) {
                localeTag = newTag
                localePair = applyLocale(newTag)
                rule.waitForIdle()
            }
        }
        return fakeIme to switchLocale
    }

    fun mountVitalsEntrySheet(
        entry: JournalEntry,
        unitSystem: UnitSystem = UnitSystem.METRIC,
        localeTag: String = "en",
        touchExploration: Boolean = false,
        fakeIme: FakeSoftwareKeyboardController = FakeSoftwareKeyboardController(),
        onDismiss: () -> Unit = {},
        onSave: (VitalCategory, EntryVitals) -> Unit = { _, _ -> }
    ): FakeSoftwareKeyboardController {
        val (localizedContext, localizedConfig) = applyLocale(localeTag)
        rule.setContent {
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig,
                LocalSoftwareKeyboardController provides fakeIme,
                LocalTouchExplorationEnabledOverride provides touchExploration
            ) {
                HealthJournalTheme {
                    var isOpen by remember { mutableStateOf(true) }
                    if (isOpen) {
                        VitalsEntrySheet(
                            entry = entry,
                            unitSystem = unitSystem,
                            onDismiss = {
                                isOpen = false
                                onDismiss()
                            },
                            onSave = { cat, vitals ->
                                isOpen = false
                                onSave(cat, vitals)
                            }
                        )
                    }
                }
            }
        }
        waitForSheetSettled("vitals_sheet_title")
        return fakeIme
    }

    fun mountAddEntryScreen(viewModel: FakeJournalViewModel) {
        applyLocale("en")
        rule.setContent {
            HealthJournalTheme {
                AddEntryScreen(viewModel = viewModel, onBack = {})
            }
        }
        rule.waitForIdle()
    }

    fun restoreLocale(originalLocale: Locale, originalConfig: Configuration) {
        rule.runOnUiThread {
            Locale.setDefault(originalLocale)
            val activity = rule.activity
            @Suppress("DEPRECATION")
            activity.resources.updateConfiguration(originalConfig, activity.resources.displayMetrics)
            @Suppress("DEPRECATION")
            activity.application.resources.updateConfiguration(
                originalConfig,
                activity.application.resources.displayMetrics
            )
        }
    }

    fun assertLogSheetTitle(expected: String) {
        rule.onNodeWithTag("vital_log_sheet_title")
            .assertIsDisplayed()
            .assertTextContains(expected)
    }

    fun assertEntrySheetTitle(expected: String) {
        rule.onNodeWithTag("vitals_sheet_title")
            .assertIsDisplayed()
            .assertTextContains(expected)
    }

    fun selectCategoryChip(category: VitalCategory) {
        val tag = "vital_category_chip_${category.name}"
        rule.onNodeWithTag(tag).performScrollTo()
        rule.waitForIdle()
        rule.onNodeWithTag(tag).performClick()
        rule.waitForIdle()
        if (!isNodeSelected(tag)) {
            // Asynchronous OS IME insets can shift ModalBottomSheet windows mid-touch; retry cleanly.
            rule.onNodeWithTag(tag).performScrollTo()
            rule.waitForIdle()
            rule.onNodeWithTag(tag).performClick()
            rule.waitForIdle()
        }
        if (!isNodeSelected(tag)) {
            rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
            rule.waitForIdle()
        }
        rule.onNodeWithTag(tag).assertIsSelected()
    }

    private fun waitForSheetSettled(titleTag: String) {
        rule.waitForIdle()
        rule.waitUntil(timeoutMillis = 3_000) {
            rule.onAllNodesWithTag(titleTag).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(titleTag).assertIsDisplayed()
        rule.waitForIdle()
    }

    private fun isNodeSelected(tag: String): Boolean =
        rule.onAllNodesWithTag(tag).fetchSemanticsNodes()
            .firstOrNull()
            ?.config
            ?.getOrNull(SemanticsProperties.Selected) == true

    fun assertOnlyFieldsVisible(visible: Set<VitalField>) {
        VitalField.entries.forEach { field ->
            val node = rule.onNodeWithTag(tagFor(field))
            if (field in visible) {
                node.assertExists()
            } else {
                node.assertDoesNotExist()
            }
        }
    }

    fun assertFieldFocused(field: VitalField) {
        rule.onNodeWithTag(tagFor(field)).assertIsFocused()
    }

    fun assertFieldNotFocused(field: VitalField) {
        rule.onNodeWithTag(tagFor(field)).assertIsNotFocused()
    }

    fun assertFieldTextContains(field: VitalField, expected: String) {
        rule.onNodeWithTag(tagFor(field)).performScrollTo().assertTextContains(expected)
    }

    fun assertFieldSelectionRange(field: VitalField, expected: TextRange) {
        val node = rule.onNodeWithTag(tagFor(field)).fetchSemanticsNode()
        val actual = node.config.getOrNull(SemanticsProperties.TextSelectionRange)
        assertEquals("Unexpected TextSelectionRange for $field", expected, actual)
    }

    fun assertFieldHasError(field: VitalField) {
        val node = rule.onNodeWithTag(tagFor(field)).fetchSemanticsNode()
        val error = node.config.getOrNull(SemanticsProperties.Error)
        assertNotNull("Expected SemanticsProperties.Error on $field", error)
    }

    fun assertFieldHasNoError(field: VitalField) {
        val node = rule.onNodeWithTag(tagFor(field)).fetchSemanticsNode()
        val error = node.config.getOrNull(SemanticsProperties.Error)
        assertNull("Expected no SemanticsProperties.Error on $field", error)
    }

    fun assertDateTimePickersAbsent() {
        rule.onNodeWithTag("vital_log_pick_date").assertDoesNotExist()
        rule.onNodeWithTag("vital_log_pick_time").assertDoesNotExist()
    }

    fun assertFieldSupportingErrorTextContains(expected: String) {
        rule.onNodeWithText(expected, substring = true).assertIsDisplayed()
    }

    // --- Area 2 DatePicker, TimePicker & Timestamp Helpers ---

    fun assertTimestampTextContains(expected: String) {
        rule.onNodeWithTag("vital_log_timestamp_text")
            .assertIsDisplayed()
            .assertTextContains(expected, substring = true)
    }

    fun timestampText(): String {
        val node = rule.onNodeWithTag("vital_log_timestamp_text").fetchSemanticsNode()
        return node.config.getOrNull(SemanticsProperties.Text)
            ?.joinToString("") { it.text }
            .orEmpty()
    }

    fun assertFutureDateErrorDisplayed(expectedText: String) {
        rule.onNodeWithTag("vital_log_error_future_date")
            .assertIsDisplayed()
            .assertTextContains(expectedText)
    }

    fun assertFutureDateErrorNotDisplayed() {
        rule.onNodeWithTag("vital_log_error_future_date").assertDoesNotExist()
    }

    fun openDatePicker() {
        rule.waitForIdle()
        rule.onNodeWithTag("vital_log_pick_date").performScrollTo()
        rule.waitForIdle()
        rule.onNodeWithTag("vital_log_pick_date").performClick()
        rule.waitForIdle()
    }

    fun selectCalendarDay(dayOfMonth: Int) {
        val candidates = listOf(
            hasAnyAncestor(isDialog()) and hasText(dayOfMonth.toString(), substring = false) and hasClickAction(),
            hasAnyAncestor(isDialog()) and hasText("November $dayOfMonth, 2026", substring = true) and hasClickAction(),
            hasAnyAncestor(isDialog()) and hasText("$dayOfMonth November 2026", substring = true) and hasClickAction(),
            hasAnyAncestor(isDialog()) and hasContentDescription(" $dayOfMonth", substring = true) and hasClickAction()
        )
        val match = candidates.firstOrNull { matcher ->
            rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        }
        if (match != null) {
            rule.onAllNodes(match)[0].performClick()
        } else {
            val dialogs = rule.onAllNodes(isDialog())
            val idx = (dialogs.fetchSemanticsNodes().size - 1).coerceAtLeast(0)
            val tree = dialogs[idx].printToString(maxDepth = 10)
            throw AssertionError("Could not find day $dayOfMonth in DatePickerDialog. Tree:\n$tree")
        }
        rule.waitForIdle()
    }

    fun confirmDatePicker() {
        rule.onNodeWithTag("vital_log_date_confirm").performClick()
        rule.waitForIdle()
    }

    fun cancelDatePicker() {
        rule.onNodeWithTag("vital_log_date_cancel").performClick()
        rule.waitForIdle()
    }

    fun openTimePicker() {
        rule.waitForIdle()
        rule.onNodeWithTag("vital_log_pick_time").performScrollTo()
        rule.waitForIdle()
        rule.onNodeWithTag("vital_log_pick_time").performClick()
        rule.waitForIdle()
    }

    fun assertTimePickerDisplayed() {
        rule.waitUntil(timeoutMillis = 3_000) {
            rule.onAllNodesWithTag("vital_log_time_picker").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("vital_log_time_picker").assertExists()
        rule.onNodeWithTag("vital_log_time_confirm").assertIsDisplayed()
    }

    fun assertTimePickerHasAmPm(expected12h: Boolean) {
        val amPmNodes = rule.onAllNodesWithText("AM", ignoreCase = true)
            .fetchSemanticsNodes() + rule.onAllNodesWithText("ДП", ignoreCase = true).fetchSemanticsNodes()
        if (expected12h) {
            assertTrue("Expected 12-hour AM/PM toggle inside TimePicker", amPmNodes.isNotEmpty())
        } else {
            assertTrue("Expected 24-hour TimePicker without AM/PM toggle", amPmNodes.isEmpty())
        }
    }

    fun selectTimeOnDial(hour24: Int, minute: Int) {
        val exactHours = hasAnyAncestor(isDialog()) and hasContentDescription("$hour24 hours", substring = false)
        if (rule.onAllNodes(exactHours).fetchSemanticsNodes().isNotEmpty()) {
            rule.onNode(exactHours).performClick()
        } else {
            rule.onNode(
                hasAnyAncestor(isDialog()) and hasContentDescription("$hour24 o'clock", substring = false)
            ).performClick()
        }
        rule.waitForIdle()

        val exactMinutes = hasAnyAncestor(isDialog()) and hasContentDescription("$minute minutes", substring = false)
        if (rule.onAllNodes(exactMinutes).fetchSemanticsNodes().isEmpty()) {
            val minuteToggle = hasAnyAncestor(isDialog()) and
                (hasContentDescription("Select minutes", substring = true) or hasContentDescription("for minutes", substring = true))
            if (rule.onAllNodes(minuteToggle).fetchSemanticsNodes().isNotEmpty()) {
                rule.onAllNodes(minuteToggle)[0].performClick()
                rule.waitForIdle()
            }
            rule.waitUntil(timeoutMillis = 2_000) {
                rule.onAllNodes(exactMinutes).fetchSemanticsNodes().isNotEmpty()
            }
        }
        rule.onNode(exactMinutes).performClick()
        rule.waitForIdle()
    }

    fun confirmTimePicker() {
        rule.onNodeWithTag("vital_log_time_confirm").performClick()
        rule.waitForIdle()
    }

    fun cancelTimePicker() {
        rule.onNodeWithTag("vital_log_time_cancel").performClick()
        rule.waitForIdle()
    }

    // --- Area 2 VitalsScreen & MainScreen Quick-Log Helpers ---

    fun tapVitalsFab() {
        rule.onNodeWithTag("vitals_fab_log").performClick()
        rule.waitForIdle()
    }

    fun tapVitalsEmptyCta() {
        rule.onNodeWithTag("vitals_empty_cta").performClick()
        rule.waitForIdle()
    }

    fun tapTodayQuickLogFab() {
        rule.onNodeWithTag("today_quick_log_fab").performClick()
        rule.waitForIdle()
    }

    fun assertQuickLogVitalsLabel(expected: String) {
        rule.onNodeWithTag("quick_log_vitals")
            .assertIsDisplayed()
            .assertTextContains(expected)
    }

    fun tapQuickLogVitals() {
        rule.onNodeWithTag("quick_log_vitals").performClick()
        rule.waitForIdle()
    }

    fun assertQuickLogPickerTitle(expected: String) {
        rule.onNodeWithTag("quick_log_vitals_picker_title")
            .assertIsDisplayed()
            .assertTextContains(expected)
    }

    fun selectQuickLogVital(tab: VitalMetricTab) {
        rule.onNodeWithTag("quick_log_vital_${tab.name}").performClick()
        rule.waitForIdle()
    }

    fun assertQuickLogSheetDismissed() {
        rule.onNodeWithTag("quick_log_bottom_sheet").assertDoesNotExist()
    }

    fun assertTodayCarouselShowsText(expected: String) {
        rule.onNodeWithTag("overview_vitals_card")
            .assertIsDisplayed()
            .assertTextContains(expected, substring = true)
    }

    fun assertRecentActivityRowContains(index: Int, expected: String) {
        rule.onAllNodesWithTag("recent_activity_row")[index]
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains(expected, substring = true)
    }

    fun rapidDoubleTapLogSave() {
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("vital_log_save").performScrollTo().performClick()
        rule.onNodeWithTag("vital_log_save").performClick()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    fun assertTouchTargetAtLeast48dp(field: VitalField) {
        assertNodeTouchTargetAtLeast48dp(tagFor(field))
    }

    fun assertCategoryChipsMinTouchTarget48dp() {
        VitalCategory.entries.forEach { category ->
            assertNodeTouchTargetAtLeast48dp("vital_category_chip_${category.name}")
        }
    }

    fun typeInto(field: VitalField, text: String) {
        rule.onNodeWithTag(tagFor(field)).performScrollTo().performTextInput(text)
    }

    fun setFieldTextDirectly(field: VitalField, text: String) {
        rule.onNodeWithTag(tagFor(field))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.SetText) {
                it(androidx.compose.ui.text.AnnotatedString(text))
            }
        rule.waitForIdle()
    }

    fun replaceText(field: VitalField, text: String) {
        val node = rule.onNodeWithTag(tagFor(field)).performScrollTo()
        node.performTextClearance()
        node.performTextInput(text)
    }

    fun clearField(field: VitalField) {
        rule.onNodeWithTag(tagFor(field)).performScrollTo().performTextClearance()
    }

    fun triggerImeAction(field: VitalField) {
        rule.onNodeWithTag(tagFor(field)).performScrollTo().performImeAction()
        rule.waitForIdle()
    }

    fun focusField(field: VitalField) {
        rule.onNodeWithTag(tagFor(field)).performScrollTo()
        rule.waitForIdle()
        rule.onNodeWithTag(tagFor(field)).performClick()
        rule.waitForIdle()
    }

    fun tapLogSave() {
        rule.onNodeWithTag("vital_log_save").performScrollTo()
        rule.waitForIdle()
        rule.onNodeWithTag("vital_log_save").performClick()
        rule.waitForIdle()
    }

    fun triggerConcurrentDoneAndSaveOnLogSheet(terminalField: VitalField) {
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag(tagFor(terminalField)).performImeAction()
        rule.onNodeWithTag("vital_log_save").performClick()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    fun assertLogSaveEnabled() {
        rule.onNodeWithTag("vital_log_save").performScrollTo().assertIsEnabled()
    }

    fun assertLogSaveDisabled() {
        rule.onNodeWithTag("vital_log_save").performScrollTo().assertIsNotEnabled()
    }

    fun tapEntrySave() {
        rule.onNodeWithTag("vitals_save").performScrollTo()
        rule.waitForIdle()
        rule.onNodeWithTag("vitals_save").performClick()
        rule.waitForIdle()
    }

    fun rapidDoubleTapEntrySave() {
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("vitals_save").performScrollTo().performClick()
        rule.onNodeWithTag("vitals_save").performClick()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    fun tapVitalHistoryDelete(entryId: String) {
        rule.waitUntil(timeoutMillis = 3_000) {
            rule.onAllNodesWithTag("vitals_delete_$entryId").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("vitals_delete_$entryId").performScrollTo().performClick()
        rule.waitForIdle()
    }

    fun assertVitalHistoryCardAbsent(entryId: String) {
        rule.onNodeWithTag("vitals_delete_$entryId").assertDoesNotExist()
    }

    fun assertVitalDeleteSnackbar(expectedMessage: String, expectedUndoLabel: String) {
        rule.waitUntil(timeoutMillis = 3_000) {
            rule.onAllNodesWithText(expectedMessage).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(expectedMessage).assertIsDisplayed()
        rule.onNodeWithText(expectedUndoLabel).assertIsDisplayed()
    }

    fun tapSnackbarUndo(undoLabel: String) {
        rule.onNodeWithText(undoLabel).performClick()
        rule.waitForIdle()
    }

    fun assertEntrySaveEnabled() {
        rule.onNodeWithTag("vitals_save").performScrollTo().assertIsEnabled()
    }

    fun assertEntrySaveDisabled() {
        rule.onNodeWithTag("vitals_save").performScrollTo().assertIsNotEnabled()
    }

    fun assertLogSheetDismissed() {
        rule.onNodeWithTag("vital_log_sheet_title").assertDoesNotExist()
    }

    fun assertEntrySheetDismissed() {
        rule.onNodeWithTag("vitals_sheet_title").assertDoesNotExist()
    }

    fun assertEntrySheetDisplayed() {
        rule.onNodeWithTag("vitals_sheet_title").assertIsDisplayed()
    }

    // --- AddEntryScreen Inline Helpers ---

    fun enterAddEntryNote(text: String) {
        rule.onNodeWithText("How are you feeling today?").performTextInput(text)
    }

    fun assertAddEntryNoteContains(text: String) {
        rule.onNodeWithText("How are you feeling today?").assertTextContains(text)
    }

    fun assertAddEntrySaveDisabled() {
        rule.onNodeWithText("Save Entry").performScrollTo().assertIsNotEnabled()
    }

    private fun assertNodeTouchTargetAtLeast48dp(tag: String) {
        val node = rule.onNodeWithTag(tag).performScrollTo().fetchSemanticsNode()
        val heightDp = with(rule.density) { node.touchBoundsInRoot.height.toDp() }
        val widthDp = with(rule.density) { node.touchBoundsInRoot.width.toDp() }
        assertTrue(
            "Touch target for '$tag' too small: ${widthDp} x $heightDp",
            heightDp >= 47.9.dp && widthDp >= 47.9.dp
        )
    }

    private fun applyLocale(localeTag: String): Pair<Context, Configuration> {
        lateinit var result: Pair<Context, Configuration>
        rule.runOnUiThread {
            val locale = Locale.forLanguageTag(localeTag)
            Locale.setDefault(locale)
            val activity = rule.activity
            val config = Configuration(activity.resources.configuration).apply {
                setLocale(locale)
            }
            @Suppress("DEPRECATION")
            activity.resources.updateConfiguration(config, activity.resources.displayMetrics)
            @Suppress("DEPRECATION")
            activity.application.resources.updateConfiguration(
                config,
                activity.application.resources.displayMetrics
            )
            result = activity.createConfigurationContext(config) to config
        }
        return result
    }

    private fun tagFor(field: VitalField): String = when (field) {
        VitalField.SYSTOLIC -> "vitals_field_systolic"
        VitalField.DIASTOLIC -> "vitals_field_diastolic"
        VitalField.HEART_RATE -> "vitals_field_hr"
        VitalField.GLUCOSE -> "vitals_field_glucose"
        VitalField.TEMPERATURE -> "vitals_field_temperature"
        VitalField.SPO2 -> "vitals_field_spo2"
    }
}
