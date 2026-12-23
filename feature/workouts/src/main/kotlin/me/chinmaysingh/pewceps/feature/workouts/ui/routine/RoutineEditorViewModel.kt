package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseRepository
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSummary
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineDetail
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineExercise
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSet
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutsRepository
import javax.inject.Inject

/** Key in the editor's saved state where the picker leaves the chosen exercise ids (an `ArrayList<String>`). */
const val PickedExercisesKey = "picked_exercise_ids"

/** One exercise block in the editor. [key] is stable for the life of the screen, so the same exercise can be in twice. */
@Immutable
data class EditorLine(val key: Int, val exercise: RoutineExercise)

@Immutable
data class RoutineEditorUiState(
    val loaded: Boolean = false,
    val notFound: Boolean = false,
    val isNew: Boolean = true,
    val name: String = "",
    val lines: List<EditorLine> = emptyList(),
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
    /** True when name or exercises differ from what was loaded (or from empty for a new routine). */
    val dirty: Boolean = false,
) {
    val canSave: Boolean get() = loaded && !saving && name.isNotBlank() && lines.isNotEmpty()
}

@HiltViewModel
class RoutineEditorViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val repository: WorkoutsRepository,
    private val exercises: ExerciseRepository,
) : ViewModel() {
    private val routineId: String? = savedStateHandle.get<String>("id")
    private var folderId: String? = null
    private var initialName = ""
    private var initialExercises: List<RoutineExercise> = emptyList()
    private var nextKey = 0
    private var replaceKey: Int? = null
    private val savedEvents = Channel<String>(Channel.BUFFERED)

    private val _uiState = MutableStateFlow(RoutineEditorUiState(loaded = routineId == null, isNew = routineId == null))
    val uiState: StateFlow<RoutineEditorUiState> = _uiState

    /** The routine's id, once, after it was stored. */
    val saved: Flow<String> = savedEvents.receiveAsFlow()

    init {
        if (routineId != null) {
            viewModelScope.launch {
                val routine = repository.routine(routineId).first()
                if (routine == null) {
                    _uiState.update { it.copy(loaded = true, notFound = true) }
                } else {
                    folderId = routine.folderId
                    initialName = routine.name
                    initialExercises = routine.exercises
                    _uiState.value = RoutineEditorUiState(
                        loaded = true,
                        isNew = false,
                        name = routine.name,
                        lines = routine.exercises.map { EditorLine(nextKey++, it) },
                    )
                }
            }
        }
        viewModelScope.launch {
            savedStateHandle.getStateFlow<ArrayList<String>?>(PickedExercisesKey, null).filterNotNull().collect { ids ->
                savedStateHandle[PickedExercisesKey] = null
                onPicked(ids)
            }
        }
    }

    private fun change(transform: (RoutineEditorUiState) -> RoutineEditorUiState) {
        _uiState.update { old ->
            val next = transform(old)
            next.copy(dirty = next.name.trim() != initialName || next.lines.map { it.exercise } != initialExercises)
        }
    }

    fun onNameChange(name: String) = change { it.copy(name = name, saveFailed = false) }

    /** Call before opening the picker for Add exercise. */
    fun onAddRequested() {
        replaceKey = null
    }

    /** Call before opening the single-select picker for Replace. */
    fun onReplaceRequested(key: Int) {
        replaceKey = key
    }

    /** Exercises chosen in the picker. The nav graph forwards them from the editor entry's saved state. */
    fun onPickedExercises(ids: List<String>) {
        viewModelScope.launch { onPicked(ids) }
    }

    private suspend fun onPicked(ids: List<String>) {
        val library = exercises.exercises.first().associateBy { it.id }
        val picked = ids.mapNotNull { library[it] }
        val target = replaceKey
        replaceKey = null
        if (target != null) {
            picked.firstOrNull()?.let { replaceExercise(target, it) }
        } else if (picked.isNotEmpty()) {
            change { state -> state.copy(lines = state.lines + picked.map { EditorLine(nextKey++, newLine(it)) }) }
        }
    }

    private fun newLine(e: ExerciseSummary) =
        RoutineExercise(null, e.id, e.name, e.logType, e.thumbnail, null, "", null, listOf(RoutineSet(null)))

    private fun replaceExercise(key: Int, to: ExerciseSummary) = editLine(key) { line ->
        line.copy(
            id = line.id,
            exerciseId = to.id,
            name = to.name,
            thumbnail = to.thumbnail,
            logType = to.logType,
            sets = if (to.logType == line.logType) line.sets else listOf(RoutineSet(null)),
        )
    }

    private fun editLine(key: Int, edit: (RoutineExercise) -> RoutineExercise) = change { state ->
        state.copy(lines = state.lines.map { if (it.key == key) it.copy(exercise = edit(it.exercise)) else it })
    }

    fun onAddSet(key: Int) = editLine(key) { line ->
        val next = line.sets.lastOrNull()?.copy(id = null) ?: RoutineSet(null)
        line.copy(sets = line.sets + next)
    }

    fun onRemoveSet(key: Int, index: Int) = editLine(key) { line ->
        line.copy(sets = line.sets.filterIndexed { i, _ -> i != index })
    }

    fun onSetChange(key: Int, index: Int, set: RoutineSet) = editLine(key) { line ->
        line.copy(sets = line.sets.mapIndexed { i, old -> if (i == index) set.copy(id = old.id) else old })
    }

    fun onRestChange(key: Int, seconds: Int?) = editLine(key) { it.copy(restSeconds = seconds) }

    fun onNoteChange(key: Int, note: String) = editLine(key) { it.copy(note = note) }

    fun onRemoveExercise(key: Int) = change { state ->
        state.copy(lines = state.lines.filter { it.key != key }.tidied())
    }

    fun onMove(key: Int, delta: Int) = change { state ->
        val index = state.lines.indexOfFirst { it.key == key }
        val to = index + delta
        if (index < 0 || to !in state.lines.indices) return@change state
        val swapped = state.lines.toMutableList().also { it[index] = state.lines[to]; it[to] = state.lines[index] }
        state.copy(lines = swapped.withExercises(moveLine(state.lines.map { it.exercise }, index, delta)))
    }

    fun onSupersetWithNext(key: Int) = change { state ->
        val index = state.lines.indexOfFirst { it.key == key }
        state.copy(lines = state.lines.withExercises(supersetWithNext(state.lines.map { it.exercise }, index)))
    }

    fun onRemoveFromSuperset(key: Int) = change { state ->
        val index = state.lines.indexOfFirst { it.key == key }
        state.copy(lines = state.lines.withExercises(removeFromSuperset(state.lines.map { it.exercise }, index)))
    }

    /** Same lines in the same order with new exercise values. */
    private fun List<EditorLine>.withExercises(updated: List<RoutineExercise>) =
        zip(updated) { line, exercise -> line.copy(exercise = exercise) }

    private fun List<EditorLine>.tidied() = withExercises(tidySupersets(map { it.exercise }))

    fun onSave() {
        val state = _uiState.value
        if (!state.canSave) return
        _uiState.update { it.copy(saving = true, saveFailed = false) }
        viewModelScope.launch {
            try {
                val id = repository.saveRoutine(
                    RoutineDetail(routineId, state.name.trim(), folderId, state.lines.map { it.exercise }),
                )
                savedEvents.send(id)
            } catch (e: Exception) {
                _uiState.update { it.copy(saving = false, saveFailed = true) }
            }
        }
    }
}
