package me.chinmaysingh.pewceps.feature.workouts.ui.library

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseRepository
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSummary
import me.chinmaysingh.pewceps.feature.workouts.data.MuscleGroup
import java.text.Normalizer
import javax.inject.Inject

@Immutable
data class ExerciseLibraryUiState(
    /** False until the library has answered once. */
    val loaded: Boolean = false,
    val query: String = "",
    val equipment: Equipment? = null,
    val muscleGroup: MuscleGroup? = null,
    /** The exercises that match the query and filters, by name. */
    val exercises: List<ExerciseSummary> = emptyList(),
    /** Size of the whole library, so the screen can tell an empty library from no results. */
    val totalCount: Int = 0,
) {
    val hasActiveFilters: Boolean get() = query.isNotBlank() || equipment != null || muscleGroup != null
}

private val DiacriticMarks = Regex("\\p{Mn}+")

/** Lower case with accents removed, so "Crème" and "creme" compare equal. */
internal fun fold(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(DiacriticMarks, "").lowercase()

@HiltViewModel
class ExerciseLibraryViewModel @Inject constructor(repository: ExerciseRepository) : ViewModel() {
    private val _query = MutableStateFlow("")
    private val equipment = MutableStateFlow<Equipment?>(null)
    private val muscleGroup = MutableStateFlow<MuscleGroup?>(null)

    /** The text in the search box. Updates at once, so typing never waits for the filtering below. */
    val query: StateFlow<String> = _query

    val uiState: StateFlow<ExerciseLibraryUiState> = combine(repository.exercises, _query, equipment, muscleGroup) { all, query, eq, group ->
        val needle = fold(query.trim())
        val matches = all.sortedBy { fold(it.name) }.filter { e ->
            (eq == null || eq in e.equipment) &&
                (group == null || e.primaryMuscles.any { it.group == group }) &&
                (needle.isEmpty() || fold(e.name).contains(needle) || e.aliases.any { fold(it).contains(needle) })
        }
        ExerciseLibraryUiState(true, query, eq, group, matches, all.size)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExerciseLibraryUiState())

    fun onQueryChange(query: String) {
        _query.value = query
    }

    fun onEquipmentChange(value: Equipment?) {
        equipment.value = value
    }

    fun onMuscleGroupChange(value: MuscleGroup?) {
        muscleGroup.value = value
    }

    fun onClearFilters() {
        _query.value = ""
        equipment.value = null
        muscleGroup.value = null
    }
}
