package com.example.healthjournal.domain

/**
 * Scroll execution plan resolved when the user taps `BackToTopFab`.
 */
sealed class BackToTopScrollAction {
    /** Tap ignored because the button is hidden, a scroll coroutine is active, or index is invalid. */
    data object Ignore : BackToTopScrollAction()

    /** Reduced-motion path (`effectiveAnimatorScale <= 0.0f`): jump immediately with zero animation. */
    data class InstantJump(
        val targetIndex: Int = 0,
        val scrollOffset: Int = 0
    ) : BackToTopScrollAction()

    /** Animated direct path (`firstVisibleItemIndex` in `3..15` and `effectiveAnimatorScale > 0.0f`). */
    data class AnimatedDirect(
        val targetIndex: Int = 0,
        val scrollOffset: Int = 0
    ) : BackToTopScrollAction()

    /** Deep-list bounded path (`firstVisibleItemIndex > 15` and `effectiveAnimatorScale > 0.0f`). */
    data class PreSnapThenAnimate(
        val preSnapIndex: Int = BackToTopPolicy.PRESNAP_INDEX,
        val preSnapOffset: Int = 0,
        val targetIndex: Int = 0,
        val targetOffset: Int = 0
    ) : BackToTopScrollAction()
}

/**
 * Outcome of comparing a persisted `Bundle`-safe context key against the current screen context.
 */
data class ContextSyncDecision(
    val shouldResetScroll: Boolean,
    val nextSavedKey: ArrayList<String>?
)

/**
 * Pure domain policy governing `BackToTopFab` visibility, motion/scroll dispatch,
 * and `Bundle`-safe context-reset decisions across the four history lists.
 */
object BackToTopPolicy {
    const val VISIBILITY_THRESHOLD_INDEX: Int = 3
    const val PRESNAP_INDEX: Int = 15
    const val ENTER_DURATION_MS: Int = 150
    const val EXIT_DURATION_MS: Int = 100
    const val SCALE_FACTOR: Float = 0.8f
    const val DEFAULT_ANIMATOR_DURATION_SCALE: Float = 1.0f

    /** Returns `true` iff the list is non-empty, `>= 3` entry cards scrolled off-screen, and no inline panel hides FABs. */
    fun shouldShow(
        listIsNotEmpty: Boolean,
        firstVisibleItemIndex: Int,
        isInlinePanelExpanded: Boolean = false
    ): Boolean = listIsNotEmpty &&
        !isInlinePanelExpanded &&
        firstVisibleItemIndex >= VISIBILITY_THRESHOLD_INDEX

    /** Resolves `Settings.Global.ANIMATOR_DURATION_SCALE`, defaulting `null` or `NaN` to `1.0f`. */
    fun effectiveAnimatorScale(rawScale: Float?): Float =
        if (rawScale == null || rawScale.isNaN()) DEFAULT_ANIMATOR_DURATION_SCALE else rawScale

    /** Returns `true` when `effectiveAnimatorScale <= 0.0f` (`0.0f`, `-0.0f`, or negative floats). */
    fun isReducedMotion(rawScale: Float?): Boolean =
        effectiveAnimatorScale(rawScale) <= 0.0f

    /** FAB enter transition duration in milliseconds (`0 ms` under reduced motion). */
    fun enterDurationMs(rawScale: Float?): Int =
        if (isReducedMotion(rawScale)) 0 else ENTER_DURATION_MS

    /** FAB exit transition duration in milliseconds (`0 ms` under reduced motion). */
    fun exitDurationMs(rawScale: Float?): Int =
        if (isReducedMotion(rawScale)) 0 else EXIT_DURATION_MS

    /** Resolves the scroll dispatch plan for a tap on `BackToTopFab`. */
    fun resolveTapAction(
        isVisible: Boolean,
        isScrollJobActive: Boolean,
        firstVisibleItemIndex: Int,
        rawAnimatorDurationScale: Float?
    ): BackToTopScrollAction {
        if (!isVisible || isScrollJobActive || firstVisibleItemIndex < 0) {
            return BackToTopScrollAction.Ignore
        }
        if (isReducedMotion(rawAnimatorDurationScale)) {
            return BackToTopScrollAction.InstantJump(targetIndex = 0, scrollOffset = 0)
        }
        return if (firstVisibleItemIndex > PRESNAP_INDEX) {
            BackToTopScrollAction.PreSnapThenAnimate(
                preSnapIndex = PRESNAP_INDEX,
                preSnapOffset = 0,
                targetIndex = 0,
                targetOffset = 0
            )
        } else {
            BackToTopScrollAction.AnimatedDirect(targetIndex = 0, scrollOffset = 0)
        }
    }

    /** Encodes `HistoryScreen`'s `FR-6` context tuple as a collision-free, `Bundle`-safe `ArrayList<String>`. */
    fun historyContextKey(
        activeProfileId: String,
        searchQuery: String,
        selectedTags: Set<String>,
        dateFilter: HistoryDateFilter,
        isAscending: Boolean
    ): ArrayList<String> = ArrayList<String>(5 + selectedTags.size).apply {
        add("history")
        add(activeProfileId)
        add(searchQuery)
        add(encodeDateFilter(dateFilter))
        add(isAscending.toString())
        addAll(selectedTags.sorted())
    }

    /** Encodes `ArchiveScreen`'s `FR-6` context tuple (excluding `selectedIds`). */
    fun archiveContextKey(
        activeProfileId: String,
        archiveSearchQuery: String,
        selectedTags: Set<String>
    ): ArrayList<String> = ArrayList<String>(3 + selectedTags.size).apply {
        add("archive")
        add(activeProfileId)
        add(archiveSearchQuery)
        addAll(selectedTags.sorted())
    }

    /** Encodes `VitalsScreen`'s `FR-6` context tuple. */
    fun vitalsContextKey(
        activeProfileId: String,
        metricName: String,
        windowName: String
    ): ArrayList<String> = arrayListOf("vitals", activeProfileId, metricName, windowName)

    /**
     * Encodes `MeasurementsScreen`'s `FR-6` context tuple (excluding `selectedTab`).
     * Returns `null` while [activeProfileId] is transiently `null` so reset checks are skipped.
     */
    fun measurementsContextKey(activeProfileId: String?): ArrayList<String>? =
        activeProfileId?.let { arrayListOf("measurements", it) }

    /**
     * Compares [savedKey] and [currentKey] to distinguish initial mount, transient `null` profiles,
     * rotation/process-death restores, and genuine `FR-6` context transitions.
     */
    fun evaluateContextSync(
        savedKey: ArrayList<String>?,
        currentKey: ArrayList<String>?
    ): ContextSyncDecision = when {
        currentKey == null -> ContextSyncDecision(shouldResetScroll = false, nextSavedKey = savedKey)
        savedKey == null -> ContextSyncDecision(shouldResetScroll = false, nextSavedKey = currentKey)
        savedKey == currentKey -> ContextSyncDecision(shouldResetScroll = false, nextSavedKey = savedKey)
        else -> ContextSyncDecision(shouldResetScroll = true, nextSavedKey = currentKey)
    }

    private fun encodeDateFilter(filter: HistoryDateFilter): String = when (filter) {
        is HistoryDateFilter.All -> "ALL"
        is HistoryDateFilter.SingleDay -> "DAY:${filter.date}"
        is HistoryDateFilter.Period -> "PERIOD:${filter.startDate}..${filter.endDate}"
    }
}
