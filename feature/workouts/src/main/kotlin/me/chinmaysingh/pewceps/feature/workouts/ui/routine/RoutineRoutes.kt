package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import kotlinx.coroutines.flow.filterNotNull
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable
import me.chinmaysingh.pewceps.feature.workouts.ui.create.navigateToCreateExercise
import me.chinmaysingh.pewceps.feature.workouts.ui.library.ExercisePickerScreenRoot

/** One saved routine: its exercises and sets, read only. */
@Serializable
data class RoutineDetailRoute(val id: String)

/** The routine form. `id == null` makes a new routine. */
@Serializable
data class RoutineEditorRoute(val id: String? = null)

/** The exercise library as a picker. Leaves the chosen ids in the previous entry's saved state ([PickedExercisesKey]). */
@Serializable
data class ExercisePickerRoute(val multi: Boolean)

fun NavController.navigateToRoutineDetail(id: String) {
    navigate(RoutineDetailRoute(id))
}

fun NavController.navigateToRoutineEditor(id: String? = null) {
    navigate(RoutineEditorRoute(id))
}

/**
 * Routine detail, routine editor and the exercise picker. [onOpenExercise] opens an exercise's page (the Workouts graph owns it).
 * Saving a new routine replaces the editor with the routine's page; saving an edit pops back to it.
 */
fun NavGraphBuilder.routineGraph(navController: NavController, onOpenExercise: (String) -> Unit) {
    composable<RoutineDetailRoute> {
        RoutineDetailScreenRoot(
            onBack = navController::popBackStack,
            onEdit = navController::navigateToRoutineEditor,
            onOpenExercise = onOpenExercise,
        )
    }
    composable<RoutineEditorRoute> { entry ->
        val isNew = entry.toRoute<RoutineEditorRoute>().id == null
        val viewModel: RoutineEditorViewModel = hiltViewModel()
        // The picker writes into this entry's SavedStateHandle, which is not the view model's own handle.
        LaunchedEffect(entry) {
            entry.savedStateHandle.getStateFlow<ArrayList<String>?>(PickedExercisesKey, null).filterNotNull().collect { ids ->
                entry.savedStateHandle[PickedExercisesKey] = null
                viewModel.onPickedExercises(ids)
            }
        }
        RoutineEditorScreenRoot(
            viewModel = viewModel,
            onClose = navController::popBackStack,
            onSaved = { id ->
                if (isNew) {
                    navController.navigate(RoutineDetailRoute(id)) { popUpTo<RoutineEditorRoute> { inclusive = true } }
                } else {
                    navController.popBackStack()
                }
            },
            onPickExercises = { multi -> navController.navigate(ExercisePickerRoute(multi)) },
        )
    }
    composable<ExercisePickerRoute> { entry ->
        ExercisePickerScreenRoot(
            multi = entry.toRoute<ExercisePickerRoute>().multi,
            onBack = navController::popBackStack,
            onPicked = { ids ->
                navController.previousBackStackEntry?.savedStateHandle?.set(PickedExercisesKey, ArrayList(ids))
                navController.popBackStack()
            },
            onCreateExercise = navController::navigateToCreateExercise,
        )
    }
}
