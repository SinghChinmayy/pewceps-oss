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
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class WorkoutHistoryRepositoryTest {
    private lateinit var database: WorkoutsDatabase
    private lateinit var settings: RoomWorkoutSettingsRepository
    private lateinit var repository: RoomWorkoutHistoryRepository

    private val t0 = Instant.parse("2026-12-01T10:00:00Z")

    @Before
    fun setUp() = kotlinx.coroutines.runBlocking {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WorkoutsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settings = RoomWorkoutSettingsRepository(database.workoutDao())
        repository = RoomWorkoutHistoryRepository(database.workoutDao(), settings)
        val exercises = database.exerciseDao()
        suspend fun add(id: String, name: String, type: LogType) =
            exercises.upsert(ExerciseDraft(name, listOf(Equipment.OTHER), null, type).toEntity(id))
        add("bench", "Bench Press", LogType.WEIGHT_REPS)
        add("pull", "Pull-up", LogType.BODYWEIGHT_REPS)
        add("assist", "Assisted Pull-up", LogType.ASSISTED_REPS)
        add("plank", "Plank", LogType.DURATION)
        add("run", "Treadmill", LogType.DISTANCE_DURATION)
        add("squat", "Squat", LogType.WEIGHT_REPS)
    }

    @After
    fun tearDown() = database.close()

    private fun hours(n: Long) = t0.plusSeconds(n * 3600)

    private suspend fun finished(
        name: String, startHour: Long, vararg exercises: FinishedExercise, routineId: String? = null, minutes: Long = 60,
    ) = repository.insertFinishedWorkout(name, routineId, hours(startHour), hours(startHour).plusSeconds(minutes * 60), exercises.toList())

    private fun lift(id: String, vararg sets: FinishedSet) = FinishedExercise(id, sets.toList())

    @Test
    fun `no workouts gives an empty history`() = runTest {
        assertEquals(emptyList(), repository.history.first())
        assertEquals(emptyMap(), repository.routineLastDone.first())
    }

    @Test
    fun `history lists finished workouts newest first with time and duration`() = runTest {
        database.workoutsDao().upsertRoutine(RoutineEntity("r1", "Push", 0, 1, 1))
        finished("Old", 0, lift("bench", FinishedSet(weightKg = 50.0, reps = 10)), minutes = 30)
        val newId = finished("New", 48, lift("bench", FinishedSet(weightKg = 60.0, reps = 5)), routineId = "r1", minutes = 75)
        finished("Middle", 24, lift("bench", FinishedSet(weightKg = 55.0, reps = 8)))

        val history = repository.history.first()
        assertEquals(listOf("New", "Middle", "Old"), history.map { it.name })
        val newest = history.first()
        assertEquals(newId, newest.id)
        assertEquals("r1", newest.routineId)
        assertEquals(hours(48), newest.startedAt)
        assertEquals(hours(48).plusSeconds(75 * 60), newest.endedAt)
        assertEquals(75 * 60L, newest.durationSeconds)
        assertEquals(null, history.last().routineId)
    }

    @Test
    fun `volume follows the log type and counts completed sets only`() = runTest {
        finished(
            "Mixed", 0,
            lift("bench", FinishedSet(weightKg = 60.0, reps = 8), FinishedSet(weightKg = 60.0, reps = 5), FinishedSet(weightKg = 100.0, reps = 5, completed = false)),
            lift("pull", FinishedSet(reps = 10), FinishedSet(weightKg = 10.0, reps = 8)),
            lift("assist", FinishedSet(weightKg = 30.0, reps = 8)),
            lift("plank", FinishedSet(durationSeconds = 45)),
            lift("run", FinishedSet(durationSeconds = 600, distanceM = 2000.0)),
        )
        val item = repository.history.first().single()
        // bench 480 + 300, pull-up only the weighted set 80, the rest 0.
        assertEquals(860.0, item.volumeKg)
        // 2 bench + 2 pull-up + 1 assisted + 1 plank + 1 run; the unfinished bench set is out.
        assertEquals(7, item.setCount)
    }

    @Test
    fun `warm-up sets are out of the totals until the setting counts them`() = runTest {
        finished(
            "Warm", 0,
            lift("bench", FinishedSet(SetType.WARMUP, 40.0, 10), FinishedSet(SetType.NORMAL, 60.0, 8), FinishedSet(SetType.FAILURE, 60.0, 2), FinishedSet(SetType.DROP, 40.0, 5)),
        )
        val without = repository.history.first().single()
        assertEquals(3, without.setCount)
        assertEquals(480.0 + 120.0 + 200.0, without.volumeKg)
        assertEquals(3, without.exercises.single().setCount)

        settings.update { it.copy(countWarmUpSets = true) }
        val with = repository.history.first().single()
        assertEquals(4, with.setCount)
        assertEquals(480.0 + 120.0 + 200.0 + 400.0, with.volumeKg)
        assertEquals(4, with.exercises.single().setCount)
    }

    @Test
    fun `drafts are not in the history or in routineLastDone`() = runTest {
        database.workoutsDao().upsertRoutine(RoutineEntity("r1", "Push", 0, 1, 1))
        database.workoutDao().insertWorkoutGraph(
            WorkoutEntity("d1", "r1", "Draft", hours(5).toEpochMilli(), null, WorkoutStatus.DRAFT.name, ""),
            listOf(WorkoutExerciseEntity("de1", "d1", "bench", 0, null, null, "")),
            listOf(WorkoutSetEntity("ds1", "de1", 0, "NORMAL", 60.0, 8, null, null, hours(5).toEpochMilli())),
        )
        assertEquals(emptyList(), repository.history.first())
        assertEquals(emptyMap(), repository.routineLastDone.first())
    }

    @Test
    fun `exercise lines keep position order with their counted sets and names`() = runTest {
        finished(
            "Order", 0,
            lift("squat", FinishedSet(weightKg = 80.0, reps = 5), FinishedSet(weightKg = 80.0, reps = 5), FinishedSet(weightKg = 80.0, reps = 5)),
            lift("bench", FinishedSet(weightKg = 60.0, reps = 8)),
            lift("plank", FinishedSet(durationSeconds = 30), FinishedSet(durationSeconds = 30, completed = false)),
            lift("pull", FinishedSet(reps = 8)),
        )
        val lines = repository.history.first().single().exercises
        assertEquals(listOf("Squat", "Bench Press", "Plank", "Pull-up"), lines.map { it.name })
        assertEquals(listOf(3, 1, 1, 1), lines.map { it.setCount })
    }

    @Test
    fun `routineLastDone is the latest finished start per routine`() = runTest {
        database.workoutsDao().upsertRoutine(RoutineEntity("push", "Push", 0, 1, 1))
        database.workoutsDao().upsertRoutine(RoutineEntity("pull", "Pull", 1, 1, 1))
        val set = lift("bench", FinishedSet(weightKg = 60.0, reps = 8))
        finished("Push", 0, set, routineId = "push")
        finished("Push again", 72, set, routineId = "push")
        finished("Push earlier", 24, set, routineId = "push")
        finished("Pull", 48, set, routineId = "pull")
        finished("Free", 96, set)

        val last = repository.routineLastDone.first()
        assertEquals(mapOf("push" to hours(72), "pull" to hours(48)), last)
        assertTrue("pull" in last)
    }
}
