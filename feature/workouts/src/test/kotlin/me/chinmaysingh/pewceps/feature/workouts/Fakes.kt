package me.chinmaysingh.pewceps.feature.workouts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import me.chinmaysingh.pewceps.feature.workouts.data.FinishedExercise
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineDetail
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineExercise
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineFolder
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSummary
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutHistoryItem
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutHistoryRepository
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutSettings
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutSettingsRepository
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutsRepository
import java.time.Instant
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/**
 * In-memory [WorkoutsRepository] for UI and view model tests. Same rules as the Room one: list order is the user's order, a new
 * routine goes last in its folder, ids are made for null ids, deleting a folder keeps its routines (unfiled, after the others).
 * It has no exercise library: a saved exercise keeps the name, log type and thumbnail it was given.
 */
class FakeWorkoutsRepository(initial: List<RoutineSummary> = emptyList()) : WorkoutsRepository {
    private val folderState = MutableStateFlow<List<RoutineFolder>>(emptyList())
    private val routineState = MutableStateFlow<List<RoutineDetail>>(emptyList())
    private var nextId = 1

    init {
        set(initial)
    }

    /** Ids handed out by [saveRoutine] and [createFolder], in order, are `r1`, `f2`, ... (one shared counter). */
    private fun newId(prefix: String) = "$prefix${nextId++}"

    override val folders: Flow<List<RoutineFolder>> = folderState

    override val routines: Flow<List<RoutineSummary>> = combine(folderState, routineState) { folders, routines ->
        val ordered = routines.filter { it.folderId == null } +
            folders.flatMap { folder -> routines.filter { it.folderId == folder.id } }
        ordered.map { detail ->
            RoutineSummary(detail.id!!, detail.name, detail.folderId, detail.exercises.map { it.name })
        }
    }

    override fun routine(id: String): Flow<RoutineDetail?> = routineState.map { list -> list.firstOrNull { it.id == id } }

    override suspend fun saveRoutine(detail: RoutineDetail): String {
        val id = detail.id ?: newId("r")
        val filled = detail.copy(
            id = id,
            exercises = detail.exercises.map { line ->
                line.copy(
                    id = line.id ?: newId("e"),
                    sets = line.sets.map { set -> set.copy(id = set.id ?: newId("s")) },
                )
            },
        )
        val current = routineState.value
        val index = current.indexOfFirst { it.id == id }
        routineState.value = when {
            index < 0 -> current + filled
            current[index].folderId == filled.folderId -> current.toMutableList().also { it[index] = filled }
            else -> current.filterNot { it.id == id } + filled
        }
        return id
    }

    override suspend fun deleteRoutine(id: String) {
        routineState.value = routineState.value.filterNot { it.id == id }
    }

    override suspend fun moveRoutine(id: String, folderId: String?) {
        val moved = routineState.value.firstOrNull { it.id == id } ?: return
        routineState.value = routineState.value.filterNot { it.id == id } + moved.copy(folderId = folderId)
    }

    override suspend fun reorderRoutines(ids: List<String>) {
        val all = routineState.value
        val listed = ids.mapNotNull { id -> all.firstOrNull { it.id == id } }
        // Listed routines take the given order; the rest keep their place.
        val slots = all.indices.filter { all[it].id in ids }
        val result = all.toMutableList()
        slots.zip(listed).forEach { (slot, routine) -> result[slot] = routine }
        routineState.value = result
    }

    override suspend fun reorderFolders(ids: List<String>) {
        val byId = folderState.value.associateBy { it.id }
        val listed = ids.mapNotNull { byId[it] }
        folderState.value = listed + folderState.value.filterNot { it.id in ids }
    }

    override suspend fun createFolder(name: String): String {
        val id = newId("f")
        folderState.value = folderState.value + RoutineFolder(id, name.trim())
        return id
    }

    override suspend fun renameFolder(id: String, name: String) {
        folderState.value = folderState.value.map { if (it.id == id) it.copy(name = name.trim()) else it }
    }

    override suspend fun deleteFolder(id: String) {
        val inside = routineState.value.filter { it.folderId == id }.map { it.copy(folderId = null) }
        routineState.value = routineState.value.filterNot { it.folderId == id } + inside
        folderState.value = folderState.value.filterNot { it.id == id }
    }

    /** Replaces everything with these summaries (unfiled or in folders that are created as needed, exercises by name only). */
    fun set(routines: List<RoutineSummary>) {
        val folderIds = routines.mapNotNull { it.folderId }.distinct()
        folderState.value = folderIds.map { RoutineFolder(it, it) }
        routineState.value = routines.map { summary ->
            RoutineDetail(
                id = summary.id,
                name = summary.name,
                folderId = summary.folderId,
                exercises = summary.exerciseNames.mapIndexed { index, name ->
                    RoutineExercise("${summary.id}-$index", "usr:$name", name, LogType.WEIGHT_REPS, null, null, "", null, emptyList())
                },
            )
        }
    }
}

/**
 * Settable [WorkoutHistoryRepository]. Tests set [history] and [routineLastDone] directly; [insertFinishedWorkout] records its
 * call in [inserted] and adds an item (no volume or set counts: those are the Room repository's job) at the top of [history].
 */
class FakeWorkoutHistoryRepository(
    history: List<WorkoutHistoryItem> = emptyList(),
    routineLastDone: Map<String, Instant> = emptyMap(),
) : WorkoutHistoryRepository {
    private val historyState = MutableStateFlow(history)
    private val lastDoneState = MutableStateFlow(routineLastDone)

    /** Names of the workouts written through [insertFinishedWorkout], in order. */
    val inserted = mutableListOf<String>()

    override val history: Flow<List<WorkoutHistoryItem>> = historyState
    override val routineLastDone: Flow<Map<String, Instant>> = lastDoneState

    fun setHistory(items: List<WorkoutHistoryItem>) {
        historyState.value = items
    }

    fun setRoutineLastDone(map: Map<String, Instant>) {
        lastDoneState.value = map
    }

    override suspend fun insertFinishedWorkout(
        name: String,
        routineId: String?,
        startedAt: Instant,
        endedAt: Instant,
        exercises: List<FinishedExercise>,
    ): String {
        val id = "w${inserted.size + 1}"
        inserted += name
        val item = WorkoutHistoryItem(
            id, routineId, name, startedAt, endedAt, endedAt.epochSecond - startedAt.epochSecond, 0.0,
            exercises.sumOf { it.sets.count { set -> set.completed } }, emptyList(),
        )
        historyState.value = (historyState.value + item).sortedByDescending { it.startedAt }
        if (routineId != null) {
            lastDoneState.value = lastDoneState.value + (routineId to maxOf(startedAt, lastDoneState.value[routineId] ?: startedAt))
        }
        return id
    }
}

/** Settable [WorkoutSettingsRepository]; starts at the defaults. */
class FakeWorkoutSettingsRepository(initial: WorkoutSettings = WorkoutSettings()) : WorkoutSettingsRepository {
    private val state = MutableStateFlow(initial)

    override val settings: Flow<WorkoutSettings> = state

    /** The current value, for assertions. */
    val current: WorkoutSettings get() = state.value

    override suspend fun update(transform: (WorkoutSettings) -> WorkoutSettings) {
        state.value = transform(state.value)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(UnconfinedTestDispatcher())

    override fun finished(description: Description) = Dispatchers.resetMain()
}
