package me.chinmaysingh.pewceps.core.photos.di

import android.content.Context
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.multibindings.IntoSet
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import me.chinmaysingh.pewceps.core.photos.CheckInSettings
import me.chinmaysingh.pewceps.core.photos.FilePhotoStore
import me.chinmaysingh.pewceps.core.photos.PhotoSettingDao
import me.chinmaysingh.pewceps.core.photos.PhotoSyncCollection
import me.chinmaysingh.pewceps.core.sync.SyncCollection
import me.chinmaysingh.pewceps.core.photos.PhotosMigrations
import me.chinmaysingh.pewceps.core.photos.RoomCheckInSettings
import me.chinmaysingh.pewceps.core.photos.PhotoStore
import me.chinmaysingh.pewceps.core.photos.PhotosDatabase
import me.chinmaysingh.pewceps.core.photos.ProgressPhotoDao
import me.chinmaysingh.pewceps.core.photos.ProgressPhotoRepository
import me.chinmaysingh.pewceps.core.photos.RoomProgressPhotoRepository
import java.io.File
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class PhotosModule {
    @Binds
    @Singleton
    abstract fun bindProgressPhotoRepository(impl: RoomProgressPhotoRepository): ProgressPhotoRepository

    @Binds
    @Singleton
    abstract fun bindCheckInSettings(impl: RoomCheckInSettings): CheckInSettings

    @Binds
    @IntoSet
    abstract fun bindPhotoSync(impl: PhotoSyncCollection): SyncCollection

    companion object {
        @Provides
        @Singleton
        fun providePhotosDatabase(@ApplicationContext context: Context): PhotosDatabase =
            Room.databaseBuilder(context, PhotosDatabase::class.java, "photos.db")
                .addMigrations(*PhotosMigrations.All)
                .build()

        @Provides
        fun providePhotoSettingDao(database: PhotosDatabase): PhotoSettingDao = database.photoSettingDao()

        @Provides
        fun provideProgressPhotoDao(database: PhotosDatabase): ProgressPhotoDao = database.progressPhotoDao()

        @Provides
        @Singleton
        fun providePhotoStore(@ApplicationContext context: Context, clock: Clock): PhotoStore =
            FilePhotoStore(File(context.filesDir, "progress_photos"), context.contentResolver, clock)
    }
}
