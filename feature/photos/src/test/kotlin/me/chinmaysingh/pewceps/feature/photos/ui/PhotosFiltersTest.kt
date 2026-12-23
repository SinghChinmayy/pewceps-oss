package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals

/** The All / Body / Skin control, the Pose button and the pose sheet of Photos home. */
@RunWith(RobolectricTestRunner::class)
class PhotosFiltersTest {
    @get:Rule
    val compose = createComposeRule()

    private fun summaries(vararg counts: Pair<Pose, Int>): List<PoseSummary> {
        val byPose = counts.toMap()
        return Pose.entries.map { pose ->
            val count = byPose[pose] ?: 0
            PoseSummary(pose, count, File("/fake/${pose.key}.jpg").takeIf { count > 0 }, "12 Dec".takeIf { count > 0 })
        }
    }

    private fun show(
        group: PoseGroup? = null,
        body: PhotosBody = PhotosBody.EmptyFilter,
        filter: PhotoFilter = PhotoFilter.All,
        unlabelled: Int = 0,
        poses: List<PoseSummary> = summaries(),
        onGroup: (PoseGroup?) -> Unit = {},
        onFilter: (PhotoFilter) -> Unit = {},
        onSettings: () -> Unit = {},
    ) {
        compose.setContent {
            PewcepsTheme {
                PhotosScreen(
                    state = PhotosUiState(filter, unlabelled, body, group = group, poseSummaries = poses),
                    snackbarHost = SnackbarHostState(),
                    onBack = {},
                    onAdd = {},
                    onSelectFilter = onFilter,
                    onOpenPhoto = {},
                    onLabel = {},
                    onTakePhoto = {},
                    onImport = {},
                    onRetry = {},
                    onSelectGroup = onGroup,
                    onOpenCheckInSettings = onSettings,
                )
            }
        }
    }

    private fun openSheet(spoken: String = "Pose, all poses. Change") {
        compose.onNodeWithContentDescription(spoken).performClick()
        compose.onNodeWithText("Full body").assertExists()
    }

    @Test
    fun `the control is All, Body and Skin with the current one selected`() {
        show(PoseGroup.SKIN)
        compose.onNodeWithText("All").assertIsDisplayed()
        compose.onNodeWithText("Body").assertIsDisplayed()
        compose.onNodeWithText("Skin").assertIsSelected()
    }

    @Test
    fun `tapping a segment reports its group, All is null`() {
        val picked = mutableListOf<PoseGroup?>()
        show(PoseGroup.SKIN, onGroup = { picked += it })
        compose.onNodeWithText("Body").performClick()
        compose.onNodeWithText("Skin").performClick()
        compose.onNodeWithText("All").performClick()
        assertEquals(listOf<PoseGroup?>(PoseGroup.BODY, PoseGroup.SKIN, null), picked)
    }

    @Test
    fun `the long chip row is gone`() {
        show(null, unlabelled = 2)
        compose.onNodeWithText("Face right").assertDoesNotExist()
        compose.onNodeWithText("Unlabelled 2").assertDoesNotExist()
        compose.onNodeWithContentDescription("Filter by pose").assertDoesNotExist()
    }

    @Test
    fun `an empty skin library says so`() {
        show(PoseGroup.SKIN)
        compose.onNodeWithText("No skin photos yet").assertIsDisplayed()
    }

    @Test
    fun `an empty body library says so`() {
        show(PoseGroup.BODY)
        compose.onNodeWithText("No body photos yet").assertIsDisplayed()
    }

    @Test
    fun `a pose filter in an empty group names the pose`() {
        show(PoseGroup.SKIN, filter = PhotoFilter.Of(Pose.FACE_LEFT))
        compose.onNodeWithText("No Face left photos yet").assertIsDisplayed()
    }

    @Test
    fun `All with no photos at all keeps the first-run state without the control`() {
        show(null, body = PhotosBody.Empty)
        compose.onNodeWithText("No progress photos yet").assertIsDisplayed()
        compose.onNodeWithText("Skin").assertDoesNotExist()
    }

    @Test
    fun `no pose chosen shows a plain Pose button`() {
        show()
        compose.onNodeWithText("Pose").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear pose filter").assertDoesNotExist()
    }

    @Test
    fun `a chosen pose shows as Pose colon name with a clear button that goes back to All`() {
        val picked = mutableListOf<PhotoFilter>()
        show(filter = PhotoFilter.Of(Pose.FRONT), onFilter = { picked += it })
        compose.onNodeWithText("Pose: Front").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear pose filter").performClick()
        assertEquals(listOf<PhotoFilter>(PhotoFilter.All), picked)
    }

    @Test
    fun `tapping the Pose button opens the sheet with the four groups under All`() {
        show()
        openSheet()
        // Robolectric measures text unreliably, so this checks the tree, not what fits on screen.
        listOf("Full body", "Upper", "Lower", "Face").forEach { compose.onNodeWithText(it).assertExists() }
        listOf(
            "Front", "Back", "Side left", "Side right", "Shoulders", "Biceps left", "Biceps right", "Abs",
            "Quads", "Calves", "Face front", "Face left", "Face right",
        ).forEach { compose.onNodeWithText(it).assertExists() }
    }

    @Test
    fun `Body hides the face group and Skin shows only it`() {
        show(PoseGroup.BODY)
        compose.onNodeWithContentDescription("Pose, all poses. Change").performClick()
        compose.onNodeWithText("Calves").assertExists()
        compose.onNodeWithText("Face").assertDoesNotExist()
        compose.onNodeWithText("Face front").assertDoesNotExist()
    }

    @Test
    fun `Skin sheet lists the three face poses only`() {
        show(PoseGroup.SKIN)
        compose.onNodeWithContentDescription("Pose, all poses. Change").performClick()
        compose.onNodeWithText("Face right").assertExists()
        compose.onNodeWithText("Full body").assertDoesNotExist()
        compose.onNodeWithText("Front").assertDoesNotExist()
    }

    @Test
    fun `a tile carries the count and the latest date, or None yet`() {
        show(poses = summaries(Pose.FRONT to 3))
        openSheet()
        compose.onNodeWithText("3 · 12 Dec").assertExists()
        compose.onNodeWithContentDescription("Front, 3 photos, latest 12 Dec").assertExists()
        compose.onNodeWithContentDescription("Back, no photos yet").assertExists()
    }

    @Test
    fun `picking a tile reports the pose and closes the sheet`() {
        val picked = mutableListOf<PhotoFilter>()
        show(onFilter = { picked += it })
        openSheet()
        compose.onNodeWithText("Calves").performScrollTo().performClick()
        assertEquals(listOf<PhotoFilter>(PhotoFilter.Of(Pose.CALVES)), picked)
        compose.onNodeWithText("Full body").assertDoesNotExist()
    }

    @Test
    fun `the current pose is selected in the sheet and All poses clears it`() {
        val picked = mutableListOf<PhotoFilter>()
        show(filter = PhotoFilter.Of(Pose.ABS), onFilter = { picked += it })
        compose.onNodeWithContentDescription("Pose, Abs. Change").performClick()
        compose.onNodeWithContentDescription("Abs, no photos yet").assertIsSelected()
        compose.onNodeWithText("All poses").performClick()
        assertEquals(listOf<PhotoFilter>(PhotoFilter.All), picked)
    }

    @Test
    fun `the sheet keeps Unlabelled reachable under All only`() {
        val picked = mutableListOf<PhotoFilter>()
        show(unlabelled = 4, onFilter = { picked += it })
        openSheet()
        compose.onNodeWithText("4 photos").assertExists()
        compose.onNodeWithText("Unlabelled").performClick()
        assertEquals(listOf<PhotoFilter>(PhotoFilter.Unlabelled), picked)
    }

    @Test
    fun `no Unlabelled tile under Body or Skin, and none at zero`() {
        show(PoseGroup.BODY, unlabelled = 4)
        compose.onNodeWithContentDescription("Pose, all poses. Change").performClick()
        compose.onNodeWithText("Unlabelled").assertDoesNotExist()
    }

    @Test
    fun `no Unlabelled tile at zero`() {
        show(unlabelled = 0)
        openSheet()
        compose.onNodeWithText("Unlabelled").assertDoesNotExist()
    }

    @Test
    fun `the unlabelled banner stays with its Label button`() {
        var labelled = 0
        compose.setContent {
            PewcepsTheme {
                PhotosScreen(
                    state = PhotosUiState(PhotoFilter.All, 3, PhotosBody.Content(emptyList(), "3 photos have no pose")),
                    snackbarHost = SnackbarHostState(),
                    onBack = {},
                    onAdd = {},
                    onSelectFilter = {},
                    onOpenPhoto = {},
                    onLabel = { labelled++ },
                    onTakePhoto = {},
                    onImport = {},
                    onRetry = {},
                )
            }
        }
        compose.onNodeWithText("3 photos have no pose").assertIsDisplayed()
        compose.onNodeWithText("Label").performClick()
        assertEquals(1, labelled)
    }

    @Test
    fun `the overflow menu opens Check-in settings`() {
        var opened = 0
        show(onSettings = { opened++ })
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Check-in settings").performClick()
        assertEquals(1, opened)
    }
}
