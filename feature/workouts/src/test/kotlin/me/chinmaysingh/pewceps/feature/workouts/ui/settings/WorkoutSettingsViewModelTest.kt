package me.chinmaysingh.pewceps.feature.workouts.ui.settings

import app.cash.turbine.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.workouts.FakeWorkoutSettingsRepository
import me.chinmaysingh.pewceps.feature.workouts.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.workouts.data.PreviousValues
import me.chinmaysingh.pewceps.feature.workouts.data.RestAlert
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutSettings
import org.junit.Rule
import org.junit.Test
import java.time.DayOfWeek
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FakeWorkoutsDebugTools(override val available: Boolean = true, private val result: Int = 10) : WorkoutsDebugTools {
    var calls = 0

    override suspend fun addSampleWorkouts(): Int {
        calls++
        return result
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutSettingsViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private fun vm(repo: FakeWorkoutSettingsRepository = FakeWorkoutSettingsRepository(), tools: WorkoutsDebugTools = FakeWorkoutsDebugTools()) =
        WorkoutSettingsViewModel(repo, tools)

    @Test
    fun `state shows the stored settings once loaded`() = runTest {
        val repo = FakeWorkoutSettingsRepository(WorkoutSettings(defaultRestSeconds = 120, firstDayOfWeek = DayOfWeek.SUNDAY))
        val state = vm(repo).uiState.first { it.loaded }
        assertEquals(120, state.settings.defaultRestSeconds)
        assertEquals(DayOfWeek.SUNDAY, state.settings.firstDayOfWeek)
    }

    @Test
    fun `debug tools flag follows the tools`() = runTest {
        assertTrue(vm(tools = FakeWorkoutsDebugTools(available = true)).uiState.first { it.loaded }.debugToolsAvailable)
        assertFalse(vm(tools = FakeWorkoutsDebugTools(available = false)).uiState.first { it.loaded }.debugToolsAvailable)
    }

    @Test
    fun `choosing options saves at once`() = runTest {
        val repo = FakeWorkoutSettingsRepository()
        val vm = vm(repo)
        vm.setRestSeconds(45)
        vm.setRestAlert(RestAlert.SILENT)
        vm.setFirstDayOfWeek(DayOfWeek.SATURDAY)
        vm.setPreviousValues(PreviousValues.SAME_ROUTINE)
        assertEquals(45, repo.current.defaultRestSeconds)
        assertEquals(RestAlert.SILENT, repo.current.restAlert)
        assertEquals(DayOfWeek.SATURDAY, repo.current.firstDayOfWeek)
        assertEquals(PreviousValues.SAME_ROUTINE, repo.current.previousValues)
    }

    @Test
    fun `switches save at once`() = runTest {
        val repo = FakeWorkoutSettingsRepository()
        val vm = vm(repo)
        vm.setStartRestAfterSet(false)
        vm.setKeepScreenAwake(false)
        vm.setCountWarmUpSets(true)
        assertFalse(repo.current.startRestAfterSet)
        assertFalse(repo.current.keepScreenAwake)
        assertTrue(repo.current.countWarmUpSets)
    }

    @Test
    fun `adding sample workouts reports how many were added`() = runTest {
        val tools = FakeWorkoutsDebugTools(result = 10)
        val vm = vm(tools = tools)
        vm.sampleResults.test {
            vm.addSampleWorkouts()
            assertEquals(10, awaitItem())
        }
        assertEquals(1, tools.calls)
    }

    @Test
    fun `adding sample workouts reports zero when workouts exist`() = runTest {
        val vm = vm(tools = FakeWorkoutsDebugTools(result = 0))
        vm.sampleResults.test {
            vm.addSampleWorkouts()
            assertEquals(0, awaitItem())
        }
    }

    @Test
    fun `rest label is Off for zero and m ss otherwise`() {
        assertNull(restLabel(0))
        assertEquals("0:30", restLabel(30))
        assertEquals("1:30", restLabel(90))
        assertEquals("3:00", restLabel(180))
    }

    @Test
    fun `rest options are the agreed list`() {
        assertEquals(listOf(0, 30, 45, 60, 90, 120, 180), RestOptions)
    }
}
