package me.chinmaysingh.pewceps.core.sync.di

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
import dagger.multibindings.Multibinds
import me.chinmaysingh.pewceps.core.sync.DataStoreSyncSettings
import me.chinmaysingh.pewceps.core.sync.HttpSyncApi
import me.chinmaysingh.pewceps.core.sync.RoomSyncStateStore
import me.chinmaysingh.pewceps.core.sync.RoomSyncVersionTracker
import me.chinmaysingh.pewceps.core.sync.SyncApi
import me.chinmaysingh.pewceps.core.sync.SyncCollection
import me.chinmaysingh.pewceps.core.sync.SyncDatabase
import me.chinmaysingh.pewceps.core.sync.SyncParticipant
import me.chinmaysingh.pewceps.core.sync.SyncSettingsRepository
import me.chinmaysingh.pewceps.core.sync.SyncStateDao
import me.chinmaysingh.pewceps.core.sync.SyncStateStore
import me.chinmaysingh.pewceps.core.sync.SyncStore
import me.chinmaysingh.pewceps.core.sync.SyncVersionTracker
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SyncBindingsModule {
    @Binds abstract fun api(impl: HttpSyncApi): SyncApi

    @Binds abstract fun state(impl: RoomSyncStateStore): SyncStateStore

    @Binds abstract fun versionTracker(impl: RoomSyncVersionTracker): SyncVersionTracker

    @Binds abstract fun settings(impl: DataStoreSyncSettings): SyncSettingsRepository

    /** Declared so the set exists even before any feature contributes a collection. */
    @Multibinds abstract fun collections(): Set<@JvmSuppressWildcards SyncCollection>

    /** Declared so the set exists even before any module contributes a participant. */
    @Multibinds abstract fun participants(): Set<@JvmSuppressWildcards SyncParticipant>
}

@Module
@InstallIn(SingletonComponent::class)
object SyncStoreModule {
    @Provides
    @Singleton
    @SyncStore
    fun store(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("sync") }

    @Provides
    @Singleton
    fun syncDatabase(@ApplicationContext context: Context): SyncDatabase =
        Room.databaseBuilder(context, SyncDatabase::class.java, "sync_state.db").build()

    @Provides
    fun syncStateDao(db: SyncDatabase): SyncStateDao = db.syncStateDao()
}
