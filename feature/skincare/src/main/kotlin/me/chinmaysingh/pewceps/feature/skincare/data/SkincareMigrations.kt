package me.chinmaysingh.pewceps.feature.skincare.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object SkincareMigrations {
    /**
     * Adds the product_plan history table and seeds one entry per existing product from its current plan,
     * effective from the day it was added. SQL matches schemas/.../2.json.
     */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `product_plan` (`product_id` TEXT NOT NULL, `effective_from` INTEGER NOT NULL, " +
                    "`morning` INTEGER NOT NULL, `evening` INTEGER NOT NULL, `days` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`product_id`, `effective_from`))",
            )
            db.execSQL(
                "INSERT INTO `product_plan` (`product_id`, `effective_from`, `morning`, `evening`, `days`) " +
                    "SELECT `id`, `added_on`, `morning`, `evening`, `days` FROM `product`",
            )
        }
    }

    /**
     * Adds the check_in_settings table (what the skin check-in needs). No row is written: a missing row reads as the
     * defaults (all three face poses, feel required). SQL matches schemas/.../3.json.
     */
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `check_in_settings` (`id` INTEGER NOT NULL, `poses` TEXT NOT NULL, " +
                    "`feel_required` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
        }
    }
}
