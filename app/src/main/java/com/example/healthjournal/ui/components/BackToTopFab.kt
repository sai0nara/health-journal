package com.example.healthjournal.ui.components

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.healthjournal.R
import com.example.healthjournal.domain.BackToTopPolicy
import com.example.healthjournal.domain.BackToTopScrollAction
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

const val BACK_TO_TOP_FAB_TAG = "back_to_top_fab"

/**
 * Visual spacing between Material 3 `SmallFloatingActionButton` (`40.dp` container centered in a
 * `48.dp` minimum touch target, adding `4.dp` touch padding per side) and a `56.dp` primary
 * `FloatingActionButton`, yielding `12.dp` visual clearance and `8.dp` hit-target clearance.
 */
val BACK_TO_TOP_FAB_VISUAL_GAP = 12.dp

sealed interface AnimatorScaleOverride {
    data object UseSystem : AnimatorScaleOverride
    data class Fixed(val value: Float?) : AnimatorScaleOverride
}

val LocalAnimatorScaleOverride = staticCompositionLocalOf<AnimatorScaleOverride> {
    AnimatorScaleOverride.UseSystem
}

/** Reads `Settings.Global.ANIMATOR_DURATION_SCALE`, returning `null` if unset or unreadable. */
fun readSystemAnimatorDurationScale(context: Context): Float? =
    runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE
        )
    }.getOrNull()

@Composable
private fun resolveRawAnimatorDurationScale(): Float? =
    when (val override = LocalAnimatorScaleOverride.current) {
        is AnimatorScaleOverride.UseSystem -> readSystemAnimatorDurationScale(LocalContext.current)
        is AnimatorScaleOverride.Fixed -> override.value
    }

/**
 * Bundle-safe saver for `ArrayList<String>?` context keys. Every non-null policy key contains
 * at least 2 elements, so an empty list uniquely encodes `null`.
 */
private val ContextKeySaver = Saver<ArrayList<String>?, ArrayList<String>>(
    save = { it ?: arrayListOf() },
    restore = { if (it.isEmpty()) null else ArrayList(it) }
)

@Stable
class BackToTopState internal constructor(
    private val visibleState: State<Boolean>,
    val rawAnimatorScale: Float?,
    val onScrollToTopClick: () -> Unit
) {
    val isVisible: Boolean get() = visibleState.value
}

@Composable
fun rememberBackToTopState(
    listState: LazyListState,
    listIsNotEmpty: Boolean,
    contextKey: ArrayList<String>?,
    isInlinePanelExpanded: Boolean = false
): BackToTopState {
    val currentListIsNotEmpty by rememberUpdatedState(listIsNotEmpty)
    val currentInlineExpanded by rememberUpdatedState(isInlinePanelExpanded)
    val rawAnimatorScale = resolveRawAnimatorDurationScale()
    val currentRawScale by rememberUpdatedState(rawAnimatorScale)
    val scope = rememberCoroutineScope()
    val jobHolder = remember {
        object {
            var job: Job? = null
        }
    }

    val visibleState = remember(listState) {
        derivedStateOf {
            BackToTopPolicy.shouldShow(
                listIsNotEmpty = currentListIsNotEmpty,
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                isInlinePanelExpanded = currentInlineExpanded
            )
        }
    }

    var savedContextKey by rememberSaveable(stateSaver = ContextKeySaver) {
        mutableStateOf(null)
    }

    LaunchedEffect(contextKey) {
        val decision = BackToTopPolicy.evaluateContextSync(
            savedKey = savedContextKey,
            currentKey = contextKey
        )
        if (decision.nextSavedKey != savedContextKey) {
            savedContextKey = decision.nextSavedKey
        }
        if (decision.shouldResetScroll) {
            jobHolder.job?.cancel()
            jobHolder.job = null
            listState.scrollToItem(0, 0)
        }
    }

    val onClick = remember(listState, scope) {
        {
            val action = BackToTopPolicy.resolveTapAction(
                isVisible = visibleState.value,
                isScrollJobActive = jobHolder.job?.isActive == true,
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                rawAnimatorDurationScale = currentRawScale
            )
            when (action) {
                is BackToTopScrollAction.Ignore -> Unit
                is BackToTopScrollAction.InstantJump -> {
                    val launched = scope.launch {
                        val self = coroutineContext[Job]
                        try {
                            listState.scrollToItem(action.targetIndex, action.scrollOffset)
                        } finally {
                            if (jobHolder.job == self) {
                                jobHolder.job = null
                            }
                        }
                    }
                    jobHolder.job = launched
                }
                is BackToTopScrollAction.AnimatedDirect -> {
                    val launched = scope.launch {
                        val self = coroutineContext[Job]
                        try {
                            listState.animateScrollToItem(action.targetIndex, action.scrollOffset)
                        } finally {
                            if (jobHolder.job == self) {
                                jobHolder.job = null
                            }
                        }
                    }
                    jobHolder.job = launched
                }
                is BackToTopScrollAction.PreSnapThenAnimate -> {
                    val launched = scope.launch {
                        val self = coroutineContext[Job]
                        try {
                            listState.scrollToItem(action.preSnapIndex, action.preSnapOffset)
                            listState.animateScrollToItem(action.targetIndex, action.targetOffset)
                        } finally {
                            if (jobHolder.job == self) {
                                jobHolder.job = null
                            }
                        }
                    }
                    jobHolder.job = launched
                }
            }
        }
    }

    return remember(visibleState, rawAnimatorScale, onClick) {
        BackToTopState(
            visibleState = visibleState,
            rawAnimatorScale = rawAnimatorScale,
            onScrollToTopClick = onClick
        )
    }
}

/**
 * Shared Material 3 `SmallFloatingActionButton` that scrolls chronological history lists back to
 * index `0`. Uses semantic theme tokens, localized content description, and zero tap haptics.
 */
@Composable
fun BackToTopFab(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rawAnimatorDurationScale: Float? = resolveRawAnimatorDurationScale()
) {
    val enterMs = BackToTopPolicy.enterDurationMs(rawAnimatorDurationScale)
    val exitMs = BackToTopPolicy.exitDurationMs(rawAnimatorDurationScale)
    var fabHasFocus by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(visible) {
        if (!visible && fabHasFocus) {
            focusManager.clearFocus()
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(durationMillis = enterMs)) +
            scaleIn(
                animationSpec = tween(durationMillis = enterMs),
                initialScale = BackToTopPolicy.SCALE_FACTOR
            ),
        exit = fadeOut(animationSpec = tween(durationMillis = exitMs)) +
            scaleOut(
                animationSpec = tween(durationMillis = exitMs),
                targetScale = BackToTopPolicy.SCALE_FACTOR
            )
    ) {
        SmallFloatingActionButton(
            onClick = {
                if (visible) {
                    onClick()
                }
            },
            modifier = modifier
                .onFocusChanged { fabHasFocus = it.isFocused }
                .testTag(BACK_TO_TOP_FAB_TAG),
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowUp,
                contentDescription = stringResource(R.string.history_cd_back_to_top)
            )
        }
    }
}
