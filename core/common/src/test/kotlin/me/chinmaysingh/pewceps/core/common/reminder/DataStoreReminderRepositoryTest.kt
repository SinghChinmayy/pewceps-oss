package me.chinmaysingh.pewceps.core.common.reminder

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreReminderRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeScheduler : ReminderScheduler {
        val scheduled = mutableListOf<Pair<String, ReminderConfig>>()
        val cancelled = mutableListOf<String>()

        override fun schedule(kind: String, config: ReminderConfig) {
            scheduled += kind to config
        }

        override fun cancel(kind: String) {
            cancelled += kind
        }

        override fun scheduleDay(kind: String, day: DayOfWeek, config: ReminderConfig) = Unit
    }

    private fun TestScope.repository(
        scheduler: FakeScheduler,
        defaults: Map<String, ReminderConfig> = emptyMap(),
    ): DataStoreReminderRepository {
        val store = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            produceFile = { File(tmp.root, "reminders.preferences_pb") },
        )
        return DataStoreReminderRepository(store, scheduler, ReminderDefaults(defaults))
    }

    @Test
    fun `unconfigured kind starts with default`() = runTest {
        val repo = repository(FakeScheduler())
        assertEquals(ReminderConfig.Default, repo.get(ReminderKinds.BODY_PHOTOS))
    }

    @Test
    fun `registered default overrides fallback`() = runTest {
        val weightDefault = ReminderConfig(DayOfWeek.entries.toSet(), LocalTime.of(8, 0), enabled = false)
        val repo = repository(FakeScheduler(), mapOf(ReminderKinds.BODY_WEIGHT to weightDefault))
        assertEquals(weightDefault, repo.get(ReminderKinds.BODY_WEIGHT))
    }

    @Test
    fun `save persists and triggers scheduler`() = runTest {
        val scheduler = FakeScheduler()
        val repo = repository(scheduler)
        val config = ReminderConfig(setOf(DayOfWeek.WEDNESDAY, DayOfWeek.SUNDAY), LocalTime.of(20, 30), enabled = true)

        repo.save(ReminderKinds.BODY_MEASUREMENTS, config)

        assertEquals(config, repo.observe(ReminderKinds.BODY_MEASUREMENTS).first())
        assertEquals(listOf(ReminderKinds.BODY_MEASUREMENTS to config), scheduler.scheduled)
    }

    @Test
    fun `rescheduleAll schedules registered defaults and saved kinds`() = runTest {
        val scheduler = FakeScheduler()
        val weightDefault = ReminderConfig(DayOfWeek.entries.toSet(), LocalTime.of(8, 0), enabled = false)
        val repo = repository(scheduler, mapOf(ReminderKinds.BODY_WEIGHT to weightDefault))
        val photos = ReminderConfig(setOf(DayOfWeek.SATURDAY), LocalTime.of(10, 0), enabled = true)
        repo.save(ReminderKinds.BODY_PHOTOS, photos)
        scheduler.scheduled.clear()

        repo.rescheduleAll()

        assertEquals(
            mapOf(
                ReminderKinds.BODY_WEIGHT to weightDefault,
                ReminderKinds.BODY_PHOTOS to photos,
            ),
            scheduler.scheduled.toMap(),
        )
    }
}
