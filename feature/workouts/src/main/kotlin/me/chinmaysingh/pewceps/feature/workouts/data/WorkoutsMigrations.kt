package me.chinmaysingh.pewceps.feature.workouts.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object WorkoutsMigrations {
    /** Adds the exercise library tables. No rows are written; the seeder fills `exercise` on first use. SQL matches schemas/.../2.json. */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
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
        }
    }

    /** Adds routine folders, exercises and sets, and rebuilds `routine` with a nullable folder_id. Existing routines stay, unfiled. SQL matches schemas/.../3.json. */
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `routine_folder` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`sort_order` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            // SQLite cannot add a foreign key to an existing table: build the new one, copy the rows, swap.
            db.execSQL(
                "CREATE TABLE `routine_new` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `sort_order` INTEGER NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `folder_id` TEXT, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`folder_id`) REFERENCES `routine_folder`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
            )
            db.execSQL(
                "INSERT INTO `routine_new` (`id`, `name`, `sort_order`, `created_at`, `updated_at`) " +
                    "SELECT `id`, `name`, `sort_order`, `created_at`, `updated_at` FROM `routine`",
            )
            db.execSQL("DROP TABLE `routine`")
            db.execSQL("ALTER TABLE `routine_new` RENAME TO `routine`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_routine_folder_id` ON `routine` (`folder_id`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `routine_exercise` (`id` TEXT NOT NULL, `routine_id` TEXT NOT NULL, " +
                    "`exercise_id` TEXT NOT NULL, `position` INTEGER NOT NULL, `superset_group` INTEGER, `rest_seconds` INTEGER, " +
                    "`note` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`routine_id`) REFERENCES `routine`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_routine_exercise_routine_id` ON `routine_exercise` (`routine_id`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `routine_set` (`id` TEXT NOT NULL, `routine_exercise_id` TEXT NOT NULL, " +
                    "`position` INTEGER NOT NULL, `set_type` TEXT NOT NULL DEFAULT 'NORMAL', `weight_kg` REAL, `reps` INTEGER, " +
                    "`duration_seconds` INTEGER, `distance_m` REAL, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`routine_exercise_id`) REFERENCES `routine_exercise`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_routine_set_routine_exercise_id` ON `routine_set` (`routine_exercise_id`)",
            )
        }
    }

    /** Adds workouts, their exercises and sets, and the single settings row table. No rows are written. SQL matches schemas/.../4.json. */
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `workout` (`id` TEXT NOT NULL, `routine_id` TEXT, `name` TEXT NOT NULL, " +
                    "`started_at` INTEGER NOT NULL, `ended_at` INTEGER, `status` TEXT NOT NULL, `note` TEXT NOT NULL DEFAULT " +
                    "'', PRIMARY KEY(`id`), FOREIGN KEY(`routine_id`) REFERENCES `routine`(`id`) ON UPDATE NO ACTION ON DELETE " +
                    "SET NULL )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_routine_id` ON `workout` (`routine_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_started_at` ON `workout` (`started_at`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `workout_exercise` (`id` TEXT NOT NULL, `workout_id` TEXT NOT NULL, " +
                    "`exercise_id` TEXT NOT NULL, `position` INTEGER NOT NULL, `superset_group` INTEGER, `rest_seconds` " +
                    "INTEGER, `note` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`id`), FOREIGN KEY(`workout_id`) REFERENCES " +
                    "`workout`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_exercise_workout_id` ON `workout_exercise` (`workout_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `workout_set` (`id` TEXT NOT NULL, `workout_exercise_id` TEXT NOT NULL, " +
                    "`position` INTEGER NOT NULL, `set_type` TEXT NOT NULL DEFAULT 'NORMAL', `weight_kg` REAL, `reps` INTEGER, " +
                    "`duration_seconds` INTEGER, `distance_m` REAL, `completed_at` INTEGER, PRIMARY KEY(`id`), FOREIGN " +
                    "KEY(`workout_exercise_id`) REFERENCES `workout_exercise`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_set_workout_exercise_id` ON `workout_set` " +
                    "(`workout_exercise_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `workout_settings` (`id` INTEGER NOT NULL, `default_rest_seconds` INTEGER NOT " +
                    "NULL, `rest_alert` TEXT NOT NULL, `first_day_of_week` TEXT NOT NULL, `previous_values` TEXT NOT NULL, " +
                    "`start_rest_after_set` INTEGER NOT NULL, `keep_screen_awake` INTEGER NOT NULL, `count_warm_up_sets` " +
                    "INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
        }
    }
}
