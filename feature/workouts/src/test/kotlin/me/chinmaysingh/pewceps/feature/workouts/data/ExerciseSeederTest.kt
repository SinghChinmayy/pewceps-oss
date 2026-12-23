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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ExerciseSeederTest {
    private lateinit var database: WorkoutsDatabase
    private lateinit var dao: ExerciseDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WorkoutsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.exerciseDao()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `the first run writes every exercise and the version`() = runTest {
        val source = FakeSeedSource("v1", seedJson("v1", seedExercise("rdb:bench", "Bench Press"), seedExercise("rdb:row", "Row", muscle = "LATS")))
        assertTrue(ExerciseSeeder(dao, source).seedIfNeeded())
        assertEquals(listOf("Bench Press", "Row"), dao.observeList().first().map { it.name })
        assertEquals("v1", dao.meta(ExerciseDao.SEED_VERSION_KEY))
    }

    @Test
    fun `the same version is not read again`() = runTest {
        val source = FakeSeedSource("v1", seedJson("v1", seedExercise("rdb:bench", "Bench Press")))
        val seeder = ExerciseSeeder(dao, source)
        seeder.seedIfNeeded()
        assertFalse(seeder.seedIfNeeded())
        assertEquals(1, source.opens)
    }

    @Test
    fun `a new version updates rows and archives the ones that are gone`() = runTest {
        val source = FakeSeedSource("v1", seedJson("v1", seedExercise("rdb:a", "Alpha"), seedExercise("rdb:b", "Bravo")))
        val seeder = ExerciseSeeder(dao, source)
        seeder.seedIfNeeded()
        source.version = "v2"
        source.json = seedJson("v2", seedExercise("rdb:a", "Alpha renamed"))
        assertTrue(seeder.seedIfNeeded())
        assertEquals(listOf("Alpha renamed"), dao.observeList().first().map { it.name })
        assertTrue(dao.get("rdb:b")!!.archived)
    }

    @Test
    fun `an archived exercise comes back if a later seed has it again`() = runTest {
        val source = FakeSeedSource("v1", seedJson("v1", seedExercise("rdb:a", "Alpha")))
        val seeder = ExerciseSeeder(dao, source)
        seeder.seedIfNeeded()
        source.version = "v2"; source.json = seedJson("v2")
        seeder.seedIfNeeded()
        assertTrue(dao.get("rdb:a")!!.archived)
        source.version = "v3"; source.json = seedJson("v3", seedExercise("rdb:a", "Alpha"))
        seeder.seedIfNeeded()
        assertFalse(dao.get("rdb:a")!!.archived)
    }

    @Test
    fun `an exercise the user edited is not overwritten by a seed update`() = runTest {
        val source = FakeSeedSource("v1", seedJson("v1", seedExercise("rdb:a", "Alpha")))
        val seeder = ExerciseSeeder(dao, source)
        seeder.seedIfNeeded()
        dao.upsert(dao.get("rdb:a")!!.copy(name = "My alpha", userEdited = true))
        source.version = "v2"; source.json = seedJson("v2", seedExercise("rdb:a", "Alpha from seed v2"))
        seeder.seedIfNeeded()
        assertEquals("My alpha", dao.get("rdb:a")!!.name)
    }

    @Test
    fun `exercises the user created are never touched by a seed update`() = runTest {
        val source = FakeSeedSource("v1", seedJson("v1", seedExercise("rdb:a", "Alpha")))
        val seeder = ExerciseSeeder(dao, source)
        seeder.seedIfNeeded()
        dao.upsert(ExerciseDraft("Sled push", listOf(Equipment.OTHER), Muscle.QUADS, LogType.DISTANCE_DURATION).toEntity("usr:1"))
        source.version = "v2"; source.json = seedJson("v2")
        seeder.seedIfNeeded()
        val mine = dao.get("usr:1")
        assertNotNull(mine)
        assertFalse(mine.archived)
    }

    @Test
    fun `optional fields in the seed are read, and unknown ones are ignored`() = runTest {
        val extra = ""","equipmentDetail":"hack squat","video":"https://example.com/v","images":{"start":"a-start.webp","peak":"a-peak.webp"},""" +
            """"license":{"author":"wger.de","name":"CC-BY-SA 3","url":"https://example.com/l"},"primaryDetail":["quadriceps"],"aliases":["Hack"]"""
        val source = FakeSeedSource("v1", seedJson("v1", seedExercise("rdb:a", "Alpha", extra = extra)))
        ExerciseSeeder(dao, source).seedIfNeeded()
        val e = dao.get("rdb:a")!!.toExercise()
        assertEquals("hack squat", e.equipmentDetail)
        assertEquals("https://example.com/v", e.videoUrl)
        assertEquals("a-start.webp", e.imageStart)
        assertEquals("a-peak.webp", e.imagePeak)
        assertNull(e.imageMain)
        assertEquals("wger.de", e.license?.author)
        assertEquals(listOf("Hack"), e.aliases)
        assertEquals(listOf("Step one", "Step two"), e.instructions)
    }
}
