package me.chinmaysingh.pewceps.core.health.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        HealthRecordEntity::class,
        DailyHealthEntity::class,
        SleepSessionEntity::class,
        ExerciseSessionEntity::class,
        HealthSampleEntity::class,
        HealthMedicalResourceEntity::class,
        PendingSampleDeleteEntity::class,
        HealthChangeTokenEntity::class,
    ],
    version = 1,
)
abstract class HealthDatabase : RoomDatabase() {
    abstract fun healthDao(): HealthDao
}
