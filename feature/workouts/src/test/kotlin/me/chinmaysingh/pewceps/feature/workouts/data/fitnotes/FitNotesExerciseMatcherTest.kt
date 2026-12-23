package me.chinmaysingh.pewceps.feature.workouts.data.fitnotes

import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSummary
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class FitNotesExerciseMatcherTest {
    private val matcher = FitNotesExerciseMatcher()

    private val library = listOf(
        ExerciseSummary("ex-1", "Barbell Bench Press", listOf("Flat Bench Press"), listOf(Equipment.BARBELL), listOf(Muscle.CHEST), LogType.WEIGHT_REPS, null, false),
        ExerciseSummary("ex-2", "Incline Dumbbell Press", emptyList(), listOf(Equipment.DUMBBELL), listOf(Muscle.CHEST), LogType.WEIGHT_REPS, null, false),
        ExerciseSummary("ex-3", "Pec Deck", emptyList(), listOf(Equipment.MACHINE), listOf(Muscle.CHEST), LogType.WEIGHT_REPS, null, false),
        ExerciseSummary("ex-4", "Dumbbell Shoulder Press", emptyList(), listOf(Equipment.DUMBBELL), listOf(Muscle.SHOULDERS), LogType.WEIGHT_REPS, null, false),
        ExerciseSummary("ex-5", "Treadmill Running", emptyList(), listOf(Equipment.CARDIO_MACHINE), emptyList(), LogType.DISTANCE_DURATION, null, false),
    )

    @Test
    fun `matches exact, normalized typos, synonyms, and creates custom draft for unknown exercises`() {
        val sources = listOf(
            FitNotesExercise(1, "Flat Barbell Bench Press", "Chest", 0, LogType.WEIGHT_REPS, 10),
            FitNotesExercise(2, "Incline Dumbbell Bench Press", "Chest", 0, LogType.WEIGHT_REPS, 20),
            FitNotesExercise(3, "Pec Dec", "Chest", 0, LogType.WEIGHT_REPS, 15),
            FitNotesExercise(4, "Dumbell Shoulder Press", "Shoulders", 0, LogType.WEIGHT_REPS, 12),
            FitNotesExercise(5, "Running (Treadmill)", "Cardio", 1, LogType.DISTANCE_DURATION, 5),
            FitNotesExercise(6, "Kroc Row", "Back", 0, LogType.WEIGHT_REPS, 8),
        )

        val mappings = matcher.matchAll(sources, library)

        assertEquals("ex-1", assertIs<ExerciseMappingTarget.Existing>(mappings[0].target).exerciseId)
        assertEquals("ex-2", assertIs<ExerciseMappingTarget.Existing>(mappings[1].target).exerciseId)
        assertEquals("ex-3", assertIs<ExerciseMappingTarget.Existing>(mappings[2].target).exerciseId)
        assertEquals("ex-4", assertIs<ExerciseMappingTarget.Existing>(mappings[3].target).exerciseId)
        assertEquals("ex-5", assertIs<ExerciseMappingTarget.Existing>(mappings[4].target).exerciseId)

        val custom = assertIs<ExerciseMappingTarget.CreateCustom>(mappings[5].target)
        assertEquals("Kroc Row", custom.draft.name)
        assertEquals(Muscle.UPPER_BACK, custom.draft.primaryMuscle)
    }
}
