package me.chinmaysingh.pewceps.feature.workouts.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** A workout the user is doing (status DRAFT) or has done (FINISHED). [routineId] becomes null when its routine is deleted. */
@Entity(
    tableName = "workout",
    foreignKeys = [
        ForeignKey(
            entity = RoutineEntity::class,
            parentColumns = ["id"],
            childColumns = ["routine_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("routine_id"), Index("started_at")],
)
data class WorkoutEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "routine_id") val routineId: String?,
    val name: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "ended_at") val endedAt: Long?,
    /** [WorkoutStatus] name. */
    val status: String,
    @ColumnInfo(defaultValue = "''") val note: String,
)

enum class WorkoutStatus { DRAFT, FINISHED }

/** One exercise in a workout. [exerciseId] is not a foreign key, like in routines. */
@Entity(
    tableName = "workout_exercise",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutEntity::class,
            parentColumns = ["id"],
            childColumns = ["workout_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("workout_id")],
)
data class WorkoutExerciseEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "workout_id") val workoutId: String,
    @ColumnInfo(name = "exercise_id") val exerciseId: String,
    val position: Int,
    @ColumnInfo(name = "superset_group") val supersetGroup: Int?,
    @ColumnInfo(name = "rest_seconds") val restSeconds: Int?,
    @ColumnInfo(defaultValue = "''") val note: String,
)

/** One set of a workout: the routine set columns plus [completedAt] (epoch millis, null until the set is done). */
@Entity(
    tableName = "workout_set",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["workout_exercise_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("workout_exercise_id")],
)
data class WorkoutSetEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "workout_exercise_id") val workoutExerciseId: String,
    val position: Int,
    @ColumnInfo(name = "set_type", defaultValue = "'NORMAL'") val setType: String,
    @ColumnInfo(name = "weight_kg") val weightKg: Double?,
    val reps: Int?,
    @ColumnInfo(name = "duration_seconds") val durationSeconds: Int?,
    @ColumnInfo(name = "distance_m") val distanceM: Double?,
    @ColumnInfo(name = "completed_at") val completedAt: Long?,
)

/** The single settings row ([id] is always 1). */
@Entity(tableName = "workout_settings")
data class WorkoutSettingsEntity(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "default_rest_seconds") val defaultRestSeconds: Int,
    @ColumnInfo(name = "rest_alert") val restAlert: String,
    @ColumnInfo(name = "first_day_of_week") val firstDayOfWeek: String,
    @ColumnInfo(name = "previous_values") val previousValues: String,
    @ColumnInfo(name = "start_rest_after_set") val startRestAfterSet: Boolean,
    @ColumnInfo(name = "keep_screen_awake") val keepScreenAwake: Boolean,
    @ColumnInfo(name = "count_warm_up_sets") val countWarmUpSets: Boolean,
)
