package me.chinmaysingh.pewceps.feature.workouts.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.chinmaysingh.pewceps.core.common.Uuid7
import java.time.Instant
import javax.inject.Inject

/**
 * A finished workout in the history list. [setCount] and [volumeKg] count completed sets only (warm-ups only when the
 * "count warm-up sets" setting is on). [exercises] holds all exercises in order; the UI shows the first three.
 */
data class WorkoutHistoryItem(
    val id: String,
    val routineId: String?,
    val name: String,
    val startedAt: Instant,
    val endedAt: Instant,
    val durationSeconds: Long,
    val volumeKg: Double,
    val setCount: Int,
    val exercises: List<HistoryExerciseLine>,
)

/** [setCount] counts the same sets as [WorkoutHistoryItem.setCount]. */
data class HistoryExerciseLine(val name: String, val setCount: Int)

/** A workout to write as already finished (tests, debug seed, a later importer). */
data class FinishedExercise(val exerciseId: String, val sets: List<FinishedSet>)

data class FinishedSet(
    val setType: SetType = SetType.NORMAL,
    val weightKg: Double? = null,
    val reps: Int? = null,
    val durationSeconds: Int? = null,
    val distanceM: Double? = null,
    /** False writes the set without a completion time, so it stays out of the totals. */
    val completed: Boolean = true,
)

interface WorkoutHistoryRepository {
    /** Finished workouts, newest first. */
    val history: Flow<List<WorkoutHistoryItem>>

    /** The latest finished start per routine id. Routines never done are missing. */
    val routineLastDone: Flow<Map<String, Instant>>

    /** Writes a whole finished workout (exercises and sets) in one transaction and returns its id. */
    suspend fun insertFinishedWorkout(
        name: String,
        routineId: String?,
        startedAt: Instant,
        endedAt: Instant,
        exercises: List<FinishedExercise>,
    ): String
}

class RoomWorkoutHistoryRepository @Inject constructor(
    private val dao: WorkoutDao,
    settings: WorkoutSettingsRepository,
) : WorkoutHistoryRepository {
    override val history: Flow<List<WorkoutHistoryItem>> =
        combine(dao.observeHistoryRows(), settings.settings.map { it.countWarmUpSets }.distinctUntilChanged()) { rows, countWarmUps ->
            buildHistory(rows, countWarmUps)
        }

    override val routineLastDone: Flow<Map<String, Instant>> = dao.observeRoutineLastDone().map { rows ->
        rows.associate { it.routineId to Instant.ofEpochMilli(it.lastStartedAt) }
    }

    override suspend fun insertFinishedWorkout(
        name: String,
        routineId: String?,
        startedAt: Instant,
        endedAt: Instant,
        exercises: List<FinishedExercise>,
    ): String {
        val id = Uuid7.next(startedAt.toEpochMilli())
        val completedAt = endedAt.toEpochMilli()
        val exerciseRows = ArrayList<WorkoutExerciseEntity>()
        val setRows = ArrayList<WorkoutSetEntity>()
        exercises.forEachIndexed { position, line ->
            val lineId = Uuid7.next()
            exerciseRows += WorkoutExerciseEntity(lineId, id, line.exerciseId, position, null, null, "")
            line.sets.forEachIndexed { setPosition, set ->
                setRows += WorkoutSetEntity(
                    id = Uuid7.next(),
                    workoutExerciseId = lineId,
                    position = setPosition,
                    setType = set.setType.name,
                    weightKg = set.weightKg,
                    reps = set.reps,
                    durationSeconds = set.durationSeconds,
                    distanceM = set.distanceM,
                    completedAt = if (set.completed) completedAt else null,
                )
            }
        }
        val workout = WorkoutEntity(id, routineId, name, startedAt.toEpochMilli(), completedAt, WorkoutStatus.FINISHED.name, "")
        dao.insertWorkoutGraph(workout, exerciseRows, setRows)
        return id
    }
}

/** Turns the flat query rows (already in display order) into history items. */
internal fun buildHistory(rows: List<HistoryRow>, countWarmUps: Boolean): List<WorkoutHistoryItem> =
    rows.groupBy { it.workoutId }.values.map { workoutRows ->
        val first = workoutRows.first()
        var volume = 0.0
        var sets = 0
        val lines = workoutRows.groupBy { it.workoutExerciseId }.values.map { lineRows ->
            val counted = lineRows.filter { it.counts(countWarmUps) }
            sets += counted.size
            volume += counted.sumOf { it.volume() }
            HistoryExerciseLine(lineRows.first().exerciseName, counted.size)
        }
        val started = Instant.ofEpochMilli(first.startedAt)
        val ended = Instant.ofEpochMilli(first.endedAt ?: first.startedAt)
        WorkoutHistoryItem(
            id = first.workoutId,
            routineId = first.routineId,
            name = first.workoutName,
            startedAt = started,
            endedAt = ended,
            durationSeconds = (ended.epochSecond - started.epochSecond).coerceAtLeast(0),
            volumeKg = volume,
            setCount = sets,
            exercises = lines,
        )
    }

private fun HistoryRow.counts(countWarmUps: Boolean): Boolean =
    setType != null && completedAt != null && (countWarmUps || setType != SetType.WARMUP.name)

/** Plan 3c: weight and reps count weight x reps; bodyweight only weighted sets (added weight x reps); the other types none. */
private fun HistoryRow.volume(): Double {
    val weight = weightKg ?: return 0.0
    val count = reps ?: return 0.0
    return when (logType) {
        LogType.WEIGHT_REPS.name -> weight * count
        LogType.BODYWEIGHT_REPS.name -> if (weight > 0) weight * count else 0.0
        else -> 0.0
    }
}
