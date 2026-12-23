package me.chinmaysingh.pewceps.feature.workouts.ui.detail

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import me.chinmaysingh.pewceps.feature.workouts.data.Exercise
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseRepository
import javax.inject.Inject

@Immutable
sealed interface ExerciseDetailUiState {
    data object Loading : ExerciseDetailUiState
    data class Loaded(val exercise: Exercise) : ExerciseDetailUiState
    data object NotFound : ExerciseDetailUiState
}

@HiltViewModel
class ExerciseDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    repository: ExerciseRepository,
) : ViewModel() {
    private val id: String = savedStateHandle.toRoute<ExerciseDetailRoute>().id

    val uiState: StateFlow<ExerciseDetailUiState> = flow {
        val exercise = repository.exercise(id)
        emit(if (exercise == null) ExerciseDetailUiState.NotFound else ExerciseDetailUiState.Loaded(exercise))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExerciseDetailUiState.Loading)
}
