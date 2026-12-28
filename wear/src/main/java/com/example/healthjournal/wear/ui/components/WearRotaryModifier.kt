package com.example.healthjournal.wear.ui.components

import androidx.compose.foundation.focusable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalHapticFeedback
import com.example.healthjournal.wear.ui.WearRotaryDetentAccumulator

/**
 * Standard Wear OS rotary crown/bezel modifier translating scroll deltas into discrete `24 dp`
 * detent steps with tactile feedback (zero OEM-specific rotary SDKs).
 */
fun Modifier.wearRotaryDetent(
    accumulator: WearRotaryDetentAccumulator,
    focusRequester: FocusRequester,
    onDetentStep: (Int) -> Unit
): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    this
        .onRotaryScrollEvent { event ->
            val steps = accumulator.consume(event.verticalScrollPixels)
            if (steps != 0) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onDetentStep(steps)
            }
            true
        }
        .focusRequester(focusRequester)
        .focusable()
}
