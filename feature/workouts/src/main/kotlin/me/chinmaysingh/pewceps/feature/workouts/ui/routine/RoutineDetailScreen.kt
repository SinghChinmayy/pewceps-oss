package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsSpacing
import me.chinmaysingh.pewceps.feature.workouts.R
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineExercise
import me.chinmaysingh.pewceps.feature.workouts.ui.library.ExerciseThumbnail

private val ContentMaxWidth = 600.dp
private val TouchTarget = 48.dp

@Composable
fun RoutineDetailScreenRoot(
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onOpenExercise: (String) -> Unit,
    viewModel: RoutineDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.deleted.collect { onBack() } }
    RoutineDetailScreen(
        state = state,
        onBack = onBack,
        onEdit = { (state as? RoutineDetailUiState.Loaded)?.routine?.id?.let(onEdit) },
        onDelete = viewModel::onDelete,
        onOpenExercise = onOpenExercise,
    )
}

/** A routine as saved: its exercises with a read-only set table. No chart and no Start button yet. */
@Composable
fun RoutineDetailScreen(
    state: RoutineDetailUiState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onOpenExercise: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var askDelete by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize().background(colors.background)) {
        DetailAppBar(
            title = (state as? RoutineDetailUiState.Loaded)?.routine?.name.orEmpty(),
            showMenu = state is RoutineDetailUiState.Loaded,
            onBack = onBack,
            onEdit = onEdit,
            onDelete = { askDelete = true },
        )
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when (state) {
                RoutineDetailUiState.Loading -> {
                    val label = stringResource(R.string.routine_detail_loading)
                    Box(Modifier.fillMaxWidth().padding(top = PewcepsSpacing.xl), contentAlignment = Alignment.TopCenter) {
                        CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = label })
                    }
                }
                RoutineDetailUiState.NotFound -> RoutineMessage(
                    stringResource(R.string.routine_not_found_title),
                    stringResource(R.string.routine_not_found_body),
                )
                is RoutineDetailUiState.Loaded -> {
                    val lines = state.routine.exercises
                    LazyColumn(
                        Modifier.widthIn(max = ContentMaxWidth).fillMaxSize(),
                        contentPadding = WindowInsets.navigationBars.asPaddingValues(),
                    ) {
                        if (lines.isEmpty()) {
                            item { Text(stringResource(R.string.routine_detail_no_exercises), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(PewcepsSpacing.l)) }
                        }
                        itemsIndexed(lines) { index, line ->
                            ExerciseBlock(line, onOpenExercise)
                            if (index < lines.lastIndex) Hairline()
                        }
                        item {
                            FilledTonalButton(
                                onClick = onEdit,
                                modifier = Modifier.fillMaxWidth().padding(PewcepsSpacing.l).heightIn(min = TouchTarget),
                            ) { Text(stringResource(R.string.routine_detail_edit_button)) }
                        }
                    }
                }
            }
        }
    }
    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text(stringResource(R.string.routine_delete_title)) },
            text = { Text(stringResource(R.string.routine_delete_body)) },
            confirmButton = { TextButton(onClick = { askDelete = false; onDelete() }) { Text(stringResource(R.string.routine_delete_confirm)) } },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text(stringResource(R.string.routine_delete_cancel)) } },
        )
    }
}

@Composable
private fun DetailAppBar(title: String, showMenu: Boolean, onBack: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val backLabel = stringResource(R.string.routine_detail_back)
    val moreLabel = stringResource(R.string.routine_detail_more)
    var open by remember { mutableStateOf(false) }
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = PewcepsSpacing.xs).semantics { heading() },
        )
        if (showMenu) {
            Box {
                IconButton(onClick = { open = true }, modifier = Modifier.size(TouchTarget).semantics { contentDescription = moreLabel }) {
                    Icon(painterResource(PewcepsIcons.MoreVert), contentDescription = null, tint = colors.onSurface)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.routine_detail_edit_menu)) }, onClick = { open = false; onEdit() })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.routine_detail_delete_menu), color = colors.error) },
                        onClick = { open = false; onDelete() },
                    )
                }
            }
        }
    }
}

@Composable
internal fun RoutineMessage(title: String, body: String) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(PewcepsSpacing.l)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = PewcepsSpacing.xs))
    }
}

@Composable
private fun ExerciseBlock(line: RoutineExercise, onOpenExercise: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExerciseThumbnail(line.thumbnail, line.name)
            Column(Modifier.weight(1f).padding(start = PewcepsSpacing.m)) {
                Text(
                    line.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.heightIn(min = TouchTarget).clickable { onOpenExercise(line.exerciseId) },
                )
                val rest = line.restSeconds?.let { stringResource(R.string.routine_detail_rest, formatDuration(it)) }
                if (rest != null || line.supersetGroup != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(PewcepsSpacing.s), verticalAlignment = Alignment.CenterVertically) {
                        if (rest != null) Text(rest, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        if (line.supersetGroup != null) SupersetTag()
                    }
                }
            }
        }
        if (line.note.isNotBlank()) {
            Text(line.note, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = PewcepsSpacing.s))
        }
        SetTable(line, Modifier.padding(top = PewcepsSpacing.s))
    }
}

@Composable
internal fun SupersetTag() {
    val colors = MaterialTheme.colorScheme
    Text(
        stringResource(R.string.routine_superset_tag),
        style = MaterialTheme.typography.labelSmall,
        color = colors.onTertiaryContainer,
        modifier = Modifier.background(colors.tertiaryContainer, MaterialTheme.shapes.extraSmall).padding(horizontal = PewcepsSpacing.s, vertical = 2.dp),
    )
}

@Composable
internal fun columnLabel(column: SetColumn): String = stringResource(
    when (column) {
        SetColumn.Set -> R.string.routine_col_set
        SetColumn.Kg -> R.string.routine_col_kg
        SetColumn.PlusKg -> R.string.routine_col_plus_kg
        SetColumn.MinusKg -> R.string.routine_col_minus_kg
        SetColumn.Reps -> R.string.routine_col_reps
        SetColumn.Time -> R.string.routine_col_time
        SetColumn.Km -> R.string.routine_col_km
    },
)

/** Read-only set table; the columns follow the exercise's log type. */
@Composable
private fun SetTable(line: RoutineExercise, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val columns = columnsFor(line.logType)
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(vertical = PewcepsSpacing.xs)) {
            columns.forEach { column ->
                Text(
                    columnLabel(column),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = if (column == SetColumn.Set) TextAlign.Start else TextAlign.Center,
                    modifier = Modifier.weight(if (column == SetColumn.Set) 0.6f else 1f),
                )
            }
        }
        line.sets.forEachIndexed { index, set ->
            Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                columns.forEach { column ->
                    Text(
                        cellText(column, index, set),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (column == SetColumn.Set) colors.onSurfaceVariant else colors.onSurface,
                        textAlign = if (column == SetColumn.Set) TextAlign.Start else TextAlign.Center,
                        modifier = Modifier.weight(if (column == SetColumn.Set) 0.6f else 1f),
                    )
                }
            }
        }
    }
}
