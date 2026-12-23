package me.chinmaysingh.pewceps.feature.workouts.ui.detail

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.workouts.MainDispatcherRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class ExerciseDetailViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private fun viewModel(id: String, repo: FakeExerciseRepository) =
        ExerciseDetailViewModel(SavedStateHandle(mapOf("id" to id)), repo)

    @Test
    fun `loads the exercise named by the route`() = runTest {
        val bench = testExercise()
        val vm = viewModel("rdb:bench", FakeExerciseRepository(mapOf("rdb:bench" to bench)))
        vm.uiState.test {
            var item = awaitItem()
            if (item == ExerciseDetailUiState.Loading) item = awaitItem()
            assertEquals(ExerciseDetailUiState.Loaded(bench), item)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `an unknown id is not found`() = runTest {
        val vm = viewModel("nope", FakeExerciseRepository())
        vm.uiState.test {
            var item = awaitItem()
            if (item == ExerciseDetailUiState.Loading) item = awaitItem()
            assertEquals(ExerciseDetailUiState.NotFound, item)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
