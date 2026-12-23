package me.chinmaysingh.pewceps.feature.workouts.ui.create

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable

/** The create exercise form. Reached from the library's add button. */
@Serializable
data object CreateExerciseRoute

fun NavController.navigateToCreateExercise() {
    navigate(CreateExerciseRoute)
}

/** [onSaved] gets the new exercise's id after it is stored. */
fun NavGraphBuilder.createExerciseDestination(onClose: () -> Unit, onSaved: (String) -> Unit) {
    composable<CreateExerciseRoute> { CreateExerciseScreenRoot(onClose = onClose, onSaved = onSaved) }
}
