package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
class RoutineEditorScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(state: RoutineEditorUiState, actions: RoutineEditorActions = RoutineEditorActions()) = compose.setContent {
        PewcepsTheme(darkTheme = false) { RoutineEditorScreen(state, actions) }
    }

    private fun lines(vararg e: me.chinmaysingh.pewceps.feature.workouts.data.RoutineExercise) =
        e.mapIndexed { i, x -> EditorLine(i, x) }

    private fun state(name: String = "", lines: List<EditorLine> = emptyList(), dirty: Boolean = false, isNew: Boolean = true) =
        RoutineEditorUiState(loaded = true, isNew = isNew, name = name, lines = lines, dirty = dirty)

    @Test
    fun `new routine starts empty with a clear add exercise action and save disabled`() {
        show(state())
        compose.onNodeWithText("New routine").assertIsDisplayed()
        compose.onNodeWithText("Add exercise").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun `edit title`() {
        show(state(name = "Push", isNew = false, lines = lines(routineExercise("e1", "Bench"))))
        compose.onNodeWithText("Edit routine").assertIsDisplayed()
    }

    @Test
    fun `save needs both a name and an exercise`() {
        show(state(name = "Push"))
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun `save enabled with name and exercise and calls back`() {
        var saves = 0
        show(state(name = "Push", lines = lines(routineExercise("e1", "Bench"))), RoutineEditorActions(onSave = { saves++ }))
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        assertEquals(1, saves)
    }

    @Test
    fun `exercise block shows name rest pill and note pill`() {
        show(state(name = "Push", lines = lines(routineExercise("e1", "Bench", rest = 90))))
        compose.onNodeWithText("Bench").assertIsDisplayed()
        compose.onNodeWithText("Rest: 1:30").assertIsDisplayed()
        compose.onNodeWithText("Note").assertIsDisplayed()
    }

    @Test
    fun `columns follow the log type`() {
        show(state(name = "x", lines = lines(routineExercise("e1", "Run", LogType.DISTANCE_DURATION, listOf(RoutineSet(null))))))
        compose.onNodeWithText("Km").assertIsDisplayed()
        compose.onNodeWithText("Time").assertIsDisplayed()
        compose.onNodeWithText("Reps").assertDoesNotExist()
    }

    @Test
    fun `add set calls back`() {
        var added: Int? = null
        show(state(name = "x", lines = lines(routineExercise("e1", "Bench"))), RoutineEditorActions(onAddSet = { added = it }))
        compose.onNodeWithText("Add set").performClick()
        assertEquals(0, added)
    }

    @Test
    fun `cancel with no changes closes at once`() {
        var closed = 0
        show(state(dirty = false), RoutineEditorActions(onCancel = { closed++ }))
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun `cancel with changes asks before discarding`() {
        var closed = 0
        show(state(name = "x", dirty = true), RoutineEditorActions(onCancel = { closed++ }))
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Discard changes?").assertIsDisplayed()
        assertEquals(0, closed)
        compose.onNodeWithText("Discard").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun `rest pill opens the rest sheet and done applies the choice`() {
        var rest: Pair<Int, Int?>? = null
        show(state(name = "x", lines = lines(routineExercise("e1", "Bench"))), RoutineEditorActions(onRestChange = { k, s -> rest = k to s }))
        compose.onNodeWithText("Rest: Off").performClick()
        compose.onNodeWithText("1:30").performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(0 to 90, rest)
    }

    @Test
    fun `exercise menu offers the actions`() {
        show(state(name = "x", lines = lines(routineExercise("e1", "Bench"), routineExercise("e2", "Squat"))))
        compose.onNodeWithContentDescription("Options for Bench").performClick()
        compose.onNodeWithText("Move down").assertIsDisplayed()
        compose.onNodeWithText("Replace exercise").assertIsDisplayed()
        compose.onNodeWithText("Superset with next").assertIsDisplayed()
        compose.onNodeWithText("Remove exercise").assertIsDisplayed()
    }

    @Test
    fun `not found shows a message`() {
        show(RoutineEditorUiState(loaded = true, notFound = true, isNew = false))
        compose.onNodeWithText("Routine not found").assertIsDisplayed()
    }
}
