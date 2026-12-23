package me.chinmaysingh.pewceps.feature.skincare.ui.settings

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
object SkincareReminderModule {
    @Provides
    @IntoMap
    @StringKey(ReminderKinds.SKINCARE_CHECKIN)
    fun copy(): ReminderCopy = ReminderCopy(
        title = "Skincare check-in",
        text = "Time for this week's skin check-in.",
    )
}
