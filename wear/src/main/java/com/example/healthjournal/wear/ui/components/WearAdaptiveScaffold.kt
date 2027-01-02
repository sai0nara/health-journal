package com.example.healthjournal.wear.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import com.example.healthjournal.wear.ui.WearRotaryDetentAccumulator
import com.example.healthjournal.wear.ui.WearViewportPolicy
import com.example.healthjournal.wear.ui.theme.WearColors
import kotlinx.coroutines.launch

data class WearViewportSpec(val widthDp: Float, val heightDp: Float, val isRound: Boolean)

/** Test override enabling deterministic round (`192`, `227`) and square (`200x240`) UI verification. */
val LocalWearViewportOverride = compositionLocalOf<WearViewportSpec?> { null }

@Composable
fun rememberWearViewportSpec(): WearViewportSpec {
    val override = LocalWearViewportOverride.current
    if (override != null) return override
    val config = LocalConfiguration.current
    return WearViewportSpec(
        widthDp = config.screenWidthDp.toFloat(),
        heightDp = config.screenHeightDp.toFloat(),
        isRound = config.isScreenRound
    )
}

/**
 * Vendor-neutral adaptive container rendering `#000000` AMOLED background, centering content at
 * `<= 240 dp` width, switching between `ScalingLazyColumn` (round) and `LazyColumn` (square),
 * and routing single-owner rotary crown/bezel detents to either [onRotaryStep] or list scrolling.
 */
@Composable
fun WearAdaptiveList(
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
    onRotaryStep: ((Int) -> Unit)? = null,
    itemsBuilder: WearAdaptiveListScope.() -> Unit
) {
    val spec = rememberWearViewportSpec()
    val viewport = WearViewportPolicy.resolve(spec.widthDp, spec.heightDp, spec.isRound)
    val detentPx = with(LocalDensity.current) { WearViewportPolicy.ROTARY_DETENT_DP.dp.toPx() }
    val accumulator = remember(detentPx) { WearRotaryDetentAccumulator(detentPx) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(focusRequester, onRotaryStep) {
        runCatching { focusRequester.requestFocus() }
    }

    val collected = mutableListOf<@Composable () -> Unit>()
    val collector = object : WearAdaptiveListScope {
        override fun item(content: @Composable () -> Unit) {
            collected += content
        }
    }
    collector.itemsBuilder()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(WearColors.Background),
        contentAlignment = Alignment.Center
    ) {
        if (viewport.useCurvedInsets) {
            val state = rememberScalingLazyListState()
            ScalingLazyColumn(
                state = state,
                contentPadding = PaddingValues(
                    horizontal = viewport.horizontalPaddingDp.dp,
                    vertical = viewport.verticalPaddingDp.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .width(viewport.contentWidthDp.dp)
                    .testTag("wear_adaptive_list")
                    .wearRotaryDetent(accumulator, focusRequester) { steps ->
                        if (onRotaryStep != null) {
                            onRotaryStep(steps)
                        } else {
                            scope.launch { state.scrollBy(steps * detentPx) }
                        }
                    }
            ) {
                items(collected.size) { index -> collected[index]() }
            }
        } else {
            val state = rememberLazyListState()
            LazyColumn(
                state = state,
                contentPadding = PaddingValues(
                    horizontal = viewport.horizontalPaddingDp.dp,
                    vertical = viewport.verticalPaddingDp.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(viewport.contentWidthDp.dp)
                    .testTag("wear_adaptive_list")
                    .wearRotaryDetent(accumulator, focusRequester) { steps ->
                        if (onRotaryStep != null) {
                            onRotaryStep(steps)
                        } else {
                            scope.launch { state.scrollBy(steps * detentPx) }
                        }
                    }
            ) {
                items(collected.size) { index -> collected[index]() }
            }
        }
    }
}

interface WearAdaptiveListScope {
    fun item(content: @Composable () -> Unit)
}
