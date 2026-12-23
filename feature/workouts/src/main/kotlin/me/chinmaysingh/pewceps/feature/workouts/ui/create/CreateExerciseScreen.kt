package me.chinmaysingh.pewceps.feature.workouts.ui.create

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsSpacing
import me.chinmaysingh.pewceps.feature.workouts.R
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle
import me.chinmaysingh.pewceps.feature.workouts.data.MuscleGroup

private val ContentMaxWidth = 600.dp
private val TouchTarget = 48.dp

@Composable
fun CreateExerciseScreenRoot(
    onClose: () -> Unit,
    onSaved: (String) -> Unit,
    viewModel: CreateExerciseViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.saved.collect(onSaved) }
    CreateExerciseScreen(
        state = state,
        onClose = onClose,
        onNameChange = viewModel::onNameChange,
        onEquipmentChange = viewModel::onEquipmentChange,
        onMuscleChange = viewModel::onMuscleChange,
        onSecondaryMuscleToggle = viewModel::onSecondaryMuscleToggle,
        onLogTypeChange = viewModel::onLogTypeChange,
        onSave = viewModel::onSave,
    )
}

/** The create exercise form: name, equipment, main muscle and how the exercise is logged. */
@Composable
fun CreateExerciseScreen(
    state: CreateExerciseUiState,
    onClose: () -> Unit,
    onNameChange: (String) -> Unit,
    onEquipmentChange: (Equipment) -> Unit,
    onMuscleChange: (Muscle) -> Unit,
    onSecondaryMuscleToggle: (Muscle) -> Unit,
    onLogTypeChange: (LogType) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var askDiscard by remember { mutableStateOf(false) }
    val requestClose = { if (state.hasChanges) askDiscard = true else onClose() }
    BackHandler(onBack = requestClose)

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        FormAppBar(canSave = state.canSave, onClose = requestClose, onSave = onSave)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = PewcepsSpacing.l),
            ) {
                NameField(state, onNameChange)
                Hairline()
                EquipmentRow(state.equipment, onEquipmentChange)
                Hairline()
                MuscleRow(state.primaryMuscle, onMuscleChange)
                Hairline()
                SecondaryMusclesRow(state.primaryMuscle, state.secondaryMuscles, onSecondaryMuscleToggle)
                Hairline()
                LogTypeSection(state.logType, onLogTypeChange)
                if (state.saveFailed) {
                    Text(
                        stringResource(R.string.create_exercise_save_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s),
                    )
                }
            }
        }
    }

    if (askDiscard) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text(stringResource(R.string.create_exercise_discard_title)) },
            text = { Text(stringResource(R.string.create_exercise_discard_body)) },
            confirmButton = {
                TextButton(onClick = { askDiscard = false; onClose() }) { Text(stringResource(R.string.create_exercise_discard_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { askDiscard = false }) { Text(stringResource(R.string.create_exercise_discard_keep)) }
            },
        )
    }
}

@Composable
private fun FormAppBar(canSave: Boolean, onClose: () -> Unit, onSave: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val closeLabel = stringResource(R.string.create_exercise_close)
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = PewcepsSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose, modifier = Modifier.size(TouchTarget).semantics { contentDescription = closeLabel }) {
            Icon(painterResource(PewcepsIcons.Close), contentDescription = null, tint = colors.onSurface)
        }
        Text(
            text = stringResource(R.string.create_exercise_title),
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier.weight(1f).padding(start = PewcepsSpacing.xs).semantics { heading() },
        )
        TextButton(onClick = onSave, enabled = canSave) { Text(stringResource(R.string.create_exercise_save)) }
    }
}

@Composable
private fun NameField(state: CreateExerciseUiState, onNameChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    val label = stringResource(R.string.create_exercise_name_label)
    val hint = stringResource(R.string.create_exercise_name_hint)
    val error = when (val e = state.nameError) {
        is NameError.Duplicate -> stringResource(R.string.create_exercise_name_duplicate, e.existing)
        NameError.TooLong -> stringResource(R.string.create_exercise_name_too_long, MaxExerciseNameLength)
        null -> null
    }
    Column(Modifier.padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        BasicTextField(
            value = state.name,
            onValueChange = onNameChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(if (error != null) colors.error else colors.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = PewcepsSpacing.xs)
                .focusRequester(focusRequester)
                .semantics { contentDescription = label },
            decorationBox = { inner ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = TouchTarget)
                        .background(colors.surfaceContainerHigh, MaterialTheme.shapes.medium)
                        .then(if (error != null) Modifier.border(BorderStroke(1.dp, colors.error), MaterialTheme.shapes.medium) else Modifier)
                        .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.m),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (state.name.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                    inner()
                }
            },
        )
        if (error != null) {
            Text(error, style = MaterialTheme.typography.bodySmall, color = colors.error, modifier = Modifier.padding(top = PewcepsSpacing.xs))
        }
    }
}

@Composable
private fun EquipmentRow(selected: Equipment?, onSelect: (Equipment) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ValueRow(
        label = stringResource(R.string.create_exercise_equipment_label),
        value = selected?.label,
        onClick = { open = true },
    ) {
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Equipment.entries.forEach { equipment ->
                DropdownMenuItem(text = { Text(equipment.label) }, onClick = { open = false; onSelect(equipment) })
            }
        }
    }
}

@Composable
private fun MuscleRow(selected: Muscle?, onSelect: (Muscle) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ValueRow(
        label = stringResource(R.string.create_exercise_muscle_label),
        value = selected?.label,
        onClick = { open = true },
    ) {
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MuscleGroup.entries.forEach { group ->
                Text(
                    group.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.xs),
                )
                Muscle.entries.filter { it.group == group }.forEach { muscle ->
                    DropdownMenuItem(text = { Text(muscle.label) }, onClick = { open = false; onSelect(muscle) })
                }
            }
        }
    }
}

/** Optional multi-select. The menu stays open while toggling; the main muscle is not offered. */
@Composable
private fun SecondaryMusclesRow(primary: Muscle?, selected: Set<Muscle>, onToggle: (Muscle) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val none = stringResource(R.string.create_exercise_none)
    ValueRow(
        label = stringResource(R.string.create_exercise_other_muscles_label),
        value = Muscle.entries.filter { it in selected }.joinToString(", ") { it.label }.ifEmpty { null },
        placeholder = none,
        onClick = { open = true },
    ) {
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MuscleGroup.entries.forEach { group ->
                val muscles = Muscle.entries.filter { it.group == group && it != primary }
                if (muscles.isEmpty()) return@forEach
                Text(
                    group.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.xs),
                )
                muscles.forEach { muscle ->
                    DropdownMenuItem(
                        text = { Text(muscle.label) },
                        trailingIcon = {
                            if (muscle in selected) {
                                Icon(painterResource(PewcepsIcons.Check), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            }
                        },
                        onClick = { onToggle(muscle) },
                    )
                }
            }
        }
    }
}

/** Label at the start, current value and chevron at the end. The menu anchors to the row. */
@Composable
private fun ValueRow(
    label: String,
    value: String?,
    onClick: () -> Unit,
    placeholder: String = stringResource(R.string.create_exercise_choose),
    menu: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val choose = placeholder
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(role = Role.DropdownList, onClick = onClick)
                .semantics { contentDescription = "$label: ${value ?: choose}" }
                .padding(horizontal = PewcepsSpacing.l),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
            Text(
                value ?: choose,
                style = MaterialTheme.typography.bodyMedium,
                color = if (value != null) colors.onSurface else colors.onSurfaceVariant,
            )
            Icon(painterResource(PewcepsIcons.ChevronRight), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.padding(start = PewcepsSpacing.xs).size(20.dp))
        }
        menu()
    }
}

private data class LogTypeOption(val type: LogType, @StringRes val title: Int, @StringRes val example: Int)

private val LogTypeOptions = listOf(
    LogTypeOption(LogType.WEIGHT_REPS, R.string.create_exercise_log_weight_reps, R.string.create_exercise_log_weight_reps_example),
    LogTypeOption(LogType.BODYWEIGHT_REPS, R.string.create_exercise_log_bodyweight_reps, R.string.create_exercise_log_bodyweight_reps_example),
    LogTypeOption(LogType.ASSISTED_REPS, R.string.create_exercise_log_assisted_reps, R.string.create_exercise_log_assisted_reps_example),
    LogTypeOption(LogType.DURATION, R.string.create_exercise_log_duration, R.string.create_exercise_log_duration_example),
    LogTypeOption(LogType.DISTANCE_DURATION, R.string.create_exercise_log_distance_duration, R.string.create_exercise_log_distance_duration_example),
)

@Composable
private fun LogTypeSection(selected: LogType, onSelect: (LogType) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Text(
        stringResource(R.string.create_exercise_log_type_heading),
        style = MaterialTheme.typography.titleSmall,
        color = colors.onSurface,
        modifier = Modifier.padding(start = PewcepsSpacing.l, end = PewcepsSpacing.l, top = PewcepsSpacing.l, bottom = PewcepsSpacing.xs).semantics { heading() },
    )
    Column(Modifier.selectableGroup()) {
        LogTypeOptions.forEach { option ->
            val isSelected = option.type == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(option.type) })
                    .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PewcepsSpacing.m),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(option.title), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                    Text(stringResource(option.example), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                if (isSelected) {
                    Icon(painterResource(PewcepsIcons.Check), contentDescription = null, tint = colors.primary, modifier = Modifier.size(24.dp))
                } else {
                    Box(Modifier.size(24.dp))
                }
            }
        }
    }
}

private fun Modifier.selectableGroup(): Modifier = this.then(Modifier.semantics { })
