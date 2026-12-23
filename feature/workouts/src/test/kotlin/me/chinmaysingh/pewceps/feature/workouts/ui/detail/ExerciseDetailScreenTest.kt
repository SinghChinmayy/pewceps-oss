package me.chinmaysingh.pewceps.feature.workouts.ui.detail

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class ExerciseDetailScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(state: ExerciseDetailUiState, onBack: () -> Unit = {}, onOpenVideo: (String) -> Unit = {}) =
        compose.setContent {
            PewcepsTheme(darkTheme = false) { ExerciseDetailScreen(state, onBack, onOpenVideo, inAppVideo = false) }
        }

    @Test
    fun `shows the name, facts and text sections`() {
        show(ExerciseDetailUiState.Loaded(testExercise(name = "Incline press")))
        compose.onNodeWithText("Incline press").assertIsDisplayed()
        compose.onNodeWithText("Barbell").assertExists()
        compose.onNodeWithText("Weight and reps").assertExists()
        compose.onNodeWithText("Strength").assertExists()
        compose.onNodeWithText("A chest press.").assertExists()
        compose.onNodeWithText("Lie down").assertExists()
        compose.onNodeWithText("Keep your back flat").assertExists()
    }

    @Test
    fun `hides empty sections`() {
        show(ExerciseDetailUiState.Loaded(testExercise(description = "", instructions = emptyList(), tips = emptyList())))
        compose.onNodeWithText("About").assertDoesNotExist()
        compose.onNodeWithText("Instructions").assertDoesNotExist()
        compose.onNodeWithText("Tips").assertDoesNotExist()
        compose.onNodeWithText("No description").assertDoesNotExist()
        compose.onNodeWithText("Details").assertExists()
    }

    @Test
    fun `video card shows only for a YouTube link`() {
        show(ExerciseDetailUiState.Loaded(testExercise(videoUrl = null)))
        compose.onNodeWithText("Video").assertDoesNotExist()
        compose.onNodeWithText("Open in YouTube").assertDoesNotExist()
    }

    @Test
    fun `a link that is not YouTube shows no video`() {
        show(ExerciseDetailUiState.Loaded(testExercise(videoUrl = "https://vimeo.com/123456789")))
        compose.onNodeWithText("Video").assertDoesNotExist()
    }

    @Test
    fun `video card opens YouTube while the in-app player is off`() {
        val url = "https://www.youtube.com/watch?v=wm47Swzn_98"
        val opened = mutableListOf<String>()
        show(ExerciseDetailUiState.Loaded(testExercise(videoUrl = url)), onOpenVideo = { opened += it })
        compose.onNodeWithContentDescription("Play video").performScrollTo().performClick()
        compose.onNodeWithText("Open in YouTube").performScrollTo().performClick()
        assertEquals(listOf(url, url), opened)
    }

    @Test
    fun `not found shows a message and the app bar`() {
        show(ExerciseDetailUiState.NotFound)
        compose.onNodeWithText("Exercise not found").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
    }

    @Test
    fun `loading shows only the app bar`() {
        show(ExerciseDetailUiState.Loading)
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.onNodeWithText("Exercise not found").assertDoesNotExist()
    }

    @Test
    fun `back goes back`() {
        var backs = 0
        show(ExerciseDetailUiState.Loaded(testExercise()), onBack = { backs++ })
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }
}
