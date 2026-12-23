package me.chinmaysingh.pewceps.feature.workouts.ui.library

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSummary
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class ExercisePickModeTest {
    @get:Rule
    val compose = createComposeRule()

    private val bench = ExerciseSummary("rdb:bench", "Bench Press", emptyList(), listOf(Equipment.BARBELL), listOf(Muscle.CHEST), LogType.WEIGHT_REPS, null, false)
    private val curl = ExerciseSummary("rdb:curl", "Dumbbell Curl", emptyList(), listOf(Equipment.DUMBBELL), listOf(Muscle.BICEPS), LogType.WEIGHT_REPS, null, false)
    private val state = ExerciseLibraryUiState(loaded = true, exercises = listOf(bench, curl), totalCount = 2)

    private fun show(pick: ExercisePickMode) = compose.setContent {
        PewcepsTheme(darkTheme = false) {
            ExerciseLibraryScreen(
                state = state,
                onBack = {},
                onQueryChange = {},
                onEquipmentChange = {},
                onMuscleGroupChange = {},
                onClearFilters = {},
                onOpenExercise = { error("normal open must not fire in pick mode") },
                onCreateExercise = {},
                pick = pick,
            )
        }
    }

    @Test
    fun `toggle adds and removes in multi mode`() {
        assertEquals(listOf("a"), toggleSelection(emptyList(), "a", multi = true))
        assertEquals(listOf("a", "b"), toggleSelection(listOf("a"), "b", multi = true))
        assertEquals(listOf("b"), toggleSelection(listOf("a", "b"), "a", multi = true))
    }

    @Test
    fun `single mode keeps only the tapped id`() {
        assertEquals(listOf("b"), toggleSelection(listOf("a"), "b", multi = false))
    }

    @Test
    fun `multi mode marks selected rows and counts them on the button`() {
        show(ExercisePickMode(multi = true, selected = listOf("rdb:bench", "rdb:curl"), onToggle = {}, onConfirm = {}))
        compose.onNodeWithText("Bench Press").assertIsSelected()
        compose.onNodeWithText("Add (2)").assertIsDisplayed()
        compose.onNodeWithText("Add exercises").assertIsDisplayed()
    }

    @Test
    fun `unselected rows are not selected and the button is disabled with nothing picked`() {
        show(ExercisePickMode(multi = true, selected = emptyList(), onToggle = {}, onConfirm = {}))
        compose.onNodeWithText("Bench Press").assertIsNotSelected()
        compose.onNodeWithText("Add").assertIsNotEnabled()
    }

    @Test
    fun `tapping a row toggles it and the button confirms`() {
        val toggled = mutableListOf<String>()
        var confirmed = 0
        show(ExercisePickMode(multi = true, selected = listOf("rdb:curl"), onToggle = { toggled += it }, onConfirm = { confirmed++ }))
        compose.onNodeWithText("Bench Press").performClick()
        compose.onNodeWithText("Add (1)").performClick()
        assertEquals(listOf("rdb:bench"), toggled)
        assertEquals(1, confirmed)
    }

    @Test
    fun `single mode has no add button and tapping a row picks it`() {
        val toggled = mutableListOf<String>()
        show(ExercisePickMode(multi = false, selected = emptyList(), onToggle = { toggled += it }, onConfirm = {}))
        compose.onNodeWithText("Replace exercise").assertIsDisplayed()
        compose.onNodeWithText("Add").assertDoesNotExist()
        compose.onNodeWithText("Dumbbell Curl").performClick()
        assertEquals(listOf("rdb:curl"), toggled)
    }
}
