package me.chinmaysingh.pewceps.feature.workouts.ui.create

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.Exercise
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseDraft
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseRepository
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSummary
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle

fun summary(name: String) = ExerciseSummary("rdb:$name", name, emptyList(), listOf(Equipment.BARBELL), listOf(Muscle.CHEST), LogType.WEIGHT_REPS, null, false)

/** Records drafts. When [gate] is set, createCustom waits for it, so a test can tap Save twice while the first is in flight. */
class FakeCreateRepository(
    names: List<String> = emptyList(),
    private val gate: CompletableDeferred<Unit>? = null,
    private val failWith: Throwable? = null,
) : ExerciseRepository {
    val drafts = mutableListOf<ExerciseDraft>()
    override val exercises: Flow<List<ExerciseSummary>> = flowOf(names.map(::summary))
    override suspend fun exercise(id: String): Exercise? = null
    override suspend fun createCustom(draft: ExerciseDraft): String {
        drafts += draft
        gate?.await()
        failWith?.let { throw it }
        return "usr:${drafts.size}"
    }
}
