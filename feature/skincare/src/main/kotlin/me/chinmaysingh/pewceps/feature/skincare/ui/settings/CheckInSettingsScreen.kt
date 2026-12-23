package me.chinmaysingh.pewceps.feature.skincare.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.common.reminder.rememberNotificationPermissionRequest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.PushedTopBar
import me.chinmaysingh.pewceps.core.ui.component.SectionHeader
import me.chinmaysingh.pewceps.core.ui.component.WeeklyReminderSection
import me.chinmaysingh.pewceps.feature.skincare.data.CheckInSettings
import me.chinmaysingh.pewceps.feature.skincare.data.SkinPoses
import me.chinmaysingh.pewceps.feature.skincare.ui.today.slotLabel
import java.time.DayOfWeek
import java.time.LocalTime

private val ContentMaxWidth = 600.dp

@Composable
fun SkincareCheckInSettings(onBack: () -> Unit, viewModel: CheckInSettingsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }
    val requestPermission = rememberNotificationPermissionRequest { granted ->
        if (granted) viewModel.setReminderEnabled(true) else viewModel.onReminderPermissionDenied()
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                CheckInSettingsEvent.WriteFailed -> {
                    snackbarHost.currentSnackbarData?.dismiss()
                    snackbarHost.showSnackbar("Couldn't save. Try again.")
                }
            }
        }
    }
    CheckInSettingsScreen(
        state = state,
        snackbarHost = snackbarHost,
        onBack = onBack,
        onTogglePose = viewModel::togglePose,
        onFeelRequired = viewModel::setFeelRequired,
        onReminderEnabled = { on -> if (on) requestPermission() else viewModel.setReminderEnabled(false) },
        onToggleReminderDay = viewModel::toggleReminderDay,
        onReminderTime = viewModel::setReminderTime,
    )
}

/** "Skin check-in needs" (plan decision 5): which face photos count, whether feel is needed, and the reminder. */
@Composable
fun CheckInSettingsScreen(
    state: CheckInSettingsUiState,
    onBack: () -> Unit,
    onTogglePose: (Pose) -> Unit,
    onFeelRequired: (Boolean) -> Unit,
    snackbarHost: SnackbarHostState = remember { SnackbarHostState() },
    onReminderEnabled: (Boolean) -> Unit = {},
    onToggleReminderDay: (DayOfWeek) -> Unit = {},
    onReminderTime: (LocalTime) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val scrollState = rememberScrollState()
    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize()) {
            PushedTopBar("Check-in settings", onBack, scrolled = scrollState.canScrollBackward)
            if (state.loaded) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Column(
                        Modifier
                            .widthIn(max = ContentMaxWidth)
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .navigationBarsPadding()
                            .padding(bottom = 24.dp),
                    ) {
                        SectionHeader(title = "Skin check-in needs", top = 8.dp)
                        Text(
                            text = "A day counts as recorded when these are done. Anything missing shows as not recorded.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        SectionHeader(title = "Face photos", top = 16.dp, meta = poseMeta(state.settings))
                        SkinPoses.forEachIndexed { index, pose ->
                            PoseRow(pose, checked = pose in state.settings.poses, onToggle = { onTogglePose(pose) })
                            if (index < SkinPoses.lastIndex) Hairline()
                        }
                        SectionHeader(title = "Skin feel")
                        FeelRow(required = state.settings.feelRequired, onChange = onFeelRequired)
                        WeeklyReminderSection(
                            enabled = state.reminder.enabled,
                            days = state.reminder.days,
                            time = state.reminder.time,
                            permissionDenied = state.permissionDenied,
                            onEnabledChange = onReminderEnabled,
                            onToggleDay = onToggleReminderDay,
                            onTimeChange = onReminderTime,
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbarHost, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp))
    }
}

private fun poseMeta(settings: CheckInSettings): String = when (settings.poses.size) {
    0 -> "None needed"
    SkinPoses.size -> "All three"
    else -> "${settings.poses.size} of ${SkinPoses.size}"
}

@Composable
private fun PoseRow(pose: Pose, checked: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = colors.primary,
                    uncheckedColor = colors.outline,
                    checkmarkColor = colors.onPrimary,
                ),
            )
        }
        Text(
            text = "Face ${pose.slotLabel().lowercase()}",
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurface,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun FeelRow(required: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .toggleable(value = required, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text("Needs an answer", style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            Text("Normal or Changes, for the morning or the evening", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Switch(checked = required, onCheckedChange = null)
    }
}
