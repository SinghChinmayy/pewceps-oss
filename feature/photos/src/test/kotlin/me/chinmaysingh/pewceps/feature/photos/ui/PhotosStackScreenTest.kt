package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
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
class PhotosStackScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun tile(id: String, pose: Pose?) = PhotoTile(id, File("/nope/$id.jpg"), pose, "Thu 24 Sep")

    private val stack = StackItem(Pose.FRONT, 1, listOf(tile("a", Pose.FRONT), tile("b", Pose.FRONT), tile("c", Pose.FRONT)))
    // The test files do not exist, so a plain tile reads "Photo file missing". A stack keeps its own description.
    private val single = SingleItem(tile("s", Pose.BACK))

    private fun show(
        stacked: Boolean = true,
        onToggle: () -> Unit = {},
        onOpenStack: (String) -> Unit = {},
        onOpenPhoto: (String) -> Unit = {},
    ) {
        val items = listOf(stack, single)
        val day = PhotoDay(1, "Thu 24 Sep", "4 photos", items.flatMap { (it as? StackItem)?.tiles ?: listOf((it as SingleItem).tile) }, items)
        compose.setContent {
            PewcepsTheme {
                PhotosScreen(
                    state = PhotosUiState(PhotoFilter.All, 0, PhotosBody.Content(listOf(day), null), stacked = stacked),
                    snackbarHost = SnackbarHostState(),
                    onBack = {},
                    onAdd = {},
                    onSelectFilter = {},
                    onOpenPhoto = onOpenPhoto,
                    onLabel = {},
                    onTakePhoto = {},
                    onImport = {},
                    onRetry = {},
                    onToggleStack = onToggle,
                    onOpenStack = onOpenStack,
                )
            }
        }
    }

    @Test
    fun `a stack tile shows its count and describes itself as stacked`() {
        show()
        compose.onNodeWithText("3").assertIsDisplayed()
        compose.onNodeWithContentDescription("Front, 3 photos, Thu 24 Sep, stacked").assertIsDisplayed()
    }

    @Test
    fun `a single photo keeps its normal description and no count`() {
        show()
        compose.onNodeWithContentDescription("Photo file missing, Thu 24 Sep").assertIsDisplayed()
    }

    @Test
    fun `tapping a stack asks to open it and a single opens the photo`() {
        val opened = mutableListOf<String>()
        val photos = mutableListOf<String>()
        show(onOpenStack = { opened += it }, onOpenPhoto = { photos += it })
        compose.onNodeWithContentDescription("Front, 3 photos, Thu 24 Sep, stacked").performClick()
        compose.onNodeWithContentDescription("Photo file missing, Thu 24 Sep").performClick()
        assertEquals(listOf(stack.key), opened)
        assertEquals(listOf("s"), photos)
    }

    @Test
    fun `the Stack toggle announces its state and toggles`() {
        var toggles = 0
        show(stacked = true, onToggle = { toggles++ })
        compose.onNode(hasContentDescription("Stack same pose and day")).assertIsDisplayed().performClick()
        assertEquals(1, toggles)
    }

    @Test
    fun `the sheet is titled with pose and day and lists the stack's photos`() {
        var opened: String? = null
        compose.setContent { PewcepsTheme { StackSheet(stack, onOpenPhoto = { opened = it }, onDismiss = {}) } }
        compose.onNodeWithText("Front · Thu 24 Sep").assertIsDisplayed()
        compose.onNodeWithText("3 photos").assertIsDisplayed()
        compose.onAllNodes(hasContentDescription("Photo file missing, Thu 24 Sep"))[1].performClick()
        assertEquals("b", opened)
    }
}
