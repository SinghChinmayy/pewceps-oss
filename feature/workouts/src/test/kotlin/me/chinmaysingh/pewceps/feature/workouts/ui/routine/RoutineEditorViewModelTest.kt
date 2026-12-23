package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.workouts.FakeWorkoutsRepository
import me.chinmaysingh.pewceps.feature.workouts.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSet
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoutineEditorViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val library = listOf(
        summaryOf("rdb:Bench", "Bench"),
        summaryOf("rdb:Squat", "Squat"),
        summaryOf("rdb:Pull-up", "Pull-up", LogType.BODYWEIGHT_REPS),
        summaryOf("rdb:Plank", "Plank", LogType.DURATION),
    )

    private fun vm(repo: FakeWorkoutsRepository = FakeWorkoutsRepository(), id: String? = null, handle: SavedStateHandle = SavedStateHandle()): RoutineEditorViewModel {
        if (id != null) handle["id"] = id
        return RoutineEditorViewModel(handle, repo, StubExerciseRepository(library))
    }

    private fun RoutineEditorViewModel.keys() = uiState.value.lines.map { it.key }

    @Test
    fun `a new routine starts empty, loaded, clean and not savable`() {
        val vm = vm()
        val s = vm.uiState.value
        assertTrue(s.loaded)
        assertTrue(s.isNew)
        assertEquals("", s.name)
        assertTrue(s.lines.isEmpty())
        assertFalse(s.dirty)
        assertFalse(s.canSave)
    }

    @Test
    fun `an existing routine loads its name and lines`() = runTest {
        val repo = FakeWorkoutsRepository()
        val id = repo.saveRoutine(routineOf(null, "Push", routineExercise(null, "Bench", rest = 90, note = "slow")))
        val s = vm(repo, id).uiState.value
        assertTrue(s.loaded)
        assertFalse(s.isNew)
        assertEquals("Push", s.name)
        assertEquals(90, s.lines.single().exercise.restSeconds)
        assertFalse(s.dirty)
    }

    @Test
    fun `an unknown routine id is not found`() {
        val s = vm(id = "nope").uiState.value
        assertTrue(s.notFound)
    }

    @Test
    fun `picked exercises are appended with one empty set and the log type of the library`() {
        val handle = SavedStateHandle()
        val vm = vm(handle = handle)
        handle[PickedExercisesKey] = arrayListOf("rdb:Bench", "rdb:Plank")
        val lines = vm.uiState.value.lines
        assertEquals(listOf("Bench", "Plank"), lines.map { it.exercise.name })
        assertEquals(LogType.DURATION, lines[1].exercise.logType)
        assertEquals(1, lines[0].exercise.sets.size)
        assertNull(handle.get<ArrayList<String>>(PickedExercisesKey))
        assertTrue(vm.uiState.value.dirty)
    }

    @Test
    fun `the same exercise can be added twice`() {
        val handle = SavedStateHandle()
        val vm = vm(handle = handle)
        handle[PickedExercisesKey] = arrayListOf("rdb:Bench")
        handle[PickedExercisesKey] = arrayListOf("rdb:Bench")
        assertEquals(2, vm.uiState.value.lines.size)
        assertEquals(2, vm.keys().toSet().size)
    }

    @Test
    fun `add set copies the previous set`() {
        val handle = SavedStateHandle()
        val vm = vm(handle = handle)
        handle[PickedExercisesKey] = arrayListOf("rdb:Bench")
        val key = vm.keys().single()
        vm.onSetChange(key, 0, RoutineSet(null, weightKg = 80.0, reps = 5))
        vm.onAddSet(key)
        val sets = vm.uiState.value.lines.single().exercise.sets
        assertEquals(2, sets.size)
        assertEquals(80.0, sets[1].weightKg)
        assertEquals(5, sets[1].reps)
        assertNull(sets[1].id)
    }

    @Test
    fun `remove set and remove exercise`() {
        val handle = SavedStateHandle()
        val vm = vm(handle = handle)
        handle[PickedExercisesKey] = arrayListOf("rdb:Bench", "rdb:Squat")
        val (a, b) = vm.keys()
        vm.onAddSet(a)
        vm.onRemoveSet(a, 0)
        assertEquals(1, vm.uiState.value.lines.first().exercise.sets.size)
        vm.onRemoveExercise(b)
        assertEquals(listOf(a), vm.keys())
    }

    @Test
    fun `move up and down reorder and stop at the ends`() {
        val handle = SavedStateHandle()
        val vm = vm(handle = handle)
        handle[PickedExercisesKey] = arrayListOf("rdb:Bench", "rdb:Squat", "rdb:Plank")
        val (a, b, c) = vm.keys()
        vm.onMove(c, -1)
        assertEquals(listOf(a, c, b), vm.keys())
        vm.onMove(a, -1)
        assertEquals(listOf(a, c, b), vm.keys())
        vm.onMove(b, 1)
        assertEquals(listOf(a, c, b), vm.keys())
        vm.onMove(a, 1)
        assertEquals(listOf(c, a, b), vm.keys())
    }

    @Test
    fun `replace keeps sets when the log type matches`() {
        val handle = SavedStateHandle()
        val vm = vm(handle = handle)
        handle[PickedExercisesKey] = arrayListOf("rdb:Bench")
        val key = vm.keys().single()
        vm.onSetChange(key, 0, RoutineSet(null, weightKg = 80.0, reps = 5))
        vm.onReplaceRequested(key)
        handle[PickedExercisesKey] = arrayListOf("rdb:Squat")
        val line = vm.uiState.value.lines.single()
        assertEquals("Squat", line.exercise.name)
        assertEquals(80.0, line.exercise.sets.single().weightKg)
        assertEquals(key, line.key)
    }

    @Test
    fun `replace with a different log type resets the sets`() {
        val handle = SavedStateHandle()
        val vm = vm(handle = handle)
        handle[PickedExercisesKey] = arrayListOf("rdb:Bench")
        val key = vm.keys().single()
        vm.onAddSet(key)
        vm.onReplaceRequested(key)
        handle[PickedExercisesKey] = arrayListOf("rdb:Plank")
        val line = vm.uiState.value.lines.single()
        assertEquals(LogType.DURATION, line.exercise.logType)
        assertEquals(1, line.exercise.sets.size)
        assertNull(line.exercise.sets.single().weightKg)
        // After a replace the next picker result adds again.
        handle[PickedExercisesKey] = arrayListOf("rdb:Squat")
        assertEquals(2, vm.uiState.value.lines.size)
    }

    @Test
    fun `superset with next and remove from superset`() {
        val handle = SavedStateHandle()
        val vm = vm(handle = handle)
        handle[PickedExercisesKey] = arrayListOf("rdb:Bench", "rdb:Squat", "rdb:Plank")
        val (a, b, _) = vm.keys()
        vm.onSupersetWithNext(a)
        assertEquals(listOf(1, 1, null), vm.uiState.value.lines.map { it.exercise.supersetGroup })
        vm.onRemoveFromSuperset(b)
        assertEquals(listOf(null, null, null), vm.uiState.value.lines.map { it.exercise.supersetGroup })
    }

    @Test
    fun `rest and note edits`() {
        val handle = SavedStateHandle()
        val vm = vm(handle = handle)
        handle[PickedExercisesKey] = arrayListOf("rdb:Bench")
        val key = vm.keys().single()
        vm.onRestChange(key, 90)
        vm.onNoteChange(key, "pause")
        val e = vm.uiState.value.lines.single().exercise
        assertEquals(90, e.restSeconds)
        assertEquals("pause", e.note)
    }

    @Test
    fun `can save needs a name and an exercise`() {
        val handle = SavedStateHandle()
        val vm = vm(handle = handle)
        vm.onNameChange("  ")
        handle[PickedExercisesKey] = arrayListOf("rdb:Bench")
        assertFalse(vm.uiState.value.canSave)
        vm.onNameChange("Push")
        assertTrue(vm.uiState.value.canSave)
        vm.onRemoveExercise(vm.keys().single())
        assertFalse(vm.uiState.value.canSave)
    }

    @Test
    fun `save stores the routine once and reports its id`() = runTest {
        val repo = FakeWorkoutsRepository()
        val handle = SavedStateHandle()
        val vm = vm(repo, handle = handle)
        handle[PickedExercisesKey] = arrayListOf("rdb:Bench")
        vm.onNameChange(" Push ")
        vm.saved.test {
            vm.onSave()
            vm.onSave()
            val id = awaitItem()
            expectNoEvents()
            val stored = assertNotNull(repo.routine(id).first())
            assertEquals("Push", stored.name)
            assertEquals(1, repo.routines.first().size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `saving an edit keeps the id and the folder`() = runTest {
        val repo = FakeWorkoutsRepository()
        val id = repo.saveRoutine(routineOf(null, "Push", routineExercise(null, "Bench")))
        val vm = vm(repo, id)
        vm.onNameChange("Push day")
        vm.saved.test {
            vm.onSave()
            assertEquals(id, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals("Push day", repo.routine(id).first()?.name)
        assertEquals(1, repo.routines.first().size)
    }

    @Test
    fun `dirty follows the difference from the loaded routine`() = runTest {
        val repo = FakeWorkoutsRepository()
        val id = repo.saveRoutine(routineOf(null, "Push", routineExercise(null, "Bench")))
        val vm = vm(repo, id)
        assertFalse(vm.uiState.value.dirty)
        vm.onNameChange("Pull")
        assertTrue(vm.uiState.value.dirty)
        vm.onNameChange("Push")
        assertFalse(vm.uiState.value.dirty)
    }
}
