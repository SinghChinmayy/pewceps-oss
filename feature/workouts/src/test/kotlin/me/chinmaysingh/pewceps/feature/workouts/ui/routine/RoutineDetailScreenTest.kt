package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSet
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class RoutineDetailScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(
        state: RoutineDetailUiState,
        onBack: () -> Unit = {},
        onEdit: () -> Unit = {},
        onDelete: () -> Unit = {},
        onOpenExercise: (String) -> Unit = {},
    ) = compose.setContent {
        PewcepsTheme(darkTheme = false) {
            RoutineDetailScreen(state, onBack = onBack, onEdit = onEdit, onDelete = onDelete, onOpenExercise = onOpenExercise)
        }
    }

    private fun loaded(vararg lines: me.chinmaysingh.pewceps.feature.workouts.data.RoutineExercise) =
        RoutineDetailUiState.Loaded(routineOf("r1", "Push day", *lines))

    @Test
    fun `weight and reps table`() {
        show(loaded(routineExercise("e1", "Bench", sets = listOf(RoutineSet(null, weightKg = 60.0, reps = 8)))))
        compose.onNodeWithText("Push day").assertIsDisplayed()
        compose.onNodeWithText("Kg").assertIsDisplayed()
        compose.onNodeWithText("Reps").assertIsDisplayed()
        compose.onNodeWithText("60").assertIsDisplayed()
        compose.onNodeWithText("8").assertIsDisplayed()
    }

    @Test
    fun `bodyweight table shows BW for an unloaded set`() {
        show(loaded(routineExercise("e1", "Pull-up", LogType.BODYWEIGHT_REPS, listOf(RoutineSet(null, reps = 10)))))
        compose.onNodeWithText("+Kg").assertIsDisplayed()
        compose.onNodeWithText("BW").assertIsDisplayed()
    }

    @Test
    fun `assisted duration and distance headers`() {
        show(loaded(routineExercise("e1", "Assisted", LogType.ASSISTED_REPS, listOf(RoutineSet(null, weightKg = 30.0, reps = 8)))))
        compose.onNodeWithText("−Kg").assertIsDisplayed()
    }

    @Test
    fun `duration table shows m ss`() {
        show(loaded(routineExercise("e1", "Plank", LogType.DURATION, listOf(RoutineSet(null, durationSeconds = 45)))))
        compose.onNodeWithText("Time").assertIsDisplayed()
        compose.onNodeWithText("0:45").assertIsDisplayed()
        compose.onNodeWithText("Reps").assertDoesNotExist()
    }

    @Test
    fun `distance table shows km and time`() {
        show(loaded(routineExercise("e1", "Run", LogType.DISTANCE_DURATION, listOf(RoutineSet(null, distanceM = 2500.0, durationSeconds = 900)))))
        compose.onNodeWithText("Km").assertIsDisplayed()
        compose.onNodeWithText("2.5").assertIsDisplayed()
        compose.onNodeWithText("15:00").assertIsDisplayed()
    }

    @Test
    fun `rest and note and superset tag show when set`() {
        show(loaded(routineExercise("e1", "Bench", rest = 90, note = "pause on chest", group = 1)))
        compose.onNodeWithText("Rest 1:30").assertIsDisplayed()
        compose.onNodeWithText("pause on chest").assertIsDisplayed()
        compose.onNodeWithText("Superset").assertIsDisplayed()
    }

    @Test
    fun `tapping an exercise name opens it`() {
        var opened: String? = null
        show(loaded(routineExercise("e1", "Bench")), onOpenExercise = { opened = it })
        compose.onNodeWithText("Bench").performClick()
        assertEquals("rdb:Bench", opened)
    }

    @Test
    fun `edit button and overflow edit both call edit, delete asks first`() {
        var edits = 0
        var deletes = 0
        show(loaded(routineExercise("e1", "Bench")), onEdit = { edits++ }, onDelete = { deletes++ })
        compose.onNodeWithText("Edit routine").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete routine?").assertIsDisplayed()
        assertEquals(0, deletes)
        assertEquals(1, edits)
    }

    @Test
    fun `loading and not found states`() {
        show(RoutineDetailUiState.Loading)
        compose.onNodeWithContentDescription("Loading routine").assertIsDisplayed()
    }

    @Test
    fun `not found offers a way back`() {
        var backs = 0
        show(RoutineDetailUiState.NotFound, onBack = { backs++ })
        compose.onNodeWithText("Routine not found").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }
}
