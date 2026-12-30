package com.example.healthjournal.wear.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthjournal.core.domain.CoreUnitConverter
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.QueueBadgeState
import com.example.healthjournal.wear.BuildConfig
import com.example.healthjournal.wear.R
import com.example.healthjournal.wear.sync.WatchConnectionState
import com.example.healthjournal.wear.ui.components.WearActionChip
import com.example.healthjournal.wear.ui.components.WearAdaptiveList
import com.example.healthjournal.wear.ui.components.WearPrimaryButton
import com.example.healthjournal.wear.ui.theme.WearColors
import com.example.healthjournal.wear.viewmodel.WatchHomeAvailability
import com.example.healthjournal.wear.viewmodel.WatchHomeUiState

@Composable
fun WatchHomeScreen(
    state: WatchHomeUiState,
    onOpenWorkouts: () -> Unit,
    onOpenWater: () -> Unit,
    onOpenVitals: () -> Unit,
    onOpenNote: () -> Unit,
    onRetrySync: () -> Unit,
    onOpenAbout: () -> Unit = {},
    apkBuildLabel: String = BuildConfig.APK_BUILD_LABEL
) {
    WearAdaptiveList {
        item {
            BasicText(
                text = "${state.profileInitials} · ${state.profileName}",
                style = TextStyle(
                    color = WearColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                ),
                modifier = Modifier.testTag("wear_home_profile_pill")
            )
        }
        item {
            val statusText = when {
                state.availability == WatchHomeAvailability.UNPAIRED_NO_SNAPSHOT ->
                    stringResource(R.string.wear_home_open_phone)
                state.availability == WatchHomeAvailability.PHONE_APP_MISSING ->
                    stringResource(R.string.wear_home_phone_missing)
                state.queueBadgeState == QueueBadgeState.FULL ->
                    stringResource(R.string.wear_status_queue_full)
                state.queueBadgeState == QueueBadgeState.WARNING ->
                    stringResource(R.string.wear_status_queue_warning, state.queuedCount)
                state.connectionState == WatchConnectionState.SYNCING ->
                    stringResource(R.string.wear_status_syncing)
                state.connectionState == WatchConnectionState.OFFLINE ||
                    state.connectionState == WatchConnectionState.UNPAIRED ->
                    stringResource(R.string.wear_status_offline_queued, state.queuedCount)
                else -> stringResource(R.string.wear_status_connected)
            }
            val statusColor = when {
                state.queueBadgeState == QueueBadgeState.FULL -> WearColors.Error
                state.queueBadgeState == QueueBadgeState.WARNING -> WearColors.Vitals
                else -> WearColors.TextSecondary
            }
            BasicText(
                text = statusText,
                style = TextStyle(color = statusColor, fontSize = 11.sp, textAlign = TextAlign.Center),
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .testTag("wear_home_sync_status")
            )
        }
        if (state.availability != WatchHomeAvailability.READY) {
            item {
                WearPrimaryButton(
                    label = stringResource(R.string.wear_home_retry_sync),
                    containerColor = WearColors.Notes,
                    onClick = onRetrySync,
                    testTagValue = "wear_home_retry_sync"
                )
            }
        }
        item {
            val summary = if (state.unitSystem == CoreUnitSystem.IMPERIAL) {
                stringResource(
                    R.string.wear_home_summary_imperial,
                    CoreUnitConverter.formatDouble(CoreUnitConverter.mlToFlOz(state.hydrationConsumedMl)),
                    CoreUnitConverter.formatDouble(CoreUnitConverter.mlToFlOz(state.hydrationTargetMl)),
                    state.weeklyWorkoutsCompleted,
                    state.weeklyWorkoutsTarget
                )
            } else {
                stringResource(
                    R.string.wear_home_summary_metric,
                    state.hydrationConsumedMl,
                    state.hydrationTargetMl,
                    state.weeklyWorkoutsCompleted,
                    state.weeklyWorkoutsTarget
                )
            }
            BasicText(
                text = summary,
                style = TextStyle(color = WearColors.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center),
                modifier = Modifier.testTag("wear_home_summary")
            )
        }
        item {
            WearActionChip(
                label = stringResource(R.string.wear_nav_workouts),
                accentColor = WearColors.Workouts,
                enabled = state.actionsEnabled,
                onClick = onOpenWorkouts,
                testTagValue = "wear_home_chip_workouts"
            )
        }
        item {
            WearActionChip(
                label = stringResource(R.string.wear_nav_water),
                accentColor = WearColors.Water,
                enabled = state.actionsEnabled,
                onClick = onOpenWater,
                testTagValue = "wear_home_chip_water"
            )
        }
        item {
            WearActionChip(
                label = stringResource(R.string.wear_nav_vitals),
                accentColor = WearColors.Vitals,
                enabled = state.actionsEnabled,
                onClick = onOpenVitals,
                testTagValue = "wear_home_chip_vitals"
            )
        }
        item {
            WearActionChip(
                label = stringResource(R.string.wear_nav_note),
                accentColor = WearColors.Notes,
                enabled = state.actionsEnabled,
                onClick = onOpenNote,
                testTagValue = "wear_home_chip_note"
            )
        }
        item {
            WearActionChip(
                label = stringResource(R.string.wear_nav_about),
                accentColor = WearColors.TextSecondary,
                enabled = true,
                onClick = onOpenAbout,
                testTagValue = "wear_home_chip_about"
            )
        }
        item {
            BasicText(
                text = stringResource(R.string.wear_home_version_footer, apkBuildLabel),
                style = TextStyle(
                    color = WearColors.TextSecondary,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center
                ),
                modifier = Modifier.testTag("wear_home_version_footer")
            )
        }
    }
}
