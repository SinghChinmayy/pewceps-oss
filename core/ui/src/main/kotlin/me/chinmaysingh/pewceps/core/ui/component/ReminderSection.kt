package me.chinmaysingh.pewceps.core.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

/**
 * Shared weekly reminder block: an on/off switch, Mon-to-Sun chips, and a 12-hour time row.
 * Saves immediately on every change; shows a permission hint while notifications are blocked.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeeklyReminderSection(
    enabled: Boolean,
    days: Set<DayOfWeek>,
    time: LocalTime,
    permissionDenied: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onToggleDay: (DayOfWeek) -> Unit,
    onTimeChange: (LocalTime) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Reminder",
    switchLabel: String = "Remind me",
) {
    val colors = MaterialTheme.colorScheme
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        SectionHeader(title = title)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .toggleable(value = enabled, role = Role.Switch, onValueChange = onEnabledChange)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) {
                Text(switchLabel, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                if (permissionDenied) {
                    Text(
                        "Allow notifications in system settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                    )
                }
            }
            Switch(checked = enabled, onCheckedChange = null)
        }
        Hairline()
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DayOfWeek.entries.forEach { day ->
                TagChip(
                    label = day.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    selected = day in days,
                    onClick = { onToggleDay(day) },
                    spoken = "Remind on ${day.getDisplayName(TextStyle.FULL, Locale.getDefault())}",
                )
            }
        }
        Hairline()
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(role = Role.Button, onClickLabel = "Change time") { pickingTime = true }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Time", style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
            Text(formatReminderTime(time), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
        }
    }
    if (pickingTime) {
        ReminderTimeDialog(
            initial = time,
            onConfirm = {
                onTimeChange(it)
                pickingTime = false
            },
            onDismiss = { pickingTime = false },
        )
    }
}

/** Material 3 time-picker dialog for reminder schedules. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderTimeDialog(
    initial: LocalTime,
    onConfirm: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
) {
    val picker = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reminder time") },
        text = { TimePicker(state = picker) },
        confirmButton = { TextButton(onClick = { onConfirm(LocalTime.of(picker.hour, picker.minute)) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

fun formatReminderTime(time: LocalTime): String =
    time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
