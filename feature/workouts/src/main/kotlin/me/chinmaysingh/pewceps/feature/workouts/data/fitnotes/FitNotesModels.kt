package me.chinmaysingh.pewceps.feature.workouts.data.fitnotes

import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseDraft
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import java.time.Instant
import java.time.LocalDate

/** A used exercise extracted from a FitNotes backup. */
data class FitNotesExercise(
    val id: Long,
    val name: String,
    val categoryName: String,
    val exerciseTypeId: Int,
    val inferredLogType: LogType,
    val setCount: Int,
)

/** One logged set extracted from FitNotes `training_log`, normalized to SI (kg, metres, seconds). */
data class FitNotesSet(
    val weightKg: Double?,
    val reps: Int?,
    val durationSeconds: Int?,
    val distanceM: Double?,
)

/** One exercise block inside a FitNotes workout day, in first-logged order. */
data class FitNotesWorkoutExercise(
    val fitNotesExerciseId: Long,
    val supersetGroup: Int?,
    val note: String,
    val sets: List<FitNotesSet>,
)

/** One training day grouped from FitNotes `training_log`. */
data class FitNotesWorkout(
    val date: LocalDate,
    val name: String,
    val startedAt: Instant,
    val endedAt: Instant,
    val note: String,
    val exercises: List<FitNotesWorkoutExercise>,
)

/** Parsed contents of a `.fitnotes` backup file. */
data class FitNotesBackup(
    val fileName: String,
    val exercises: List<FitNotesExercise>,
    val workouts: List<FitNotesWorkout>,
    val totalSets: Int,
) {
    val startDate: LocalDate? get() = workouts.firstOrNull()?.date
    val endDate: LocalDate? get() = workouts.lastOrNull()?.date
}

/** How one FitNotes exercise will be written to Pewceps. */
sealed interface ExerciseMappingTarget {
    /** Reuse an existing exercise from Pewceps' library (`ExerciseRepository`). */
    data class Existing(
        val exerciseId: String,
        val exerciseName: String,
        val logType: LogType,
    ) : ExerciseMappingTarget

    /** Create a new custom exercise (`isCustom = true`) on import. */
    data class CreateCustom(val draft: ExerciseDraft) : ExerciseMappingTarget
}

/** One row in the import preview mapping list. */
data class FitNotesExerciseMapping(
    val source: FitNotesExercise,
    val target: ExerciseMappingTarget,
    val autoMatched: Boolean,
)

/** Pre-import inspection against existing Pewceps workout history and exercise library. */
data class FitNotesImportPlan(
    val backup: FitNotesBackup,
    val mappings: List<FitNotesExerciseMapping>,
    val existingWorkoutDates: Set<LocalDate>,
) {
    val matchedCount: Int get() = mappings.count { it.target is ExerciseMappingTarget.Existing }
    val customCount: Int get() = mappings.count { it.target is ExerciseMappingTarget.CreateCustom }
    val conflictWorkoutCount: Int get() = backup.workouts.count { it.date in existingWorkoutDates }
    val newWorkoutCount: Int get() = backup.workouts.size - conflictWorkoutCount
}

/** Summary returned after writing a [FitNotesImportPlan] to Pewceps. */
data class FitNotesImportResult(
    val workoutsImported: Int,
    val setsImported: Int,
    val customExercisesCreated: Int,
    val skippedWorkouts: Int,
)

sealed class FitNotesParseException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class NotFitNotesFile(cause: Throwable? = null) :
        FitNotesParseException("Selected file is not a valid FitNotes backup.", cause)

    class EmptyBackup :
        FitNotesParseException("No workout logs were found in this FitNotes backup.")
}
