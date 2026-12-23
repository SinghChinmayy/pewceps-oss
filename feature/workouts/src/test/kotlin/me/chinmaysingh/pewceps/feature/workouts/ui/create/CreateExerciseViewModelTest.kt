package me.chinmaysingh.pewceps.feature.workouts.ui.create

import app.cash.turbine.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.workouts.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseDraft
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CreateExerciseViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private fun vm(repo: FakeCreateRepository = FakeCreateRepository()) = CreateExerciseViewModel(repo)

    private fun CreateExerciseViewModel.fillValid(name: String = "Cable fly") {
        onNameChange(name)
        onEquipmentChange(Equipment.CABLE)
        onMuscleChange(Muscle.CHEST)
    }

    @Test
    fun `save is off until name, equipment and main muscle are set`() {
        val vm = vm()
        assertFalse(vm.uiState.value.canSave)
        vm.onNameChange("Cable fly")
        assertFalse(vm.uiState.value.canSave)
        vm.onEquipmentChange(Equipment.CABLE)
        assertFalse(vm.uiState.value.canSave)
        vm.onMuscleChange(Muscle.CHEST)
        assertTrue(vm.uiState.value.canSave)
    }

    @Test
    fun `a blank name cannot be saved`() {
        val vm = vm()
        vm.fillValid("   ")
        assertFalse(vm.uiState.value.canSave)
        assertEquals(null, vm.uiState.value.nameError)
    }

    @Test
    fun `a name over 80 characters is too long`() {
        val vm = vm()
        vm.fillValid("a".repeat(81))
        assertEquals(NameError.TooLong, vm.uiState.value.nameError)
        assertFalse(vm.uiState.value.canSave)
        vm.onNameChange("a".repeat(80))
        assertEquals(null, vm.uiState.value.nameError)
        assertTrue(vm.uiState.value.canSave)
    }

    @Test
    fun `a name that matches an existing exercise ignoring case is a duplicate`() {
        val vm = vm(FakeCreateRepository(listOf("Bench Press")))
        vm.fillValid("  bench press ")
        assertEquals(NameError.Duplicate("Bench Press"), vm.uiState.value.nameError)
        assertFalse(vm.uiState.value.canSave)
    }

    @Test
    fun `log type follows equipment until the user picks one`() {
        val vm = vm()
        assertEquals(LogType.WEIGHT_REPS, vm.uiState.value.logType)
        vm.onEquipmentChange(Equipment.BODYWEIGHT)
        assertEquals(LogType.BODYWEIGHT_REPS, vm.uiState.value.logType)
        vm.onEquipmentChange(Equipment.CARDIO_MACHINE)
        assertEquals(LogType.DISTANCE_DURATION, vm.uiState.value.logType)
        vm.onEquipmentChange(Equipment.BARBELL)
        assertEquals(LogType.WEIGHT_REPS, vm.uiState.value.logType)
        vm.onLogTypeChange(LogType.DURATION)
        vm.onEquipmentChange(Equipment.BODYWEIGHT)
        assertEquals(LogType.DURATION, vm.uiState.value.logType)
    }

    @Test
    fun `save sends the trimmed draft and emits the new id`() = runTest {
        val repo = FakeCreateRepository()
        val vm = vm(repo)
        vm.fillValid("  Cable fly ")
        vm.saved.test {
            vm.onSave()
            assertEquals("usr:1", awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf(ExerciseDraft("Cable fly", listOf(Equipment.CABLE), Muscle.CHEST, LogType.WEIGHT_REPS)), repo.drafts)
    }

    @Test
    fun `tapping save twice creates one exercise`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repo = FakeCreateRepository(gate = gate)
        val vm = vm(repo)
        vm.fillValid()
        vm.onSave()
        assertTrue(vm.uiState.value.saving)
        vm.onSave()
        gate.complete(Unit)
        assertEquals(1, repo.drafts.size)
    }

    @Test
    fun `save does nothing while the form is invalid`() {
        val repo = FakeCreateRepository()
        val vm = vm(repo)
        vm.onNameChange("Cable fly")
        vm.onSave()
        assertTrue(repo.drafts.isEmpty())
    }

    @Test
    fun `a failed save allows another try and flags the failure`() = runTest {
        val repo = FakeCreateRepository(failWith = IllegalStateException("disk"))
        val vm = vm(repo)
        vm.fillValid()
        vm.onSave()
        assertFalse(vm.uiState.value.saving)
        assertTrue(vm.uiState.value.saveFailed)
        vm.onNameChange("Cable fly 2")
        assertFalse(vm.uiState.value.saveFailed)
    }

    @Test
    fun `changes guard closes only after the user edits something`() {
        val vm = vm()
        assertFalse(vm.uiState.value.hasChanges)
        vm.onEquipmentChange(Equipment.BARBELL)
        assertTrue(vm.uiState.value.hasChanges)
    }

    @Test
    fun `typing then clearing the name leaves nothing to discard`() {
        val vm = vm()
        vm.onNameChange("x")
        assertTrue(vm.uiState.value.hasChanges)
        vm.onNameChange("")
        assertFalse(vm.uiState.value.hasChanges)
    }

    @Test
    fun `other muscles toggle on and off`() {
        val vm = vm()
        vm.onSecondaryMuscleToggle(Muscle.TRICEPS)
        vm.onSecondaryMuscleToggle(Muscle.SHOULDERS)
        assertEquals(setOf(Muscle.TRICEPS, Muscle.SHOULDERS), vm.uiState.value.secondaryMuscles)
        vm.onSecondaryMuscleToggle(Muscle.TRICEPS)
        assertEquals(setOf(Muscle.SHOULDERS), vm.uiState.value.secondaryMuscles)
        assertTrue(vm.uiState.value.hasChanges)
    }

    @Test
    fun `choosing the main muscle removes it from other muscles`() {
        val vm = vm()
        vm.onSecondaryMuscleToggle(Muscle.CHEST)
        vm.onMuscleChange(Muscle.CHEST)
        assertEquals(emptySet(), vm.uiState.value.secondaryMuscles)
    }

    @Test
    fun `save sends the other muscles`() = runTest {
        val repo = FakeCreateRepository()
        val vm = vm(repo)
        vm.fillValid()
        vm.onSecondaryMuscleToggle(Muscle.TRICEPS)
        vm.onSave()
        assertEquals(listOf(Muscle.TRICEPS), repo.drafts.single().secondaryMuscles)
    }
}
