package me.chinmaysingh.pewceps.feature.body.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [MeasurementEntity::class, CheckInSiteEntity::class], version = 6)
abstract class BodyDatabase : RoomDatabase() {
    abstract fun measurementDao(): MeasurementDao

    abstract fun checkInSettingsDao(): CheckInSettingsDao
}
