package me.chinmaysingh.pewceps.feature.photos.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey
import me.chinmaysingh.pewceps.core.common.reminder.ReminderCopy
import me.chinmaysingh.pewceps.core.common.reminder.ReminderKinds

@Module
@InstallIn(SingletonComponent::class)
object PhotosReminderModule {
    @Provides
    @IntoMap
    @StringKey(ReminderKinds.BODY_PHOTOS)
    fun copy(): ReminderCopy = ReminderCopy(
        title = "Progress photos",
        text = "Time for this week's photos.",
    )
}
