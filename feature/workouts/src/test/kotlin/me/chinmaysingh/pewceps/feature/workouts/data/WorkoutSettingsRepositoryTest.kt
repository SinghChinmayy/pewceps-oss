package me.chinmaysingh.pewceps.feature.workouts.data

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.DayOfWeek
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class WorkoutSettingsRepositoryTest {
    private lateinit var database: WorkoutsDatabase
    private lateinit var repository: RoomWorkoutSettingsRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WorkoutsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomWorkoutSettingsRepository(database.workoutDao())
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `an empty database gives the defaults`() = runTest {
        val defaults = repository.settings.first()
        assertEquals(WorkoutSettings(), defaults)
        assertEquals(90, defaults.defaultRestSeconds)
        assertEquals(DayOfWeek.MONDAY, defaults.firstDayOfWeek)
        assertEquals(false, defaults.countWarmUpSets)
    }

    @Test
    fun `update writes every field and reads it back`() = runTest {
        val changed = WorkoutSettings(
            defaultRestSeconds = 120, restAlert = RestAlert.VIBRATION, firstDayOfWeek = DayOfWeek.SUNDAY,
            previousValues = PreviousValues.SAME_ROUTINE, startRestAfterSet = false, keepScreenAwake = false, countWarmUpSets = true,
        )
        repository.update { changed }
        assertEquals(changed, repository.settings.first())
    }

    @Test
    fun `update changes only what the transform changes and keeps one row`() = runTest {
        repository.update { it.copy(defaultRestSeconds = 60) }
        repository.update { it.copy(restAlert = RestAlert.SILENT) }
        assertEquals(WorkoutSettings(defaultRestSeconds = 60, restAlert = RestAlert.SILENT), repository.settings.first())
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM workout_settings").use { c ->
            c.moveToFirst()
            assertEquals(1, c.getInt(0))
        }
    }
}
