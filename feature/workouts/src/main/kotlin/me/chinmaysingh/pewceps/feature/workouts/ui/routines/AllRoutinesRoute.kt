package me.chinmaysingh.pewceps.feature.workouts.ui.routines

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable

/** The full list of routines: search, optional folders, and an Edit mode to reorder. */
@Serializable
data object AllRoutinesRoute

fun NavController.navigateToAllRoutines() = navigate(AllRoutinesRoute)

fun NavGraphBuilder.allRoutinesDestination(
    onBack: () -> Unit,
    onOpenRoutine: (String) -> Unit,
    onNewRoutine: () -> Unit,
) {
    composable<AllRoutinesRoute> {
        AllRoutinesScreenRoot(onBack = onBack, onOpenRoutine = onOpenRoutine, onNewRoutine = onNewRoutine)
    }
}
