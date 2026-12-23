package me.chinmaysingh.pewceps.feature.workouts.data

import androidx.room.Room
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import me.chinmaysingh.pewceps.core.sync.SyncVersionTracker
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class WorkoutSyncCollectionsTest {
    private lateinit var db: WorkoutsDatabase

    private val fakeVersions = object : SyncVersionTracker {
        private val map = mutableMapOf<String, Long>()
        override suspend fun stableUpdatedAt(collection: String, id: String, payload: JsonObject) = map.getOrPut("$collection:$id") { 500L }
        override suspend fun recordRemoteVersion(collection: String, id: String, payload: JsonObject, updatedAt: Long) { map["$collection:$id"] = updatedAt }
        override suspend fun removeVersion(collection: String, id: String) { map.remove("$collection:$id") }
    }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WorkoutsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `round-trips custom exercises, routines with folders, and workout graphs`() = runTest {
        val exSync = ExerciseSyncCollection(db.exerciseDao(), fakeVersions)
        val rSync = RoutineSyncCollection(db.workoutsDao())
        val wSync = WorkoutSyncCollection(db.workoutDao(), db.workoutsDao(), fakeVersions)

        db.exerciseDao().upsert(
            ExerciseEntity(
                id = "usr:bench",
                name = "Paused Bench",
                aliases = "[]",
                source = "USER",
                equipment = "BARBELL",
                equipmentDetail = null,
                primaryMuscles = "CHEST",
                secondaryMuscles = "TRICEPS",
                logType = "WEIGHT_REPS",
                category = "STRENGTH",
                description = "",
                instructions = "[]",
                tips = "[]",
                videoUrl = null,
                imageStart = null,
                imagePeak = null,
                imageMain = null,
                licenseAuthor = null,
                licenseName = null,
                licenseUrl = null,
                searchText = "paused bench",
                isCustom = true,
                archived = false,
                userEdited = true,
            ),
        )
        db.workoutsDao().upsertFolder(RoutineFolderEntity("f1", "Upper", 0, 100L))
        db.workoutsDao().replaceRoutineGraph(
            RoutineEntity("r1", "Push A", 0, 100L, 200L, "f1"),
            listOf(RoutineExerciseEntity("re1", "r1", "usr:bench", 0, null, 90, "")),
            listOf(RoutineSetEntity("rs1", "re1", 0, "NORMAL", 80.0, 5, null, null)),
        )
        db.workoutDao().replaceWorkoutGraph(
            WorkoutEntity("w1", "r1", "Push A", 1000L, 4000L, WorkoutStatus.FINISHED.name, "solid"),
            listOf(WorkoutExerciseEntity("we1", "w1", "usr:bench", 0, null, 90, "")),
            listOf(WorkoutSetEntity("ws1", "we1", 0, "NORMAL", 80.0, 5, null, null, 2000L)),
        )

        val exDoc = exSync.snapshot().single()
        val rDoc = rSync.snapshot().single()
        val wDoc = wSync.snapshot().single()

        wSync.deleteLocal("w1")
        rSync.deleteLocal("r1")
        exSync.deleteLocal("usr:bench")
        assertTrue(db.workoutDao().allWorkouts().isEmpty())

        exSync.applyRemote(RemoteDoc(exDoc.id, 1L, exDoc.updatedAt, false, exDoc.data), null)
        rSync.applyRemote(RemoteDoc(rDoc.id, 2L, rDoc.updatedAt, false, rDoc.data), null)
        wSync.applyRemote(RemoteDoc(wDoc.id, 3L, wDoc.updatedAt, false, wDoc.data), null)

        assertEquals("Paused Bench", db.exerciseDao().get("usr:bench")?.name)
        assertEquals("f1", db.workoutsDao().getRoutine("r1")?.folderId)
        assertEquals(80.0, db.workoutDao().allWorkoutSets().single().weightKg)
    }
}
