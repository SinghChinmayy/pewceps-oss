package me.chinmaysingh.pewceps.feature.body.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class BodyMigrationTest {
    /** Builds a version 1 database by hand, from the exported 1.json schema, with one measurement. */
    private fun createVersion1(context: Context, name: String) {
        val file = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `measurement` (`id` TEXT NOT NULL, `site` TEXT NOT NULL, " +
                    "`date` INTEGER NOT NULL, `value` REAL NOT NULL, `created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_measurement_site_date` ON `measurement` (`site`, `date`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '85caa4acd7469ab8a0a41f265921c9f3')",
            )
            db.execSQL("INSERT INTO measurement VALUES ('m1', 'weight', 20000, 80.5, 1, 1)")
            db.version = 1
        }
    }

    @Test
    fun `migrations 1 to 6 keep measurements and leave no photo table`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        createVersion1(context, "migration.db")

        val database = Room.databaseBuilder(context, BodyDatabase::class.java, "migration.db")
            .addMigrations(BodyMigrations.MIGRATION_1_2, BodyMigrations.MIGRATION_2_3, BodyMigrations.MIGRATION_3_4, BodyMigrations.MIGRATION_4_5, BodyMigrations.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            val kept = database.measurementDao().observeSite("weight").first().single()
            assertEquals(80.5, kept.value)

            assertTrue(tableNames(database).none { it == "progress_photo" })
        } finally {
            database.close()
        }
    }

    /** Builds a version 2 database by hand, from the exported 2.json schema, with one photo row. */
    private fun createVersion2(context: Context, name: String) {
        val file = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `measurement` (`id` TEXT NOT NULL, `site` TEXT NOT NULL, " +
                    "`date` INTEGER NOT NULL, `value` REAL NOT NULL, `created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_measurement_site_date` ON `measurement` (`site`, `date`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `progress_photo` (`id` TEXT NOT NULL, `pose` TEXT, " +
                    "`date` INTEGER NOT NULL, `file_name` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_progress_photo_pose_date` ON `progress_photo` (`pose`, `date`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'a4728f51cc5e5294c286b9f18a7c4310')",
            )
            db.execSQL("INSERT INTO measurement VALUES ('m1', 'weight', 20000, 80.5, 1, 1)")
            db.execSQL("INSERT INTO progress_photo VALUES ('p1', 'front', 20001, 'p1.jpg', 2, 2)")
            db.execSQL("INSERT INTO progress_photo VALUES ('p2', NULL, 20002, 'p2.jpg', 3, 3)")
            db.version = 2
        }
    }

    @Test
    fun `migration 2 to 3 keeps every row and adds null tilt and note columns`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        createVersion2(context, "migration23.db")

        val database = Room.databaseBuilder(context, BodyDatabase::class.java, "migration23.db")
            // 3 to 4 is a no-op here so the photo table is still there to inspect after 2 to 3.
            .addMigrations(BodyMigrations.MIGRATION_2_3, noOp(3, 4), BodyMigrations.MIGRATION_4_5, BodyMigrations.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(80.5, database.measurementDao().observeSite("weight").first().single().value)

            // Raw SQL keeps this test independent of the entity's shape: it checks the migrated table itself.
            database.openHelper.readableDatabase
                .query("SELECT id, pose, date, file_name, tilt_deg, note FROM progress_photo ORDER BY id")
                .use { c ->
                    assertEquals(2, c.count)
                    c.moveToFirst()
                    assertEquals("p1", c.getString(0))
                    assertEquals("front", c.getString(1))
                    assertEquals(20001L, c.getLong(2))
                    assertEquals("p1.jpg", c.getString(3))
                    assertTrue(c.isNull(4))
                    assertTrue(c.isNull(5))
                    c.moveToNext()
                    assertEquals("p2", c.getString(0))
                    assertTrue(c.isNull(1))
                    assertTrue(c.isNull(4))
                    assertTrue(c.isNull(5))
                }
        } finally {
            database.close()
        }
    }

    /** Builds a version 3 database by hand, from the exported 3.json schema, with one measurement and one photo. */
    private fun createVersion3(context: Context, name: String) {
        val file = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `measurement` (`id` TEXT NOT NULL, `site` TEXT NOT NULL, " +
                    "`date` INTEGER NOT NULL, `value` REAL NOT NULL, `created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_measurement_site_date` ON `measurement` (`site`, `date`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `progress_photo` (`id` TEXT NOT NULL, `pose` TEXT, " +
                    "`date` INTEGER NOT NULL, `file_name` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, `tilt_deg` REAL, `note` TEXT, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_progress_photo_pose_date` ON `progress_photo` (`pose`, `date`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '07327fa26fc798cfbee698402d5327ae')",
            )
            db.execSQL("INSERT INTO measurement VALUES ('m1', 'weight', 20000, 80.5, 1, 1)")
            db.execSQL("INSERT INTO progress_photo VALUES ('p1', 'front', 20001, 'p1.jpg', 2, 2, 12.5, 'note')")
            db.version = 3
        }
    }

    @Test
    fun `migration 3 to 4 keeps measurements and drops the photo table`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        createVersion3(context, "migration34.db")

        val database = Room.databaseBuilder(context, BodyDatabase::class.java, "migration34.db")
            .addMigrations(BodyMigrations.MIGRATION_3_4, BodyMigrations.MIGRATION_4_5, BodyMigrations.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(80.5, database.measurementDao().observeSite("weight").first().single().value)
            val tables = tableNames(database)
            assertTrue("measurement" in tables)
            assertTrue("progress_photo" !in tables)
            database.openHelper.readableDatabase
                .query("SELECT name FROM sqlite_master WHERE type = 'index' AND name = 'index_progress_photo_pose_date'")
                .use { assertEquals(0, it.count) }
        } finally {
            database.close()
        }
    }

    /** Builds a version 4 database by hand, from the exported 4.json schema, with one measurement. */
    private fun createVersion4(context: Context, name: String) {
        val file = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `measurement` (`id` TEXT NOT NULL, `site` TEXT NOT NULL, " +
                    "`date` INTEGER NOT NULL, `value` REAL NOT NULL, `created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_measurement_site_date` ON `measurement` (`site`, `date`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '85caa4acd7469ab8a0a41f265921c9f3')",
            )
            db.execSQL("INSERT INTO measurement VALUES ('m1', 'weight', 20000, 80.5, 1, 1)")
            db.version = 4
        }
    }

    @Test
    fun `migration 4 to 5 keeps measurements and adds an empty check-in table that defaults to weight`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        createVersion4(context, "migration45.db")

        val database = Room.databaseBuilder(context, BodyDatabase::class.java, "migration45.db")
            .addMigrations(BodyMigrations.MIGRATION_4_5, BodyMigrations.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(80.5, database.measurementDao().observeSite("weight").first().single().value)
            assertTrue("checkin_site" in tableNames(database))
            assertTrue(database.checkInSettingsDao().observeAll().first().isEmpty())

            val repository = RoomCheckInSettingsRepository(database.checkInSettingsDao())
            assertEquals(setOf(Site.WEIGHT), repository.observeRequiredSites().first())
            repository.setRequiredSites(setOf(Site.WAIST))
            assertEquals(setOf(Site.WAIST), repository.observeRequiredSites().first())
        } finally {
            database.close()
        }
    }

    @Test
    fun `migration 5 to 6 keeps measurements and allows two entries for one site and day`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        createVersion4(context, "migration56.db")

        val database = Room.databaseBuilder(context, BodyDatabase::class.java, "migration56.db")
            .addMigrations(BodyMigrations.MIGRATION_4_5, BodyMigrations.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = database.measurementDao()
            val kept = dao.observeSite("weight").first().single()
            assertEquals(80.5, kept.value)
            dao.insert(kept.copy(id = "second", value = 79.5, createdAt = kept.createdAt + 1, updatedAt = kept.createdAt + 1))
            assertEquals(listOf(79.5, 80.5), dao.observeSite("weight").first().map { it.value })
        } finally {
            database.close()
        }
    }

    private fun tableNames(database: BodyDatabase): List<String> =
        database.openHelper.readableDatabase
            .query("SELECT name FROM sqlite_master WHERE type = 'table'")
            .use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }

    private fun noOp(from: Int, to: Int): Migration = object : Migration(from, to) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    }
}
