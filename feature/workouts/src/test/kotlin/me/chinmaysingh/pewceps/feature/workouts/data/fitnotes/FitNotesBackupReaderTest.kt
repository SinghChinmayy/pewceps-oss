package me.chinmaysingh.pewceps.feature.workouts.data.fitnotes

import android.database.sqlite.SQLiteDatabase
import me.chinmaysingh.pewceps.core.common.KG_PER_LB
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class FitNotesBackupReaderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val reader = FitNotesBackupReader(RuntimeEnvironment.getApplication())

    @Test
    fun `parses SQLite backup with workouts, units, supersets, comments, and skips zero placeholders`() {
        val dbFile = tempFolder.newFile("sample.fitnotes")
        createSampleDatabase(dbFile)

        val backup = reader.readFile(dbFile, fileName = "sample.fitnotes", zone = ZoneOffset.UTC)

        assertEquals("sample.fitnotes", backup.fileName)
        assertEquals(2, backup.workouts.size)
        assertEquals(3, backup.exercises.size)
        assertEquals(5, backup.totalSets)
        assertEquals(LocalDate.of(2026, 10, 1), backup.startDate)
        assertEquals(LocalDate.of(2026, 10, 3), backup.endDate)

        val day1 = backup.workouts[0]
        assertEquals("Chest & Back", day1.name)
        assertEquals("Good session", day1.note)
        assertEquals(2, day1.exercises.size)

        val benchBlock = day1.exercises[0]
        assertEquals(1, benchBlock.supersetGroup)
        assertEquals("Pause reps", benchBlock.note)
        assertEquals(2, benchBlock.sets.size)
        assertEquals(60.0, benchBlock.sets[0].weightKg)
        assertEquals(8, benchBlock.sets[0].reps)
        // unit = 1 converts lbs -> kg rounded to 2 decimals.
        val expectedKg = kotlin.math.round((135.0 * KG_PER_LB) * 100.0) / 100.0
        assertEquals(expectedKg, benchBlock.sets[1].weightKg)

        val rowBlock = day1.exercises[1]
        assertEquals(1, rowBlock.supersetGroup)

        val day2 = backup.workouts[1]
        assertEquals("Cardio", day2.name)
        val runEx = backup.exercises.first { it.id == 3L }
        assertEquals(LogType.DISTANCE_DURATION, runEx.inferredLogType)
        assertEquals(1500.0, day2.exercises.single().sets.single().distanceM)
        assertEquals(600, day2.exercises.single().sets.single().durationSeconds)
        assertNull(day2.exercises.single().supersetGroup)
    }

    @Test
    fun `non-SQLite file throws NotFitNotesFile`() {
        val badFile = tempFolder.newFile("not_db.fitnotes").apply { writeText("hello world") }
        assertFailsWith<FitNotesParseException.NotFitNotesFile> {
            reader.readFile(badFile)
        }
    }

    @Test
    fun `empty training_log throws EmptyBackup`() {
        val dbFile = tempFolder.newFile("empty.fitnotes")
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.execSQL("CREATE TABLE Category(_id INTEGER PRIMARY KEY, name TEXT NOT NULL)")
            db.execSQL("CREATE TABLE exercise(_id INTEGER PRIMARY KEY, name TEXT NOT NULL, category_id INTEGER NOT NULL, exercise_type_id INTEGER NOT NULL DEFAULT 0)")
            db.execSQL("CREATE TABLE training_log(_id INTEGER PRIMARY KEY, exercise_id INTEGER NOT NULL, date TEXT NOT NULL, metric_weight REAL NOT NULL, reps INTEGER NOT NULL, unit INTEGER NOT NULL, distance REAL NOT NULL DEFAULT 0, duration_seconds INTEGER NOT NULL DEFAULT 0)")
        }
        assertFailsWith<FitNotesParseException.EmptyBackup> {
            reader.readFile(dbFile)
        }
    }

    private fun createSampleDatabase(file: File) {
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE Category(_id INTEGER PRIMARY KEY, name TEXT NOT NULL)")
            db.execSQL("CREATE TABLE exercise(_id INTEGER PRIMARY KEY, name TEXT NOT NULL, category_id INTEGER NOT NULL, exercise_type_id INTEGER NOT NULL DEFAULT 0)")
            db.execSQL("CREATE TABLE training_log(_id INTEGER PRIMARY KEY, exercise_id INTEGER NOT NULL, date TEXT NOT NULL, metric_weight REAL NOT NULL, reps INTEGER NOT NULL, unit INTEGER NOT NULL, distance REAL NOT NULL DEFAULT 0, duration_seconds INTEGER NOT NULL DEFAULT 0)")
            db.execSQL("CREATE TABLE Comment(_id INTEGER PRIMARY KEY, date TEXT, owner_type_id INTEGER NOT NULL, owner_id INTEGER NOT NULL, comment TEXT)")
            db.execSQL("CREATE TABLE WorkoutComment(_id INTEGER PRIMARY KEY, date TEXT NOT NULL, comment TEXT)")
            db.execSQL("CREATE TABLE WorkoutTime(_id INTEGER PRIMARY KEY, workout_date TEXT NOT NULL, start_date_time TEXT NOT NULL, end_date_time TEXT NOT NULL)")
            db.execSQL("CREATE TABLE WorkoutGroup(_id INTEGER PRIMARY KEY, name TEXT)")
            db.execSQL("CREATE TABLE WorkoutGroupExercise(_id INTEGER PRIMARY KEY, exercise_id INTEGER NOT NULL, date TEXT NOT NULL, workout_group_id INTEGER NOT NULL)")

            db.execSQL("INSERT INTO Category VALUES (1, 'Chest'), (2, 'Back'), (3, 'Cardio')")
            db.execSQL("INSERT INTO exercise VALUES (1, 'Flat Barbell Bench Press', 1, 0), (2, 'Barbell Row', 2, 0), (3, 'Running (Treadmill)', 3, 1)")

            // Day 1: 2 sets of Bench (one kg, one lb), 1 empty placeholder with comment, 2 sets of Row in superset.
            db.execSQL("INSERT INTO training_log VALUES (1, 1, '2026-10-01', 60.0, 8, 0, 0, 0)")
            db.execSQL("INSERT INTO training_log VALUES (2, 1, '2026-10-01', 135.0, 5, 1, 0, 0)")
            db.execSQL("INSERT INTO training_log VALUES (3, 1, '2026-10-01', 0.0, 0, 0, 0, 0)")
            db.execSQL("INSERT INTO training_log VALUES (4, 2, '2026-10-01', 50.0, 10, 0, 0, 0)")
            db.execSQL("INSERT INTO training_log VALUES (5, 2, '2026-10-01', 50.0, 10, 0, 0, 0)")
            // Day 2: Cardio.
            db.execSQL("INSERT INTO training_log VALUES (6, 3, '2026-10-03', 0.0, 0, 2, 1500.0, 600)")

            db.execSQL("INSERT INTO Comment VALUES (1, '2026-10-01', 1, 3, 'Pause reps')")
            db.execSQL("INSERT INTO WorkoutComment VALUES (1, '2026-10-01', 'Good session')")
            db.execSQL("INSERT INTO WorkoutTime VALUES (1, '2026-10-01', '2026-10-01 07:00:00', '2026-10-01 08:00:00')")
            db.execSQL("INSERT INTO WorkoutGroup VALUES (1, 'Superset 1')")
            db.execSQL("INSERT INTO WorkoutGroupExercise VALUES (1, 1, '2026-10-01', 1), (2, 2, '2026-10-01', 1)")
        }
    }
}
