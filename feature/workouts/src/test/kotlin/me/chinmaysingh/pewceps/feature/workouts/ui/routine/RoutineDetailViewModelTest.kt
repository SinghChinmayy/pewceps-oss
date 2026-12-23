package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.workouts.FakeWorkoutsRepository
import me.chinmaysingh.pewceps.feature.workouts.MainDispatcherRule
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class RoutineDetailViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private fun vm(repo: FakeWorkoutsRepository, id: String) = RoutineDetailViewModel(SavedStateHandle(mapOf("id" to id)), repo)

    @Test
    fun `loads the routine named by the route`() = runTest {
        val repo = FakeWorkoutsRepository()
        val id = repo.saveRoutine(routineOf(null, "Push", routineExercise(null, "Bench")))
        val vm = vm(repo, id)
        vm.uiState.test {
            var item = awaitItem()
            while (item is RoutineDetailUiState.Loading) item = awaitItem()
            val loaded = assertIs<RoutineDetailUiState.Loaded>(item)
            assertEquals("Push", loaded.routine.name)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `an unknown routine is not found`() = runTest {
        val vm = vm(FakeWorkoutsRepository(), "nope")
        vm.uiState.test {
            var item = awaitItem()
            while (item is RoutineDetailUiState.Loading) item = awaitItem()
            assertEquals(RoutineDetailUiState.NotFound, item)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `deleting removes the routine and reports it once`() = runTest {
        val repo = FakeWorkoutsRepository()
        val id = repo.saveRoutine(routineOf(null, "Push", routineExercise(null, "Bench")))
        val vm = vm(repo, id)
        vm.deleted.test {
            vm.onDelete()
            awaitItem()
            cancelAndIgnoreRemainingEvents()
        }
        assertNull(repo.routine(id).first())
    }
}
