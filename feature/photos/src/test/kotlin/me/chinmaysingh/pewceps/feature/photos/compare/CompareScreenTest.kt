package me.chinmaysingh.pewceps.feature.photos.compare

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.core.photos.Milestone
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoDay
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoTile
import me.chinmaysingh.pewceps.feature.photos.Today
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class CompareScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val oldDate = Today.minusDays(63)
    private val before = ComparePhoto("a", File("/nope/a.jpg"), oldDate, "10 Oct", "Sat 10 Oct")
    private val after = ComparePhoto("b", File("/nope/b.jpg"), Today, "Today", "Today")

    private fun ready(daysApart: Int = 63) = CompareBody.Ready(
        before = before,
        after = after,
        daysApart = daysApart,
        chips = Milestone.entries.map { MilestoneChip(it, enabled = it != Milestone.SixMonths, selected = it == Milestone.Days90) },
        days = listOf(
            PhotoDay(1, "Today", "1 photo", listOf(PhotoTile("b", after.file, Pose.FRONT, "Today"))),
            PhotoDay(0, "Sat 10 Oct", "1 photo", listOf(PhotoTile("a", before.file, Pose.FRONT, "Sat 10 Oct"))),
        ),
    )

    private class Calls {
        val modes = mutableListOf<CompareMode>()
        val milestones = mutableListOf<Milestone>()
        val picks = mutableListOf<Pair<CompareSide, String>>()
        val poses = mutableListOf<Pose>()
        var takes = 0
        var imports = 0
    }

    private fun show(
        body: CompareBody,
        mode: CompareMode = CompareMode.Slide,
        pose: Pose = Pose.FRONT,
        counts: Map<Pose, Int> = emptyMap(),
        calls: Calls = Calls(),
    ) {
        compose.setContent {
            PewcepsTheme {
                CompareScreen(
                    state = CompareUiState(pose, mode, counts, body),
                    snackbarHost = SnackbarHostState(),
                    onBack = {},
                    onSetPose = { calls.poses += it },
                    onSetMode = { calls.modes += it },
                    onMilestone = { calls.milestones += it },
                    onPick = { side, id -> calls.picks += side to id },
                    onTakePhoto = { calls.takes++ },
                    onImport = { calls.imports++ },
                )
            }
        }
    }

    @Test
    fun `slide mode shows the pills and the gap in days`() {
        show(ready())
        compose.onNodeWithText("Before · 10 Oct").assertIsDisplayed()
        compose.onNodeWithText("After · Today").assertIsDisplayed()
        compose.onNodeWithText("63 days apart").assertIsDisplayed()
    }

    @Test
    fun `one day apart is singular`() {
        show(ready(daysApart = 1))
        compose.onNodeWithText("1 day apart").assertIsDisplayed()
    }

    @Test
    fun `side by side shows the dates row and the pane labels`() {
        show(ready(), mode = CompareMode.SideBySide)
        compose.onNodeWithText("63 days apart").assertIsDisplayed()
        // The date shows under the panes and again on the Before tile.
        compose.onAllNodesWithText("Sat 10 Oct").assertCountEquals(2)
        compose.onAllNodesWithText("Before").assertCountEquals(2)
    }

    @Test
    fun `the divider is adjustable in 10 percent steps and has Show before and Show after`() {
        show(ready())
        val divider = compose.onNodeWithContentDescription("Compare divider")
        divider.assert(SemanticsMatcher("50 percent") { it.config.getOrNull(SemanticsProperties.StateDescription) == "50 percent" })
        divider.performSemanticsAction(SemanticsActions.SetProgress) { it(0.64f) }
        divider.assert(SemanticsMatcher("60 percent") { it.config.getOrNull(SemanticsProperties.StateDescription) == "60 percent" })
        divider.assert(
            SemanticsMatcher("steps") {
                val info = it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
                info != null && info.steps == 9 && info.range == 0f..1f
            },
        )
        val actions = divider.fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label }
        assertEquals(listOf("Show before", "Show after"), actions)
        divider.fetchSemanticsNode().config[SemanticsActions.CustomActions].first().action()
        compose.waitForIdle()
        divider.assert(SemanticsMatcher("100 percent") { it.config.getOrNull(SemanticsProperties.StateDescription) == "100 percent" })
    }

    @Test
    fun `tapping the Before pill shows the whole Before photo`() {
        show(ready())
        compose.onNodeWithText("After · Today").performClick()
        compose.onNodeWithContentDescription("Compare divider")
            .assert(SemanticsMatcher("0 percent") { it.config.getOrNull(SemanticsProperties.StateDescription) == "0 percent" })
    }

    @Test
    fun `labels read in order for TalkBack`() {
        show(ready())
        compose.onNode(hasContentDescription("Before, Sat 10 Oct")).assertIsDisplayed()
        compose.onNode(hasContentDescription("After, Today")).assertIsDisplayed()
    }

    @Test
    fun `a chip without a photo is dimmed and says why`() {
        show(ready())
        compose.onNodeWithContentDescription("6 months, no photo near this date").assertIsNotEnabled()
    }

    @Test
    fun `tapping a chip reports the milestone`() {
        val calls = Calls()
        show(ready(), calls = calls)
        compose.onNodeWithText("30 days").performClick()
        assertEquals(listOf(Milestone.Days30), calls.milestones)
    }

    @Test
    fun `the mode control reports Side by side`() {
        val calls = Calls()
        show(ready(), calls = calls)
        compose.onNodeWithText("Side by side").performClick()
        assertEquals(listOf(CompareMode.SideBySide), calls.modes)
    }

    @Test
    fun `a tile opens the picker and a photo in it is reported for that side`() {
        val calls = Calls()
        show(ready(), calls = calls)
        compose.onNodeWithContentDescription("Before photo, Sat 10 Oct. Change").performClick()
        compose.onNodeWithText("Before photo").assertIsDisplayed()
        // The After photo is the other side's: dimmed and not selectable.
        compose.onNode(hasContentDescription("Photo file missing, Today")).assertIsNotEnabled()
        compose.onNode(hasContentDescription("Photo file missing, Sat 10 Oct")).performClick()
        assertEquals(listOf(CompareSide.Before to "a"), calls.picks)
    }

    @Test
    fun `a missing file shows the snackbar message`() {
        val host = SnackbarHostState()
        compose.setContent {
            PewcepsTheme {
                CompareScreen(
                    state = CompareUiState(Pose.FRONT, CompareMode.Slide, emptyMap(), ready()),
                    snackbarHost = host,
                    onBack = {},
                    onSetPose = {},
                    onSetMode = {},
                    onMilestone = {},
                    onPick = { _, _ -> },
                    onTakePhoto = {},
                    onImport = {},
                )
            }
        }
        compose.waitUntil(5_000) { host.currentSnackbarData != null }
        assertEquals("One photo is missing on this phone.", host.currentSnackbarData?.visuals?.message)
    }

    @Test
    fun `fewer than two photos shows the empty state with both ways to add`() {
        val calls = Calls()
        show(CompareBody.NeedMore(1), pose = Pose.BACK, calls = calls)
        compose.onNodeWithText("Two photos needed").assertIsDisplayed()
        compose.onNodeWithText("You have 1 Back photo. Take or import one more to compare.").assertIsDisplayed()
        compose.onNodeWithText("Take photo").performClick()
        compose.onNodeWithText("Import").performClick()
        assertEquals(1, calls.takes)
        assertEquals(1, calls.imports)
    }

    @Test
    fun `no photos at all reads as none`() {
        show(CompareBody.NeedMore(0), pose = Pose.BACK)
        compose.onNodeWithText("You have no Back photos. Take or import two to compare.").assertIsDisplayed()
    }

    @Test
    fun `loading is a blank surface with no content`() {
        show(CompareBody.Loading)
        compose.onNodeWithText("Two photos needed").assertDoesNotExist()
        compose.onNodeWithText("Slide").assertDoesNotExist()
    }

    @Test
    fun `the pose sheet marks poses with fewer than two photos`() {
        show(ready(), counts = mapOf(Pose.FRONT to 5, Pose.BACK to 1))
        compose.onNodeWithContentDescription("Pose, Front. Change pose").performClick()
        compose.onNodeWithText("1 photo").assertIsDisplayed()
    }
}
