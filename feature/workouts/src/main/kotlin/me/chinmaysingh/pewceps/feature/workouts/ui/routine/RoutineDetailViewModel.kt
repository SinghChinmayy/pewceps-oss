package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineDetail
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutsRepository
import javax.inject.Inject

@Immutable
sealed interface RoutineDetailUiState {
    data object Loading : RoutineDetailUiState
    data class Loaded(val routine: RoutineDetail) : RoutineDetailUiState
    /** The routine does not exist (any more). */
    data object NotFound : RoutineDetailUiState
}

@HiltViewModel
class RoutineDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: WorkoutsRepository,
) : ViewModel() {
    private val id: String = checkNotNull(savedStateHandle.get<String>("id")) { "RoutineDetailRoute needs an id" }
    private val deletedEvents = Channel<Unit>(Channel.BUFFERED)

    val uiState: StateFlow<RoutineDetailUiState> = repository.routine(id)
        .map { if (it == null) RoutineDetailUiState.NotFound else RoutineDetailUiState.Loaded(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RoutineDetailUiState.Loading)

    /** Fires once after the routine was deleted. */
    val deleted: Flow<Unit> = deletedEvents.receiveAsFlow()

    fun onDelete() {
        viewModelScope.launch {
            repository.deleteRoutine(id)
            deletedEvents.send(Unit)
        }
    }
}
