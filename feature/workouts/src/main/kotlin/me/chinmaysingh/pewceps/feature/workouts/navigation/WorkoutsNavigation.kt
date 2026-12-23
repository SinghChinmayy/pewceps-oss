package me.chinmaysingh.pewceps.feature.workouts.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable
import me.chinmaysingh.pewceps.feature.workouts.ui.WorkoutsScreenRoot
import me.chinmaysingh.pewceps.feature.workouts.ui.create.CreateExerciseRoute
import me.chinmaysingh.pewceps.feature.workouts.ui.create.createExerciseDestination
import me.chinmaysingh.pewceps.feature.workouts.ui.create.navigateToCreateExercise
import me.chinmaysingh.pewceps.feature.workouts.ui.detail.ExerciseDetailRoute
import me.chinmaysingh.pewceps.feature.workouts.ui.detail.exerciseDetailDestination
import me.chinmaysingh.pewceps.feature.workouts.ui.detail.navigateToExerciseDetail
import me.chinmaysingh.pewceps.feature.workouts.ui.fitnotes.FitNotesImportScreenRoot
import me.chinmaysingh.pewceps.feature.workouts.ui.library.ExerciseLibraryScreenRoot
import me.chinmaysingh.pewceps.feature.workouts.ui.routine.navigateToRoutineDetail
import me.chinmaysingh.pewceps.feature.workouts.ui.routine.navigateToRoutineEditor
import me.chinmaysingh.pewceps.feature.workouts.ui.routine.routineGraph
import me.chinmaysingh.pewceps.feature.workouts.ui.routines.allRoutinesDestination
import me.chinmaysingh.pewceps.feature.workouts.ui.routines.navigateToAllRoutines
import me.chinmaysingh.pewceps.feature.workouts.ui.settings.navigateToWorkoutSettings
import me.chinmaysingh.pewceps.feature.workouts.ui.settings.workoutSettingsDestination

/** Workouts home: routines and history. Pushed from the Home hub. */
@Serializable
data object WorkoutsRoute

/** The exercise library: search and filter every exercise. */
@Serializable
data object ExerciseLibraryRoute

/** Import workout history and exercises from a FitNotes (`.fitnotes`) backup. */
@Serializable
data class FitNotesImportRoute(val initialUri: String? = null)

fun NavController.navigateToFitNotesImport(initialUri: String? = null) {
    navigate(FitNotesImportRoute(initialUri)) {
        popUpTo<FitNotesImportRoute> { inclusive = true }
    }
}

fun NavGraphBuilder.workoutsGraph(navController: NavController) {
    composable<WorkoutsRoute> {
        WorkoutsScreenRoot(
            onBack = navController::popBackStack,
            onOpenExercises = { navController.navigate(ExerciseLibraryRoute) },
            onOpenRoutine = navController::navigateToRoutineDetail,
            onNewRoutine = { navController.navigateToRoutineEditor() },
            onSeeAllRoutines = navController::navigateToAllRoutines,
            onOpenSettings = navController::navigateToWorkoutSettings,
        )
    }
    composable<ExerciseLibraryRoute> {
        ExerciseLibraryScreenRoot(
            onBack = navController::popBackStack,
            onOpenExercise = navController::navigateToExerciseDetail,
            onCreateExercise = navController::navigateToCreateExercise,
        )
    }
    createExerciseDestination(
        onClose = navController::popBackStack,
        onSaved = { id ->
            // Replace the form with the new exercise's page, so back returns to the library.
            navController.navigate(ExerciseDetailRoute(id)) { popUpTo<CreateExerciseRoute> { inclusive = true } }
        },
    )
    exerciseDetailDestination(onBack = navController::popBackStack)
    allRoutinesDestination(
        onBack = navController::popBackStack,
        onOpenRoutine = navController::navigateToRoutineDetail,
        onNewRoutine = { navController.navigateToRoutineEditor() },
    )
    routineGraph(navController, onOpenExercise = navController::navigateToExerciseDetail)
    workoutSettingsDestination(
        onBack = navController::popBackStack,
        onImportFitNotes = { navController.navigateToFitNotesImport() },
    )
    composable<FitNotesImportRoute> { entry ->
        val route = entry.toRoute<FitNotesImportRoute>()
        FitNotesImportScreenRoot(
            initialUri = route.initialUri,
            onBack = navController::popBackStack,
        )
    }
}
