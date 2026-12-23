package me.chinmaysingh.pewceps.feature.body.data.di

import android.content.Context
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.multibindings.IntoSet
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import me.chinmaysingh.pewceps.feature.body.data.BodyDatabase
import me.chinmaysingh.pewceps.feature.body.data.BodyMigrations
import me.chinmaysingh.pewceps.feature.body.data.CheckInSettingsDao
import me.chinmaysingh.pewceps.feature.body.data.CheckInSettingsRepository
import me.chinmaysingh.pewceps.feature.body.data.MeasurementDao
import me.chinmaysingh.pewceps.core.sync.SyncCollection
import me.chinmaysingh.pewceps.feature.body.data.MeasurementRepository
import me.chinmaysingh.pewceps.feature.body.data.MeasurementSyncCollection
import me.chinmaysingh.pewceps.feature.body.data.RoomCheckInSettingsRepository
import me.chinmaysingh.pewceps.feature.body.data.RoomMeasurementRepository
import me.chinmaysingh.pewceps.feature.body.data.bmt.AndroidBmtFileOpener
import me.chinmaysingh.pewceps.feature.body.data.bmt.BmtFileOpener
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BodyDataModule {
    @Binds
    @Singleton
    abstract fun bindMeasurementRepository(impl: RoomMeasurementRepository): MeasurementRepository

    @Binds
    @Singleton
    abstract fun bindCheckInSettingsRepository(impl: RoomCheckInSettingsRepository): CheckInSettingsRepository

    @Binds
    @IntoSet
    abstract fun bindMeasurementSync(impl: MeasurementSyncCollection): SyncCollection

    @Binds
    abstract fun bindBmtFileOpener(impl: AndroidBmtFileOpener): BmtFileOpener

    companion object {
        @Provides
        @Singleton
        fun provideBodyDatabase(@ApplicationContext context: Context): BodyDatabase =
            Room.databaseBuilder(context, BodyDatabase::class.java, "body.db")
                .addMigrations(BodyMigrations.MIGRATION_1_2, BodyMigrations.MIGRATION_2_3, BodyMigrations.MIGRATION_3_4, BodyMigrations.MIGRATION_4_5, BodyMigrations.MIGRATION_5_6)
                .build()

        @Provides
        fun provideMeasurementDao(database: BodyDatabase): MeasurementDao = database.measurementDao()

        @Provides
        fun provideCheckInSettingsDao(database: BodyDatabase): CheckInSettingsDao = database.checkInSettingsDao()
    }
}
