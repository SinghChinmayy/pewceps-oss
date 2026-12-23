package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.common.reminder.rememberNotificationPermissionRequest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.WeeklyReminderSection
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors
import me.chinmaysingh.pewceps.feature.photos.R
import java.time.DayOfWeek
import java.time.LocalTime

/** Check-in settings: which body poses make a complete body photo check-in, and the weekly photo reminder. */
@Composable
fun PhotoCheckInSettings(onBack: () -> Unit, modifier: Modifier = Modifier, viewModel: CheckInSettingsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val requestPermission = rememberNotificationPermissionRequest { granted ->
        if (granted) viewModel.setReminderEnabled(true) else viewModel.onReminderPermissionDenied()
    }
    CheckInSettingsScreen(
        state = state,
        onBack = onBack,
        onToggle = viewModel::toggle,
        modifier = modifier,
        onReminderEnabled = { on -> if (on) requestPermission() else viewModel.setReminderEnabled(false) },
        onToggleReminderDay = viewModel::toggleReminderDay,
        onReminderTime = viewModel::setReminderTime,
    )
}

@Composable
internal fun CheckInSettingsScreen(
    state: CheckInSettingsState,
    onBack: () -> Unit,
    onToggle: (Pose) -> Unit,
    modifier: Modifier = Modifier,
    onReminderEnabled: (Boolean) -> Unit = {},
    onToggleReminderDay: (DayOfWeek) -> Unit = {},
    onReminderTime: (LocalTime) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize().background(colors.background)) {
        PhotoAppBar(title = stringResource(R.string.checkin_settings_title), onBack = onBack)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = PhotoContentMaxWidth).fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding(),
            ) {
                Text(
                    stringResource(R.string.checkin_settings_heading),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).semantics { heading() },
                )
                Text(
                    stringResource(R.string.checkin_settings_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                )
                val selected = state.selected
                if (selected != null) {
                    // Body poses by area, the same headings as the pose sheet.
                    PoseRegion.entries.filter { region -> region.poses.all { it.group == PoseGroup.BODY } }.forEach { region ->
                        Text(
                            stringResource(region.titleRes),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
                        )
                        region.poses.forEachIndexed { index, pose ->
                            if (index > 0) Hairline()
                            PoseCheckRow(pose, checked = pose in selected, locked = state.isLocked(pose), onToggle = { onToggle(pose) })
                        }
                    }
                    if (selected.size == 1) {
                        Text(
                            stringResource(R.string.checkin_settings_last_one),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                    if (state.saveFailed) {
                        Text(
                            stringResource(R.string.checkin_settings_save_failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
                val reminder = state.reminder
                if (reminder != null) {
                    WeeklyReminderSection(
                        enabled = reminder.enabled,
                        days = reminder.days,
                        time = reminder.time,
                        permissionDenied = state.permissionDenied,
                        onEnabledChange = onReminderEnabled,
                        onToggleDay = onToggleReminderDay,
                        onTimeChange = onReminderTime,
                    )
                }
            }
        }
    }
}

/** One 56 dp row: pose name, checkbox at the end. The last chosen pose is disabled, with the reason shown below the list. */
@Composable
private fun PoseCheckRow(pose: Pose, checked: Boolean, locked: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = !locked, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(pose.nameRes),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
        )
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            enabled = !locked,
            colors = CheckboxDefaults.colors(
                checkedColor = LocalPewcepsColors.current.success,
                checkmarkColor = colors.background,
                uncheckedColor = colors.outline,
            ),
        )
    }
}
