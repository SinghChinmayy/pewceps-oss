package me.chinmaysingh.pewceps.feature.workouts.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Workouts (drafts and history) and the Workout settings row. */
@Dao
abstract class WorkoutDao {
    @Query("SELECT * FROM workout_settings WHERE id = 1")
    abstract fun observeSettings(): Flow<WorkoutSettingsEntity?>

    @Query("SELECT * FROM workout_settings WHERE id = 1")
    abstract suspend fun getSettings(): WorkoutSettingsEntity?

    @Upsert
    abstract suspend fun upsertSettings(settings: WorkoutSettingsEntity)

    /** Reads the row (null if none), writes what [transform] returns; one transaction, so two updates never lose each other. */
    @Transaction
    open suspend fun updateSettings(transform: (WorkoutSettingsEntity?) -> WorkoutSettingsEntity) {
        upsertSettings(transform(getSettings()))
    }

    /**
     * Every finished workout with its exercises and sets, newest workout first, exercises and sets in position order. An exercise
     * missing from the library is left out. A workout whose exercises are all gone (or none) does not appear.
     */
    @Query(
        "SELECT w.id AS workout_id, w.routine_id AS routine_id, w.name AS workout_name, w.started_at AS started_at, " +
            "w.ended_at AS ended_at, we.id AS workout_exercise_id, x.name AS exercise_name, x.log_type AS log_type, " +
            "s.set_type AS set_type, s.weight_kg AS weight_kg, s.reps AS reps, s.completed_at AS completed_at " +
            "FROM workout w " +
            "JOIN workout_exercise we ON we.workout_id = w.id " +
            "JOIN exercise x ON x.id = we.exercise_id " +
            "LEFT JOIN workout_set s ON s.workout_exercise_id = we.id " +
            "WHERE w.status = 'FINISHED' " +
            "ORDER BY w.started_at DESC, w.id, we.position, s.position",
    )
    abstract fun observeHistoryRows(): Flow<List<HistoryRow>>

    @Query(
        "SELECT routine_id, MAX(started_at) AS last_started_at FROM workout " +
            "WHERE status = 'FINISHED' AND routine_id IS NOT NULL GROUP BY routine_id",
    )
    abstract fun observeRoutineLastDone(): Flow<List<RoutineLastDoneRow>>

    @Insert
    abstract suspend fun insertWorkout(workout: WorkoutEntity)

    @Insert
    abstract suspend fun insertWorkoutExercises(rows: List<WorkoutExerciseEntity>)

    @Insert
    abstract suspend fun insertWorkoutSets(rows: List<WorkoutSetEntity>)

    @Transaction
    open suspend fun insertWorkoutGraph(
        workout: WorkoutEntity,
        exercises: List<WorkoutExerciseEntity>,
        sets: List<WorkoutSetEntity>,
    ) {
        insertWorkout(workout)
        insertWorkoutExercises(exercises)
        insertWorkoutSets(sets)
    }

    @Query("SELECT * FROM workout ORDER BY started_at, id")
    abstract suspend fun allWorkouts(): List<WorkoutEntity>

    @Query("SELECT * FROM workout_exercise ORDER BY workout_id, position, id")
    abstract suspend fun allWorkoutExercises(): List<WorkoutExerciseEntity>

    @Query("SELECT * FROM workout_set ORDER BY workout_exercise_id, position, id")
    abstract suspend fun allWorkoutSets(): List<WorkoutSetEntity>

    @Upsert
    abstract suspend fun upsertWorkout(workout: WorkoutEntity)

    @Query("DELETE FROM workout_exercise WHERE workout_id = :workoutId")
    abstract suspend fun deleteWorkoutExercises(workoutId: String)

    @Query("DELETE FROM workout WHERE id = :id")
    abstract suspend fun deleteWorkout(id: String)

    @Transaction
    open suspend fun replaceWorkoutGraph(
        workout: WorkoutEntity,
        exercises: List<WorkoutExerciseEntity>,
        sets: List<WorkoutSetEntity>,
    ) {
        upsertWorkout(workout)
        deleteWorkoutExercises(workout.id)
        if (exercises.isNotEmpty()) insertWorkoutExercises(exercises)
        if (sets.isNotEmpty()) insertWorkoutSets(sets)
    }
}

/** One line of the history query: a finished workout, one of its exercises, and one set of it (set columns are null when it has none). */
data class HistoryRow(
    @ColumnInfo(name = "workout_id") val workoutId: String,
    @ColumnInfo(name = "routine_id") val routineId: String?,
    @ColumnInfo(name = "workout_name") val workoutName: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "ended_at") val endedAt: Long?,
    @ColumnInfo(name = "workout_exercise_id") val workoutExerciseId: String,
    @ColumnInfo(name = "exercise_name") val exerciseName: String,
    @ColumnInfo(name = "log_type") val logType: String,
    @ColumnInfo(name = "set_type") val setType: String?,
    @ColumnInfo(name = "weight_kg") val weightKg: Double?,
    val reps: Int?,
    @ColumnInfo(name = "completed_at") val completedAt: Long?,
)

data class RoutineLastDoneRow(
    @ColumnInfo(name = "routine_id") val routineId: String,
    @ColumnInfo(name = "last_started_at") val lastStartedAt: Long,
)
