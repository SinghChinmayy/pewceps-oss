package me.chinmaysingh.pewceps.feature.workouts.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsSpacing
import me.chinmaysingh.pewceps.feature.workouts.R
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSummary
import me.chinmaysingh.pewceps.feature.workouts.data.MuscleGroup

private val ContentMaxWidth = 600.dp
private val TouchTarget = 48.dp
private val ControlHeight = 32.dp
private val ThumbSize = 40.dp
private const val ImageAssetBase = "file:///android_asset/exercises/img/"

@Composable
fun ExerciseLibraryScreenRoot(
    onBack: () -> Unit,
    onOpenExercise: (String) -> Unit,
    onCreateExercise: () -> Unit,
    viewModel: ExerciseLibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    ExerciseLibraryScreen(
        state = state.copy(query = query),
        onBack = onBack,
        onQueryChange = viewModel::onQueryChange,
        onEquipmentChange = viewModel::onEquipmentChange,
        onMuscleGroupChange = viewModel::onMuscleGroupChange,
        onClearFilters = viewModel::onClearFilters,
        onOpenExercise = onOpenExercise,
        onCreateExercise = onCreateExercise,
    )
}

/** The exercise library: search, equipment and muscle group filters, and the list of matches. */
@Composable
fun ExerciseLibraryScreen(
    state: ExerciseLibraryUiState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onEquipmentChange: (Equipment?) -> Unit,
    onMuscleGroupChange: (MuscleGroup?) -> Unit,
    onClearFilters: () -> Unit,
    onOpenExercise: (String) -> Unit,
    onCreateExercise: () -> Unit,
    modifier: Modifier = Modifier,
    pick: ExercisePickMode? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize().background(colors.background)) {
        LibraryAppBar(
            title = when {
                pick == null -> stringResource(R.string.exercises_title)
                pick.multi -> stringResource(R.string.picker_title_add)
                else -> stringResource(R.string.picker_title_replace)
            },
            onBack = onBack,
            onCreateExercise = onCreateExercise,
        )
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = ContentMaxWidth).fillMaxSize()) {
                if (!state.loaded) {
                    LoadingState()
                } else if (state.totalCount == 0) {
                    MessageState(
                        title = stringResource(R.string.exercises_empty_title),
                        body = stringResource(R.string.exercises_empty_body),
                        action = stringResource(R.string.exercises_create),
                        onAction = onCreateExercise,
                    )
                } else {
                    SearchField(state.query, onQueryChange)
                    FilterRow(state, onEquipmentChange, onMuscleGroupChange)
                    if (state.exercises.isEmpty()) {
                        MessageState(
                            title = stringResource(R.string.exercises_no_results_title),
                            body = stringResource(R.string.exercises_no_results_body),
                            action = stringResource(R.string.exercises_clear_filters),
                            onAction = onClearFilters,
                        )
                    } else {
                        ExerciseList(state.exercises, onOpenExercise, pick)
                    }
                }
            }
        }
        if (pick != null && pick.multi) PickBar(pick)
    }
}

@Composable
private fun LibraryAppBar(title: String, onBack: () -> Unit, onCreateExercise: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val backLabel = stringResource(R.string.exercises_back)
    val createLabel = stringResource(R.string.exercises_create)
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = PewcepsSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(TouchTarget).semantics { contentDescription = backLabel }) {
            Icon(painterResource(PewcepsIcons.ArrowBack), contentDescription = null, tint = colors.onSurface)
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier.weight(1f).padding(start = PewcepsSpacing.xs).semantics { heading() },
        )
        IconButton(onClick = onCreateExercise, modifier = Modifier.size(TouchTarget).semantics { contentDescription = createLabel }) {
            Icon(painterResource(PewcepsIcons.Add), contentDescription = null, tint = colors.onSurface)
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val hint = stringResource(R.string.exercises_search_hint)
    val clearLabel = stringResource(R.string.exercises_search_clear)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PewcepsSpacing.l)
            .height(TouchTarget)
            .clip(CircleShape)
            .background(colors.surfaceContainerHigh)
            .padding(start = PewcepsSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(PewcepsIcons.Search), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            modifier = Modifier.weight(1f).padding(horizontal = PewcepsSpacing.s).semantics { contentDescription = hint },
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(hint, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                    }
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(TouchTarget).semantics { contentDescription = clearLabel }) {
                Icon(painterResource(PewcepsIcons.Close), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun FilterRow(
    state: ExerciseLibraryUiState,
    onEquipmentChange: (Equipment?) -> Unit,
    onMuscleGroupChange: (MuscleGroup?) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = PewcepsSpacing.l),
        horizontalArrangement = Arrangement.spacedBy(PewcepsSpacing.s),
    ) {
        FilterChipMenu(
            label = stringResource(R.string.exercises_filter_equipment),
            selected = state.equipment?.label,
            options = Equipment.entries.map { it to it.label },
            onSelect = onEquipmentChange,
        )
        FilterChipMenu(
            label = stringResource(R.string.exercises_filter_muscle),
            selected = state.muscleGroup?.label,
            options = MuscleGroup.entries.map { it to it.label },
            onSelect = onMuscleGroupChange,
        )
    }
}

/** A 32 dp stadium chip in a 48 dp touch target. Shows the chosen value, or the filter name when nothing is chosen. */
@Composable
private fun <T : Any> FilterChipMenu(label: String, selected: String?, options: List<Pair<T, String>>, onSelect: (T?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val active = selected != null
    Box {
        Box(
            modifier = Modifier
                .heightIn(min = TouchTarget)
                .clickable(role = Role.DropdownList) { open = true }
                .semantics { contentDescription = if (selected != null) "$label: $selected" else label },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .height(ControlHeight)
                    .clip(CircleShape)
                    .background(if (active) colors.primaryContainer else colors.surfaceContainerHigh)
                    .padding(horizontal = PewcepsSpacing.l),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = selected ?: label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) colors.onPrimaryContainer else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.exercises_filter_any)) },
                onClick = { open = false; onSelect(null) },
            )
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onSelect(value) })
            }
        }
    }
}

@Composable
private fun ExerciseList(exercises: List<ExerciseSummary>, onOpenExercise: (String) -> Unit, pick: ExercisePickMode?) {
    val padding = if (pick?.multi == true) PaddingValues() else WindowInsets.navigationBars.asPaddingValues()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        items(exercises, key = { it.id }) { exercise ->
            if (pick == null) {
                ExerciseRow(exercise, onClick = { onOpenExercise(exercise.id) })
            } else {
                ExerciseRow(exercise, onClick = { pick.onToggle(exercise.id) }, selected = exercise.id in pick.selected, showCheck = pick.multi)
            }
            Hairline()
        }
    }
}

@Composable
private fun ExerciseRow(exercise: ExerciseSummary, onClick: () -> Unit, selected: Boolean = false, showCheck: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val muscle = exercise.primaryMuscles.firstOrNull()?.label
    val equipment = exercise.equipment.firstOrNull()?.label
    val secondary = when {
        muscle != null && equipment != null -> stringResource(R.string.exercises_row_secondary, muscle, equipment)
        else -> muscle ?: equipment
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(if (showCheck) Modifier.selectable(selected = selected, role = Role.Checkbox, onClick = onClick) else Modifier.clickable(onClick = onClick))
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExerciseThumbnail(exercise.thumbnail, exercise.name)
        Column(Modifier.weight(1f).padding(start = PewcepsSpacing.m)) {
            Text(exercise.name, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (secondary != null) {
                Text(secondary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (showCheck && selected) {
            Icon(
                painterResource(PewcepsIcons.Check),
                contentDescription = stringResource(R.string.picker_selected),
                tint = colors.primary,
                modifier = Modifier.padding(start = PewcepsSpacing.s).size(24.dp),
            )
        }
    }
}

/** Bottom bar of the multi-select picker: one full-width button that counts the picks. */
@Composable
private fun PickBar(pick: ExercisePickMode) {
    val count = pick.selected.size
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
        Hairline(inset = 0.dp)
        Button(
            onClick = pick.onConfirm,
            enabled = count > 0,
            modifier = Modifier.fillMaxWidth().padding(PewcepsSpacing.l).heightIn(min = TouchTarget),
        ) {
            Text(if (count > 0) stringResource(R.string.picker_add_count, count) else stringResource(R.string.picker_add_none))
        }
    }
}

@Composable
internal fun ExerciseThumbnail(file: String?, name: String, size: Dp = ThumbSize) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    Box(
        modifier = Modifier.size(size).clip(shape).background(colors.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (file != null) {
            AsyncImage(
                model = ImageAssetBase + file,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size),
            )
        } else {
            // controls-and-settings.md: no stock icon, the exercise's first letter until it has an image.
            Text(
                text = name.firstOrNull { it.isLetter() }?.uppercase() ?: "#",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LoadingState() {
    val label = stringResource(R.string.exercises_loading)
    Box(Modifier.fillMaxWidth().padding(top = PewcepsSpacing.xl), contentAlignment = Alignment.TopCenter) {
        CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun MessageState(title: String, body: String, action: String, onAction: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.l)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = PewcepsSpacing.xs))
        TextButton(onClick = onAction, modifier = Modifier.padding(top = PewcepsSpacing.s)) { Text(action) }
    }
}

/**
 * Turns the library into an exercise picker. [selected] are the ids chosen so far. In [multi] mode a tap toggles a row and the
 * bottom button confirms; otherwise a tap on a row picks it (the caller confirms in [onToggle]).
 */
@Immutable
data class ExercisePickMode(
    val multi: Boolean,
    val selected: List<String>,
    val onToggle: (String) -> Unit,
    val onConfirm: () -> Unit,
)

/** The selection after a tap on [id]: toggled in multi mode, just that id in single mode. */
fun toggleSelection(selected: List<String>, id: String, multi: Boolean): List<String> = when {
    !multi -> listOf(id)
    id in selected -> selected - id
    else -> selected + id
}
