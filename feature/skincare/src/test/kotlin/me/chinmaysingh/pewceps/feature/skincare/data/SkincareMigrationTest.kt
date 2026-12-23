package me.chinmaysingh.pewceps.feature.skincare.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.skincare.MorningClock
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class SkincareMigrationTest {
    /** Builds a version 1 database by hand, from the exported 1.json schema, with two products, a log and a check-in. */
    private fun createVersion1(context: Context, name: String) {
        val file = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `product` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, " +
                    "`morning` INTEGER NOT NULL, `evening` INTEGER NOT NULL, `days` INTEGER NOT NULL, " +
                    "`added_on` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                    "`archived_at` INTEGER, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `usage_log` (`date` INTEGER NOT NULL, `period` TEXT NOT NULL, " +
                    "`product_id` TEXT NOT NULL, `status` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`date`, `period`, `product_id`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_usage_log_product_id` ON `usage_log` (`product_id`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `check_in` (`date` INTEGER NOT NULL, `period` TEXT NOT NULL, `feel` TEXT, " +
                    "`symptoms` TEXT NOT NULL, `note` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`date`, `period`))",
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '0417cef01a7f0ede3664d1766903ab2f')",
            )
            // Retinol: evening, Mon + Wed + Fri (bits 0, 2, 4 = 21), added 20800. Archived wash: both periods, every day.
            db.execSQL("INSERT INTO product VALUES ('r', 'Retinol cream', 'treatment', 0, 1, 21, 20800, 1, 1, NULL)")
            db.execSQL("INSERT INTO product VALUES ('w', 'Gentle face wash', 'cleanser', 1, 1, 127, 20790, 1, 1, 5)")
            db.execSQL("INSERT INTO usage_log VALUES (20801, 'evening', 'r', 'used', 2)")
            db.execSQL("INSERT INTO check_in VALUES (20801, 'evening', 'changes', 'dryness', 'Dry', 2)")
            db.version = 1
        }
    }

    @Test
    fun `migration 1 to 2 seeds one plan row per product from its current plan and added date`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        createVersion1(context, "migration.db")

        val database = Room.databaseBuilder(context, SkincareDatabase::class.java, "migration.db")
            .addMigrations(SkincareMigrations.MIGRATION_1_2, SkincareMigrations.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        try {
            // Raw SQL keeps this test independent of the entity's shape: it checks the migrated table itself.
            database.openHelper.readableDatabase
                .query("SELECT product_id, effective_from, morning, evening, days FROM product_plan ORDER BY product_id")
                .use { c ->
                    assertEquals(2, c.count)
                    c.moveToFirst()
                    assertEquals("r", c.getString(0))
                    assertEquals(20800L, c.getLong(1))
                    assertEquals(0, c.getInt(2))
                    assertEquals(1, c.getInt(3))
                    assertEquals(21, c.getInt(4))
                    c.moveToNext()
                    assertEquals("w", c.getString(0))
                    assertEquals(20790L, c.getLong(1))
                    assertEquals(127, c.getInt(4))
                }

            // The old data is untouched and the repository reads the seeded history.
            val repository = RoomSkincareRepository(database.skincareDao(), MorningClock)
            val retinol = repository.products.first().single()
            assertEquals(listOf(ProductPlan(LocalDate.ofEpochDay(20800), setOf(Period.EVENING), setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY))), retinol.plans)
            assertEquals(1, repository.observeLogs(LocalDate.ofEpochDay(20801), LocalDate.ofEpochDay(20801)).first().size)
            assertEquals("Dry", repository.observeCheckIns(LocalDate.ofEpochDay(20801), LocalDate.ofEpochDay(20801)).first().single().note)
        } finally {
            database.close()
        }
    }

    /** Builds a version 2 database by hand, from the exported 2.json schema, with a product, its plan, a log and a check-in. */
    private fun createVersion2(context: Context, name: String) {
        val file = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `product` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, " +
                    "`morning` INTEGER NOT NULL, `evening` INTEGER NOT NULL, `days` INTEGER NOT NULL, " +
                    "`added_on` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                    "`archived_at` INTEGER, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `product_plan` (`product_id` TEXT NOT NULL, `effective_from` INTEGER NOT NULL, " +
                    "`morning` INTEGER NOT NULL, `evening` INTEGER NOT NULL, `days` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`product_id`, `effective_from`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `usage_log` (`date` INTEGER NOT NULL, `period` TEXT NOT NULL, " +
                    "`product_id` TEXT NOT NULL, `status` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`date`, `period`, `product_id`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_usage_log_product_id` ON `usage_log` (`product_id`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `check_in` (`date` INTEGER NOT NULL, `period` TEXT NOT NULL, `feel` TEXT, " +
                    "`symptoms` TEXT NOT NULL, `note` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`date`, `period`))",
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'a8e5bc25bca1196b931eeb7103aad9d0')",
            )
            db.execSQL("INSERT INTO product VALUES ('r', 'Retinol cream', 'treatment', 0, 1, 21, 20800, 1, 1, NULL)")
            db.execSQL("INSERT INTO product_plan VALUES ('r', 20800, 0, 1, 21)")
            db.execSQL("INSERT INTO usage_log VALUES (20801, 'evening', 'r', 'used', 2)")
            db.execSQL("INSERT INTO check_in VALUES (20801, 'evening', 'changes', 'dryness', 'Dry', 2)")
            db.version = 2
        }
    }

    @Test
    fun `migration 2 to 3 adds the settings table, keeps every row, and an untouched setting reads as the defaults`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        createVersion2(context, "migration3.db")

        val database = Room.databaseBuilder(context, SkincareDatabase::class.java, "migration3.db")
            .addMigrations(SkincareMigrations.MIGRATION_1_2, SkincareMigrations.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        try {
            database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM check_in_settings").use { c ->
                c.moveToFirst()
                assertEquals(0, c.getInt(0), "the migration seeds no row: no row means the defaults")
            }
            val repository = RoomSkincareRepository(database.skincareDao(), MorningClock)
            assertEquals(CheckInSettings.Default, repository.checkInSettings.first())
            assertEquals(CheckInSettings(setOf(Pose.FACE_FRONT, Pose.FACE_LEFT, Pose.FACE_RIGHT), feelRequired = true), repository.checkInSettings.first())

            // The v2 data is untouched.
            assertEquals("Retinol cream", repository.products.first().single().name)
            val day = LocalDate.ofEpochDay(20801)
            assertEquals(1, repository.observeLogs(day, day).first().size)
            assertEquals("Dry", repository.observeCheckIns(day, day).first().single().note)

            // And the new table works.
            repository.saveCheckInSettings(CheckInSettings(setOf(Pose.FACE_LEFT), feelRequired = false))
            assertEquals(CheckInSettings(setOf(Pose.FACE_LEFT), feelRequired = false), repository.checkInSettings.first())
        } finally {
            database.close()
        }
    }
}
