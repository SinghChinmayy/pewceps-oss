package me.chinmaysingh.pewceps.feature.body.ui

import app.cash.turbine.test
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.body.data.CheckInSettingsRepository
import me.chinmaysingh.pewceps.feature.body.data.SaveResult
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.reminder.ReminderKind
import me.chinmaysingh.pewceps.feature.body.ui.checkin.CheckInSettingsViewModel
import java.time.DayOfWeek
import java.time.LocalTime
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class CheckInSettingsViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private class FakeSettings : CheckInSettingsRepository {
        val sites = MutableStateFlow(setOf(Site.WEIGHT))
        override fun observeRequiredSites(): Flow<Set<Site>> = sites

        override suspend fun setRequiredSites(sites: Set<Site>): SaveResult {
            this.sites.value = sites
            return SaveResult.Ok
        }
    }

    private fun FakeReminders() = FakeReminderRepository()

    private fun reminderVm(reminders: FakeReminderRepository) = CheckInSettingsViewModel(FakeSettings(), reminders)

    @Test
    fun `toggling adds and removes sites`() = runTest {
        val settings = FakeSettings()
        val viewModel = CheckInSettingsViewModel(settings, FakeReminders())
        viewModel.selected.test {
            assertEquals(setOf(Site.WEIGHT), awaitItem())
            viewModel.toggle(Site.WAIST)
            assertEquals(setOf(Site.WEIGHT, Site.WAIST), awaitItem())
            viewModel.toggle(Site.WEIGHT)
            assertEquals(setOf(Site.WAIST), awaitItem())
        }
    }

    @Test
    fun `the last site cannot be cleared`() = runTest {
        val settings = FakeSettings()
        val viewModel = CheckInSettingsViewModel(settings, FakeReminders())
        viewModel.selected.test {
            assertEquals(setOf(Site.WEIGHT), awaitItem())
            viewModel.toggle(Site.WEIGHT)
            expectNoEvents()
        }
        assertEquals(setOf(Site.WEIGHT), settings.sites.value)
    }

    @Test
    fun `reminders start off with a daily weight and a weekly measurements schedule`() = runTest {
        val reminders = FakeReminderRepository()
        reminderVm(reminders).reminders.test {
            val initial = awaitItem()
            assertEquals(false, initial.getValue(ReminderKind.WEIGHT).enabled)
            assertEquals(true, initial.getValue(ReminderKind.WEIGHT).isDaily)
            assertEquals(setOf(DayOfWeek.SUNDAY), initial.getValue(ReminderKind.MEASUREMENTS).days)
        }
    }

    @Test
    fun `a reminder can be turned on, made weekly on a day and given a time`() = runTest {
        val reminders = FakeReminderRepository()
        val viewModel = reminderVm(reminders)
        viewModel.setReminderEnabled(ReminderKind.WEIGHT, true)
        viewModel.setReminderDaily(ReminderKind.WEIGHT, false)
        viewModel.setReminderDay(ReminderKind.WEIGHT, DayOfWeek.WEDNESDAY)
        viewModel.setReminderTime(ReminderKind.WEIGHT, LocalTime.of(7, 30))
        val saved = reminders.get(ReminderKind.WEIGHT.key)
        assertEquals(true, saved.enabled)
        assertEquals(setOf(DayOfWeek.WEDNESDAY), saved.days)
        assertEquals(LocalTime.of(7, 30), saved.time)
        viewModel.setReminderDaily(ReminderKind.WEIGHT, true)
        assertEquals(DayOfWeek.entries.toSet(), reminders.get(ReminderKind.WEIGHT.key).days)
    }

    @Test
    fun `the two reminders are independent`() = runTest {
        val reminders = FakeReminderRepository()
        reminderVm(reminders).setReminderEnabled(ReminderKind.MEASUREMENTS, true)
        assertEquals(true, reminders.get(ReminderKind.MEASUREMENTS.key).enabled)
        assertEquals(false, reminders.get(ReminderKind.WEIGHT.key).enabled)
    }
}
