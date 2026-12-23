package me.chinmaysingh.pewceps.core.common.reminder

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ReminderStore

@Module
@InstallIn(SingletonComponent::class)
abstract class ReminderBindingsModule {
    @Binds abstract fun repository(impl: DataStoreReminderRepository): ReminderRepository
    @Binds abstract fun scheduler(impl: WorkManagerReminderScheduler): ReminderScheduler

    @Multibinds abstract fun copies(): Map<String, ReminderCopy>
    @Multibinds abstract fun defaults(): Map<String, ReminderConfig>
    @Multibinds abstract fun suppressors(): Map<String, ReminderSuppressor>
}

@Module
@InstallIn(SingletonComponent::class)
object ReminderStoreModule {
    @Provides
    @Singleton
    @ReminderStore
    fun store(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("reminders") }
}
