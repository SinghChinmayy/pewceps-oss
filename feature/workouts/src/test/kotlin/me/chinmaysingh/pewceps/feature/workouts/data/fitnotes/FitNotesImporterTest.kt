package me.chinmaysingh.pewceps.feature.workouts.data.fitnotes

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.workouts.FakeWorkoutSettingsRepository
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSeeder
import me.chinmaysingh.pewceps.feature.workouts.data.FakeSeedSource
import me.chinmaysingh.pewceps.feature.workouts.data.FinishedExercise
import me.chinmaysingh.pewceps.feature.workouts.data.FinishedSet
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.RoomExerciseRepository
import me.chinmaysingh.pewceps.feature.workouts.data.RoomWorkoutHistoryRepository
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutsDatabase
import me.chinmaysingh.pewceps.feature.workouts.data.seedExercise
import me.chinmaysingh.pewceps.feature.workouts.data.seedJson
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertIs

@RunWith(RobolectricTestRunner::class)
class FitNotesImporterTest {
    private lateinit var database: WorkoutsDatabase
    private lateinit var exerciseRepo: RoomExerciseRepository
    private lateinit var historyRepo: RoomWorkoutHistoryRepository
    private lateinit var importer: FitNotesImporter

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WorkoutsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val seedSource = FakeSeedSource(
            "1",
            seedJson("1", seedExercise("seed-bench", "Barbell Bench Press")),
        )
        exerciseRepo = RoomExerciseRepository(database.exerciseDao(), ExerciseSeeder(database.exerciseDao(), seedSource))
        historyRepo = RoomWorkoutHistoryRepository(database.workoutDao(), FakeWorkoutSettingsRepository())
        importer = FitNotesImporter(exerciseRepo, historyRepo, FitNotesExerciseMatcher())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `imports matched and custom exercises and skips conflicting workout dates`() = runTest {
        val existingStart = Instant.parse("2026-10-01T07:00:00Z")
        historyRepo.insertFinishedWorkout(
            name = "Existing",
            routineId = null,
            startedAt = existingStart,
            endedAt = existingStart.plusSeconds(1800),
            exercises = listOf(FinishedExercise("seed-bench", listOf(FinishedSet(weightKg = 60.0, reps = 8)))),
        )

        val backup = FitNotesBackup(
            fileName = "backup.fitnotes",
            exercises = listOf(
                FitNotesExercise(1, "Barbell Bench Press", "Chest", 0, LogType.WEIGHT_REPS, 2),
                FitNotesExercise(2, "Kroc Row", "Back", 0, LogType.WEIGHT_REPS, 3),
            ),
            workouts = listOf(
                FitNotesWorkout(
                    date = LocalDate.of(2026, 10, 1),
                    name = "Chest",
                    startedAt = existingStart,
                    endedAt = existingStart.plusSeconds(3600),
                    note = "",
                    exercises = listOf(FitNotesWorkoutExercise(1, null, "", listOf(FitNotesSet(70.0, 5, null, null)))),
                ),
                FitNotesWorkout(
                    date = LocalDate.of(2026, 10, 2),
                    name = "Back",
                    startedAt = Instant.parse("2026-10-02T07:00:00Z"),
                    endedAt = Instant.parse("2026-10-02T08:00:00Z"),
                    note = "",
                    exercises = listOf(
                        FitNotesWorkoutExercise(
                            2,
                            null,
                            "",
                            listOf(
                                FitNotesSet(30.0, 12, null, null),
                                FitNotesSet(30.0, 12, null, null),
                            ),
                        ),
                    ),
                ),
            ),
            totalSets = 3,
        )

        val plan = importer.inspect(backup, zone = ZoneOffset.UTC)
        assertEquals(1, plan.matchedCount)
        assertEquals(1, plan.customCount)
        assertEquals(1, plan.conflictWorkoutCount)
        assertEquals(1, plan.newWorkoutCount)

        val result = importer.import(plan, skipExistingDates = true)
        assertEquals(1, result.workoutsImported)
        assertEquals(2, result.setsImported)
        assertEquals(1, result.customExercisesCreated)
        assertEquals(1, result.skippedWorkouts)

        val history = historyRepo.history.first()
        assertEquals(2, history.size)
        assertEquals("Back", history.first().name)
        assertEquals(2, history.first().setCount)

        // Re-inspecting matches the newly created custom exercise as Existing.
        val secondPlan = importer.inspect(backup, zone = ZoneOffset.UTC)
        assertEquals(2, secondPlan.matchedCount)
        assertEquals(0, secondPlan.customCount)
        assertIs<ExerciseMappingTarget.Existing>(secondPlan.mappings[1].target)
    }
}
