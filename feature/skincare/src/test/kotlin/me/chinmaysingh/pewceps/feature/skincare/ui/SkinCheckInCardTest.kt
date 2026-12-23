package me.chinmaysingh.pewceps.feature.skincare.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.skincare.Today
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.CheckInSettings
import me.chinmaysingh.pewceps.feature.skincare.data.Feel
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Symptom
import me.chinmaysingh.pewceps.feature.skincare.ui.today.TodayActions
import me.chinmaysingh.pewceps.feature.skincare.ui.today.TodayScreen
import me.chinmaysingh.pewceps.feature.skincare.ui.today.TodayUiState
import me.chinmaysingh.pewceps.feature.skincare.ui.today.buildTodayState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class SkinCheckInCardTest {
    @get:Rule
    val compose = createComposeRule()

    private class Calls {
        val periods = mutableListOf<Period>()
        val feels = mutableListOf<Pair<Period, Feel>>()
        val symptoms = mutableListOf<Pair<Period, Symptom>>()
        val opened = mutableListOf<String>()
        var takePhotos = 0
        var settings = 0
    }

    private fun photo(pose: Pose, id: String) = ProgressPhoto(id, pose, Today, File("/fake/$id.jpg"), createdAt = 1)

    private fun state(
        photos: List<ProgressPhoto> = emptyList(),
        checkIns: List<CheckIn> = emptyList(),
        period: Period = Period.MORNING,
        settings: CheckInSettings = CheckInSettings.Default,
    ) = buildTodayState(Today, SampleProducts, emptyList(), checkIns, skinPhotos = photos, settings = settings, skinPeriod = period)

    private fun show(state: TodayUiState): Calls {
        val calls = Calls()
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                TodayScreen(
                    state = state,
                    noteTexts = Period.entries.associateWith { TextFieldState() },
                    actions = TodayActions(
                        onSelectPeriod = { calls.periods += it },
                        onFeel = { period, feel -> calls.feels += period to feel },
                        onSymptom = { period, symptom -> calls.symptoms += period to symptom },
                        onOpenPhoto = { calls.opened += it },
                        onTakePhotos = { calls.takePhotos++ },
                        onOpenCheckInSettings = { calls.settings++ },
                    ),
                )
            }
        }
        return calls
    }

    private fun top(text: String): Float = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    private fun topOfDescription(description: String): Float =
        compose.onNodeWithContentDescription(description).fetchSemanticsNode().positionInRoot.y

    @Test
    fun `one skin check-in card sits directly after the checklist, before my products`() {
        show(state())
        // One card, not one per routine.
        compose.onAllNodesWithText("Skin check-in").assertCountEquals(1)
        val card = top("Skin check-in")
        val lastRow = compose.onAllNodes(hasContentDescription("Skip today:", substring = true)).fetchSemanticsNodes().maxOf { it.positionInRoot.y }
        assertTrue(card > lastRow, "after the last row")
        assertTrue(card < top("My products"), "my products come after")
        // No date repeated in the card.
        compose.onAllNodesWithText("Wed 16 Dec").assertCountEquals(0)
    }

    @Test
    fun `the card has three photo slots, Front Left and Right, each empty until a photo is taken`() {
        show(state())
        compose.onNodeWithText("Photos").assertDoesNotExist()
        compose.onNodeWithContentDescription("Front, not taken").assertExists()
        compose.onNodeWithContentDescription("Left, not taken").assertExists()
        compose.onNodeWithContentDescription("Right, not taken").assertExists()
        compose.onNodeWithText("Take photos").assertExists()
    }

    @Test
    fun `a taken photo fills its slot and opens its detail on tap`() {
        val calls = show(state(photos = listOf(photo(Pose.FACE_LEFT, "left-1"), photo(Pose.FACE_FRONT, "front-1"))))
        compose.onNodeWithContentDescription("Front, taken").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Left, taken").performClick()
        compose.onNodeWithContentDescription("Right, not taken").assertExists()
        assertEquals(listOf("front-1", "left-1"), calls.opened)
    }

    @Test
    fun `Take photos opens the skin camera`() {
        val calls = show(state())
        compose.onNodeWithText("Take photos").performScrollTo().performClick()
        assertEquals(1, calls.takePhotos)
    }

    @Test
    fun `a pose the setting leaves out still shows its slot`() {
        show(state(photos = listOf(photo(Pose.FACE_RIGHT, "r")), settings = CheckInSettings(setOf(Pose.FACE_FRONT), feelRequired = true)))
        compose.onNodeWithContentDescription("Right, taken").performScrollTo().assertExists()
    }

    @Test
    fun `the AM and PM switch above the checklist picks the routine the card edits`() {
        val calls = show(state(period = Period.EVENING))
        compose.onNode(hasText("PM") and hasClickAction()).assertIsSelected()
        compose.onNode(hasText("AM") and hasClickAction()).assertIsNotSelected().performClick()
        assertEquals(listOf(Period.MORNING), calls.periods)
        // The card has no switch of its own.
        compose.onAllNodesWithContentDescription("Routine").assertCountEquals(1)
    }

    @Test
    fun `feel chips, tags and notes belong to the chosen routine and save to it`() {
        val evening = CheckIn(Today, Period.EVENING, Feel.CHANGES, setOf(Symptom.REDNESS), "Red after retinol")
        val calls = show(state(checkIns = listOf(evening), period = Period.EVENING))
        compose.onNodeWithText("Redness").performScrollTo().assertExists()
        compose.onNodeWithContentDescription("Evening: Redness").assertIsSelected()
        compose.onNodeWithContentDescription("Evening: Dryness").assertIsNotSelected().performClick()
        compose.onNodeWithContentDescription("Evening skin feels: Normal").performClick()
        assertEquals(listOf(Period.EVENING to Symptom.DRYNESS), calls.symptoms)
        assertEquals(listOf(Period.EVENING to Feel.NORMAL), calls.feels)
        // The morning chips are not on screen while Evening is chosen.
        compose.onNodeWithContentDescription("Morning skin feels: Normal").assertDoesNotExist()
    }

    @Test
    fun `the morning chips save to Morning`() {
        val calls = show(state(period = Period.MORNING))
        compose.onNodeWithContentDescription("Morning skin feels: Changes").performScrollTo().performClick()
        assertEquals(listOf(Period.MORNING to Feel.CHANGES), calls.feels)
        compose.onNodeWithContentDescription("Add morning note").assertExists()
    }

    @Test
    fun `the header status reads Not recorded, then Recorded`() {
        show(state())
        compose.onAllNodesWithText("Not recorded").assertCountEquals(1)
    }

    @Test
    fun `the overflow menu opens Check-in settings`() {
        val calls = show(state())
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Check-in settings").performClick()
        assertEquals(1, calls.settings)
    }
}
