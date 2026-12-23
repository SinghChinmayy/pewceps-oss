package me.chinmaysingh.pewceps.feature.workouts.data.di

import android.content.Context
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import me.chinmaysingh.pewceps.core.sync.SyncCollection
import me.chinmaysingh.pewceps.feature.workouts.data.AssetSeedSource
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseDao
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseRepository
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSyncCollection
import me.chinmaysingh.pewceps.feature.workouts.data.RoomExerciseRepository
import me.chinmaysingh.pewceps.feature.workouts.data.RoomWorkoutHistoryRepository
import me.chinmaysingh.pewceps.feature.workouts.data.RoomWorkoutSettingsRepository
import me.chinmaysingh.pewceps.feature.workouts.data.RoomWorkoutsRepository
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSyncCollection
import me.chinmaysingh.pewceps.feature.workouts.data.SeedSource
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutDao
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutHistoryRepository
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutSettingsRepository
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutSyncCollection
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutsDao
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutsDatabase
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutsMigrations
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutsRepository
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesBackupReader
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesBackupSource
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class WorkoutsDataModule {
    @Binds
    @Singleton
    abstract fun bindWorkoutsRepository(impl: RoomWorkoutsRepository): WorkoutsRepository

    @Binds
    @Singleton
    abstract fun bindExerciseRepository(impl: RoomExerciseRepository): ExerciseRepository

    @Binds
    @Singleton
    abstract fun bindWorkoutSettingsRepository(impl: RoomWorkoutSettingsRepository): WorkoutSettingsRepository

    @Binds
    @Singleton
    abstract fun bindWorkoutHistoryRepository(impl: RoomWorkoutHistoryRepository): WorkoutHistoryRepository

    @Binds
    abstract fun bindSeedSource(impl: AssetSeedSource): SeedSource

    @Binds
    abstract fun bindFitNotesBackupSource(impl: FitNotesBackupReader): FitNotesBackupSource

    @Binds
    @IntoSet
    abstract fun bindWorkoutSync(impl: WorkoutSyncCollection): SyncCollection

    @Binds
    @IntoSet
    abstract fun bindRoutineSync(impl: RoutineSyncCollection): SyncCollection

    @Binds
    @IntoSet
    abstract fun bindExerciseSync(impl: ExerciseSyncCollection): SyncCollection

    companion object {
        @Provides
        @Singleton
        fun provideWorkoutsDatabase(@ApplicationContext context: Context): WorkoutsDatabase =
            Room.databaseBuilder(context, WorkoutsDatabase::class.java, "workouts.db")
                .addMigrations(WorkoutsMigrations.MIGRATION_1_2, WorkoutsMigrations.MIGRATION_2_3, WorkoutsMigrations.MIGRATION_3_4)
                .build()

        @Provides
        fun provideWorkoutsDao(database: WorkoutsDatabase): WorkoutsDao = database.workoutsDao()

        @Provides
        fun provideWorkoutDao(database: WorkoutsDatabase): WorkoutDao = database.workoutDao()

        @Provides
        fun provideExerciseDao(database: WorkoutsDatabase): ExerciseDao = database.exerciseDao()
    }
}
