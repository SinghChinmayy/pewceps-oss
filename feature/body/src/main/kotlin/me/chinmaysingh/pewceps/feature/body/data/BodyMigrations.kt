package me.chinmaysingh.pewceps.feature.body.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object BodyMigrations {
    /** Adds the progress_photo table. SQL matches schemas/.../2.json. */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `progress_photo` (`id` TEXT NOT NULL, `pose` TEXT, " +
                    "`date` INTEGER NOT NULL, `file_name` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_progress_photo_pose_date` ON `progress_photo` (`pose`, `date`)")
        }
    }

    /** Adds the nullable tilt_deg and note columns to progress_photo; existing rows keep null in both. */
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `progress_photo` ADD COLUMN `tilt_deg` REAL")
            db.execSQL("ALTER TABLE `progress_photo` ADD COLUMN `note` TEXT")
        }
    }

    /** Drops progress_photo: photos moved to `:core:photos` and its own photos.db. No data is copied. */
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP INDEX IF EXISTS `index_progress_photo_pose_date`")
            db.execSQL("DROP TABLE IF EXISTS `progress_photo`")
        }
    }

    /** Adds checkin_site: the sites a measurements check-in needs. Starts empty, which means weight only. */
    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `checkin_site` (`site` TEXT NOT NULL, PRIMARY KEY(`site`))")
        }
    }

    /** Lets a site hold several entries per day: the unique (site, date) index becomes a plain one. Data is kept. */
    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP INDEX IF EXISTS `index_measurement_site_date`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurement_site_date` ON `measurement` (`site`, `date`)")
        }
    }
}
