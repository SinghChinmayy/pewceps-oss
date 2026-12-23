package me.chinmaysingh.pewceps.feature.workouts.ui.fitnotes

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.workouts.MainDispatcherRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class FitNotesImportScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val mainRule = MainDispatcherRule()

    @Test
    fun `pick file state launches picker`() {
        var picked = false
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                FitNotesImportScreen(
                    state = FitNotesImportUiState.PickFile,
                    onBack = {},
                    onPickFile = { picked = true },
                    onSkipExistingChanged = {},
                    onConfirmImport = {},
                )
            }
        }

        compose.onNodeWithText("Import from FitNotes").assertIsDisplayed()
        compose.onNodeWithText("Choose .fitnotes file").performClick()
        assertTrue(picked)
    }

    @Test
    fun `preview state toggles skip existing and imports`() {
        var skipValue: Boolean? = null
        var imported = false
        val state = FitNotesImportUiState.Preview(
            fileName = "FitNotes_Backup.fitnotes",
            totalWorkouts = 10,
            totalSets = 120,
            dateRangeLabel = "1 Oct – 24 Oct 2026",
            matchedExerciseCount = 8,
            customExerciseCount = 2,
            conflictWorkoutCount = 3,
            skipExistingDates = true,
            importableWorkouts = 7,
            exerciseRows = listOf(
                ExerciseMappingRow(1, "Barbell Bench Press", "Matched: Barbell Bench Press", 40, true),
                ExerciseMappingRow(2, "Kroc Row", "New custom · Back", 20, false),
            ),
        )

        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                FitNotesImportScreen(
                    state = state,
                    onBack = {},
                    onPickFile = {},
                    onSkipExistingChanged = { skipValue = it },
                    onConfirmImport = { imported = true },
                )
            }
        }

        compose.onNodeWithText("FitNotes_Backup.fitnotes").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Skip dates already in Pewceps"))
        compose.onNodeWithText("Skip dates already in Pewceps").performClick()
        assertEquals(false, skipValue)

        compose.onNodeWithText("Import 7 workouts").performClick()
        assertTrue(imported)
    }

    @Test
    fun `done state shows summary and closes on Done`() {
        var closed = false
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                FitNotesImportScreen(
                    state = FitNotesImportUiState.Done(
                        workoutsImported = 289,
                        setsImported = 4322,
                        customExercisesCreated = 71,
                        skippedWorkouts = 0,
                    ),
                    onBack = { closed = true },
                    onPickFile = {},
                    onSkipExistingChanged = {},
                    onConfirmImport = {},
                )
            }
        }

        compose.onNodeWithText("Import complete").assertIsDisplayed()
        compose.onNodeWithText("Imported 289 workouts (4322 sets).").assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        assertTrue(closed)
    }
}
