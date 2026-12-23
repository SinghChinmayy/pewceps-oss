package me.chinmaysingh.pewceps.feature.workouts.ui.create

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseDraft
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseRepository
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle
import javax.inject.Inject

const val MaxExerciseNameLength = 80

/** Why the name cannot be saved. A blank name has no message: Save just stays off. */
sealed interface NameError {
    data object TooLong : NameError
    data class Duplicate(val existing: String) : NameError
}

@Immutable
data class CreateExerciseUiState(
    val name: String = "",
    val equipment: Equipment? = null,
    val primaryMuscle: Muscle? = null,
    val secondaryMuscles: Set<Muscle> = emptySet(),
    val logType: LogType = LogType.WEIGHT_REPS,
    /** True once the user picked a log type, so changing equipment no longer moves it. */
    val logTypeChosen: Boolean = false,
    val nameError: NameError? = null,
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
) {
    val canSave: Boolean
        get() = name.isNotBlank() && nameError == null && equipment != null && primaryMuscle != null && !saving

    /** True when closing would lose something the user typed or picked. */
    val hasChanges: Boolean
        get() = name.isNotBlank() || equipment != null || primaryMuscle != null || secondaryMuscles.isNotEmpty() || logTypeChosen
}

@HiltViewModel
class CreateExerciseViewModel @Inject constructor(private val repository: ExerciseRepository) : ViewModel() {
    private val form = MutableStateFlow(CreateExerciseUiState())
    private val existingNames = MutableStateFlow<Map<String, String>>(emptyMap())
    private val savedEvents = Channel<String>(Channel.BUFFERED)

    val uiState: StateFlow<CreateExerciseUiState> = combine(form, existingNames) { f, names -> f.copy(nameError = validate(f.name, names)) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, CreateExerciseUiState())

    /** The id of the saved exercise, once. */
    val saved: Flow<String> = savedEvents.receiveAsFlow()

    init {
        viewModelScope.launch {
            repository.exercises.collect { list -> existingNames.value = list.associate { it.name.trim().lowercase() to it.name } }
        }
    }

    private fun validate(name: String, names: Map<String, String>): NameError? {
        val trimmed = name.trim()
        return when {
            trimmed.length > MaxExerciseNameLength -> NameError.TooLong
            else -> names[trimmed.lowercase()]?.let { NameError.Duplicate(it) }
        }
    }

    fun onNameChange(value: String) = form.update { it.copy(name = value, saveFailed = false) }

    fun onEquipmentChange(value: Equipment) = form.update {
        it.copy(equipment = value, logType = if (it.logTypeChosen) it.logType else defaultLogType(value))
    }

    fun onMuscleChange(value: Muscle) = form.update { it.copy(primaryMuscle = value, secondaryMuscles = it.secondaryMuscles - value) }

    fun onSecondaryMuscleToggle(value: Muscle) = form.update {
        it.copy(secondaryMuscles = if (value in it.secondaryMuscles) it.secondaryMuscles - value else it.secondaryMuscles + value)
    }

    fun onLogTypeChange(value: LogType) = form.update { it.copy(logType = value, logTypeChosen = true) }

    fun onSave() {
        val current = uiState.value
        if (!current.canSave) return
        // Claim the save before launching, so a second tap sees saving = true.
        if (!claimSave()) return
        viewModelScope.launch {
            try {
                val id = repository.createCustom(
                    ExerciseDraft(current.name.trim(), listOfNotNull(current.equipment), current.primaryMuscle, current.logType, Muscle.entries.filter { it in current.secondaryMuscles }),
                )
                savedEvents.send(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                form.update { it.copy(saving = false, saveFailed = true) }
            }
        }
    }

    private fun claimSave(): Boolean {
        while (true) {
            val before = form.value
            if (before.saving) return false
            if (form.compareAndSet(before, before.copy(saving = true, saveFailed = false))) return true
        }
    }
}

private fun defaultLogType(equipment: Equipment): LogType = when (equipment) {
    Equipment.BODYWEIGHT -> LogType.BODYWEIGHT_REPS
    Equipment.CARDIO_MACHINE -> LogType.DISTANCE_DURATION
    else -> LogType.WEIGHT_REPS
}
