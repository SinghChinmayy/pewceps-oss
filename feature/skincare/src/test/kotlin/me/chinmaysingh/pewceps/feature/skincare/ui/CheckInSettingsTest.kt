package me.chinmaysingh.pewceps.feature.skincare.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.cash.turbine.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig
import me.chinmaysingh.pewceps.core.common.reminder.ReminderKinds
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.skincare.FakeSkincareReminderRepository
import me.chinmaysingh.pewceps.feature.skincare.FakeSkincareRepository
import me.chinmaysingh.pewceps.feature.skincare.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.skincare.data.CheckInSettings
import me.chinmaysingh.pewceps.feature.skincare.ui.settings.CheckInSettingsEvent
import me.chinmaysingh.pewceps.feature.skincare.ui.settings.CheckInSettingsScreen
import me.chinmaysingh.pewceps.feature.skincare.ui.settings.CheckInSettingsUiState
import me.chinmaysingh.pewceps.feature.skincare.ui.settings.CheckInSettingsViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CheckInSettingsViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val repo = FakeSkincareRepository()
    private val reminders = FakeSkincareReminderRepository()

    @Test
    fun `it starts on the defaults`() = runTest {
        CheckInSettingsViewModel(repo, reminders).uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.loaded)
            assertEquals(CheckInSettings.Default, state.settings)
            assertEquals(ReminderConfig.Default, state.reminder)
        }
    }

    @Test
    fun `toggling a pose takes it out and puts it back, saving at once`() = runTest {
        val vm = CheckInSettingsViewModel(repo, reminders)
        vm.uiState.test {
            skipItems(1)
            vm.togglePose(Pose.FACE_LEFT)
            assertEquals(setOf(Pose.FACE_FRONT, Pose.FACE_RIGHT), repo.settings.poses)
            vm.togglePose(Pose.FACE_LEFT)
            assertEquals(CheckInSettings.Default, repo.settings)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `feel can be turned off and on, and it leaves the poses alone`() = runTest {
        val vm = CheckInSettingsViewModel(repo, reminders)
        vm.uiState.test {
            skipItems(1)
            vm.togglePose(Pose.FACE_RIGHT)
            vm.setFeelRequired(false)
            assertEquals(CheckInSettings(setOf(Pose.FACE_FRONT, Pose.FACE_LEFT), feelRequired = false), vm.uiState.value.settings)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a failed write is reported and changes nothing`() = runTest {
        repo.failure = IllegalStateException("disk full")
        val vm = CheckInSettingsViewModel(repo, reminders)
        vm.events.test {
            vm.setFeelRequired(false)
            assertEquals(CheckInSettingsEvent.WriteFailed, awaitItem())
        }
        assertEquals(CheckInSettings.Default, repo.settings)
    }

    @Test
    fun `reminder schedule updates and permission denial keeps it off`() = runTest {
        val vm = CheckInSettingsViewModel(repo, reminders)
        vm.uiState.test {
            expectMostRecentItem()
            vm.setReminderEnabled(true)
            vm.toggleReminderDay(DayOfWeek.MONDAY)
            vm.setReminderTime(LocalTime.of(21, 0))
            val saved = reminders.get(ReminderKinds.SKINCARE_CHECKIN)
            assertTrue(saved.enabled)
            assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY), saved.days)
            assertEquals(LocalTime.of(21, 0), saved.time)

            vm.onReminderPermissionDenied()
            val denied = expectMostRecentItem()
            assertTrue(denied.permissionDenied)
            assertFalse(denied.reminder.enabled)
            cancelAndIgnoreRemainingEvents()
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class CheckInSettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(settings: CheckInSettings, loaded: Boolean = true, toggled: MutableList<Pose> = mutableListOf(), feel: MutableList<Boolean> = mutableListOf()) {
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                CheckInSettingsScreen(
                    state = CheckInSettingsUiState(loaded, settings),
                    onBack = {},
                    onTogglePose = { toggled += it },
                    onFeelRequired = { feel += it },
                )
            }
        }
    }

    @Test
    fun `the three face poses and feel show their current setting`() {
        show(CheckInSettings(setOf(Pose.FACE_FRONT, Pose.FACE_RIGHT), feelRequired = false))
        compose.onNodeWithText("Check-in settings").assertExists()
        compose.onNodeWithText("Face front").assertExists()
        compose.onNodeWithText("2 of 3").assertExists()
        compose.onNodeWithText("Needs an answer").assertExists()
    }

    @Test
    fun `tapping a pose or the feel row reports it`() {
        val toggled = mutableListOf<Pose>()
        val feel = mutableListOf<Boolean>()
        show(CheckInSettings.Default, toggled = toggled, feel = feel)
        compose.onNodeWithText("Face left").performClick()
        compose.onNodeWithText("Needs an answer").performClick()
        assertEquals(listOf(Pose.FACE_LEFT), toggled)
        assertEquals(listOf(false), feel)
    }

    @Test
    fun `with no poses the meta says None needed`() {
        show(CheckInSettings(emptySet(), feelRequired = true))
        compose.onNodeWithText("None needed").assertExists()
    }

    @Test
    fun `before the first read only the app bar shows`() {
        show(CheckInSettings.Default, loaded = false)
        compose.onNodeWithText("Check-in settings").assertExists()
        compose.onNodeWithText("Face front").assertDoesNotExist()
    }

    @Test
    fun `the reminder section renders and reports toggles`() {
        val enabledChanges = mutableListOf<Boolean>()
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                CheckInSettingsScreen(
                    state = CheckInSettingsUiState(loaded = true, settings = CheckInSettings.Default),
                    onBack = {},
                    onTogglePose = {},
                    onFeelRequired = {},
                    onReminderEnabled = { enabledChanges += it },
                )
            }
        }
        compose.onNodeWithText("Reminder").assertExists()
        compose.onNodeWithText("Remind me").performClick()
        assertEquals(listOf(true), enabledChanges)
    }
}
