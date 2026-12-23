package me.chinmaysingh.pewceps.core.health.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import me.chinmaysingh.pewceps.core.health.data.AndroidHealthConnectReader
import me.chinmaysingh.pewceps.core.health.data.HealthConnectReader
import me.chinmaysingh.pewceps.core.health.data.HealthDao
import me.chinmaysingh.pewceps.core.health.data.HealthDatabase
import me.chinmaysingh.pewceps.core.health.data.HealthRepository
import me.chinmaysingh.pewceps.core.health.data.HealthServerSyncer
import me.chinmaysingh.pewceps.core.health.data.HealthStore
import me.chinmaysingh.pewceps.core.health.data.HealthSyncScheduler
import me.chinmaysingh.pewceps.core.health.data.RoomHealthRepository
import me.chinmaysingh.pewceps.core.health.data.WorkManagerHealthSyncScheduler
import me.chinmaysingh.pewceps.core.sync.SyncParticipant
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class HealthBindingsModule {
    @Binds
    abstract fun bindReader(impl: AndroidHealthConnectReader): HealthConnectReader

    @Binds
    abstract fun bindRepository(impl: RoomHealthRepository): HealthRepository

    @Binds
    abstract fun bindScheduler(impl: WorkManagerHealthSyncScheduler): HealthSyncScheduler

    @Binds
    @IntoSet
    abstract fun bindSyncParticipant(impl: HealthServerSyncer): SyncParticipant
}

@Module
@InstallIn(SingletonComponent::class)
object HealthCoreModule {
    @Provides
    @Singleton
    fun provideHealthDatabase(@ApplicationContext context: Context): HealthDatabase =
        Room.databaseBuilder(context, HealthDatabase::class.java, "health.db").build()

    @Provides
    fun provideHealthDao(database: HealthDatabase): HealthDao = database.healthDao()

    @Provides
    @Singleton
    @HealthStore
    fun provideHealthStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("health") }
}
