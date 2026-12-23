package me.chinmaysingh.pewceps.feature.workouts.ui

import app.cash.turbine.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.workouts.FakeWorkoutHistoryRepository
import me.chinmaysingh.pewceps.feature.workouts.FakeWorkoutSettingsRepository
import me.chinmaysingh.pewceps.feature.workouts.FakeWorkoutsRepository
import me.chinmaysingh.pewceps.feature.workouts.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSummary
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutHistoryItem
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutSettings
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutsViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val clock = Clock.fixed(Instant.parse("2026-12-14T10:00:00Z"), ZoneOffset.UTC)
    private val routines = FakeWorkoutsRepository()
    private val history = FakeWorkoutHistoryRepository()
    private val settings = FakeWorkoutSettingsRepository()

    private fun viewModel() = WorkoutsViewModel(routines, history, settings, clock)

    private fun item(id: String, date: String, name: String = "Workout", routineId: String? = null): WorkoutHistoryItem {
        val start = Instant.parse("${date}T09:00:00Z")
        return WorkoutHistoryItem(id, routineId, name, start, start.plusSeconds(3600), 3600, 100.0, 3, emptyList())
    }

    @Test
    fun `loaded and empty at the start, month is the current one`() = runTest {
        viewModel().uiState.test {
            val state = awaitItem()
            assertTrue(state.loaded)
            assertTrue(state.routines.isEmpty())
            assertTrue(state.history.isEmpty())
            assertEquals(YearMonth.of(2026, 12), state.month)
            assertEquals(0, state.streak)
            assertNull(state.selectedDay)
        }
    }

    @Test
    fun `routine cards map name, exercise count and last done date`() = runTest {
        routines.set(
            listOf(
                RoutineSummary("a", "Legs", null, listOf("Squat", "Lunge")),
                RoutineSummary("b", "Pull", null, emptyList()),
            ),
        )
        history.setRoutineLastDone(mapOf("a" to Instant.parse("2026-12-10T18:00:00Z")))
        viewModel().uiState.test {
            val cards = awaitItem().routines
            assertEquals(listOf("Legs", "Pull"), cards.map { it.name })
            assertEquals(2, cards[0].exerciseCount)
            assertEquals(LocalDate.of(2026, 12, 10), cards[0].lastDone)
            assertNull(cards[1].lastDone)
        }
    }

    @Test
    fun `grid labels use the routine name and the streak counts weeks`() = runTest {
        routines.set(listOf(RoutineSummary("a", "Legs", null, emptyList())))
        history.setHistory(
            listOf(item("2", "2026-12-10", routineId = "a"), item("1", "2026-12-03", name = "Chest")),
        )
        viewModel().uiState.test {
            val state = awaitItem()
            assertEquals("Legs", state.grid!!.days[9].label)
            assertEquals("Chest", state.grid!!.days[2].label)
            assertEquals(2, state.streak)
            assertEquals(2, state.history.size)
        }
    }

    @Test
    fun `month navigation moves the grid and keeps today`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.previousMonth()
            assertEquals(YearMonth.of(2026, 11), awaitItem().month)
            vm.nextMonth()
            vm.nextMonth()
            val state = expectMostRecentItem()
            assertEquals(YearMonth.of(2027, 1), state.month)
            assertEquals(31, state.grid!!.days.size)
        }
    }

    @Test
    fun `selecting a day filters history and clearing restores it`() = runTest {
        history.setHistory(listOf(item("2", "2026-12-10"), item("1", "2026-12-03")))
        val vm = viewModel()
        vm.uiState.test {
            assertEquals(2, awaitItem().history.size)
            vm.selectDay(LocalDate.of(2026, 12, 3))
            val filtered = awaitItem()
            assertEquals(LocalDate.of(2026, 12, 3), filtered.selectedDay)
            assertEquals(listOf("1"), filtered.history.map { it.id })
            vm.clearDay()
            val cleared = awaitItem()
            assertNull(cleared.selectedDay)
            assertEquals(2, cleared.history.size)
        }
    }

    @Test
    fun `tapping the selected day again clears the filter`() = runTest {
        history.setHistory(listOf(item("1", "2026-12-03")))
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.selectDay(LocalDate.of(2026, 12, 3))
            assertEquals(LocalDate.of(2026, 12, 3), awaitItem().selectedDay)
            vm.selectDay(LocalDate.of(2026, 12, 3))
            assertNull(awaitItem().selectedDay)
        }
    }

    @Test
    fun `first day of week follows the settings`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            assertEquals(DayOfWeek.MONDAY, awaitItem().grid!!.weekdays.first())
            settings.update { it.copy(firstDayOfWeek = DayOfWeek.SUNDAY) }
            assertEquals(DayOfWeek.SUNDAY, awaitItem().grid!!.weekdays.first())
        }
    }
}
