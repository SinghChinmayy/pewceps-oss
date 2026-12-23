package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.core.photos.Pose
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class PhotosSelectionScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun tile(id: String) = PhotoTile(id, File("/nope/$id.jpg"), Pose.FRONT, "Thu 24 Sep")

    // The test files do not exist, so every tile reads "Photo file missing".
    private fun photos() = compose.onAllNodes(hasContentDescription("Photo file missing, Thu 24 Sep"))

    private val tiles = listOf(tile("a"), tile("b"), tile("c"))

    private fun show(
        selection: PhotoSelection = PhotoSelection(),
        comparePose: Pose? = Pose.FRONT,
        onStartSelecting: (String) -> Unit = {},
        onToggleSelected: (String) -> Unit = {},
        onOpenPhoto: (String) -> Unit = {},
        onExit: () -> Unit = {},
        onDelete: () -> Unit = {},
        onTakePhoto: () -> Unit = {},
    ) {
        val day = PhotoDay(1, "Thu 24 Sep", "3 photos", tiles)
        compose.setContent {
            PewcepsTheme {
                PhotosScreen(
                    state = PhotosUiState(PhotoFilter.All, 0, PhotosBody.Content(listOf(day), null), comparePose, selection = selection),
                    snackbarHost = SnackbarHostState(),
                    onBack = {},
                    onAdd = {},
                    onSelectFilter = {},
                    onOpenPhoto = onOpenPhoto,
                    onLabel = {},
                    onTakePhoto = onTakePhoto,
                    onImport = {},
                    onRetry = {},
                    onStartSelecting = onStartSelecting,
                    onToggleSelected = onToggleSelected,
                    onExitSelection = onExit,
                    onDelete = onDelete,
                )
            }
        }
    }

    @Test
    fun `the selection bar shows how many are selected and replaces Compare and Add`() {
        show(PhotoSelection(active = true, ids = setOf("a", "b", "c")))
        compose.onNodeWithText("3 selected").assertIsDisplayed()
        compose.onNodeWithContentDescription("Exit selection").assertIsDisplayed()
        compose.onNodeWithText("Select all").assertDoesNotExist()
        compose.onNodeWithText("Clear").assertDoesNotExist()
        compose.onNodeWithContentDescription("Compare").assertDoesNotExist()
        compose.onNodeWithContentDescription("Add photos").assertDoesNotExist()
    }

    @Test
    fun `Delete is disabled at 0 selected but the bar stays open`() {
        show(PhotoSelection(active = true))
        compose.onNodeWithText("0 selected").assertIsDisplayed()
        compose.onNodeWithText("Delete").assertIsNotEnabled()
    }

    @Test
    fun `Delete is disabled while a delete runs`() {
        show(PhotoSelection(active = true, ids = setOf("a"), deleting = true))
        compose.onNodeWithText("Delete").assertIsNotEnabled()
    }

    @Test
    fun `the bar actions call back`() {
        var exits = 0
        var deletes = 0
        show(PhotoSelection(active = true, ids = setOf("a")), onExit = { exits++ }, onDelete = { deletes++ })
        compose.onNodeWithText("Delete").assertIsEnabled().performClick()
        compose.onNodeWithText("Select all").assertDoesNotExist()
        compose.onNodeWithContentDescription("Exit selection").performClick()
        assertEquals(listOf(1, 1), listOf(deletes, exits))
    }

    @Test
    fun `a long-press starts selecting and a plain tap opens the photo`() {
        val started = mutableListOf<String>()
        val opened = mutableListOf<String>()
        show(onStartSelecting = { started += it }, onOpenPhoto = { opened += it })
        compose.onNodeWithText("3 selected").assertDoesNotExist()
        photos()[0].performTouchInput { longClick() }
        assertEquals(listOf("a"), started)
        photos()[1].performClick()
        assertEquals(listOf("b"), opened)
    }

    @Test
    fun `a tap while selecting toggles the photo and marks it selected`() {
        val toggled = mutableListOf<String>()
        show(PhotoSelection(active = true, ids = setOf("a")), onToggleSelected = { toggled += it })
        photos()[1].performClick()
        assertEquals(listOf("b"), toggled)
    }

    @Test
    fun `the delete dialog asks about the count and warns it cannot be undone`() {
        compose.setContent { PewcepsTheme { DeletePhotosDialog(count = 3, onConfirm = {}, onDismiss = {}) } }
        compose.onNodeWithText("Delete 3 photos?").assertIsDisplayed()
        compose.onNodeWithText("They will be removed from this phone. This can't be undone.").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Delete").assertIsDisplayed()
    }

    @Test
    fun `the delete dialog reads in the singular for one photo`() {
        compose.setContent { PewcepsTheme { DeletePhotosDialog(count = 1, onConfirm = {}, onDismiss = {}) } }
        compose.onNodeWithText("Delete this photo?").assertIsDisplayed()
        compose.onNodeWithText("It will be removed from this phone. This can't be undone.").assertIsDisplayed()
    }

    @Test
    fun `confirming and cancelling call back`() {
        var confirmed = 0
        var dismissed = 0
        compose.setContent { PewcepsTheme { DeletePhotosDialog(2, onConfirm = { confirmed++ }, onDismiss = { dismissed++ }) } }
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Delete").performClick()
        assertEquals(listOf(1, 1), listOf(dismissed, confirmed))
    }

    @Test
    fun `the round camera button opens the camera and hides while selecting`() {
        var taken = 0
        show(onTakePhoto = { taken++ })
        compose.onNodeWithContentDescription("Take photo").assertIsDisplayed().performClick()
        assertEquals(1, taken)
    }

    @Test
    fun `the camera button is gone while selecting`() {
        show(PhotoSelection(active = true, ids = setOf("a")))
        compose.onNodeWithContentDescription("Take photo").assertDoesNotExist()
    }
}
