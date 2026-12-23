package me.chinmaysingh.pewceps.feature.workouts.ui.detail

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable

/** One exercise's detail page. Reached from the library list and from the picker's info button. */
@Serializable
data class ExerciseDetailRoute(val id: String)

fun NavController.navigateToExerciseDetail(id: String) {
    navigate(ExerciseDetailRoute(id))
}

fun NavGraphBuilder.exerciseDetailDestination(onBack: () -> Unit) {
    composable<ExerciseDetailRoute> { ExerciseDetailScreenRoot(onBack = onBack) }
}
