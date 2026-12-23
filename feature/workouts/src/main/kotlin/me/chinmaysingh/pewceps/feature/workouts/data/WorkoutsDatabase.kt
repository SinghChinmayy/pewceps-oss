package me.chinmaysingh.pewceps.feature.workouts.data

import androidx.room.Database
import androidx.room.RoomDatabase

/** `workouts.db`. Routines (folders, exercises, sets) and the exercise library, plus workouts (drafts and history) and the Workout settings row. */
@Database(
    entities = [
        RoutineFolderEntity::class, RoutineEntity::class, RoutineExerciseEntity::class, RoutineSetEntity::class,
        ExerciseEntity::class, SeedMetaEntity::class,
        WorkoutEntity::class, WorkoutExerciseEntity::class, WorkoutSetEntity::class, WorkoutSettingsEntity::class,
    ],
    version = 4,
)
abstract class WorkoutsDatabase : RoomDatabase() {
    abstract fun workoutsDao(): WorkoutsDao

    abstract fun exerciseDao(): ExerciseDao

    abstract fun workoutDao(): WorkoutDao
}
