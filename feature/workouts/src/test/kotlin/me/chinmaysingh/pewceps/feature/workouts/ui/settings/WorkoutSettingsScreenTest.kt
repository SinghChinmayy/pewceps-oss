package me.chinmaysingh.pewceps.feature.workouts.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.workouts.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.workouts.data.PreviousValues
import me.chinmaysingh.pewceps.feature.workouts.data.RestAlert
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutSettings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class WorkoutSettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val mainRule = MainDispatcherRule()

    private fun state(settings: WorkoutSettings = WorkoutSettings(), debug: Boolean = false) =
        WorkoutSettingsUiState(loaded = true, settings = settings, debugToolsAvailable = debug)

    private fun show(state: WorkoutSettingsUiState, actions: WorkoutSettingsActions = WorkoutSettingsActions()) =
        compose.setContent { PewcepsTheme(darkTheme = false) { WorkoutSettingsScreen(state, actions) } }

    @Test
    fun `rows show their current values`() {
        show(state())
        compose.onNodeWithText("Workout settings").assertIsDisplayed()
        compose.onNodeWithText("Default rest timer").assertIsDisplayed()
        compose.onNodeWithText("1:30").assertIsDisplayed()
        compose.onNodeWithText("Rest timer alert").assertIsDisplayed()
        compose.onNodeWithText("Sound and vibration").assertIsDisplayed()
        compose.onNodeWithText("First day of the week").assertIsDisplayed()
        compose.onNodeWithText("Monday").assertIsDisplayed()
        compose.onNodeWithText("Previous workout values").assertIsDisplayed()
        compose.onNodeWithText("Last time for this exercise").assertIsDisplayed()
        compose.onNodeWithText("Units").assertIsDisplayed()
        compose.onNodeWithText("kg · km").assertIsDisplayed()
    }

    @Test
    fun `rest off reads Off`() {
        show(state(WorkoutSettings(defaultRestSeconds = 0)))
        compose.onNodeWithText("Off").assertIsDisplayed()
    }

    @Test
    fun `switches show their state and a note`() {
        show(state(WorkoutSettings(countWarmUpSets = true, keepScreenAwake = false)))
        compose.onNodeWithText("Start rest timer after each set").assertExists()
        compose.onNodeWithText("Keep screen awake during workout").assertExists()
        compose.onNodeWithText("Count warm-up sets in totals").assertExists()
        compose.onNodeWithText("Off: warm-up sets stay out of volume, set totals and records.", substring = true).assertExists()
    }

    @Test
    fun `tapping a switch row toggles it`() {
        var count: Boolean? = null
        show(state(), WorkoutSettingsActions(onCountWarmUpSets = { count = it }))
        compose.onNodeWithText("Count warm-up sets in totals").performScrollTo().performClick()
        assertEquals(true, count)
    }

    @Test
    fun `rest row opens the sheet and choosing applies and closes`() {
        var chosen: Int? = null
        show(state(), WorkoutSettingsActions(onRestSeconds = { chosen = it }))
        compose.onNodeWithText("Default rest timer").performClick()
        compose.onNodeWithText("How long the timer runs after a set, unless the exercise has its own time.").assertIsDisplayed()
        compose.onNodeWithText("2:00").performClick()
        compose.waitForIdle()
        assertEquals(120, chosen)
        compose.onNodeWithText("How long the timer runs after a set, unless the exercise has its own time.").assertDoesNotExist()
    }

    @Test
    fun `alert row offers four options`() {
        var chosen: RestAlert? = null
        show(state(), WorkoutSettingsActions(onRestAlert = { chosen = it }))
        compose.onNodeWithText("Rest timer alert").performClick()
        compose.onNodeWithText("Vibration").assertIsDisplayed()
        compose.onNodeWithText("Silent").performClick()
        compose.waitForIdle()
        assertEquals(RestAlert.SILENT, chosen)
    }

    @Test
    fun `first day sheet explains where it is used`() {
        var chosen: DayOfWeek? = null
        show(state(), WorkoutSettingsActions(onFirstDay = { chosen = it }))
        compose.onNodeWithText("First day of the week").performClick()
        compose.onNodeWithText("Used by the calendar and weekly charts").assertIsDisplayed()
        compose.onNodeWithText("Saturday").performClick()
        compose.waitForIdle()
        assertEquals(DayOfWeek.SATURDAY, chosen)
    }

    @Test
    fun `previous values sheet picks the routine option`() {
        var chosen: PreviousValues? = null
        show(state(), WorkoutSettingsActions(onPreviousValues = { chosen = it }))
        compose.onNodeWithText("Previous workout values").performClick()
        compose.onNodeWithText("Last time in this routine").performClick()
        compose.waitForIdle()
        assertEquals(PreviousValues.SAME_ROUTINE, chosen)
    }

    @Test
    fun `back calls back`() {
        var backs = 0
        show(state(), WorkoutSettingsActions(onBack = { backs++ }))
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun `developer section hidden when tools are not available`() {
        show(state(debug = false))
        compose.onNodeWithText("Developer").assertDoesNotExist()
        compose.onNodeWithText("Add sample workouts").assertDoesNotExist()
    }

    @Test
    fun `developer section adds sample workouts`() {
        var adds = 0
        show(state(debug = true), WorkoutSettingsActions(onAddSampleWorkouts = { adds++ }))
        compose.onNodeWithText("Developer").assertExists()
        compose.onNodeWithText("Add sample workouts").performScrollTo().performClick()
        assertEquals(1, adds)
    }
}
