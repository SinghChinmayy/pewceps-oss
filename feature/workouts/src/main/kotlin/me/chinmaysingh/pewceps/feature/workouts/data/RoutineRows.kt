package me.chinmaysingh.pewceps.feature.workouts.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Relation

/** One line of the summaries query: a routine joined with one exercise name (null when it has none, or the exercise is gone). */
data class RoutineSummaryRow(
    @ColumnInfo(name = "routine_id") val routineId: String,
    @ColumnInfo(name = "routine_name") val routineName: String,
    @ColumnInfo(name = "folder_id") val folderId: String?,
    @ColumnInfo(name = "exercise_name") val exerciseName: String?,
)

data class RoutineExerciseWithSets(
    @Embedded val exercise: RoutineExerciseEntity,
    @Relation(parentColumn = "id", entityColumn = "routine_exercise_id") val sets: List<RoutineSetEntity>,
)

data class RoutineGraph(
    @Embedded val routine: RoutineEntity,
    @Relation(parentColumn = "id", entityColumn = "routine_id", entity = RoutineExerciseEntity::class)
    val exercises: List<RoutineExerciseWithSets>,
)

/** What the library knows about an exercise a routine points at. */
data class ExerciseInfoRow(
    val id: String,
    val name: String,
    @ColumnInfo(name = "log_type") val logType: String,
    @ColumnInfo(name = "image_start") val imageStart: String?,
    @ColumnInfo(name = "image_main") val imageMain: String?,
)
