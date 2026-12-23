package me.chinmaysingh.pewceps.feature.workouts.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasText
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.workouts.data.HistoryExerciseLine
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutHistoryItem
import me.chinmaysingh.pewceps.feature.workouts.ui.home.buildMonthGrid
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class WorkoutsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 14)
    private val routines = listOf(
        RoutineCardUi("a", "Push Day", 2, LocalDate.of(2026, 12, 10)),
        RoutineCardUi("b", "Pull Day", 1, null),
    )
    private val bench = HistoryExerciseLine("Bench press", 3)
    private val workout = WorkoutHistoryItem(
        "w1", "a", "Push Day", Instant.parse("2026-12-10T09:00:00Z"), Instant.parse("2026-12-10T10:12:00Z"),
        4320, 6420.0, 9, listOf(bench, HistoryExerciseLine("Fly", 3), HistoryExerciseLine("Dip", 3), HistoryExerciseLine("Curl", 2)),
    )
    private val other = workout.copy(id = "w2", name = "Legs", routineId = null, startedAt = Instant.parse("2026-12-03T09:00:00Z"))

    private fun state(
        history: List<WorkoutHistoryItem> = listOf(workout, other),
        routines: List<RoutineCardUi> = this.routines,
        selectedDay: LocalDate? = null,
        streak: Int = 3,
        loaded: Boolean = true,
    ): WorkoutsUiState {
        val month = YearMonth.of(2026, 12)
        val shown = if (selectedDay == null) history else history.filter { it.startedAt.atZone(ZoneOffset.UTC).toLocalDate() == selectedDay }
        return WorkoutsUiState(
            loaded = loaded,
            routines = routines,
            month = month,
            grid = buildMonthGrid(month, DayOfWeek.MONDAY, today, history, emptyMap(), ZoneOffset.UTC),
            streak = streak,
            selectedDay = selectedDay,
            history = shown,
            historyEmpty = history.isEmpty(),
        )
    }

    private fun show(
        state: WorkoutsUiState,
        onBack: () -> Unit = {},
        onOpenRoutine: (String) -> Unit = {},
        onNewRoutine: () -> Unit = {},
        onSeeAll: () -> Unit = {},
        onOpenSettings: () -> Unit = {},
        onStartEmpty: () -> Unit = {},
        onCopyPast: () -> Unit = {},
        onStartRoutine: (String) -> Unit = {},
        onCopyWorkout: (String) -> Unit = {},
        onSelectDay: (LocalDate) -> Unit = {},
        onClearDay: () -> Unit = {},
        onPreviousMonth: () -> Unit = {},
        onNextMonth: () -> Unit = {},
    ) = compose.setContent {
        PewcepsTheme(darkTheme = false) {
            WorkoutsScreen(
                state = state,
                onBack = onBack,
                onOpenRoutine = onOpenRoutine,
                onNewRoutine = onNewRoutine,
                onSeeAllRoutines = onSeeAll,
                onOpenSettings = onOpenSettings,
                onStartEmpty = onStartEmpty,
                onCopyPast = onCopyPast,
                onStartRoutine = onStartRoutine,
                onCopyWorkout = onCopyWorkout,
                onSelectDay = onSelectDay,
                onClearDay = onClearDay,
                onPreviousMonth = onPreviousMonth,
                onNextMonth = onNextMonth,
            )
        }
    }

    private fun scrollTo(text: String) {
        compose.onNodeWithTag(HomeListTag).performScrollToNode(hasText(text))
    }

    @Test
    fun `shows only the app bar before the database has answered`() {
        show(state(loaded = false))
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.onNodeWithText("Start empty workout").assertDoesNotExist()
    }

    @Test
    fun `shows the title, both actions and the routines section`() {
        show(state())
        compose.onNodeWithText("Workouts").assertIsDisplayed()
        compose.onNodeWithText("Start empty workout").assertIsDisplayed()
        compose.onNodeWithText("Copy past").assertIsDisplayed()
        compose.onNodeWithText("Routines").assertIsDisplayed()
        compose.onNodeWithText("See all").assertIsDisplayed()
        compose.onNodeWithText("Push Day").assertIsDisplayed()
        compose.onNodeWithText("2 exercises").assertIsDisplayed()
        compose.onNodeWithText("Thu 10 Dec").assertIsDisplayed()
        compose.onNodeWithText("Not done yet").assertIsDisplayed()
    }

    @Test
    fun `history section shows the calendar with streak and a workout card`() {
        show(state())
        scrollTo("History")
        compose.onNodeWithText("History").assertIsDisplayed()
        scrollTo("3 week streak")
        compose.onNodeWithText("3 week streak").assertIsDisplayed()
        scrollTo("1h 12min")
        compose.onNodeWithText("1h 12min").assertIsDisplayed()
        compose.onNodeWithText("6,420 kg").assertIsDisplayed()
        scrollTo("3 sets Bench press")
        compose.onNodeWithText("3 sets Bench press").assertIsDisplayed()
        scrollTo("1 more exercise")
        compose.onNodeWithText("1 more exercise").assertIsDisplayed()
    }

    @Test
    fun `streak badge is hidden at zero`() {
        show(state(streak = 0))
        scrollTo("History")
        compose.onAllNodesWithText("week streak", substring = true).assertCountEquals(0)
    }

    @Test
    fun `empty history says so and the calendar still shows`() {
        show(state(history = emptyList()))
        scrollTo("3 week streak")
        compose.onNodeWithContentDescription("Next month").assertIsDisplayed()
        scrollTo("No workouts yet")
        compose.onNodeWithText("No workouts yet").assertIsDisplayed()
        scrollTo("Finished workouts show up here.")
        compose.onNodeWithText("Finished workouts show up here.").assertIsDisplayed()
    }

    @Test
    fun `see all is hidden without routines and the empty state offers new routine`() {
        var news = 0
        show(state(routines = emptyList()), onNewRoutine = { news++ })
        compose.onNodeWithText("See all").assertDoesNotExist()
        compose.onNodeWithText("No routines yet").assertIsDisplayed()
        compose.onNodeWithText("New routine").performClick()
        assertEquals(1, news)
    }

    @Test
    fun `tapping a trained day selects it`() {
        var picked: LocalDate? = null
        show(state(), onSelectDay = { picked = it })
        scrollTo("3 week streak")
        compose.onNodeWithContentDescription("3 Dec, Legs").performClick()
        assertEquals(LocalDate.of(2026, 12, 3), picked)
    }

    @Test
    fun `a selected day shows the chip and the chip clears it`() {
        var cleared = 0
        show(state(selectedDay = LocalDate.of(2026, 12, 3)), onClearDay = { cleared++ })
        scrollTo("3 Dec")
        compose.onNodeWithText("3 Dec").assertIsDisplayed()
        compose.onNodeWithText("3 Dec").performClick()
        assertEquals(1, cleared)
        scrollTo("6,420 kg")
        compose.onAllNodesWithText("6,420 kg").assertCountEquals(1)
    }

    @Test
    fun `month arrows call back`() {
        var prev = 0
        var next = 0
        show(state(), onPreviousMonth = { prev++ }, onNextMonth = { next++ })
        scrollTo("3 week streak")
        compose.onNodeWithContentDescription("Previous month").performClick()
        compose.onNodeWithContentDescription("Next month").performClick()
        assertEquals(1, prev)
        assertEquals(1, next)
    }

    @Test
    fun `start empty, copy past, routine start and copy workout call back`() {
        var empty = 0
        var past = 0
        var started: String? = null
        var copied: String? = null
        show(state(), onStartEmpty = { empty++ }, onCopyPast = { past++ }, onStartRoutine = { started = it }, onCopyWorkout = { copied = it })
        compose.onNodeWithText("Start empty workout").performClick()
        compose.onNodeWithText("Copy past").performClick()
        compose.onNodeWithContentDescription("Start Pull Day").performClick()
        scrollTo("Copy workout")
        compose.onNodeWithContentDescription("Copy Push Day").performClick()
        assertEquals(1, empty)
        assertEquals(1, past)
        assertEquals("b", started)
        assertEquals("w1", copied)
    }

    @Test
    fun `a callback can raise the snackbar through the hosted state`() {
        val host = SnackbarHostState()
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                val scope = rememberCoroutineScope()
                WorkoutsScreen(
                    state = state(),
                    onBack = {},
                    snackbarHostState = host,
                    onStartEmpty = { scope.launch { host.showSnackbar("Live workouts come in the next update") } },
                )
            }
        }
        compose.onNodeWithText("Start empty workout").performClick()
        compose.onNodeWithText("Live workouts come in the next update").assertIsDisplayed()
    }

    @Test
    fun `tapping a routine card opens it, back and settings and exercises call back`() {
        var opened: String? = null
        var backs = 0
        var settings = 0
        var exercises = 0
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                WorkoutsScreen(state(), { backs++ }, onOpenExercises = { exercises++ }, onOpenRoutine = { opened = it }, onOpenSettings = { settings++ })
            }
        }
        compose.onNodeWithText("Pull Day").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Workout settings").performClick()
        compose.onNodeWithContentDescription("Exercises").performClick()
        assertEquals("b", opened)
        assertEquals(1, backs)
        assertEquals(1, settings)
        assertEquals(1, exercises)
    }
}
