package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.core.photos.Pose
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class PhotosScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(
        body: PhotosBody,
        filter: PhotoFilter = PhotoFilter.All,
        onTake: () -> Unit = {},
        onRetry: () -> Unit = {},
        comparePose: Pose? = null,
        onCompare: (Pose) -> Unit = {},
    ) {
        compose.setContent {
            PewcepsTheme {
                PhotosScreen(
                    state = PhotosUiState(filter, 0, body, comparePose),
                    snackbarHost = SnackbarHostState(),
                    onBack = {},
                    onAdd = {},
                    onSelectFilter = {},
                    onOpenPhoto = {},
                    onLabel = {},
                    onTakePhoto = onTake,
                    onImport = {},
                    onRetry = onRetry,
                    onCompare = onCompare,
                )
            }
        }
    }

    @Test
    fun `empty state offers both ways to add and Take photo calls back`() {
        var taken = 0
        show(PhotosBody.Empty, onTake = { taken++ })
        compose.onNodeWithText("No progress photos yet").assertIsDisplayed()
        compose.onNodeWithText("Import").assertIsDisplayed()
        compose.onNodeWithText("Take photo").performClick()
        assertEquals(1, taken)
    }

    @Test
    fun `error state retries`() {
        var retries = 0
        show(PhotosBody.Error, onRetry = { retries++ })
        compose.onNodeWithText("Couldn't load your photos.").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `empty filter names the pose`() {
        show(PhotosBody.EmptyFilter, PhotoFilter.Of(Pose.FRONT))
        compose.onNodeWithText("No Front photos yet").assertIsDisplayed()
    }

    @Test
    fun `a photo with a missing file still shows as a tile`() {
        val tile = PhotoTile("a", File("/nope.jpg"), null, "Sat 12 Dec")
        show(PhotosBody.Content(listOf(PhotoDay(1, "Today", "1 photo", listOf(tile))), "1 photo has no pose"))
        compose.onNodeWithText("Today").assertIsDisplayed()
        compose.onNodeWithText("No pose").assertIsDisplayed()
    }

    @Test
    fun `the compare action shows only with a compare pose and opens it`() {
        val opened = mutableListOf<Pose>()
        show(PhotosBody.Empty, comparePose = Pose.BACK, onCompare = { opened += it })
        compose.onNodeWithContentDescription("Compare").performClick()
        assertEquals(listOf(Pose.BACK), opened)
    }

    @Test
    fun `the compare action is hidden without a compare pose`() {
        show(PhotosBody.Empty)
        compose.onNodeWithContentDescription("Compare").assertDoesNotExist()
    }

    @Test
    fun `add sheet offers skincare check-in when wired and omits it when null`() {
        var opened = 0
        compose.setContent {
            PewcepsTheme {
                PhotosAddSheet(
                    onDismiss = {},
                    onTakePhoto = {},
                    onImport = {},
                    onSkincareCheckIn = { opened++ },
                )
            }
        }
        compose.onNodeWithText("Skincare check-in").assertIsDisplayed().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `add sheet hides skincare check-in when callback is null`() {
        compose.setContent {
            PewcepsTheme {
                PhotosAddSheet(
                    onDismiss = {},
                    onTakePhoto = {},
                    onImport = {},
                    onSkincareCheckIn = null,
                )
            }
        }
        compose.onNodeWithText("Skincare check-in").assertDoesNotExist()
    }
}
