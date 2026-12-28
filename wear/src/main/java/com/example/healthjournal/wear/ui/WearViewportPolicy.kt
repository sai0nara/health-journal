package com.example.healthjournal.wear.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class WearViewportConfig(
    val isSupported: Boolean,
    val contentWidthDp: Float,
    val horizontalPaddingDp: Float,
    val verticalPaddingDp: Float,
    val useCurvedInsets: Boolean
)

/**
 * Vendor-neutral Wear OS viewport adaptation (`192..480 dp`, aspect ratio `1.0f..1.35f`,
 * horizontal content capped at `240 dp` centered on larger displays).
 */
object WearViewportPolicy {
    const val MIN_AXIS_DP = 192f
    const val MAX_AXIS_DP = 480f
    const val MAX_ASPECT_RATIO = 1.35f
    const val MAX_CONTENT_WIDTH_DP = 240f
    const val ROTARY_DETENT_DP = 24f

    fun resolve(widthDp: Float, heightDp: Float, isRound: Boolean): WearViewportConfig {
        val minAxis = min(widthDp, heightDp)
        val maxAxis = max(widthDp, heightDp)
        val aspectRatio = if (minAxis > 0f) maxAxis / minAxis else Float.POSITIVE_INFINITY
        val supported = minAxis >= MIN_AXIS_DP &&
            maxAxis <= MAX_AXIS_DP &&
            aspectRatio in 1.0f..MAX_ASPECT_RATIO
        val cappedWidth = min(widthDp, MAX_CONTENT_WIDTH_DP)
        val horizontalPadding = if (isRound) cappedWidth * 0.08f else 12f
        val verticalPadding = if (isRound) heightDp * 0.06f else 8f
        return WearViewportConfig(
            isSupported = supported,
            contentWidthDp = cappedWidth,
            horizontalPaddingDp = horizontalPadding,
            verticalPaddingDp = verticalPadding,
            useCurvedInsets = isRound
        )
    }
}

/**
 * Translates continuous crown/bezel rotary scroll deltas into discrete `24 dp` detent steps,
 * resetting the partial accumulator whenever scroll direction reverses.
 */
class WearRotaryDetentAccumulator(
    private val detentPx: Float = WearViewportPolicy.ROTARY_DETENT_DP
) {
    private var accumulated = 0f

    fun consume(deltaPx: Float): Int {
        if (deltaPx == 0f || detentPx <= 0f) return 0
        if ((accumulated > 0f && deltaPx < 0f) || (accumulated < 0f && deltaPx > 0f)) {
            accumulated = 0f
        }
        accumulated += deltaPx
        val steps = (accumulated / detentPx).toInt()
        if (steps != 0) {
            accumulated -= steps * detentPx
        } else if (abs(accumulated) < 0.0001f) {
            accumulated = 0f
        }
        return steps
    }

    fun reset() {
        accumulated = 0f
    }
}
