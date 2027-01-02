package com.example.healthjournal.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton as M3IconButton
import com.example.healthjournal.data.GoalsRepository
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.healthjournal.R
import com.example.healthjournal.data.local.HealthSyncSettings
import com.example.healthjournal.data.local.ProfileEntity
import com.example.healthjournal.data.local.UnitSettings
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.sync.wear.SmartwatchCompanionUiState
import com.example.healthjournal.sync.wear.WatchCompanionConnectionStatus
import com.example.healthjournal.viewmodel.IJournalViewModel
import java.text.DateFormat
import java.util.Date

/**
 * General app settings: exposes the app-wide unit system (metric/imperial)
 * persisted to [UnitSettings] — the same choice the Personal Card and the
 * workout quick pad share, surfaced here as the primary point of control —
 * alongside the Google account section (sign in/out for Drive sync).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: IJournalViewModel,
    onBack: () -> Unit,
    weeklyWorkoutTarget: Int? = null,
    onWeeklyWorkoutTargetChange: ((Int) -> Unit)? = null,
    profileSwitcher: @Composable (enabled: Boolean, onSwitch: (String) -> Unit) -> Unit =
        { _, _ -> },
    onSwitchProfile: (String) -> Unit = {},
    watchCompanionState: SmartwatchCompanionUiState? = null,
    availableWatchProfiles: List<ProfileEntity> = emptyList(),
    onSelectWatchProfile: (profileId: String, forceWhenDisconnected: Boolean) -> Unit = { _, _ -> },
    onSyncWatchNow: () -> Unit = {},
    onUnitSystemChanged: (UnitSystem) -> Unit = {}
) {
    val context = LocalContext.current
    var unitSystem by remember { mutableStateOf(UnitSettings.read(context)) }
    var unitSystemExpanded by remember { mutableStateOf(false) }
    var healthSyncEnabled by remember { mutableStateOf(HealthSyncSettings.read(context)) }
    var watchProfileExpanded by remember { mutableStateOf(false) }
    var pendingWatchProfileId by remember { mutableStateOf<String?>(null) }
    val isUserSignedIn by viewModel.isUserSignedIn.collectAsState()
    val userEmail by viewModel.userEmail.collectAsState()
    val syncStatus by viewModel.syncStatus.collectAsState()
    val authRequired by viewModel.authRequired.collectAsState()

    val authorizationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            viewModel.syncNow()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back_label))
                    }
                },
                title = { Text(stringResource(R.string.settings_title)) },
                actions = { profileSwitcher(true, onSwitchProfile) }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_section_general),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
            )
            ExposedDropdownMenuBox(
                expanded = unitSystemExpanded,
                onExpandedChange = { unitSystemExpanded = it }
            ) {
                OutlinedTextField(
                    value = stringResource(
                        if (unitSystem == UnitSystem.METRIC) R.string.unit_system_metric
                        else R.string.unit_system_imperial
                    ),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.label_unit_system)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = unitSystemExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .testTag("settings_unit_system")
                )
                ExposedDropdownMenu(
                    expanded = unitSystemExpanded,
                    onDismissRequest = { unitSystemExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.unit_system_metric)) },
                        onClick = {
                            unitSystem = UnitSystem.METRIC
                            UnitSettings.write(context, UnitSystem.METRIC)
                            onUnitSystemChanged(UnitSystem.METRIC)
                            unitSystemExpanded = false
                        },
                        modifier = Modifier.testTag("settings_unit_system_metric")
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.unit_system_imperial)) },
                        onClick = {
                            unitSystem = UnitSystem.IMPERIAL
                            UnitSettings.write(context, UnitSystem.IMPERIAL)
                            onUnitSystemChanged(UnitSystem.IMPERIAL)
                            unitSystemExpanded = false
                        },
                        modifier = Modifier.testTag("settings_unit_system_imperial")
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_units_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_section_health_sync),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val healthSyncLabel = stringResource(R.string.settings_health_sync_label)
                Text(
                    text = healthSyncLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = healthSyncEnabled,
                    onCheckedChange = {
                        healthSyncEnabled = it
                        HealthSyncSettings.write(context, it)
                    },
                    modifier = Modifier
                        .testTag("settings_health_sync_toggle")
                        .semantics { contentDescription = healthSyncLabel }
                )
            }
            Text(
                text = stringResource(R.string.settings_health_sync_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_section_account),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
            )
            if (isUserSignedIn) {
                userEmail?.let { email ->
                    Text(
                        text = email,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.testTag("settings_account_email")
                    )
                }
                syncStatus?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (authRequired) {
                    // A restored session can keep the email while the
                    // Play-services Drive grant is gone; without this action
                    // the only recovery was sign out + sign in, which loses
                    // nothing but is far from discoverable.
                    Button(
                        onClick = {
                            viewModel.requestDriveAuth { pendingIntent ->
                                authorizationLauncher.launch(
                                    IntentSenderRequest.Builder(pendingIntent).build()
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_reauth")
                    ) {
                        Text(stringResource(R.string.settings_reauth_drive))
                    }
                }
                Button(
                    onClick = { viewModel.signOut() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_sign_out")
                ) {
                    Text(stringResource(R.string.settings_sign_out))
                }
            } else {
                Button(
                    onClick = {
                        viewModel.signIn(context) { pendingIntent ->
                            authorizationLauncher.launch(
                                IntentSenderRequest.Builder(pendingIntent).build()
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_sign_in")
                ) {
                    Text(stringResource(R.string.settings_sign_in))
                }
            }
            if (weeklyWorkoutTarget != null && onWeeklyWorkoutTargetChange != null) {
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.today_weekly_workout_goal_label),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.today_weekly_workout_goal_unit, weeklyWorkoutTarget),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.testTag("settings_weekly_workout_goal_value")
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    if (weeklyWorkoutTarget > GoalsRepository.MIN_WORKOUT_WEEKLY_TARGET) {
                                        onWeeklyWorkoutTargetChange(weeklyWorkoutTarget - 1)
                                    }
                                },
                                enabled = weeklyWorkoutTarget > GoalsRepository.MIN_WORKOUT_WEEKLY_TARGET,
                                modifier = Modifier.testTag("settings_weekly_workout_goal_dec")
                            ) {
                                Text("−", style = MaterialTheme.typography.titleLarge)
                            }
                            IconButton(
                                onClick = {
                                    if (weeklyWorkoutTarget < GoalsRepository.MAX_WORKOUT_WEEKLY_TARGET) {
                                        onWeeklyWorkoutTargetChange(weeklyWorkoutTarget + 1)
                                    }
                                },
                                enabled = weeklyWorkoutTarget < GoalsRepository.MAX_WORKOUT_WEEKLY_TARGET,
                                modifier = Modifier.testTag("settings_weekly_workout_goal_inc")
                            ) {
                                Text("+", style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }
                }
            }
            if (watchCompanionState != null) {
                OutlinedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_watch_section")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_section_watch_companion),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                        )
                        val statusText = when (watchCompanionState.connectionStatus) {
                            WatchCompanionConnectionStatus.CONNECTED -> stringResource(
                                R.string.settings_watch_status_connected,
                                watchCompanionState.nodeName ?: "Wear OS"
                            )
                            WatchCompanionConnectionStatus.DISCONNECTED -> stringResource(
                                R.string.settings_watch_status_disconnected,
                                watchCompanionState.nodeName ?: "Wear OS"
                            )
                            WatchCompanionConnectionStatus.UNPAIRED ->
                                stringResource(R.string.settings_watch_status_unpaired)
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("settings_watch_status")
                        )
                        val boundName = availableWatchProfiles
                            .firstOrNull { it.id == watchCompanionState.boundProfileId }
                            ?.name
                            ?: watchCompanionState.boundProfileId
                        ExposedDropdownMenuBox(
                            expanded = watchProfileExpanded,
                            onExpandedChange = { watchProfileExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = boundName,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(stringResource(R.string.settings_watch_bound_profile)) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = watchProfileExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .testTag("settings_watch_bound_profile")
                            )
                            ExposedDropdownMenu(
                                expanded = watchProfileExpanded,
                                onDismissRequest = { watchProfileExpanded = false }
                            ) {
                                availableWatchProfiles.forEach { profile ->
                                    DropdownMenuItem(
                                        text = { Text(profile.name) },
                                        onClick = {
                                            watchProfileExpanded = false
                                            if (profile.id != watchCompanionState.boundProfileId) {
                                                pendingWatchProfileId = profile.id
                                            }
                                        },
                                        modifier = Modifier.testTag("settings_watch_profile_${profile.id}")
                                    )
                                }
                            }
                        }
                        val formattedSync = watchCompanionState.lastSyncTimestampMs?.let { ts ->
                            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                .format(Date(ts))
                        } ?: stringResource(R.string.settings_watch_last_sync_never)
                        Text(
                            text = stringResource(R.string.settings_watch_last_sync, formattedSync),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("settings_watch_last_sync")
                        )
                        if (watchCompanionState.syncError) {
                            Text(
                                text = stringResource(R.string.settings_watch_sync_error),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag("settings_watch_sync_error")
                            )
                        }
                        Button(
                            onClick = onSyncWatchNow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_watch_sync_now")
                        ) {
                            Text(
                                stringResource(
                                    if (watchCompanionState.syncError) R.string.settings_watch_retry
                                    else R.string.settings_watch_sync_now
                                )
                            )
                        }
                    }
                }
            }
        }
    }
    if (pendingWatchProfileId != null && watchCompanionState != null) {
        val isConnected = watchCompanionState.connectionStatus == WatchCompanionConnectionStatus.CONNECTED
        val targetId = pendingWatchProfileId!!
        AlertDialog(
            onDismissRequest = { pendingWatchProfileId = null },
            title = { Text(stringResource(R.string.settings_watch_switch_title)) },
            text = {
                Text(
                    stringResource(
                        if (isConnected) R.string.settings_watch_switch_body_connected
                        else R.string.settings_watch_switch_body_disconnected
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingWatchProfileId = null
                        onSelectWatchProfile(targetId, !isConnected)
                    },
                    modifier = Modifier.testTag(
                        if (isConnected) "settings_watch_switch_confirm"
                        else "settings_watch_force_switch"
                    )
                ) {
                    Text(
                        stringResource(
                            if (isConnected) R.string.settings_watch_switch_confirm
                            else R.string.settings_watch_force_switch
                        )
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingWatchProfileId = null },
                    modifier = Modifier.testTag("settings_watch_switch_cancel")
                ) {
                    Text(stringResource(R.string.settings_watch_switch_cancel))
                }
            },
            modifier = Modifier.testTag("settings_watch_switch_dialog")
        )
    }
}
