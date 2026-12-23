package me.chinmaysingh.pewceps.feature.skincare.data.di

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
import me.chinmaysingh.pewceps.feature.skincare.data.RoomSkincareRepository
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareCheckInSyncCollection
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareDao
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareDatabase
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareLogSyncCollection
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareMigrations
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareProductSyncCollection
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SkincareDataModule {
    @Binds
    @Singleton
    abstract fun bindSkincareRepository(impl: RoomSkincareRepository): SkincareRepository

    @Binds
    @IntoSet
    abstract fun bindSkincareProductSync(impl: SkincareProductSyncCollection): SyncCollection

    @Binds
    @IntoSet
    abstract fun bindSkincareLogSync(impl: SkincareLogSyncCollection): SyncCollection

    @Binds
    @IntoSet
    abstract fun bindSkincareCheckInSync(impl: SkincareCheckInSyncCollection): SyncCollection

    companion object {
        @Provides
        @Singleton
        fun provideSkincareDatabase(@ApplicationContext context: Context): SkincareDatabase =
            Room.databaseBuilder(context, SkincareDatabase::class.java, "skincare.db")
                .addMigrations(SkincareMigrations.MIGRATION_1_2, SkincareMigrations.MIGRATION_2_3)
                .build()

        @Provides
        fun provideSkincareDao(database: SkincareDatabase): SkincareDao = database.skincareDao()
    }
}
