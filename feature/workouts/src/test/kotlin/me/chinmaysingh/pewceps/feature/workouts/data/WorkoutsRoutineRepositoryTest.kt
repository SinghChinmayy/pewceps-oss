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
class WorkoutsRoutineRepositoryTest {
    private lateinit var database: WorkoutsDatabase
    private lateinit var repository: RoomWorkoutsRepository

    @Before
    fun setUp() = kotlinx.coroutines.runBlocking {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WorkoutsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomWorkoutsRepository(database.workoutsDao())
        val exercises = database.exerciseDao()
        exercises.upsert(ExerciseDraft("Bench Press", listOf(Equipment.BARBELL), Muscle.CHEST, LogType.WEIGHT_REPS).toEntity("usr:bench").copy(imageStart = "bench.webp"))
        exercises.upsert(ExerciseDraft("Treadmill", listOf(Equipment.CARDIO_MACHINE), null, LogType.DISTANCE_DURATION).toEntity("usr:run").copy(imageMain = "run.webp"))
        exercises.upsert(ExerciseDraft("Squat", listOf(Equipment.BARBELL), Muscle.QUADS, LogType.WEIGHT_REPS).toEntity("usr:squat"))
    }

    @After
    fun tearDown() = database.close()

    private fun bench(sets: List<RoutineSet> = listOf(RoutineSet(null, weightKg = 60.0, reps = 8), RoutineSet(null, SetType.WARMUP, weightKg = 40.0, reps = 12))) =
        RoutineExercise(null, "usr:bench", "ignored", LogType.DURATION, null, restSeconds = 90, note = "slow", supersetGroup = null, sets = sets)

    private fun run() = RoutineExercise(
        null, "usr:run", "ignored", LogType.DURATION, null, restSeconds = null, note = "", supersetGroup = 1,
        sets = listOf(RoutineSet(null, durationSeconds = 600, distanceM = 2000.0)),
    )

    private fun detail(name: String, vararg exercises: RoutineExercise, folderId: String? = null, id: String? = null) =
        RoutineDetail(id, name, folderId, exercises.toList())

    @Test
    fun `a new routine with two exercises reads back in order with names, log types and sets`() = runTest {
        val id = repository.saveRoutine(detail("Push", bench(), run()))
        val saved = assertNotNull(repository.routine(id).first())
        assertEquals(id, saved.id)
        assertEquals("Push", saved.name)
        assertNull(saved.folderId)
        assertEquals(listOf("Bench Press", "Treadmill"), saved.exercises.map { it.name })
        assertEquals(listOf(LogType.WEIGHT_REPS, LogType.DISTANCE_DURATION), saved.exercises.map { it.logType })
        assertEquals(listOf("bench.webp", "run.webp"), saved.exercises.map { it.thumbnail })
        assertTrue(saved.exercises.all { it.id != null })
        val first = saved.exercises[0]
        assertEquals(90, first.restSeconds)
        assertEquals("slow", first.note)
        assertEquals(listOf(SetType.NORMAL, SetType.WARMUP), first.sets.map { it.setType })
        assertEquals(listOf(60.0, 40.0), first.sets.map { it.weightKg })
        assertEquals(listOf(8, 12), first.sets.map { it.reps })
        assertTrue(first.sets.all { it.id != null })
        val second = saved.exercises[1]
        assertEquals(1, second.supersetGroup)
        assertEquals(600, second.sets.single().durationSeconds)
        assertEquals(2000.0, second.sets.single().distanceM)
    }

    @Test
    fun `an unknown routine reads as null`() = runTest {
        assertNull(repository.routine("nope").first())
    }

    @Test
    fun `an exercise missing from the library is skipped, not a crash`() = runTest {
        val ghost = RoutineExercise(null, "usr:gone", "x", LogType.WEIGHT_REPS, null, null, "", null, listOf(RoutineSet(null)))
        val id = repository.saveRoutine(detail("Odd", ghost, bench()))
        assertEquals(listOf("Bench Press"), repository.routine(id).first()!!.exercises.map { it.name })
        assertEquals(listOf("Bench Press"), repository.routines.first().single().exerciseNames)
    }

    @Test
    fun `editing replaces the whole graph with no orphans`() = runTest {
        val id = repository.saveRoutine(detail("Push", bench(), run()))
        val saved = repository.routine(id).first()!!
        val trimmedBench = saved.exercises[0].copy(sets = saved.exercises[0].sets.drop(1))
        repository.saveRoutine(saved.copy(name = "Push day", exercises = listOf(saved.exercises[1], trimmedBench)))

        val edited = repository.routine(id).first()!!
        assertEquals("Push day", edited.name)
        assertEquals(listOf("Treadmill", "Bench Press"), edited.exercises.map { it.name })
        assertEquals(1, edited.exercises[1].sets.size)
        assertEquals(listOf(SetType.WARMUP), edited.exercises[1].sets.map { it.setType })
        assertEquals(1, repository.routines.first().size)

        val db = database.openHelper.writableDatabase
        assertEquals(2, db.query("SELECT COUNT(*) FROM routine_exercise").use { it.moveToFirst(); it.getInt(0) })
        assertEquals(2, db.query("SELECT COUNT(*) FROM routine_set").use { it.moveToFirst(); it.getInt(0) })
    }

    @Test
    fun `saving keeps the routine's created time and position`() = runTest {
        val a = repository.saveRoutine(detail("A", bench()))
        val b = repository.saveRoutine(detail("B", bench()))
        repository.saveRoutine(repository.routine(a).first()!!.copy(name = "A2"))
        assertEquals(listOf("A2", "B"), repository.routines.first().map { it.name })
        assertEquals(listOf(a, b), repository.routines.first().map { it.id })
    }

    @Test
    fun `summaries list exercise names in position order`() = runTest {
        repository.saveRoutine(detail("Push", run(), bench()))
        repository.saveRoutine(detail("Empty"))
        val summaries = repository.routines.first()
        assertEquals(listOf("Push", "Empty"), summaries.map { it.name })
        assertEquals(listOf("Treadmill", "Bench Press"), summaries[0].exerciseNames)
        assertEquals(emptyList(), summaries[1].exerciseNames)
    }

    @Test
    fun `new routines go last in their folder and folders list in order`() = runTest {
        val f1 = repository.createFolder("PPL")
        val f2 = repository.createFolder("Upper lower")
        assertEquals(listOf("PPL", "Upper lower"), repository.folders.first().map { it.name })
        val a = repository.saveRoutine(detail("A", folderId = f2))
        val b = repository.saveRoutine(detail("B", folderId = f1))
        val c = repository.saveRoutine(detail("C", folderId = f2))
        val loose = repository.saveRoutine(detail("Loose"))
        val summaries = repository.routines.first()
        assertEquals(listOf("Loose", "B", "A", "C"), summaries.map { it.name })
        assertEquals(listOf(null, f1, f2, f2), summaries.map { it.folderId })
        assertEquals(listOf(loose, b, a, c), summaries.map { it.id })
    }

    @Test
    fun `reorder routines writes the given order`() = runTest {
        val a = repository.saveRoutine(detail("A"))
        val b = repository.saveRoutine(detail("B"))
        val c = repository.saveRoutine(detail("C"))
        repository.reorderRoutines(listOf(c, a, b))
        assertEquals(listOf("C", "A", "B"), repository.routines.first().map { it.name })
    }

    @Test
    fun `reorder folders writes the given order`() = runTest {
        val a = repository.createFolder("A")
        val b = repository.createFolder("B")
        repository.reorderFolders(listOf(b, a))
        assertEquals(listOf("B", "A"), repository.folders.first().map { it.name })
        repository.renameFolder(a, "A2")
        assertEquals(listOf("B", "A2"), repository.folders.first().map { it.name })
    }

    @Test
    fun `moving a routine puts it last in the target folder, and null unfiles it`() = runTest {
        val f = repository.createFolder("PPL")
        val a = repository.saveRoutine(detail("A", folderId = f))
        val b = repository.saveRoutine(detail("B"))
        repository.moveRoutine(b, f)
        assertEquals(listOf("A", "B"), repository.routines.first().map { it.name })
        assertEquals(listOf(f, f), repository.routines.first().map { it.folderId })
        repository.moveRoutine(a, null)
        assertEquals(listOf(null, f), repository.routines.first().map { it.folderId })
        assertEquals(null, repository.routine(a).first()!!.folderId)
    }

    @Test
    fun `deleting a folder keeps its routines, unfiled and after the existing ones`() = runTest {
        val f = repository.createFolder("PPL")
        repository.saveRoutine(detail("In1", folderId = f))
        repository.saveRoutine(detail("In2", folderId = f))
        repository.saveRoutine(detail("Loose"))
        repository.deleteFolder(f)
        assertTrue(repository.folders.first().isEmpty())
        val summaries = repository.routines.first()
        assertEquals(listOf("Loose", "In1", "In2"), summaries.map { it.name })
        assertTrue(summaries.all { it.folderId == null })
    }

    @Test
    fun `deleting a routine removes its exercises and sets`() = runTest {
        val id = repository.saveRoutine(detail("Push", bench(), run()))
        repository.deleteRoutine(id)
        assertTrue(repository.routines.first().isEmpty())
        assertNull(repository.routine(id).first())
        val db = database.openHelper.writableDatabase
        assertEquals(0, db.query("SELECT COUNT(*) FROM routine_exercise").use { it.moveToFirst(); it.getInt(0) })
        assertEquals(0, db.query("SELECT COUNT(*) FROM routine_set").use { it.moveToFirst(); it.getInt(0) })
    }
}
