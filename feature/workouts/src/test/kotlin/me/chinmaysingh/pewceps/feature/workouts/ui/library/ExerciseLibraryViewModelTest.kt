package me.chinmaysingh.pewceps.feature.workouts.ui.library

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.workouts.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.Exercise
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseDraft
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseRepository
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSummary
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle
import me.chinmaysingh.pewceps.feature.workouts.data.MuscleGroup
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private fun summary(
    id: String,
    name: String,
    equipment: Equipment = Equipment.BARBELL,
    muscle: Muscle = Muscle.CHEST,
    aliases: List<String> = emptyList(),
) = ExerciseSummary(id, name, aliases, listOf(equipment), listOf(muscle), LogType.WEIGHT_REPS, null, false)

private class FakeExerciseRepository(initial: List<ExerciseSummary>) : ExerciseRepository {
    val state = MutableStateFlow(initial)
    override val exercises: Flow<List<ExerciseSummary>> = state
    override suspend fun exercise(id: String): Exercise? = null
    override suspend fun createCustom(draft: ExerciseDraft): String = "usr:x"
}

@OptIn(ExperimentalCoroutinesApi::class)
class ExerciseLibraryViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val library = listOf(
        summary("1", "Squat", Equipment.BARBELL, Muscle.QUADS),
        summary("2", "Bench Press", Equipment.BARBELL, Muscle.CHEST),
        summary("3", "Dumbbell Curl", Equipment.DUMBBELL, Muscle.BICEPS),
        summary("4", "Push-up", Equipment.BODYWEIGHT, Muscle.CHEST, aliases = listOf("Press-up")),
        summary("5", "Crème Brûlée Fly", Equipment.CABLE, Muscle.CHEST),
    )

    private suspend fun ExerciseLibraryViewModel.settled(check: (ExerciseLibraryUiState) -> Boolean = { true }) =
        uiState.first { it.loaded && check(it) }

    @Test
    fun `starts not loaded then lists every exercise sorted by name`() = runTest {
        val vm = ExerciseLibraryViewModel(FakeExerciseRepository(library))
        assertFalse(vm.uiState.value.loaded)
        val state = vm.settled()
        assertEquals(listOf("Bench Press", "Crème Brûlée Fly", "Dumbbell Curl", "Push-up", "Squat"), state.exercises.map { it.name })
        assertEquals(5, state.totalCount)
    }

    @Test
    fun `search is case insensitive and matches aliases`() = runTest {
        val vm = ExerciseLibraryViewModel(FakeExerciseRepository(library))
        vm.onQueryChange("BENCH")
        assertEquals(listOf("2"), vm.settled { it.query == "BENCH" }.exercises.map { it.id })
        vm.onQueryChange("press")
        assertEquals(setOf("2", "4"), vm.settled { it.query == "press" }.exercises.map { it.id }.toSet())
    }

    @Test
    fun `search ignores accents in both directions`() = runTest {
        val vm = ExerciseLibraryViewModel(FakeExerciseRepository(library))
        vm.onQueryChange("creme brulee")
        assertEquals(listOf("5"), vm.settled { it.query == "creme brulee" }.exercises.map { it.id })
        vm.onQueryChange("CRÈME")
        assertEquals(listOf("5"), vm.settled { it.query == "CRÈME" }.exercises.map { it.id })
    }

    @Test
    fun `equipment filter keeps only that equipment`() = runTest {
        val vm = ExerciseLibraryViewModel(FakeExerciseRepository(library))
        vm.onEquipmentChange(Equipment.BARBELL)
        assertEquals(setOf("1", "2"), vm.settled { it.equipment == Equipment.BARBELL }.exercises.map { it.id }.toSet())
    }

    @Test
    fun `muscle group filter uses the group of the primary muscle`() = runTest {
        val vm = ExerciseLibraryViewModel(FakeExerciseRepository(library))
        vm.onMuscleGroupChange(MuscleGroup.CHEST)
        assertEquals(setOf("2", "4", "5"), vm.settled { it.muscleGroup == MuscleGroup.CHEST }.exercises.map { it.id }.toSet())
    }

    @Test
    fun `query and both filters combine`() = runTest {
        val vm = ExerciseLibraryViewModel(FakeExerciseRepository(library))
        vm.onMuscleGroupChange(MuscleGroup.CHEST)
        vm.onEquipmentChange(Equipment.BARBELL)
        vm.onQueryChange("press")
        val state = vm.settled { it.query == "press" && it.equipment != null && it.muscleGroup != null }
        assertEquals(listOf("2"), state.exercises.map { it.id })
        assertTrue(state.hasActiveFilters)
    }

    @Test
    fun `clear filters resets filters and query`() = runTest {
        val vm = ExerciseLibraryViewModel(FakeExerciseRepository(library))
        vm.onEquipmentChange(Equipment.CABLE)
        vm.onQueryChange("zzz")
        vm.settled { it.exercises.isEmpty() && it.query == "zzz" }
        vm.onClearFilters()
        val state = vm.settled { it.query.isEmpty() && it.equipment == null }
        assertEquals(5, state.exercises.size)
        assertFalse(state.hasActiveFilters)
    }

    @Test
    fun `empty library is loaded with no exercises`() = runTest {
        val vm = ExerciseLibraryViewModel(FakeExerciseRepository(emptyList()))
        val state = vm.settled()
        assertTrue(state.exercises.isEmpty())
        assertEquals(0, state.totalCount)
    }
}
