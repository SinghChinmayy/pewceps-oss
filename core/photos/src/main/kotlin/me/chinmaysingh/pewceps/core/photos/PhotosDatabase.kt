package me.chinmaysingh.pewceps.core.photos

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [ProgressPhotoEntity::class, PhotoSettingEntity::class], version = 2)
abstract class PhotosDatabase : RoomDatabase() {
    abstract fun progressPhotoDao(): ProgressPhotoDao

    abstract fun photoSettingDao(): PhotoSettingDao
}
