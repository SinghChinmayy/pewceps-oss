package me.chinmaysingh.pewceps.feature.meds.data.di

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
import me.chinmaysingh.pewceps.feature.meds.data.IngredientCatalog
import me.chinmaysingh.pewceps.feature.meds.data.MedsDao
import me.chinmaysingh.pewceps.feature.meds.data.MedsDatabase
import me.chinmaysingh.pewceps.feature.meds.data.MedsIngredientSyncCollection
import me.chinmaysingh.pewceps.feature.meds.data.MedsItemSyncCollection
import me.chinmaysingh.pewceps.feature.meds.data.MedsLogSyncCollection
import me.chinmaysingh.pewceps.feature.meds.data.MedsRepository
import me.chinmaysingh.pewceps.feature.meds.data.RoomMedsRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class MedsDataModule {
    @Binds
    @Singleton
    abstract fun bindMedsRepository(impl: RoomMedsRepository): MedsRepository

    @Binds
    @IntoSet
    abstract fun bindMedsItemSync(impl: MedsItemSyncCollection): SyncCollection

    @Binds
    @IntoSet
    abstract fun bindMedsLogSync(impl: MedsLogSyncCollection): SyncCollection

    @Binds
    @IntoSet
    abstract fun bindMedsIngredientSync(impl: MedsIngredientSyncCollection): SyncCollection

    companion object {
        @Provides
        @Singleton
        fun provideMedsDatabase(@ApplicationContext context: Context): MedsDatabase =
            Room.databaseBuilder(context, MedsDatabase::class.java, "meds.db")
                .addCallback(IngredientCatalog.Seeder(context))
                .build()

        @Provides
        fun provideMedsDao(database: MedsDatabase): MedsDao = database.medsDao()
    }
}
