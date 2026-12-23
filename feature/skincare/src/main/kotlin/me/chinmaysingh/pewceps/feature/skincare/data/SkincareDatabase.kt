package me.chinmaysingh.pewceps.feature.skincare.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [ProductEntity::class, ProductPlanEntity::class, UsageLogEntity::class, CheckInEntity::class, CheckInSettingsEntity::class],
    version = 3,
)
abstract class SkincareDatabase : RoomDatabase() {
    abstract fun skincareDao(): SkincareDao
}
