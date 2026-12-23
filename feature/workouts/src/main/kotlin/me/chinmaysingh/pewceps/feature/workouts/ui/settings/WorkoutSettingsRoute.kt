package me.chinmaysingh.pewceps.feature.workouts.ui.settings

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable

/** Workout settings: rest timer, first day of the week, previous values and workout switches. Public so Settings can link here. */
@Serializable
data object WorkoutSettingsRoute

fun NavController.navigateToWorkoutSettings() = navigate(WorkoutSettingsRoute)

fun NavGraphBuilder.workoutSettingsDestination(
    onBack: () -> Unit,
    onImportFitNotes: () -> Unit = {},
) {
    composable<WorkoutSettingsRoute> {
        WorkoutSettingsScreenRoot(onBack = onBack, onImportFitNotes = onImportFitNotes)
    }
}
