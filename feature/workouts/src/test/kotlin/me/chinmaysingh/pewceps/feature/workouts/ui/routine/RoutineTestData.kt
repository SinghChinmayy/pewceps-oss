package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.Exercise
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseDraft
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseRepository
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSummary
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineDetail
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineExercise
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSet

fun summaryOf(id: String, name: String, logType: LogType = LogType.WEIGHT_REPS, thumb: String? = null) =
    ExerciseSummary(id, name, emptyList(), listOf(Equipment.BARBELL), listOf(Muscle.CHEST), logType, thumb, false)

class StubExerciseRepository(list: List<ExerciseSummary>) : ExerciseRepository {
    override val exercises: Flow<List<ExerciseSummary>> = MutableStateFlow(list)
    override suspend fun exercise(id: String): Exercise? = null
    override suspend fun createCustom(draft: ExerciseDraft): String = "usr:x"
}

fun routineExercise(
    id: String?,
    name: String,
    logType: LogType = LogType.WEIGHT_REPS,
    sets: List<RoutineSet> = listOf(RoutineSet(null, weightKg = 60.0, reps = 8)),
    rest: Int? = null,
    note: String = "",
    group: Int? = null,
) = RoutineExercise(id, "rdb:$name", name, logType, null, rest, note, group, sets)

fun routineOf(id: String?, name: String, vararg lines: RoutineExercise) = RoutineDetail(id, name, null, lines.toList())
