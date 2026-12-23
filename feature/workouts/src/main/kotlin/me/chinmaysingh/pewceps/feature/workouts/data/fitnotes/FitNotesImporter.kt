package me.chinmaysingh.pewceps.feature.workouts.data.fitnotes

import kotlinx.coroutines.flow.first
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseRepository
import me.chinmaysingh.pewceps.feature.workouts.data.FinishedExercise
import me.chinmaysingh.pewceps.feature.workouts.data.FinishedSet
import me.chinmaysingh.pewceps.feature.workouts.data.SetType
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutHistoryRepository
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * Inspects a parsed [FitNotesBackup] against Pewceps' exercise library and workout history,
 * then writes matched/custom exercises and finished workouts through existing repositories.
 */
class FitNotesImporter @Inject constructor(
    private val exerciseRepository: ExerciseRepository,
    private val historyRepository: WorkoutHistoryRepository,
    private val matcher: FitNotesExerciseMatcher,
) {
    suspend fun inspect(
        backup: FitNotesBackup,
        zone: ZoneId = ZoneId.systemDefault(),
    ): FitNotesImportPlan {
        val library = exerciseRepository.exercises.first()
        val mappings = matcher.matchAll(backup.exercises, library)
        val existingDates = historyRepository.history.first()
            .mapTo(HashSet<LocalDate>()) { it.startedAt.atZone(zone).toLocalDate() }
        return FitNotesImportPlan(
            backup = backup,
            mappings = mappings,
            existingWorkoutDates = existingDates,
        )
    }

    suspend fun import(
        plan: FitNotesImportPlan,
        skipExistingDates: Boolean,
        onProgress: ((importedWorkouts: Int, totalWorkouts: Int) -> Unit)? = null,
    ): FitNotesImportResult {
        val resolvedIds = HashMap<Long, String>(plan.mappings.size)
        val createdByName = HashMap<String, String>()
        var customCreated = 0

        for (mapping in plan.mappings) {
            val id = when (val target = mapping.target) {
                is ExerciseMappingTarget.Existing -> target.exerciseId
                is ExerciseMappingTarget.CreateCustom -> {
                    val key = target.draft.name.trim().lowercase()
                    createdByName[key] ?: run {
                        customCreated++
                        exerciseRepository.createCustom(target.draft).also { createdByName[key] = it }
                    }
                }
            }
            resolvedIds[mapping.source.id] = id
        }

        val toImport = ArrayList<FitNotesWorkout>()
        var skippedWorkouts = 0
        for (workout in plan.backup.workouts) {
            if (skipExistingDates && workout.date in plan.existingWorkoutDates) {
                skippedWorkouts++
            } else {
                toImport += workout
            }
        }

        var workoutsImported = 0
        var setsImported = 0
        val totalToImport = toImport.size
        for (workout in toImport) {
            val finishedExercises = workout.exercises.mapNotNull { line ->
                val exId = resolvedIds[line.fitNotesExerciseId] ?: return@mapNotNull null
                val sets = line.sets.map { s ->
                    FinishedSet(
                        setType = SetType.NORMAL,
                        weightKg = s.weightKg,
                        reps = s.reps,
                        durationSeconds = s.durationSeconds,
                        distanceM = s.distanceM,
                        completed = true,
                    )
                }
                if (sets.isEmpty()) return@mapNotNull null
                setsImported += sets.size
                FinishedExercise(exerciseId = exId, sets = sets)
            }
            if (finishedExercises.isEmpty()) continue
            historyRepository.insertFinishedWorkout(
                name = workout.name,
                routineId = null,
                startedAt = workout.startedAt,
                endedAt = workout.endedAt,
                exercises = finishedExercises,
            )
            workoutsImported++
            onProgress?.invoke(workoutsImported, totalToImport)
        }

        return FitNotesImportResult(
            workoutsImported = workoutsImported,
            setsImported = setsImported,
            customExercisesCreated = customCreated,
            skippedWorkouts = skippedWorkouts,
        )
    }
}
