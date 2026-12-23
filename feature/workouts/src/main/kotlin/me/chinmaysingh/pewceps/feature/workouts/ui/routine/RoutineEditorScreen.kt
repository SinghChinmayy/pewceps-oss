package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsSpacing
import me.chinmaysingh.pewceps.feature.workouts.R
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineExercise
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSet
import me.chinmaysingh.pewceps.feature.workouts.ui.library.ExerciseThumbnail

private val ContentMaxWidth = 600.dp
private val TouchTarget = 48.dp
private val DeleteSlot = 40.dp

/** Everything the editor can ask for. Keys are [EditorLine.key]; defaults do nothing, for tests. */
data class RoutineEditorActions(
    val onCancel: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onNameChange: (String) -> Unit = {},
    val onAddExercise: () -> Unit = {},
    val onAddSet: (Int) -> Unit = {},
    val onRemoveSet: (Int, Int) -> Unit = { _, _ -> },
    val onSetChange: (Int, Int, RoutineSet) -> Unit = { _, _, _ -> },
    val onRestChange: (Int, Int?) -> Unit = { _, _ -> },
    val onNoteChange: (Int, String) -> Unit = { _, _ -> },
    val onMove: (Int, Int) -> Unit = { _, _ -> },
    val onReplace: (Int) -> Unit = {},
    val onSupersetNext: (Int) -> Unit = {},
    val onRemoveSuperset: (Int) -> Unit = {},
    val onRemoveExercise: (Int) -> Unit = {},
)

@Composable
fun RoutineEditorScreenRoot(
    onClose: () -> Unit,
    onSaved: (String) -> Unit,
    onPickExercises: (multi: Boolean) -> Unit,
    viewModel: RoutineEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.saved.collect(onSaved) }
    val actions = remember(viewModel) {
        RoutineEditorActions(
            onCancel = onClose,
            onSave = viewModel::onSave,
            onNameChange = viewModel::onNameChange,
            onAddExercise = { viewModel.onAddRequested(); onPickExercises(true) },
            onAddSet = viewModel::onAddSet,
            onRemoveSet = viewModel::onRemoveSet,
            onSetChange = viewModel::onSetChange,
            onRestChange = viewModel::onRestChange,
            onNoteChange = viewModel::onNoteChange,
            onMove = viewModel::onMove,
            onReplace = { key -> viewModel.onReplaceRequested(key); onPickExercises(false) },
            onSupersetNext = viewModel::onSupersetWithNext,
            onRemoveSuperset = viewModel::onRemoveFromSuperset,
            onRemoveExercise = viewModel::onRemoveExercise,
        )
    }
    RoutineEditorScreen(state, actions)
}

/** One screen for a new routine and for editing one: name, exercise blocks with editable sets, Add exercise. */
@Composable
fun RoutineEditorScreen(state: RoutineEditorUiState, actions: RoutineEditorActions, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    var askDiscard by remember { mutableStateOf(false) }
    val requestClose = { if (state.dirty) askDiscard = true else actions.onCancel() }
    BackHandler(onBack = requestClose)
    var restFor by rememberSaveable { mutableStateOf<Int?>(null) }
    var menuFor by rememberSaveable { mutableStateOf<Int?>(null) }

    Column(modifier.fillMaxSize().background(colors.background)) {
        EditorAppBar(isNew = state.isNew, canSave = state.canSave, onCancel = requestClose, onSave = actions.onSave)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when {
                !state.loaded -> {
                    val label = stringResource(R.string.routine_editor_loading)
                    Box(Modifier.fillMaxWidth().padding(top = PewcepsSpacing.xl), contentAlignment = Alignment.TopCenter) {
                        CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = label })
                    }
                }
                state.notFound -> RoutineMessage(stringResource(R.string.routine_not_found_title), stringResource(R.string.routine_not_found_body))
                else -> LazyColumn(
                    Modifier.widthIn(max = ContentMaxWidth).fillMaxSize().imePadding(),
                    contentPadding = WindowInsets.navigationBars.asPaddingValues(),
                ) {
                    item(key = "name") { NameField(state.name, actions.onNameChange) }
                    if (state.lines.isEmpty()) {
                        item(key = "empty") {
                            Column(Modifier.padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s)) {
                                Text(stringResource(R.string.routine_editor_empty_title), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                                Text(
                                    stringResource(R.string.routine_editor_empty_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(top = PewcepsSpacing.xs),
                                )
                            }
                        }
                    }
                    items(state.lines, key = { it.key }) { line ->
                        ExerciseEditorBlock(
                            line = line,
                            actions = actions,
                            onOpenRest = { restFor = line.key },
                            onOpenMenu = { menuFor = line.key },
                        )
                        Hairline()
                    }
                    item(key = "add") {
                        FilledTonalButton(
                            onClick = actions.onAddExercise,
                            modifier = Modifier.fillMaxWidth().padding(PewcepsSpacing.l).heightIn(min = TouchTarget),
                        ) { Text(stringResource(R.string.routine_editor_add_exercise)) }
                    }
                    if (state.saveFailed) {
                        item(key = "failed") {
                            Text(
                                stringResource(R.string.routine_editor_save_failed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.error,
                                modifier = Modifier.padding(horizontal = PewcepsSpacing.l),
                            )
                        }
                    }
                }
            }
        }
    }

    state.lines.firstOrNull { it.key == restFor }?.let { line ->
        RestSheet(
            current = line.exercise.restSeconds,
            onDone = { actions.onRestChange(line.key, it) },
            onDismiss = { restFor = null },
        )
    }
    val menuIndex = state.lines.indexOfFirst { it.key == menuFor }
    if (menuIndex >= 0) {
        val line = state.lines[menuIndex]
        ExerciseMenuSheet(
            state = ExerciseMenuState(
                canMoveUp = menuIndex > 0,
                canMoveDown = menuIndex < state.lines.lastIndex,
                canSupersetNext = menuIndex < state.lines.lastIndex,
                inSuperset = line.exercise.supersetGroup != null,
            ),
            onMoveUp = { actions.onMove(line.key, -1) },
            onMoveDown = { actions.onMove(line.key, 1) },
            onReplace = { actions.onReplace(line.key) },
            onSupersetNext = { actions.onSupersetNext(line.key) },
            onRemoveSuperset = { actions.onRemoveSuperset(line.key) },
            onRemove = { actions.onRemoveExercise(line.key) },
            onDismiss = { menuFor = null },
        )
    } else if (menuFor != null) {
        menuFor = null
    }

    if (askDiscard) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text(stringResource(R.string.routine_discard_title)) },
            text = { Text(stringResource(R.string.routine_discard_body)) },
            confirmButton = { TextButton(onClick = { askDiscard = false; actions.onCancel() }) { Text(stringResource(R.string.routine_discard_confirm)) } },
            dismissButton = { TextButton(onClick = { askDiscard = false }) { Text(stringResource(R.string.routine_discard_keep)) } },
        )
    }
}

@Composable
private fun EditorAppBar(isNew: Boolean, canSave: Boolean, onCancel: () -> Unit, onSave: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = PewcepsSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onCancel) { Text(stringResource(R.string.routine_editor_cancel)) }
        Text(
            text = stringResource(if (isNew) R.string.routine_editor_title_new else R.string.routine_editor_title_edit),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        TextButton(onClick = onSave, enabled = canSave) { Text(stringResource(R.string.routine_editor_save)) }
    }
}

@Composable
private fun NameField(name: String, onChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.routine_editor_name_label)
    val hint = stringResource(R.string.routine_editor_name_hint)
    Column(Modifier.padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        BasicTextField(
            value = name,
            onValueChange = onChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().padding(top = PewcepsSpacing.xs).semantics { contentDescription = label },
            decorationBox = { inner ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = TouchTarget)
                        .background(colors.surfaceContainerHigh, MaterialTheme.shapes.medium)
                        .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.m),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (name.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = LocalPewcepsColors.current.textSuggested)
                    inner()
                }
            },
        )
    }
}

@Composable
private fun ExerciseEditorBlock(line: EditorLine, actions: RoutineEditorActions, onOpenRest: () -> Unit, onOpenMenu: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val exercise = line.exercise
    var noteOpen by rememberSaveable(line.key) { mutableStateOf(false) }
    val optionsLabel = stringResource(R.string.routine_editor_options_for, exercise.name)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        if (exercise.supersetGroup != null) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(colors.tertiary))
        }
        Column(Modifier.weight(1f).padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ExerciseThumbnail(exercise.thumbnail, exercise.name)
                Text(
                    exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = PewcepsSpacing.m),
                )
                if (exercise.supersetGroup != null) SupersetTag()
                IconButton(onClick = onOpenMenu, modifier = Modifier.size(TouchTarget).semantics { contentDescription = optionsLabel }) {
                    Icon(painterResource(PewcepsIcons.MoreVert), contentDescription = null, tint = colors.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(PewcepsSpacing.s)) {
                Pill(
                    text = stringResource(R.string.routine_editor_rest_pill, exercise.restSeconds?.let(::formatDuration) ?: stringResource(R.string.routine_editor_rest_off)),
                    icon = PewcepsIcons.Timer,
                    active = exercise.restSeconds != null,
                    onClick = onOpenRest,
                )
                Pill(
                    text = stringResource(R.string.routine_editor_note_pill),
                    icon = PewcepsIcons.EditNote,
                    active = exercise.note.isNotBlank(),
                    onClick = { noteOpen = !noteOpen },
                )
            }
            if (noteOpen || exercise.note.isNotBlank()) {
                NoteField(line.key, exercise, focus = noteOpen, onChange = { actions.onNoteChange(line.key, it) })
            }
            SetHeader(exercise)
            exercise.sets.forEachIndexed { index, set ->
                SetRow(
                    exercise = exercise,
                    index = index,
                    set = set,
                    onChange = { actions.onSetChange(line.key, index, it) },
                    onDelete = { actions.onRemoveSet(line.key, index) },
                )
            }
            TextButton(onClick = { actions.onAddSet(line.key) }, modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget)) {
                Icon(painterResource(PewcepsIcons.Add), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(PewcepsSpacing.xs))
                Text(stringResource(R.string.routine_editor_add_set))
            }
        }
    }
}

/** A 32 dp stadium pill in a 48 dp touch target. */
@Composable
private fun Pill(text: String, icon: Int, active: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.heightIn(min = TouchTarget).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .height(32.dp)
                .clip(CircleShape)
                .background(if (active) colors.primaryContainer else colors.surfaceContainerHigh)
                .padding(horizontal = PewcepsSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant
            Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, color = tint, modifier = Modifier.padding(start = PewcepsSpacing.xs))
        }
    }
}

@Composable
private fun NoteField(key: Int, exercise: RoutineExercise, focus: Boolean, onChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.routine_editor_note_label, exercise.name)
    val hint = stringResource(R.string.routine_editor_note_hint)
    val requester = remember(key) { FocusRequester() }
    LaunchedEffect(key, focus) { if (focus && exercise.note.isEmpty()) requester.requestFocus() }
    BasicTextField(
        value = exercise.note,
        onValueChange = onChange,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth().focusRequester(requester).semantics { contentDescription = label },
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = TouchTarget)
                    .background(colors.surfaceContainerHigh, MaterialTheme.shapes.medium)
                    .padding(horizontal = PewcepsSpacing.m, vertical = PewcepsSpacing.s),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (exercise.note.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = LocalPewcepsColors.current.textSuggested)
                inner()
            }
        },
    )
}

private fun SetColumn.weight() = if (this == SetColumn.Set) 0.6f else 1f

@Composable
private fun SetHeader(exercise: RoutineExercise) {
    Row(Modifier.fillMaxWidth().padding(top = PewcepsSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
        columnsFor(exercise.logType).forEach { column ->
            Text(
                columnLabel(column),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = if (column == SetColumn.Set) TextAlign.Start else TextAlign.Center,
                modifier = Modifier.weight(column.weight()),
            )
        }
        Spacer(Modifier.width(DeleteSlot))
    }
}

@Composable
private fun SetRow(exercise: RoutineExercise, index: Int, set: RoutineSet, onChange: (RoutineSet) -> Unit, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val deleteLabel = stringResource(R.string.routine_editor_delete_set, index + 1)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        columnsFor(exercise.logType).forEach { column ->
            val label = stringResource(R.string.routine_editor_value_label, columnLabel(column), index + 1)
            val cell = Modifier.weight(column.weight())
            when (column) {
                SetColumn.Set -> Text(
                    (index + 1).toString(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurfaceVariant,
                    modifier = cell,
                )
                SetColumn.Kg, SetColumn.PlusKg, SetColumn.MinusKg -> ValuePlate(
                    value = set.weightKg,
                    format = ::formatNumber,
                    parse = ::parseDecimal,
                    allowed = { it.isDigit() || it == '.' || it == ',' },
                    keyboardType = KeyboardType.Decimal,
                    hint = if (column == SetColumn.PlusKg) stringResource(R.string.routine_bodyweight_hint) else stringResource(R.string.routine_blank_hint),
                    label = label,
                    onChange = { onChange(set.copy(weightKg = it)) },
                    modifier = cell,
                )
                SetColumn.Reps -> ValuePlate(
                    value = set.reps,
                    format = { it.toString() },
                    parse = { it.trim().toIntOrNull()?.takeIf { n -> n >= 0 } },
                    allowed = { it.isDigit() },
                    keyboardType = KeyboardType.Number,
                    hint = stringResource(R.string.routine_blank_hint),
                    label = label,
                    onChange = { onChange(set.copy(reps = it)) },
                    modifier = cell,
                )
                SetColumn.Time -> ValuePlate(
                    value = set.durationSeconds,
                    format = ::formatDuration,
                    parse = ::parseDuration,
                    allowed = { it.isDigit() || it == ':' },
                    keyboardType = KeyboardType.Text,
                    hint = stringResource(R.string.routine_blank_hint),
                    label = label,
                    onChange = { onChange(set.copy(durationSeconds = it)) },
                    modifier = cell,
                )
                SetColumn.Km -> ValuePlate(
                    value = set.distanceM,
                    format = ::formatKm,
                    parse = ::parseKm,
                    allowed = { it.isDigit() || it == '.' || it == ',' },
                    keyboardType = KeyboardType.Decimal,
                    hint = stringResource(R.string.routine_blank_hint),
                    label = label,
                    onChange = { onChange(set.copy(distanceM = it)) },
                    modifier = cell,
                )
            }
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(DeleteSlot).semantics { contentDescription = deleteLabel }) {
            Icon(painterResource(PewcepsIcons.Delete), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * A numeric value area (design system 4.8): no fill at rest, a 40 dp plate with a 1.5 dp primary border on focus, hint in
 * `textSuggested`. Keeps what the user typed ("1.") while the parsed value is the same, so typing is never rewritten.
 */
@Composable
private fun <T : Any> ValuePlate(
    value: T?,
    format: (T) -> String,
    parse: (String) -> T?,
    allowed: (Char) -> Boolean,
    keyboardType: KeyboardType,
    hint: String,
    label: String,
    onChange: (T?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var text by remember { mutableStateOf(value?.let(format).orEmpty()) }
    var focused by remember { mutableStateOf(false) }
    // The value changed from outside (set removed, exercise replaced): show it.
    if (parse(text) != value) text = value?.let(format).orEmpty()
    val primary = colors.primary
    val plate = colors.surfaceContainerHigh
    BasicTextField(
        value = text,
        onValueChange = { raw ->
            val clean = raw.filter(allowed)
            text = clean
            onChange(parse(clean))
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(primary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier
            .heightIn(min = TouchTarget)
            .padding(horizontal = PewcepsSpacing.xs)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label },
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = TouchTarget)
                    .drawBehind {
                        if (focused) {
                            val h = 40.dp.toPx()
                            val top = (size.height - h) / 2f
                            val r = CornerRadius(8.dp.toPx())
                            drawRoundRect(plate, Offset(0f, top), Size(size.width, h), r)
                            val stroke = 1.5.dp.toPx()
                            drawRoundRect(primary, Offset(stroke / 2, top + stroke / 2), Size(size.width - stroke, h - stroke), r, style = Stroke(stroke))
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = LocalPewcepsColors.current.textSuggested)
                inner()
            }
        },
    )
}
