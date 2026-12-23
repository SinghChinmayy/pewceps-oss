package me.chinmaysingh.pewceps.feature.body.ui.checkin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig
import me.chinmaysingh.pewceps.core.common.reminder.rememberNotificationPermissionRequest
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.ReminderTimeDialog
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.reminder.ReminderKind
import me.chinmaysingh.pewceps.feature.body.ui.format.SiteGroup
import me.chinmaysingh.pewceps.feature.body.ui.format.fullName
import me.chinmaysingh.pewceps.feature.body.ui.format.group
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** "Check-in settings": when to be reminded, and which sites make a complete measurements check-in. */
@Composable
fun CheckInSettings(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CheckInSettingsViewModel = hiltViewModel(),
) {
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val reminders by viewModel.reminders.collectAsStateWithLifecycle()
    var blockedKind by rememberSaveable { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<ReminderKind?>(null) }
    val requestPermission = rememberNotificationPermissionRequest { granted ->
        val kind = pending
        pending = null
        if (kind != null && granted) viewModel.setReminderEnabled(kind, true)
        blockedKind = if (kind != null && !granted) kind.key else null
    }
    CheckInSettingsScreen(
        selected = selected,
        reminders = reminders,
        notificationsBlocked = blockedKind != null,
        onToggle = viewModel::toggle,
        onReminderEnabled = { kind, enabled ->
            if (enabled) {
                pending = kind
                requestPermission()
            } else {
                viewModel.setReminderEnabled(kind, false)
            }
        },
        onReminderDaily = viewModel::setReminderDaily,
        onReminderDay = viewModel::setReminderDay,
        onReminderTime = viewModel::setReminderTime,
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
internal fun CheckInSettingsScreen(
    selected: Set<Site>,
    reminders: Map<ReminderKind, ReminderConfig>,
    notificationsBlocked: Boolean,
    onToggle: (Site) -> Unit,
    onReminderEnabled: (ReminderKind, Boolean) -> Unit,
    onReminderDaily: (ReminderKind, Boolean) -> Unit,
    onReminderDay: (ReminderKind, DayOfWeek) -> Unit,
    onReminderTime: (ReminderKind, LocalTime) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize().background(colors.background)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp).semantics { contentDescription = "Back" }) {
                Icon(painterResource(PewcepsIcons.ArrowBack), contentDescription = null, tint = colors.onSurface)
            }
            Text(
                text = "Check-in settings",
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Spacer(Modifier.size(48.dp))
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth()) {
                Text(
                    text = "Reminders",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
                )
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ReminderKind.entries.forEach { kind ->
                        ReminderCard(
                            kind = kind,
                            config = reminders.getValue(kind),
                            onEnabled = { onReminderEnabled(kind, it) },
                            onDaily = { onReminderDaily(kind, it) },
                            onDay = { onReminderDay(kind, it) },
                            onTime = { onReminderTime(kind, it) },
                        )
                    }
                    if (notificationsBlocked) {
                        Text(
                            text = "Notifications are blocked for Pewceps. Allow them in the system settings to get reminders.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.error,
                        )
                    }
                }
                Text(
                    text = "Measurements check-in needs",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
                )
                Text(
                    text = "A day counts as checked in when every site you tick has a measurement. At least one is needed.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
                )
                SiteGroup.entries.forEach { group ->
                    Text(
                        text = group.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                            .semantics { heading() },
                    )
                    val sites = Site.entries.filter { it.group == group }
                    Column(verticalArrangement = Arrangement.Top) {
                        sites.forEachIndexed { index, site ->
                            SiteRow(
                                site = site,
                                checked = site in selected,
                                // The last ticked site is the one that cannot be cleared.
                                enabled = !(site in selected && selected.size == 1),
                                onToggle = { onToggle(site) },
                            )
                            if (index < sites.lastIndex) Hairline()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SiteRow(site: Site, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = site.fullName,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val weekdays = listOf(
    DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY,
    DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY,
)

private fun summary(config: ReminderConfig): String = when {
    !config.enabled -> "Off"
    config.isDaily -> "Every day at ${timeFormat.format(config.time)}"
    else -> "Every ${config.days.first().getDisplayName(TextStyle.FULL, Locale.ENGLISH)} at ${timeFormat.format(config.time)}"
}

/** One reminder: a switch with its schedule in words; turned on, it shows Daily or Weekly, the day and the time. */
@Composable
private fun ReminderCard(
    kind: ReminderKind,
    config: ReminderConfig,
    onEnabled: (Boolean) -> Unit,
    onDaily: (Boolean) -> Unit,
    onDay: (DayOfWeek) -> Unit,
    onTime: (LocalTime) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var pickingTime by rememberSaveable(kind) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(colors.surfaceContainer)
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .toggleable(value = config.enabled, role = Role.Switch, onValueChange = onEnabled),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(kind.label, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                Text(summary(config), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Switch(checked = config.enabled, onCheckedChange = null)
        }
        if (config.enabled) {
            Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("Daily" to true, "Weekly" to false).forEachIndexed { index, (label, daily) ->
                        SegmentedButton(
                            selected = config.isDaily == daily,
                            onClick = { onDaily(daily) },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                        ) { Text(label) }
                    }
                }
                if (!config.isDaily) DayPicker(selected = config.days.first(), onSelect = onDay)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(selected = false, role = Role.Button, onClick = { pickingTime = true }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Time", style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
                    Text(timeFormat.format(config.time), style = MaterialTheme.typography.titleMedium, color = colors.primary)
                }
            }
        }
    }
    if (pickingTime) {
        ReminderTimeDialog(
            initial = config.time,
            onConfirm = {
                pickingTime = false
                onTime(it)
            },
            onDismiss = { pickingTime = false },
        )
    }
}

/** Seven round day buttons, one selected. */
@Composable
private fun DayPicker(selected: DayOfWeek, onSelect: (DayOfWeek) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceBetween) {
        weekdays.forEach { day ->
            val isSelected = day == selected
            val name = day.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
            Box(
                Modifier
                    .minimumInteractiveComponentSize()
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(day) })
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) colors.primary else colors.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = name.take(1),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) colors.onPrimary else colors.onSurface,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                }
            }
        }
    }
}
