package me.chinmaysingh.pewceps.feature.workouts.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.chinmaysingh.pewceps.core.common.Uuid7
import javax.inject.Inject

interface WorkoutsRepository {
    /** Folders in the user's own order. */
    val folders: Flow<List<RoutineFolder>>

    /** Every routine: unfiled first, then folder by folder in folder order; inside each by the user's routine order. */
    val routines: Flow<List<RoutineSummary>>

    /** One whole routine, or null when it does not exist (or was deleted). */
    fun routine(id: String): Flow<RoutineDetail?>

    /**
     * Inserts or replaces the whole routine (exercises and sets included) in one transaction and returns its id. A null id makes a
     * new routine, last in its folder. Null ids on exercises and sets get new ones. Positions follow list order.
     */
    suspend fun saveRoutine(detail: RoutineDetail): String

    suspend fun deleteRoutine(id: String)

    /** Puts the routine last in [folderId]; null takes it out of any folder. */
    suspend fun moveRoutine(id: String, folderId: String?)

    /** Writes the order of [ids] (index becomes the position). Pass the routines of one folder, or the unfiled ones. */
    suspend fun reorderRoutines(ids: List<String>)

    suspend fun reorderFolders(ids: List<String>)

    suspend fun createFolder(name: String): String

    suspend fun renameFolder(id: String, name: String)

    /** Deletes the folder only; its routines stay and become unfiled. */
    suspend fun deleteFolder(id: String)
}

class RoomWorkoutsRepository @Inject constructor(
    private val dao: WorkoutsDao,
) : WorkoutsRepository {
    override val folders: Flow<List<RoutineFolder>> =
        dao.observeFolders().map { rows -> rows.map { RoutineFolder(it.id, it.name) } }

    override val routines: Flow<List<RoutineSummary>> = dao.observeSummaryRows().map { rows ->
        val summaries = LinkedHashMap<String, RoutineSummary>()
        for (row in rows) {
            val current = summaries[row.routineId] ?: RoutineSummary(row.routineId, row.routineName, row.folderId, emptyList())
            summaries[row.routineId] =
                if (row.exerciseName == null) current else current.copy(exerciseNames = current.exerciseNames + row.exerciseName)
        }
        summaries.values.toList()
    }

    override fun routine(id: String): Flow<RoutineDetail?> = dao.observeRoutineGraph(id).map { graph ->
        graph?.let { toDetail(it) }
    }

    private suspend fun toDetail(graph: RoutineGraph): RoutineDetail {
        val ordered = graph.exercises.sortedBy { it.exercise.position }
        val info = ordered.map { it.exercise.exerciseId }.distinct().chunked(500)
            .flatMap { dao.exerciseInfo(it) }.associateBy { it.id }
        val exercises = ordered.mapNotNull { line ->
            val known = info[line.exercise.exerciseId] ?: return@mapNotNull null
            RoutineExercise(
                id = line.exercise.id,
                exerciseId = line.exercise.exerciseId,
                name = known.name,
                logType = LogType.entries.firstOrNull { it.name == known.logType } ?: LogType.WEIGHT_REPS,
                thumbnail = known.imageStart ?: known.imageMain,
                restSeconds = line.exercise.restSeconds,
                note = line.exercise.note,
                supersetGroup = line.exercise.supersetGroup,
                sets = line.sets.sortedBy { it.position }.map { it.toModel() },
            )
        }
        return RoutineDetail(graph.routine.id, graph.routine.name, graph.routine.folderId, exercises)
    }

    override suspend fun saveRoutine(detail: RoutineDetail): String {
        val now = System.currentTimeMillis()
        val id = detail.id ?: Uuid7.next(now)
        val existing = detail.id?.let { dao.getRoutine(it) }
        val routine = if (existing == null) {
            RoutineEntity(id, detail.name, dao.nextRoutineOrder(detail.folderId), now, now, detail.folderId)
        } else {
            val order = if (existing.folderId == detail.folderId) existing.sortOrder else dao.nextRoutineOrder(detail.folderId)
            existing.copy(name = detail.name, folderId = detail.folderId, sortOrder = order, updatedAt = now)
        }
        val exerciseRows = ArrayList<RoutineExerciseEntity>()
        val setRows = ArrayList<RoutineSetEntity>()
        detail.exercises.forEachIndexed { position, line ->
            val lineId = line.id ?: Uuid7.next()
            exerciseRows += RoutineExerciseEntity(lineId, id, line.exerciseId, position, line.supersetGroup, line.restSeconds, line.note)
            line.sets.forEachIndexed { setPosition, set ->
                setRows += RoutineSetEntity(
                    id = set.id ?: Uuid7.next(),
                    routineExerciseId = lineId,
                    position = setPosition,
                    setType = set.setType.name,
                    weightKg = set.weightKg,
                    reps = set.reps,
                    durationSeconds = set.durationSeconds,
                    distanceM = set.distanceM,
                )
            }
        }
        dao.replaceRoutineGraph(routine, exerciseRows, setRows)
        return id
    }

    override suspend fun deleteRoutine(id: String) = dao.deleteRoutine(id)

    override suspend fun moveRoutine(id: String, folderId: String?) = dao.moveRoutine(id, folderId)

    override suspend fun reorderRoutines(ids: List<String>) = dao.reorderRoutines(ids)

    override suspend fun reorderFolders(ids: List<String>) = dao.reorderFolders(ids)

    override suspend fun createFolder(name: String): String {
        val now = System.currentTimeMillis()
        val id = Uuid7.next(now)
        dao.upsertFolder(RoutineFolderEntity(id, name.trim(), dao.nextFolderOrder(), now))
        return id
    }

    override suspend fun renameFolder(id: String, name: String) = dao.renameFolder(id, name.trim())

    override suspend fun deleteFolder(id: String) = dao.deleteFolderKeepingRoutines(id)
}

private fun RoutineSetEntity.toModel() = RoutineSet(
    id = id,
    setType = SetType.entries.firstOrNull { it.name == setType } ?: SetType.NORMAL,
    weightKg = weightKg,
    reps = reps,
    durationSeconds = durationSeconds,
    distanceM = distanceM,
)
