package me.chinmaysingh.pewceps.feature.workouts.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsSpacing
import me.chinmaysingh.pewceps.feature.workouts.R
import me.chinmaysingh.pewceps.feature.workouts.data.PreviousValues
import me.chinmaysingh.pewceps.feature.workouts.data.RestAlert
import java.time.DayOfWeek

private val ContentMaxWidth = 600.dp
private val RowMinHeight = 56.dp

/** Everything the Workout settings screen can ask for. Defaults do nothing so a test sets only what it checks. */
class WorkoutSettingsActions(
    val onBack: () -> Unit = {},
    val onRestSeconds: (Int) -> Unit = {},
    val onRestAlert: (RestAlert) -> Unit = {},
    val onFirstDay: (DayOfWeek) -> Unit = {},
    val onPreviousValues: (PreviousValues) -> Unit = {},
    val onStartRestAfterSet: (Boolean) -> Unit = {},
    val onKeepScreenAwake: (Boolean) -> Unit = {},
    val onCountWarmUpSets: (Boolean) -> Unit = {},
    val onImportFitNotes: () -> Unit = {},
    val onAddSampleWorkouts: () -> Unit = {},
)

@Composable
fun WorkoutSettingsScreenRoot(
    onBack: () -> Unit,
    onImportFitNotes: () -> Unit = {},
    viewModel: WorkoutSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.sampleResults.collect { added ->
            val message = if (added > 0) {
                context.resources.getQuantityString(R.plurals.workout_settings_samples_added, added, added)
            } else {
                context.getString(R.string.workout_settings_samples_exist)
            }
            snackbar.showSnackbar(message)
        }
    }
    val actions = remember(viewModel, onBack, onImportFitNotes) {
        WorkoutSettingsActions(
            onBack = onBack,
            onRestSeconds = viewModel::setRestSeconds,
            onRestAlert = viewModel::setRestAlert,
            onFirstDay = viewModel::setFirstDayOfWeek,
            onPreviousValues = viewModel::setPreviousValues,
            onStartRestAfterSet = viewModel::setStartRestAfterSet,
            onKeepScreenAwake = viewModel::setKeepScreenAwake,
            onCountWarmUpSets = viewModel::setCountWarmUpSets,
            onImportFitNotes = onImportFitNotes,
            onAddSampleWorkouts = viewModel::addSampleWorkouts,
        )
    }
    WorkoutSettingsScreen(state, actions, snackbar)
}

private enum class SettingsSheet { Rest, Alert, FirstDay, Previous }

/** Workout settings: flat rows, value rows that open one choice sheet, and switches with a note. */
@Composable
fun WorkoutSettingsScreen(
    state: WorkoutSettingsUiState,
    actions: WorkoutSettingsActions,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var sheet by remember { mutableStateOf<SettingsSheet?>(null) }
    Box(modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize()) {
            AppBar(actions.onBack)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                if (!state.loaded) {
                    val loading = stringResource(R.string.workout_settings_loading)
                    CircularProgressIndicator(Modifier.padding(top = PewcepsSpacing.xxl).semantics { contentDescription = loading })
                } else {
                    SettingsList(state, actions, onOpenSheet = { sheet = it })
                }
            }
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
    if (state.loaded) sheet?.let { SettingsChoiceSheet(it, state, actions, onDismiss = { sheet = null }) }
}

@Composable
private fun AppBar(onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val backLabel = stringResource(R.string.workout_settings_back)
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = PewcepsSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp).semantics { contentDescription = backLabel }) {
            Icon(painterResource(PewcepsIcons.ArrowBack), contentDescription = null, tint = colors.onSurface)
        }
        Text(
            stringResource(R.string.workout_settings_title),
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier.padding(start = PewcepsSpacing.xs).semantics { heading() },
        )
    }
}

@Composable
private fun SettingsList(state: WorkoutSettingsUiState, actions: WorkoutSettingsActions, onOpenSheet: (SettingsSheet) -> Unit) {
    val settings = state.settings
    Column(
        Modifier
            .widthIn(max = ContentMaxWidth)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = PewcepsSpacing.xl),
    ) {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
            ValueRow(stringResource(R.string.workout_settings_rest), restText(settings.defaultRestSeconds)) { onOpenSheet(SettingsSheet.Rest) }
            ValueRow(stringResource(R.string.workout_settings_alert), alertLabel(settings.restAlert)) { onOpenSheet(SettingsSheet.Alert) }
            ValueRow(stringResource(R.string.workout_settings_first_day), dayLabel(settings.firstDayOfWeek)) { onOpenSheet(SettingsSheet.FirstDay) }
            ValueRow(stringResource(R.string.workout_settings_previous), previousLabel(settings.previousValues)) { onOpenSheet(SettingsSheet.Previous) }
            // Summary only: the Units page arrives with the Settings hub.
            ValueRow(stringResource(R.string.workout_settings_units), stringResource(R.string.workout_settings_units_summary), onClick = null)
            SwitchRow(stringResource(R.string.workout_settings_start_rest), stringResource(R.string.workout_settings_start_rest_note), settings.startRestAfterSet, actions.onStartRestAfterSet)
            SwitchRow(stringResource(R.string.workout_settings_keep_awake), stringResource(R.string.workout_settings_keep_awake_note), settings.keepScreenAwake, actions.onKeepScreenAwake)
            SwitchRow(stringResource(R.string.workout_settings_warmups), stringResource(R.string.workout_settings_warmups_note), settings.countWarmUpSets, actions.onCountWarmUpSets)
            ValueRow(stringResource(R.string.workout_settings_import_fitnotes), stringResource(R.string.workout_settings_import_fitnotes_summary), divider = false, onClick = actions.onImportFitNotes)
        }
        if (state.debugToolsAvailable) {
            Text(
                stringResource(R.string.workout_settings_developer),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = PewcepsSpacing.l, end = PewcepsSpacing.l, top = PewcepsSpacing.xl, bottom = PewcepsSpacing.s).semantics { heading() },
            )
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                ValueRow(stringResource(R.string.workout_settings_add_samples), value = null, divider = false, onClick = actions.onAddSampleWorkouts)
            }
        }
    }
}

@Composable
private fun ValueRow(label: String, value: String?, divider: Boolean = true, onClick: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = RowMinHeight)
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .padding(horizontal = PewcepsSpacing.l),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f).padding(end = PewcepsSpacing.m))
            if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (onClick != null && value != null) {
                Icon(painterResource(PewcepsIcons.ChevronRight), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.padding(start = PewcepsSpacing.xs).size(20.dp))
            }
        }
        if (divider) Hairline()
    }
}

@Composable
private fun SwitchRow(label: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit, divider: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s)
                .semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = PewcepsSpacing.l)) {
                Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                Text(note, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = null)
        }
        if (divider) Hairline()
    }
}

@Composable
private fun restText(seconds: Int): String = restLabel(seconds) ?: stringResource(R.string.workout_settings_rest_off)

@Composable
private fun alertLabel(alert: RestAlert): String = stringResource(
    when (alert) {
        RestAlert.SOUND_AND_VIBRATION -> R.string.workout_settings_alert_sound_vibration
        RestAlert.SOUND -> R.string.workout_settings_alert_sound
        RestAlert.VIBRATION -> R.string.workout_settings_alert_vibration
        RestAlert.SILENT -> R.string.workout_settings_alert_silent
    },
)

@Composable
private fun dayLabel(day: DayOfWeek): String = stringResource(
    when (day) {
        DayOfWeek.SATURDAY -> R.string.workout_settings_day_saturday
        DayOfWeek.SUNDAY -> R.string.workout_settings_day_sunday
        else -> R.string.workout_settings_day_monday
    },
)

@Composable
private fun previousLabel(values: PreviousValues): String = stringResource(
    when (values) {
        PreviousValues.SAME_EXERCISE -> R.string.workout_settings_previous_exercise
        PreviousValues.SAME_ROUTINE -> R.string.workout_settings_previous_routine
    },
)

@Composable
private fun SettingsChoiceSheet(sheet: SettingsSheet, state: WorkoutSettingsUiState, actions: WorkoutSettingsActions, onDismiss: () -> Unit) {
    val settings = state.settings
    when (sheet) {
        SettingsSheet.Rest -> ChoiceSheet(
            title = stringResource(R.string.workout_settings_rest),
            explanation = stringResource(R.string.workout_settings_rest_explain),
            options = RestOptions.map { ChoiceOption(it, restText(it)) },
            selected = settings.defaultRestSeconds,
            onSelect = actions.onRestSeconds,
            onDismiss = onDismiss,
        )
        SettingsSheet.Alert -> ChoiceSheet(
            title = stringResource(R.string.workout_settings_alert),
            explanation = stringResource(R.string.workout_settings_alert_explain),
            options = RestAlert.entries.map { ChoiceOption(it, alertLabel(it)) },
            selected = settings.restAlert,
            onSelect = actions.onRestAlert,
            onDismiss = onDismiss,
        )
        SettingsSheet.FirstDay -> ChoiceSheet(
            title = stringResource(R.string.workout_settings_first_day),
            explanation = stringResource(R.string.workout_settings_first_day_explain),
            options = FirstDayOptions.map { ChoiceOption(it, dayLabel(it)) },
            selected = settings.firstDayOfWeek,
            onSelect = actions.onFirstDay,
            onDismiss = onDismiss,
        )
        SettingsSheet.Previous -> ChoiceSheet(
            title = stringResource(R.string.workout_settings_previous),
            explanation = stringResource(R.string.workout_settings_previous_explain),
            options = PreviousValues.entries.map { ChoiceOption(it, previousLabel(it)) },
            selected = settings.previousValues,
            onSelect = actions.onPreviousValues,
            onDismiss = onDismiss,
        )
    }
}
