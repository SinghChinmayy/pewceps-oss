package me.chinmaysingh.pewceps.core.profile.di

import android.content.Context
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import me.chinmaysingh.pewceps.core.profile.ProfileDao
import me.chinmaysingh.pewceps.core.profile.ProfileDatabase
import me.chinmaysingh.pewceps.core.profile.ProfileRepository
import me.chinmaysingh.pewceps.core.profile.ProfileSyncCollection
import me.chinmaysingh.pewceps.core.profile.RoomProfileRepository
import me.chinmaysingh.pewceps.core.sync.SyncCollection
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ProfileModule {
    @Binds
    @Singleton
    abstract fun bindProfileRepository(impl: RoomProfileRepository): ProfileRepository

    @Binds
    @IntoSet
    abstract fun bindProfileSync(impl: ProfileSyncCollection): SyncCollection

    companion object {
        @Provides
        @Singleton
        fun provideProfileDatabase(@ApplicationContext context: Context): ProfileDatabase =
            Room.databaseBuilder(context, ProfileDatabase::class.java, "profile.db").build()

        @Provides
        fun provideProfileDao(database: ProfileDatabase): ProfileDao = database.profileDao()
    }
}
