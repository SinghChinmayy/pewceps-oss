package me.chinmaysingh.pewceps.feature.photos.ui

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig
import me.chinmaysingh.pewceps.core.common.reminder.ReminderKinds
import me.chinmaysingh.pewceps.core.photos.CheckInSettings
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.photos.MainDispatcherRule
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CheckInSettingsViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val settings = FakeCheckInSettings()
    private val reminders = FakePhotosReminderRepository()
    // Built on first use, after the rule has set the main dispatcher.
    private val vm by lazy { CheckInSettingsViewModel(settings, reminders) }

    /** Keeps the state flow collected for the whole test, so [CheckInSettingsViewModel.uiState] is live. */
    private fun TestScope.collecting(): () -> CheckInSettingsState {
        backgroundScope.launch(mainRule.dispatcher) { vm.uiState.collect {} }
        return { vm.uiState.value }
    }

    @Test
    fun `starts on the default four poses`() = runTest {
        val state = collecting()
        assertEquals(CheckInSettings.DefaultBodyPoses.toSet(), state().selected)
    }

    @Test
    fun `the list offers the ten body poses and no face pose`() = runTest {
        val poses = collecting()().poses
        assertEquals(10, poses.size)
        assertTrue(poses.none { it.name.startsWith("FACE") })
    }

    @Test
    fun `switching a pose on saves the new set`() = runTest {
        val state = collecting()
        vm.toggle(Pose.ABS)
        val expected = setOf(Pose.FRONT, Pose.BACK, Pose.SIDE_LEFT, Pose.SIDE_RIGHT, Pose.ABS)
        assertEquals(expected, settings.saves.last())
        assertEquals(expected, state().selected)
    }

    @Test
    fun `switching a pose off saves the smaller set`() = runTest {
        val state = collecting()
        vm.toggle(Pose.BACK)
        val expected = setOf(Pose.FRONT, Pose.SIDE_LEFT, Pose.SIDE_RIGHT)
        assertEquals(expected, settings.saves.last())
        assertEquals(expected, state().selected)
    }

    @Test
    fun `the last pose cannot be switched off`() = runTest {
        val state = collecting()
        listOf(Pose.BACK, Pose.SIDE_LEFT, Pose.SIDE_RIGHT).forEach { vm.toggle(it) }
        assertEquals(setOf(Pose.FRONT), state().selected)
        assertTrue(state().isLocked(Pose.FRONT))
        assertFalse(state().isLocked(Pose.BACK))
        vm.toggle(Pose.FRONT)
        assertEquals(setOf(Pose.FRONT), state().selected)
        assertEquals(3, settings.saves.size)
    }

    @Test
    fun `a face pose is ignored`() = runTest {
        collecting()
        vm.toggle(Pose.FACE_FRONT)
        assertEquals(emptyList(), settings.saves)
    }

    @Test
    fun `a failed save keeps the old set and says so until the next good save`() = runTest {
        val state = collecting()
        settings.saveFailure = IOException("disk")
        vm.toggle(Pose.ABS)
        assertTrue(state().saveFailed)
        assertEquals(CheckInSettings.DefaultBodyPoses.toSet(), state().selected)
        settings.saveFailure = null
        vm.toggle(Pose.ABS)
        assertFalse(state().saveFailed)
        assertTrue(Pose.ABS in state().selected!!)
    }

    @Test
    fun `reminder starts default and updates days and time`() = runTest {
        val state = collecting()
        assertEquals(ReminderConfig.Default, state().reminder)

        vm.setReminderEnabled(true)
        vm.toggleReminderDay(DayOfWeek.WEDNESDAY)
        vm.setReminderTime(LocalTime.of(19, 45))

        val saved = reminders.get(ReminderKinds.BODY_PHOTOS)
        assertTrue(saved.enabled)
        assertEquals(setOf(DayOfWeek.WEDNESDAY, DayOfWeek.SUNDAY), saved.days)
        assertEquals(LocalTime.of(19, 45), saved.time)
    }

    @Test
    fun `the last reminder day cannot be removed`() = runTest {
        val state = collecting()
        vm.toggleReminderDay(DayOfWeek.SUNDAY)
        assertEquals(setOf(DayOfWeek.SUNDAY), state().reminder?.days)
    }

    @Test
    fun `permission denial keeps reminder off and flags hint`() = runTest {
        val state = collecting()
        vm.onReminderPermissionDenied()
        assertTrue(state().permissionDenied)
        assertFalse(state().reminder!!.enabled)
    }
}
