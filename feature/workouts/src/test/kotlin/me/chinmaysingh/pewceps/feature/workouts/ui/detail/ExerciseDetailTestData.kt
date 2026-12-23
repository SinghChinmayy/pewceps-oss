package me.chinmaysingh.pewceps.feature.workouts.ui.detail

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.Exercise
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseCategory
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseDraft
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseRepository
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSummary
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle

fun testExercise(
    id: String = "rdb:bench",
    name: String = "Bench press",
    description: String = "A chest press.",
    instructions: List<String> = listOf("Lie down", "Press up"),
    tips: List<String> = listOf("Keep your back flat"),
    videoUrl: String? = null,
    imageMain: String? = null,
) = Exercise(
    id = id,
    name = name,
    aliases = emptyList(),
    equipment = listOf(Equipment.BARBELL),
    equipmentDetail = null,
    primaryMuscles = listOf(Muscle.CHEST),
    secondaryMuscles = listOf(Muscle.TRICEPS),
    logType = LogType.WEIGHT_REPS,
    category = ExerciseCategory.STRENGTH,
    description = description,
    instructions = instructions,
    tips = tips,
    videoUrl = videoUrl,
    imageStart = null,
    imagePeak = null,
    imageMain = imageMain,
    license = null,
    isCustom = false,
)

class FakeExerciseRepository(private val byId: Map<String, Exercise> = emptyMap()) : ExerciseRepository {
    override val exercises: Flow<List<ExerciseSummary>> = flowOf(emptyList())
    override suspend fun exercise(id: String): Exercise? = byId[id]
    override suspend fun createCustom(draft: ExerciseDraft): String = error("not used")
}
