package com.example.healthjournal.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BackToTopPolicyTest {

    // ---- Visibility threshold (G4, G10, G16) ----

    @Test
    fun shouldShow_emptyList_returnsFalseRegardlessOfIndex() {
        assertFalse(BackToTopPolicy.shouldShow(listIsNotEmpty = false, firstVisibleItemIndex = 0))
        assertFalse(BackToTopPolicy.shouldShow(listIsNotEmpty = false, firstVisibleItemIndex = 3))
        assertFalse(BackToTopPolicy.shouldShow(listIsNotEmpty = false, firstVisibleItemIndex = 50))
    }

    @Test
    fun shouldShow_belowThreshold_returnsFalse() {
        assertFalse(BackToTopPolicy.shouldShow(listIsNotEmpty = true, firstVisibleItemIndex = -1))
        assertFalse(BackToTopPolicy.shouldShow(listIsNotEmpty = true, firstVisibleItemIndex = 0))
        assertFalse(BackToTopPolicy.shouldShow(listIsNotEmpty = true, firstVisibleItemIndex = 1))
        assertFalse(BackToTopPolicy.shouldShow(listIsNotEmpty = true, firstVisibleItemIndex = 2))
    }

    @Test
    fun shouldShow_atOrAboveThreshold_returnsTrue() {
        assertTrue(BackToTopPolicy.shouldShow(listIsNotEmpty = true, firstVisibleItemIndex = 3))
        assertTrue(BackToTopPolicy.shouldShow(listIsNotEmpty = true, firstVisibleItemIndex = 4))
        assertTrue(BackToTopPolicy.shouldShow(listIsNotEmpty = true, firstVisibleItemIndex = 15))
        assertTrue(BackToTopPolicy.shouldShow(listIsNotEmpty = true, firstVisibleItemIndex = 16))
        assertTrue(BackToTopPolicy.shouldShow(listIsNotEmpty = true, firstVisibleItemIndex = 500))
    }

    @Test
    fun shouldShow_inlinePanelExpanded_returnsFalse() {
        assertFalse(
            BackToTopPolicy.shouldShow(
                listIsNotEmpty = true,
                firstVisibleItemIndex = 3,
                isInlinePanelExpanded = true
            )
        )
        assertFalse(
            BackToTopPolicy.shouldShow(
                listIsNotEmpty = true,
                firstVisibleItemIndex = 25,
                isInlinePanelExpanded = true
            )
        )
    }

    // ---- Animator duration scale & motion durations (G8, G12) ----

    @Test
    fun effectiveAnimatorScale_defaultsNullAndNaNToOne() {
        assertEquals(1.0f, BackToTopPolicy.effectiveAnimatorScale(null), 0.0f)
        assertEquals(1.0f, BackToTopPolicy.effectiveAnimatorScale(Float.NaN), 0.0f)
        assertEquals(0.0f, BackToTopPolicy.effectiveAnimatorScale(0.0f), 0.0f)
        assertEquals(-0.1f, BackToTopPolicy.effectiveAnimatorScale(-0.1f), 0.0f)
        assertEquals(0.5f, BackToTopPolicy.effectiveAnimatorScale(0.5f), 0.0f)
        assertEquals(1.0f, BackToTopPolicy.effectiveAnimatorScale(1.0f), 0.0f)
        assertEquals(2.0f, BackToTopPolicy.effectiveAnimatorScale(2.0f), 0.0f)
        assertEquals(10.0f, BackToTopPolicy.effectiveAnimatorScale(10.0f), 0.0f)
    }

    @Test
    fun isReducedMotion_trueOnlyForZeroOrNegative() {
        assertTrue(BackToTopPolicy.isReducedMotion(0.0f))
        assertTrue(BackToTopPolicy.isReducedMotion(-0.0f))
        assertTrue(BackToTopPolicy.isReducedMotion(-0.1f))
        assertTrue(BackToTopPolicy.isReducedMotion(-1.0f))

        assertFalse(BackToTopPolicy.isReducedMotion(null))
        assertFalse(BackToTopPolicy.isReducedMotion(Float.NaN))
        assertFalse(BackToTopPolicy.isReducedMotion(0.1f))
        assertFalse(BackToTopPolicy.isReducedMotion(0.5f))
        assertFalse(BackToTopPolicy.isReducedMotion(1.0f))
        assertFalse(BackToTopPolicy.isReducedMotion(2.0f))
        assertFalse(BackToTopPolicy.isReducedMotion(10.0f))
    }

    @Test
    fun transitionDurations_zeroWhenReducedMotionElseMaterialTokens() {
        assertEquals(0, BackToTopPolicy.enterDurationMs(0.0f))
        assertEquals(0, BackToTopPolicy.exitDurationMs(0.0f))
        assertEquals(0, BackToTopPolicy.enterDurationMs(-1.0f))
        assertEquals(0, BackToTopPolicy.exitDurationMs(-1.0f))

        assertEquals(150, BackToTopPolicy.enterDurationMs(null))
        assertEquals(100, BackToTopPolicy.exitDurationMs(null))
        assertEquals(150, BackToTopPolicy.enterDurationMs(0.5f))
        assertEquals(100, BackToTopPolicy.exitDurationMs(0.5f))
        assertEquals(150, BackToTopPolicy.enterDurationMs(1.0f))
        assertEquals(100, BackToTopPolicy.exitDurationMs(1.0f))
        assertEquals(150, BackToTopPolicy.enterDurationMs(5.0f))
        assertEquals(100, BackToTopPolicy.exitDurationMs(5.0f))
    }

    // ---- Tap action resolution (G5, G8, G9, G15) ----

    @Test
    fun resolveTapAction_hiddenOrJobActiveOrNegativeIndex_ignores() {
        assertEquals(
            BackToTopScrollAction.Ignore,
            BackToTopPolicy.resolveTapAction(
                isVisible = false,
                isScrollJobActive = false,
                firstVisibleItemIndex = 10,
                rawAnimatorDurationScale = 1.0f
            )
        )
        assertEquals(
            BackToTopScrollAction.Ignore,
            BackToTopPolicy.resolveTapAction(
                isVisible = true,
                isScrollJobActive = true,
                firstVisibleItemIndex = 10,
                rawAnimatorDurationScale = 1.0f
            )
        )
        assertEquals(
            BackToTopScrollAction.Ignore,
            BackToTopPolicy.resolveTapAction(
                isVisible = true,
                isScrollJobActive = false,
                firstVisibleItemIndex = -1,
                rawAnimatorDurationScale = 1.0f
            )
        )
    }

    @Test
    fun resolveTapAction_reducedMotion_alwaysInstantJumpEvenWhenDeep() {
        assertEquals(
            BackToTopScrollAction.InstantJump(targetIndex = 0, scrollOffset = 0),
            BackToTopPolicy.resolveTapAction(
                isVisible = true,
                isScrollJobActive = false,
                firstVisibleItemIndex = 3,
                rawAnimatorDurationScale = 0.0f
            )
        )
        assertEquals(
            BackToTopScrollAction.InstantJump(targetIndex = 0, scrollOffset = 0),
            BackToTopPolicy.resolveTapAction(
                isVisible = true,
                isScrollJobActive = false,
                firstVisibleItemIndex = 500,
                rawAnimatorDurationScale = -1.0f
            )
        )
    }

    @Test
    fun resolveTapAction_midRange3To15_animatesDirectly() {
        listOf(3, 14, 15).forEach { index ->
            listOf(null, 0.5f, 1.0f, 5.0f).forEach { scale ->
                assertEquals(
                    BackToTopScrollAction.AnimatedDirect(targetIndex = 0, scrollOffset = 0),
                    BackToTopPolicy.resolveTapAction(
                        isVisible = true,
                        isScrollJobActive = false,
                        firstVisibleItemIndex = index,
                        rawAnimatorDurationScale = scale
                    )
                )
            }
        }
    }

    @Test
    fun resolveTapAction_deepRangeAbove15_preSnapsTo15ThenAnimates() {
        listOf(16, 100, 500).forEach { index ->
            assertEquals(
                BackToTopScrollAction.PreSnapThenAnimate(
                    preSnapIndex = 15,
                    preSnapOffset = 0,
                    targetIndex = 0,
                    targetOffset = 0
                ),
                BackToTopPolicy.resolveTapAction(
                    isVisible = true,
                    isScrollJobActive = false,
                    firstVisibleItemIndex = index,
                    rawAnimatorDurationScale = 1.0f
                )
            )
        }
    }

    // ---- Bundle-safe context keys & reset decisions (G6, G13, G17, G20, G21) ----

    @Test
    fun historyContextKey_capturesAllDimensionsAndRawSearchEquality() {
        val base = BackToTopPolicy.historyContextKey(
            activeProfileId = "self",
            searchQuery = "headache",
            selectedTags = setOf("b", "a"),
            dateFilter = HistoryDateFilter.All,
            isAscending = false
        )
        val reorderedTags = BackToTopPolicy.historyContextKey(
            activeProfileId = "self",
            searchQuery = "headache",
            selectedTags = setOf("a", "b"),
            dateFilter = HistoryDateFilter.All,
            isAscending = false
        )
        assertEquals(base, reorderedTags)

        val differentProfile = BackToTopPolicy.historyContextKey(
            "child", "headache", setOf("a", "b"), HistoryDateFilter.All, false
        )
        val differentSort = BackToTopPolicy.historyContextKey(
            "self", "headache", setOf("a", "b"), HistoryDateFilter.All, true
        )
        val singleDay = BackToTopPolicy.historyContextKey(
            "self", "headache", setOf("a", "b"),
            HistoryDateFilter.SingleDay(LocalDate.of(2026, 12, 22)), false
        )
        val period = BackToTopPolicy.historyContextKey(
            "self", "headache", setOf("a", "b"),
            HistoryDateFilter.Period(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 22)), false
        )
        assertNotEquals(base, differentProfile)
        assertNotEquals(base, differentSort)
        assertNotEquals(base, singleDay)
        assertNotEquals(singleDay, period)

        // Raw string equality (G20): whitespace, case, Unicode/emoji/RTL, SQL-like literal
        val empty = BackToTopPolicy.historyContextKey("self", "", emptySet(), HistoryDateFilter.All, false)
        val space = BackToTopPolicy.historyContextKey("self", " ", emptySet(), HistoryDateFilter.All, false)
        val upper = BackToTopPolicy.historyContextKey("self", "A", emptySet(), HistoryDateFilter.All, false)
        val lower = BackToTopPolicy.historyContextKey("self", "a", emptySet(), HistoryDateFilter.All, false)
        val unicode = BackToTopPolicy.historyContextKey("self", "Боль \uD83E\uDD15 \u202E", emptySet(), HistoryDateFilter.All, false)
        val sql = BackToTopPolicy.historyContextKey("self", "' OR '1'='1", emptySet(), HistoryDateFilter.All, false)
        assertNotEquals(empty, space)
        assertNotEquals(upper, lower)
        assertNotEquals(empty, unicode)
        assertNotEquals(empty, sql)
        assertNotEquals(unicode, sql)
    }

    @Test
    fun archiveAndVitalsContextKeys_distinguishEachField() {
        val archA = BackToTopPolicy.archiveContextKey("self", "note", setOf("tag2", "tag1"))
        val archSame = BackToTopPolicy.archiveContextKey("self", "note", setOf("tag1", "tag2"))
        val archDiffQuery = BackToTopPolicy.archiveContextKey("self", "note ", setOf("tag1", "tag2"))
        val archDiffProfile = BackToTopPolicy.archiveContextKey("sibling", "note", setOf("tag1", "tag2"))
        assertEquals(archA, archSame)
        assertNotEquals(archA, archDiffQuery)
        assertNotEquals(archA, archDiffProfile)

        val vitalsA = BackToTopPolicy.vitalsContextKey("self", "BLOOD_PRESSURE", "DAYS_30")
        val vitalsDiffMetric = BackToTopPolicy.vitalsContextKey("self", "HEART_RATE", "DAYS_30")
        val vitalsDiffWindow = BackToTopPolicy.vitalsContextKey("self", "BLOOD_PRESSURE", "DAYS_90")
        val vitalsDiffProfile = BackToTopPolicy.vitalsContextKey("sibling", "BLOOD_PRESSURE", "DAYS_30")
        assertNotEquals(vitalsA, vitalsDiffMetric)
        assertNotEquals(vitalsA, vitalsDiffWindow)
        assertNotEquals(vitalsA, vitalsDiffProfile)
    }

    @Test
    fun measurementsContextKey_returnsNullWhenProfileNull() {
        assertNull(BackToTopPolicy.measurementsContextKey(null))
        assertEquals(arrayListOf("measurements", "self"), BackToTopPolicy.measurementsContextKey("self"))
        assertNotEquals(
            BackToTopPolicy.measurementsContextKey("self"),
            BackToTopPolicy.measurementsContextKey("sibling")
        )
    }

    @Test
    fun evaluateContextSync_handlesInitialMountNullGuardRotationAndTransition() {
        val keyA = arrayListOf("measurements", "self")
        val keyB = arrayListOf("measurements", "sibling")

        assertEquals(
            ContextSyncDecision(shouldResetScroll = false, nextSavedKey = null),
            BackToTopPolicy.evaluateContextSync(savedKey = null, currentKey = null)
        )
        // Initial mount sets saved key without scrolling
        assertEquals(
            ContextSyncDecision(shouldResetScroll = false, nextSavedKey = keyA),
            BackToTopPolicy.evaluateContextSync(savedKey = null, currentKey = keyA)
        )
        // Transient null profile on MeasurementsScreen (G21) preserves keyA without resetting
        assertEquals(
            ContextSyncDecision(shouldResetScroll = false, nextSavedKey = keyA),
            BackToTopPolicy.evaluateContextSync(savedKey = keyA, currentKey = null)
        )
        // Rotation / process death / NavHost restoreState (G22) matches keyA -> no reset
        assertEquals(
            ContextSyncDecision(shouldResetScroll = false, nextSavedKey = ArrayList(keyA)),
            BackToTopPolicy.evaluateContextSync(savedKey = keyA, currentKey = ArrayList(keyA))
        )
        // Real context transition (FR-6) resets scroll and updates saved key
        assertEquals(
            ContextSyncDecision(shouldResetScroll = true, nextSavedKey = keyB),
            BackToTopPolicy.evaluateContextSync(savedKey = keyA, currentKey = keyB)
        )
    }
}
