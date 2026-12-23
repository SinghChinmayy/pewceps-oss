package me.chinmaysingh.pewceps.feature.workouts.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** A folder that groups routines (for example "Push Pull Legs"). Deleting it keeps its routines. */
@Entity(tableName = "routine_folder")
data class RoutineFolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** Position in the user's own order; lower comes first. */
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** A saved workout plan (for example "Push"). Its exercises and sets are [RoutineExerciseEntity] and [RoutineSetEntity]. */
@Entity(
    tableName = "routine",
    foreignKeys = [
        ForeignKey(
            entity = RoutineFolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folder_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("folder_id")],
)
data class RoutineEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** Position in the user's own order inside its folder (or among unfiled routines); lower comes first. */
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "folder_id") val folderId: String? = null,
)

/** One exercise in a routine. [exerciseId] is not a foreign key: a missing library row hides the line instead of failing. */
@Entity(
    tableName = "routine_exercise",
    foreignKeys = [
        ForeignKey(
            entity = RoutineEntity::class,
            parentColumns = ["id"],
            childColumns = ["routine_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("routine_id")],
)
data class RoutineExerciseEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "routine_id") val routineId: String,
    @ColumnInfo(name = "exercise_id") val exerciseId: String,
    val position: Int,
    @ColumnInfo(name = "superset_group") val supersetGroup: Int?,
    @ColumnInfo(name = "rest_seconds") val restSeconds: Int?,
    @ColumnInfo(defaultValue = "''") val note: String,
)

/** One planned set. Weight in kg, distance in metres; which columns are filled depends on the exercise's log type. */
@Entity(
    tableName = "routine_set",
    foreignKeys = [
        ForeignKey(
            entity = RoutineExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["routine_exercise_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("routine_exercise_id")],
)
data class RoutineSetEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "routine_exercise_id") val routineExerciseId: String,
    val position: Int,
    @ColumnInfo(name = "set_type", defaultValue = "'NORMAL'") val setType: String,
    @ColumnInfo(name = "weight_kg") val weightKg: Double?,
    val reps: Int?,
    @ColumnInfo(name = "duration_seconds") val durationSeconds: Int?,
    @ColumnInfo(name = "distance_m") val distanceM: Double?,
)
