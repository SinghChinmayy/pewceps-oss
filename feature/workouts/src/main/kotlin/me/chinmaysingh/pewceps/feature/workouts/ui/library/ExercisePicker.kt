package me.chinmaysingh.pewceps.feature.workouts.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The library as a picker. [onPicked] gets the chosen ids (several when [multi], otherwise one). */
@Composable
fun ExercisePickerScreenRoot(
    multi: Boolean,
    onBack: () -> Unit,
    onPicked: (List<String>) -> Unit,
    onCreateExercise: () -> Unit,
    viewModel: ExerciseLibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf(emptyList<String>()) }
    ExerciseLibraryScreen(
        state = state.copy(query = query),
        onBack = onBack,
        onQueryChange = viewModel::onQueryChange,
        onEquipmentChange = viewModel::onEquipmentChange,
        onMuscleGroupChange = viewModel::onMuscleGroupChange,
        onClearFilters = viewModel::onClearFilters,
        onOpenExercise = {},
        onCreateExercise = onCreateExercise,
        pick = ExercisePickMode(
            multi = multi,
            selected = selected,
            onToggle = { id ->
                if (multi) selected = toggleSelection(selected, id, true) else onPicked(listOf(id))
            },
            onConfirm = { onPicked(selected) },
        ),
    )
}
