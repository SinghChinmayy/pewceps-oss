package me.chinmaysingh.pewceps.feature.workouts.ui.create

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class CreateExerciseScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val valid = CreateExerciseUiState(name = "Cable fly", equipment = Equipment.CABLE, primaryMuscle = Muscle.CHEST)

    private fun show(
        state: CreateExerciseUiState,
        onClose: () -> Unit = {},
        onLogType: (LogType) -> Unit = {},
        onSave: () -> Unit = {},
        onSecondary: (Muscle) -> Unit = {},
    ) = compose.setContent {
        PewcepsTheme(darkTheme = false) {
            CreateExerciseScreen(
                state = state,
                onClose = onClose,
                onNameChange = {},
                onEquipmentChange = {},
                onMuscleChange = {},
                onSecondaryMuscleToggle = onSecondary,
                onLogTypeChange = onLogType,
                onSave = onSave,
            )
        }
    }

    @Test
    fun `save is disabled until the form is valid`() {
        show(CreateExerciseUiState(name = "Cable fly"))
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun `save is enabled and calls back when valid`() {
        var saves = 0
        show(valid, onSave = { saves++ })
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        assertEquals(1, saves)
    }

    @Test
    fun `a duplicate name shows the inline message`() {
        show(valid.copy(name = "Bench Press", nameError = NameError.Duplicate("Bench Press")))
        compose.onNodeWithText("You already have an exercise called Bench Press").assertIsDisplayed()
    }

    @Test
    fun `choosing a log type reports it and the current one is selected`() {
        var picked: LogType? = null
        show(valid.copy(logType = LogType.WEIGHT_REPS), onLogType = { picked = it })
        compose.onNodeWithText("Weight and reps").assertIsSelected()
        compose.onNodeWithText("Time").performScrollTo().performClick()
        assertEquals(LogType.DURATION, picked)
    }

    @Test
    fun `each log type shows an example`() {
        show(valid)
        compose.onNodeWithText("Run: 5 km in 25:00").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `closing a pristine form leaves at once`() {
        var closes = 0
        show(CreateExerciseUiState(), onClose = { closes++ })
        compose.onNodeWithContentDescription("Close").performClick()
        assertEquals(1, closes)
    }

    @Test
    fun `closing an edited form asks before discarding`() {
        var closes = 0
        show(valid, onClose = { closes++ })
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("Discard this exercise?").assertIsDisplayed()
        assertEquals(0, closes)
        compose.onNodeWithText("Discard").performClick()
        assertEquals(1, closes)
    }

    @Test
    fun `keep editing dismisses the discard prompt`() {
        show(valid)
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithText("Discard this exercise?").assertDoesNotExist()
    }

    @Test
    fun `other muscles shows None until some are chosen`() {
        show(valid)
        compose.onNodeWithContentDescription("Other muscles: None").assertIsDisplayed()
    }

    @Test
    fun `other muscles shows the chosen labels joined`() {
        show(valid.copy(secondaryMuscles = setOf(Muscle.SHOULDERS, Muscle.TRICEPS)))
        compose.onNodeWithContentDescription("Other muscles: Shoulders, Triceps").assertIsDisplayed()
    }

    @Test
    fun `other muscles menu toggles a muscle and leaves out the main one`() {
        var toggled: Muscle? = null
        show(valid, onSecondary = { toggled = it })
        compose.onNodeWithContentDescription("Other muscles: None").performClick()
        compose.onAllNodesWithText("Chest").assertCountEquals(1)
        compose.onNodeWithText("Triceps").performScrollTo().performClick()
        assertEquals(Muscle.TRICEPS, toggled)
    }
}
