package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import java.time.DayOfWeek
import java.time.LocalTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class CheckInSettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(selected: Set<Pose>?, saveFailed: Boolean = false, onToggle: (Pose) -> Unit = {}, onBack: () -> Unit = {}) {
        compose.setContent {
            PewcepsTheme { CheckInSettingsScreen(CheckInSettingsState(selected, saveFailed), onBack, onToggle) }
        }
    }

    @Test
    fun `lists the body poses by area with the chosen ones on`() {
        show(setOf(Pose.FRONT, Pose.ABS))
        compose.onNodeWithText("Body check-in poses").assertExists()
        listOf("Full body", "Upper", "Lower").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Face").assertDoesNotExist()
        compose.onNodeWithText("Front").assertIsOn()
        compose.onNodeWithText("Back").assertIsOff()
        compose.onNodeWithText("Abs").performScrollTo().assertIsOn()
        compose.onNodeWithText("Calves").performScrollTo().assertIsOff()
    }

    @Test
    fun `tapping a row reports the pose`() {
        val toggled = mutableListOf<Pose>()
        show(setOf(Pose.FRONT, Pose.BACK), onToggle = { toggled += it })
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Quads").performScrollTo().performClick()
        assertEquals(listOf(Pose.BACK, Pose.QUADS), toggled)
    }

    @Test
    fun `the last chosen pose is disabled and says why`() {
        val toggled = mutableListOf<Pose>()
        show(setOf(Pose.FRONT), onToggle = { toggled += it })
        compose.onNodeWithText("Front").assertIsNotEnabled()
        compose.onNodeWithText("Back").assertIsEnabled()
        compose.onNodeWithText("At least one pose is needed.").assertExists()
        compose.onNodeWithText("Front").performClick()
        assertEquals(emptyList(), toggled)
    }

    @Test
    fun `with several poses chosen there is no warning`() {
        show(setOf(Pose.FRONT, Pose.BACK))
        compose.onNodeWithText("At least one pose is needed.").assertDoesNotExist()
    }

    @Test
    fun `a failed save shows the error`() {
        show(setOf(Pose.FRONT, Pose.BACK), saveFailed = true)
        compose.onNodeWithText("Couldn't save. Try again.").assertExists()
    }

    @Test
    fun `before the setting is read the list is empty`() {
        show(null)
        compose.onNodeWithText("Front").assertDoesNotExist()
        compose.onNodeWithText("Check-in settings").assertExists()
    }

    @Test
    fun `the back button leaves`() {
        var left = 0
        show(setOf(Pose.FRONT, Pose.BACK), onBack = { left++ })
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, left)
    }

    @Test
    fun `the reminder section renders alongside poses and reports toggles`() {
        val enabledChanges = mutableListOf<Boolean>()
        val dayToggles = mutableListOf<DayOfWeek>()
        compose.setContent {
            PewcepsTheme {
                CheckInSettingsScreen(
                    state = CheckInSettingsState(
                        selected = setOf(Pose.FRONT),
                        reminder = ReminderConfig(setOf(DayOfWeek.SUNDAY), LocalTime.of(9, 0), enabled = false),
                    ),
                    onBack = {},
                    onToggle = {},
                    onReminderEnabled = { enabledChanges += it },
                    onToggleReminderDay = { dayToggles += it },
                )
            }
        }
        compose.onNodeWithText("Reminder").performScrollTo().assertExists()
        compose.onNodeWithText("Remind me").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Remind on Wednesday").performScrollTo().performClick()
        assertEquals(listOf(true), enabledChanges)
        assertEquals(listOf(DayOfWeek.WEDNESDAY), dayToggles)
    }
}
