package me.chinmaysingh.pewceps.feature.workouts.ui.library

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
class ExerciseLibraryScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val bench = ExerciseSummary("rdb:bench", "Bench Press", emptyList(), listOf(Equipment.BARBELL), listOf(Muscle.CHEST), LogType.WEIGHT_REPS, null, false)
    private val curl = ExerciseSummary("rdb:curl", "Dumbbell Curl", emptyList(), listOf(Equipment.DUMBBELL), listOf(Muscle.BICEPS), LogType.WEIGHT_REPS, null, false)

    private fun show(
        state: ExerciseLibraryUiState,
        onBack: () -> Unit = {},
        onClear: () -> Unit = {},
        onOpen: (String) -> Unit = {},
        onCreate: () -> Unit = {},
    ) = compose.setContent {
        PewcepsTheme(darkTheme = false) {
            ExerciseLibraryScreen(
                state = state,
                onBack = onBack,
                onQueryChange = {},
                onEquipmentChange = {},
                onMuscleGroupChange = {},
                onClearFilters = onClear,
                onOpenExercise = onOpen,
                onCreateExercise = onCreate,
            )
        }
    }

    @Test
    fun `rows show name and muscle with equipment`() {
        show(ExerciseLibraryUiState(loaded = true, exercises = listOf(bench, curl), totalCount = 2))
        compose.onNodeWithText("Bench Press").assertIsDisplayed()
        compose.onNodeWithText("Chest · Barbell").assertIsDisplayed()
        compose.onNodeWithText("Dumbbell Curl").assertIsDisplayed()
        compose.onNodeWithText("Biceps · Dumbbell").assertIsDisplayed()
    }

    @Test
    fun `tapping a row opens that exercise`() {
        var opened: String? = null
        show(ExerciseLibraryUiState(loaded = true, exercises = listOf(bench), totalCount = 1), onOpen = { opened = it })
        compose.onNodeWithText("Bench Press").performClick()
        assertEquals("rdb:bench", opened)
    }

    @Test
    fun `no results offers clear filters`() {
        var cleared = 0
        show(ExerciseLibraryUiState(loaded = true, query = "zzz", exercises = emptyList(), totalCount = 5), onClear = { cleared++ })
        compose.onNodeWithText("No exercises match").assertIsDisplayed()
        compose.onNodeWithText("Clear filters").performClick()
        assertEquals(1, cleared)
    }

    @Test
    fun `empty library shows its own state and a create action`() {
        var created = 0
        show(ExerciseLibraryUiState(loaded = true, totalCount = 0), onCreate = { created++ })
        compose.onNodeWithText("No exercises yet").assertIsDisplayed()
        compose.onNodeWithText("Create exercise").performClick()
        assertEquals(1, created)
    }

    @Test
    fun `before load only the app bar and a progress indicator show`() {
        show(ExerciseLibraryUiState(loaded = false))
        compose.onNodeWithText("Exercises").assertIsDisplayed()
        compose.onNodeWithContentDescription("Loading exercises").assertIsDisplayed()
        compose.onNodeWithText("No exercises yet").assertDoesNotExist()
    }

    @Test
    fun `app bar create and back call back`() {
        var backs = 0
        var creates = 0
        show(ExerciseLibraryUiState(loaded = true, exercises = listOf(bench), totalCount = 1), onBack = { backs++ }, onCreate = { creates++ })
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Create exercise").performClick()
        assertEquals(1, backs)
        assertEquals(1, creates)
    }

    @Test
    fun `filter chip shows the chosen value`() {
        show(ExerciseLibraryUiState(loaded = true, equipment = Equipment.CABLE, exercises = listOf(bench), totalCount = 2))
        compose.onNodeWithText("Cable").assertIsDisplayed()
        compose.onNodeWithText("Muscle group").assertIsDisplayed()
    }
}
