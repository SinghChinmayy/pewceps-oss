package me.chinmaysingh.pewceps.feature.workouts.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class WorkoutsMigrationTest {
    /** A version 1 database built by hand from the exported 1.json: one routine. */
    private fun createVersion1(name: String) {
        val file = RuntimeEnvironment.getApplication().getDatabasePath(name).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `routine` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `sort_order` INTEGER NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'a024b6dd8e00b4fb6145dfeedb552013')")
            db.execSQL("INSERT INTO routine VALUES ('r1', 'Push', 0, 1, 1)")
            db.version = 1
        }
    }

    @Test
    fun `migration 1 to 2 keeps routines and adds an empty exercise library`() = runTest {
        createVersion1("migration.db")
        val database = Room.databaseBuilder(RuntimeEnvironment.getApplication(), WorkoutsDatabase::class.java, "migration.db")
            .addMigrations(WorkoutsMigrations.MIGRATION_1_2, WorkoutsMigrations.MIGRATION_2_3, WorkoutsMigrations.MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()
        assertEquals(listOf("Push"), database.workoutsDao().observeRoutines().first().map { it.name })
        assertEquals(emptyList(), database.exerciseDao().observeList().first())
        database.exerciseDao().upsert(ExerciseDraft("X", listOf(Equipment.OTHER), null, LogType.WEIGHT_REPS).toEntity("usr:1"))
        assertEquals(listOf("X"), database.exerciseDao().observeList().first().map { it.name })
        database.close()
    }

    /** A version 2 database built by hand from the exported 2.json: one routine, an empty exercise library. */
    private fun createVersion2(name: String) {
        val file = RuntimeEnvironment.getApplication().getDatabasePath(name).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `routine` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `sort_order` INTEGER NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `exercise` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `aliases` TEXT NOT NULL, " +
                    "`source` TEXT NOT NULL, `equipment` TEXT NOT NULL, `equipment_detail` TEXT, `primary_muscles` TEXT NOT NULL, " +
                    "`secondary_muscles` TEXT NOT NULL, `log_type` TEXT NOT NULL, `category` TEXT NOT NULL, " +
                    "`description` TEXT NOT NULL, `instructions` TEXT NOT NULL, `tips` TEXT NOT NULL, `video_url` TEXT, " +
                    "`image_start` TEXT, `image_peak` TEXT, `image_main` TEXT, `license_author` TEXT, `license_name` TEXT, " +
                    "`license_url` TEXT, `search_text` TEXT NOT NULL, `is_custom` INTEGER NOT NULL, `archived` INTEGER NOT NULL, " +
                    "`user_edited` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_exercise_name` ON `exercise` (`name`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `seed_meta` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '20748daabec2b88c6b1242310776324d')")
            db.execSQL("INSERT INTO routine VALUES ('r1', 'Push', 0, 1, 1)")
            db.execSQL("INSERT INTO routine VALUES ('r2', 'Pull', 1, 2, 2)")
            db.version = 2
        }
    }

    @Test
    fun `migration 2 to 3 keeps routines, leaves them unfiled and adds the routine tables`() = runTest {
        createVersion2("migration23.db")
        val database = Room.databaseBuilder(RuntimeEnvironment.getApplication(), WorkoutsDatabase::class.java, "migration23.db")
            .addMigrations(WorkoutsMigrations.MIGRATION_2_3, WorkoutsMigrations.MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()
        val dao = database.workoutsDao()
        assertEquals(listOf("Push", "Pull"), dao.observeRoutines().first().map { it.name })
        assertEquals(listOf(null, null), dao.observeRoutines().first().map { it.folderId })
        assertEquals(emptyList(), dao.observeFolders().first())

        dao.upsertFolder(RoutineFolderEntity("f1", "PPL", 0, 3))
        dao.upsertRoutine(RoutineEntity("r1", "Push", 0, 1, 5, folderId = "f1"))
        dao.replaceRoutineGraph(
            RoutineEntity("r2", "Pull", 1, 2, 6),
            listOf(RoutineExerciseEntity("e1", "r2", "usr:1", 0, null, null, "")),
            listOf(RoutineSetEntity("s1", "e1", 0, "NORMAL", 20.0, 8, null, null)),
        )
        assertEquals(listOf("f1", null), dao.observeRoutines().first().map { it.folderId })
        database.close()
    }

    @Test
    fun `migration 3 to 4 keeps routines and adds the workout tables with default settings`() = runTest {
        createVersion2("migration34.db")
        val database = Room.databaseBuilder(RuntimeEnvironment.getApplication(), WorkoutsDatabase::class.java, "migration34.db")
            .addMigrations(WorkoutsMigrations.MIGRATION_2_3, WorkoutsMigrations.MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()
        assertEquals(listOf("Push", "Pull"), database.workoutsDao().observeRoutines().first().map { it.name })

        val tables = database.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { c ->
            generateSequence { if (c.moveToNext()) c.getString(0) else null }.toSet()
        }
        assertTrue(tables.containsAll(listOf("workout", "workout_exercise", "workout_set", "workout_settings")))

        val dao = database.workoutDao()
        assertNull(dao.observeSettings().first())
        dao.insertWorkoutGraph(
            WorkoutEntity("w1", "r1", "Push", 10, 20, "FINISHED", ""),
            listOf(WorkoutExerciseEntity("we1", "w1", "usr:1", 0, null, null, "")),
            listOf(WorkoutSetEntity("ws1", "we1", 0, "NORMAL", 20.0, 8, null, null, 15)),
        )
        // Deleting a routine keeps the workout done from it.
        database.workoutsDao().deleteRoutine("r1")
        database.openHelper.readableDatabase.query("SELECT routine_id FROM workout WHERE id = 'w1'").use { c ->
            assertTrue(c.moveToFirst())
            assertTrue(c.isNull(0))
        }
        database.close()
    }
}
