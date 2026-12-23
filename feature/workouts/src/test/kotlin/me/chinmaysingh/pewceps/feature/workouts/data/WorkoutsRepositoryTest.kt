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
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class WorkoutsRepositoryTest {
    private lateinit var database: WorkoutsDatabase
    private lateinit var dao: WorkoutsDao
    private lateinit var repository: RoomWorkoutsRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WorkoutsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.workoutsDao()
        repository = RoomWorkoutsRepository(dao)
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `a new database has no routines`() = runTest {
        assertTrue(repository.routines.first().isEmpty())
    }

    @Test
    fun `routines come back in the user's order, then oldest first`() = runTest {
        dao.upsertRoutine(RoutineEntity("c", "Legs", sortOrder = 1, createdAt = 10, updatedAt = 10))
        dao.upsertRoutine(RoutineEntity("b", "Pull", sortOrder = 0, createdAt = 20, updatedAt = 20))
        dao.upsertRoutine(RoutineEntity("a", "Push", sortOrder = 0, createdAt = 5, updatedAt = 5))
        assertEquals(listOf("Push", "Pull", "Legs"), repository.routines.first().map { it.name })
    }

    @Test
    fun `saving a routine again replaces it`() = runTest {
        dao.upsertRoutine(RoutineEntity("a", "Push", 0, 1, 1))
        dao.upsertRoutine(RoutineEntity("a", "Push day", 0, 1, 2))
        assertEquals(listOf(RoutineSummary("a", "Push day", null, emptyList())), repository.routines.first())
    }
}
