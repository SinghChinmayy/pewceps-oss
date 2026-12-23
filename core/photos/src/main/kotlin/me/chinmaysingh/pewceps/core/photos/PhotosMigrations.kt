package me.chinmaysingh.pewceps.core.photos

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object PhotosMigrations {
    /** v2 adds the keyed `photo_setting` table (the body check-in poses). Photos are untouched. */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `photo_setting` (`setting_key` TEXT NOT NULL, " +
                    "`setting_value` TEXT NOT NULL, PRIMARY KEY(`setting_key`))",
            )
        }
    }

    val All: Array<Migration> = arrayOf(MIGRATION_1_2)
}
