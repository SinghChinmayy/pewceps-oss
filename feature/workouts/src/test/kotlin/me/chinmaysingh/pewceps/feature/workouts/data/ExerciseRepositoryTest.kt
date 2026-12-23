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
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ExerciseRepositoryTest {
    private lateinit var database: WorkoutsDatabase
    private lateinit var repository: RoomExerciseRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WorkoutsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val source = FakeSeedSource(
            "v1",
            seedJson(
                "v1",
                seedExercise("rdb:squat", "squat", "BARBELL", "QUADS"),
                seedExercise("rdb:bench", "Bench Press", "BARBELL", "CHEST", extra = ""","images":{"start":"b.webp"}"""),
                seedExercise("rdb:plank", "Plank", "BODYWEIGHT", "ABS", "DURATION"),
            ),
        )
        repository = RoomExerciseRepository(database.exerciseDao(), ExerciseSeeder(database.exerciseDao(), source))
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `the list is seeded on first use and sorted by name ignoring case`() = runTest {
        assertEquals(listOf("Bench Press", "Plank", "squat"), repository.exercises.first().map { it.name })
    }

    @Test
    fun `a summary carries the muscles, equipment, log type and illustration`() = runTest {
        val bench = repository.exercises.first().first { it.id == "rdb:bench" }
        assertEquals(listOf(Muscle.CHEST), bench.primaryMuscles)
        assertEquals(listOf(Equipment.BARBELL), bench.equipment)
        assertEquals(LogType.WEIGHT_REPS, bench.logType)
        assertEquals("b.webp", bench.thumbnail)
    }

    @Test
    fun `a detail has instructions and tips`() = runTest {
        val plank = repository.exercise("rdb:plank")
        assertNotNull(plank)
        assertEquals(LogType.DURATION, plank.logType)
        assertEquals(listOf("Step one", "Step two"), plank.instructions)
        assertEquals(listOf("A tip"), plank.tips)
    }

    @Test
    fun `an unknown id has no detail`() = runTest {
        assertNull(repository.exercise("rdb:nothing"))
    }

    @Test
    fun `a custom exercise is saved with a usr id and appears in the list`() = runTest {
        val id = repository.createCustom(ExerciseDraft("  Sled push ", listOf(Equipment.OTHER), Muscle.QUADS, LogType.DISTANCE_DURATION))
        assertTrue(id.startsWith("usr:"))
        val saved = repository.exercise(id)!!
        assertEquals("Sled push", saved.name)
        assertEquals(LogType.DISTANCE_DURATION, saved.logType)
        assertTrue(saved.isCustom)
        assertTrue(repository.exercises.first().any { it.id == id })
    }

    @Test
    fun `a custom exercise with no equipment gets Other`() = runTest {
        val id = repository.createCustom(ExerciseDraft("Thing", emptyList(), null, LogType.WEIGHT_REPS))
        assertEquals(listOf(Equipment.OTHER), repository.exercise(id)!!.equipment)
    }

    @Test
    fun `a custom exercise reads back its secondary muscles without the main one`() = runTest {
        val id = repository.createCustom(
            ExerciseDraft("Cable fly", listOf(Equipment.CABLE), Muscle.CHEST, LogType.WEIGHT_REPS, listOf(Muscle.SHOULDERS, Muscle.CHEST, Muscle.TRICEPS)),
        )
        assertEquals(listOf(Muscle.SHOULDERS, Muscle.TRICEPS), repository.exercise(id)!!.secondaryMuscles)
    }
}
